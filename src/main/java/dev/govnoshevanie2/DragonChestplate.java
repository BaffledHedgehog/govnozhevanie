package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorMaterials;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;

/** Iron-tier native chest armor with an airborne dragon-breath boost. */
public final class DragonChestplate extends SimplePolymerItem {
    private static final PowerParticleOption THRUST_PARTICLE =
            PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F);
    static final ArmorMaterial ARMOR = new ArmorMaterial(
            ArmorMaterials.IRON.durability(), ArmorMaterials.IRON.defense(), ArmorMaterials.IRON.enchantmentValue(),
            ArmorMaterials.IRON.equipSound(), ArmorMaterials.IRON.toughness(), ArmorMaterials.IRON.knockbackResistance(),
            ArmorMaterials.IRON.repairIngredient(), ResourceKey.create(EquipmentAssets.ROOT_ID, Govnoshevanie2.id("dragon")));

    private static final Map<Player, Flight> FLIGHTS = new java.util.WeakHashMap<>();
    private static final Map<UUID, Hud> HUD_PLAYERS = new java.util.HashMap<>();
    // Grim reads this snapshot on its packet thread; only the server tick grants it.
    private static final java.util.Set<UUID> BOOSTING = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final int MAX_TICKS = 100;
    private static final double LOOK_ACCELERATION = 0.2;

    DragonChestplate(Item.Properties properties) {
        super(properties, Items.IRON_CHESTPLATE, true);
    }

    static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var player : server.getPlayerList().getPlayers()) tick(player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            HUD_PLAYERS.remove(handler.player.getUUID());
            BOOSTING.remove(handler.player.getUUID());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> BOOSTING.clear());
    }

    /** Remember where this press began; native input packets arrive only when keys change. */
    public static void input(ServerPlayer player, boolean jumping, boolean previousJump) {
        Flight state = FLIGHTS.get(player);
        if (state == null && !wearing(player)) return;
        if (state == null) {
            state = new Flight();
            FLIGHTS.put(player, state);
        }
        if (!jumping) state.airborneJump = false;
        else if (!previousJump) state.airborneJump = !player.onGround();
        state.jumpHeld = jumping;
    }

    private static void start(ServerPlayer player, Flight state) {
        state.flying = true;
        state.fallImmune = true;
        state.exhaustionPlayed = false;
        state.flapTicks = 0;
        player.setDeltaMovement(player.getDeltaMovement().add(0, LivingEntity.BASE_JUMP_POWER, 0));
        Vec3 at = player.position();
        player.level().playSound(null, at.x, at.y, at.z, SoundEvents.ENDER_DRAGON_SHOOT,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.5f, 1.0f);
        player.level().playSound(null, at.x, at.y, at.z, SoundEvents.ENDER_DRAGON_GROWL,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.5f, 1.0f);
        player.gameEvent(net.minecraft.world.level.gameevent.GameEvent.ENTITY_ACTION);
    }

    static void tick(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        ServerLevel serverLevel = serverPlayer.level();
        Flight state = FLIGHTS.get(serverPlayer);
        boolean equipped = wearing(player);
        if (state == null) {
            BOOSTING.remove(serverPlayer.getUUID());
            updateHud(serverPlayer, equipped, MAX_TICKS, false);
            return;
        }
        // Ground contact may precede the final fall check in a movement packet.
        // Retain protection until the landing settles and clear its fall distance.
        if (state.fallImmune) player.resetFallDistance();
        state.groundedTicks = player.onGround() ? Math.min(2, state.groundedTicks + 1) : 0;
        if (player.onGround()) {
            if (state.groundedTicks >= 2) state.fallImmune = false;
            state.airborneJump = false;
        }
        // A wall cancels vanilla sprinting even while the sprint key stays held.
        boolean boosting = equipped && state.jumpHeld && state.airborneJump && serverPlayer.getLastClientInput().sprint()
                && !player.onGround() && !state.exhausted && state.charge > 0;
        if (!boosting) {
            BOOSTING.remove(serverPlayer.getUUID());
            state.flying = false;
            if (player.onGround()) state.charge = Math.min(MAX_TICKS, state.charge + 1);
            if (state.charge == MAX_TICKS) state.exhausted = false;
            updateHud(serverPlayer, equipped, state.charge, state.exhausted);
            if (!state.fallImmune && !state.jumpHeld && state.charge == MAX_TICKS) FLIGHTS.remove(serverPlayer);
            return;
        }
        BOOSTING.add(serverPlayer.getUUID());
        if (!state.flying) start(serverPlayer, state);
        if (state.flapTicks++ % 3 == 0) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDER_DRAGON_FLAP,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.5f, 1.0f);
            player.gameEvent(net.minecraft.world.level.gameevent.GameEvent.FLAP);
        }
        state.charge--;
        Vec3 look = player.getLookAngle().scale(LOOK_ACCELERATION);
        Vec3 motion = player.getDeltaMovement().add(look);
        double max = Math.max(Math.abs(motion.x), Math.max(Math.abs(motion.y), Math.abs(motion.z)));
        if (max > 10) motion = motion.scale(10 / max);
        player.setDeltaMovement(motion);
        player.syncVelocity = true;
        serverPlayer.connection.send(new ClientboundSetEntityMotionPacket(serverPlayer));
        thrustParticles(serverPlayer);
        if (state.charge == 0) {
            state.exhausted = true;
            playExhaustion(player, state);
            state.flying = false;
        }
        updateHud(serverPlayer, equipped, state.charge, state.exhausted);
    }

    /** Full Techno MK2 horizontal exhaust: two rear chest ports, independent of look pitch. */
    private static void thrustParticles(ServerPlayer player) {
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 left = new Vec3(forward.z, 0, -forward.x);
        Vec3 back = player.position().add(0, .8, 0).add(forward.scale(-.1));
        for (int side = 1; side >= -1; side -= 2) {
            Vec3 origin = back.add(left.scale(.18 * side));
            // Count zero sends one directed particle. Use a vector, rather than
            // the legacy command's absolute delta, so distant coordinates cannot skew the jet.
            Vec3 velocity = left.scale(.4 * side).add(0, -.5, 0).add(forward.scale(-.25));
            player.level().sendParticles(THRUST_PARTICLE, true, false,
                    origin.x, origin.y, origin.z, 0, velocity.x, velocity.y, velocity.z, 1);
        }
    }

    private static void updateHud(ServerPlayer player, boolean equipped, int charge, boolean locked) {
        if (!equipped) {
            if (HUD_PLAYERS.remove(player.getUUID()) != null) AbilityHud.set(player,AbilityHud.Channel.DRAGON,null);
            return;
        }
        Hud hud = HUD_PLAYERS.computeIfAbsent(player.getUUID(), ignored -> new Hud());
        long now = player.level().getGameTime();
        if (hud.charge == charge && hud.locked == locked && now >= hud.sentAt && now - hud.sentAt < 20) return;
        hud.charge = charge;
        hud.locked = locked;
        hud.sentAt = now;
        AbilityHud.set(player,AbilityHud.Channel.DRAGON,Component.empty()
                .append(Component.literal(locked ? "\uE231" : "\uE230")
                        .withStyle(style -> style.withFont(new FontDescription.Resource(Govnoshevanie2.id("tab_hearts")))
                                .withColor(locked ? 0xAA0202 : 0x4E5C24).withoutShadow()))
                .append(Component.literal(" ").withStyle(style -> style.withFont(FontDescription.DEFAULT)))
                .append(Component.translatable("text.govnoshevanie2.dragon_flight.seconds", charge)
                        .withStyle(style -> style.withFont(FontDescription.DEFAULT)
                                .withColor(locked ? ChatFormatting.RED : ChatFormatting.LIGHT_PURPLE))));
    }

    private static void playExhaustion(Player player, Flight state) {
        if (state.exhaustionPlayed || player.onGround()) return;
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.GLASS_BREAK, net.minecraft.sounds.SoundSource.PLAYERS, 0.5f, 1.0f);
        player.gameEvent(net.minecraft.world.level.gameevent.GameEvent.ENTITY_ACTION);
        state.exhaustionPlayed = true;
    }

    public static boolean immuneToFall(Player player) {
        Flight state = FLIGHTS.get(player);
        return state != null && state.fallImmune;
    }

    public static boolean isBoosting(UUID player) { return BOOSTING.contains(player); }

    public static void writePlayerData(ServerPlayer player, ValueOutput output) {
        Flight state = FLIGHTS.get(player);
        if (state == null || state.charge >= MAX_TICKS && !state.fallImmune && !state.exhausted) return;
        output.putInt("gv2DragonFlightCharge", state.charge);
        output.putBoolean("gv2DragonFallImmune", state.fallImmune);
        output.putBoolean("gv2DragonFlightExhausted", state.exhausted);
    }

    public static void readPlayerData(ServerPlayer player, ValueInput input) {
        int charge = Math.max(0, Math.min(MAX_TICKS, input.getIntOr("gv2DragonFlightCharge", MAX_TICKS)));
        boolean fallImmune = input.getBooleanOr("gv2DragonFallImmune", false);
        boolean exhausted = input.getBooleanOr("gv2DragonFlightExhausted", false);
        if (charge >= MAX_TICKS && !fallImmune && !exhausted) {
            FLIGHTS.remove(player);
            return;
        }
        Flight state = new Flight();
        state.charge = charge;
        state.fallImmune = fallImmune;
        state.exhausted = exhausted || charge == 0;
        FLIGHTS.put(player, state);
    }

    static boolean wearing(Player player) {
        return player.getItemBySlot(EquipmentSlot.CHEST).is(Content.DRAGON_CHESTPLATE)
                || AdvancedArmor.equipped(player,EquipmentSlot.CHEST,AdvancedArmor.Ability.DRAGON);
    }

    private static final class Flight {
        boolean jumpHeld;
        boolean airborneJump;
        boolean fallImmune;
        boolean flying;
        boolean exhausted;
        boolean exhaustionPlayed;
        int charge = MAX_TICKS;
        int groundedTicks;
        int flapTicks;
    }

    private static final class Hud {
        int charge = -1;
        boolean locked;
        long sentAt;
    }
}
