package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.LivingGravityAccess;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Native sword combat plus a short, server-authorized inertial dash for vanilla clients. */
public final class KatanaDash {
    static final int DASH_TICKS = 20;
    static final int COOLDOWN_TICKS = 160, IMMUNE_TICKS = DASH_TICKS, INERTIA_TICKS = DASH_TICKS;
    private static final Map<ServerPlayer, Dash> ACTIVE = new IdentityHashMap<>();
    private static final Map<ServerPlayer, Integer> HUD = new IdentityHashMap<>();
    private static final ScopedValue<Attack> ATTACK = ScopedValue.newInstance();
    private static final class SpearProfile {
        static final KineticWeapon VALUE = Items.NETHERITE_SPEAR.getDefaultInstance().get(DataComponents.KINETIC_WEAPON);
    }
    public record Attack(ServerPlayer player, ItemStack weapon) {}
    private static final class Dash {
        final ServerLevel level;
        final long started;
        final long inertiaTicks;
        final boolean previousFriction;
        final ItemStack weapon;
        final EquipmentSlot slot;
        final Map<Integer, Long> hits = new HashMap<>();
        Vec3 velocity, previousFeet;
        long lastSent;
        boolean inertia = true, sending;
        Dash(ServerPlayer player, InteractionHand hand) {
            level = player.level(); started = now(player); previousFriction = player.shouldDiscardFriction();
            weapon = player.getItemInHand(hand).copy();
            // Contact damage has no additional durability cost; ordinary sword strikes stay native.
            weapon.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
            slot = hand.asEquipmentSlot();
            velocity = player.getKnownSpeed().add(player.getLookAngle().scale(2*(1+ArtifactPassives.value(player,"dash_distance"))));
            inertiaTicks=Math.min(Integer.MAX_VALUE,(long)INERTIA_TICKS+ArtifactPassives.fractional(player,INERTIA_TICKS*ArtifactPassives.value(player,"dash_momentum")));
            previousFeet = player.position(); lastSent = started;
        }
    }
    private KatanaDash() {}
    static void initialize() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> katana(player.getItemInHand(hand))
                ? use(player, hand) : InteractionResult.PASS);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, damage) ->
                !(victim instanceof ServerPlayer player) || !immune(player) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY));
        ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
            if (victim instanceof ServerPlayer player) clear(player);
        });
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, oldLevel, newLevel) -> clear(player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> clear(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            for (var entry : ACTIVE.entrySet()) stopInertia(entry.getKey(), entry.getValue());
            ACTIVE.clear(); HUD.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var player : server.getPlayerList().getPlayers()) {
                tick(player);
                hud(player);
            }
        });
    }
    private static boolean katana(ItemStack stack) { return stack.is(Content.RONIN_KATANA); }
    private static long now(ServerPlayer player) { return player.level().getServer().overworld().getGameTime(); }
    static InteractionResult use(Player user, InteractionHand hand) {
        if (!(user instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        var stack = player.getItemInHand(hand);
        if (!katana(stack) || player.isSpectator() || !player.isAlive()) return InteractionResult.PASS;
        if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.SUCCESS;
        clear(player);
        player.stopRiding();
        var dash = new Dash(player, hand);
        ACTIVE.put(player, dash);
        player.setDiscardFriction(true);
        player.applyPostImpulseGraceTime((int)Math.min(Integer.MAX_VALUE,dash.inertiaTicks+20));
        player.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
        sendMotion(player, dash);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1, 1.2F);
        player.gameEvent(GameEvent.ITEM_INTERACT_START);
        hud(player);
        return InteractionResult.SUCCESS;
    }
    public static boolean immune(ServerPlayer player) {
        var dash = ACTIVE.get(player);
        return dash != null && dash.level == player.level() && now(player) - dash.started >= 0
                && now(player) - dash.started < IMMUNE_TICKS;
    }
    static void tick(ServerPlayer player) {
        var dash = ACTIVE.get(player);
        if (dash == null) return;
        long age = now(player) - dash.started;
        if (!player.isAlive() || player.isRemoved() || player.level() != dash.level || age < 0 || age >= dash.inertiaTicks) {
            clear(player); return;
        }
        if (age < IMMUNE_TICKS) contacts(player, dash, player.position(), player.position());
        if (!dash.inertia) {
            if (age >= IMMUNE_TICKS) clear(player);
            return;
        }
        if (dash.lastSent == now(player)) return;
        if (!player.onGround() || dash.velocity.y > 0) {
            double gravity = ((LivingGravityAccess) player).gv2$effectiveGravity();
            dash.velocity = dash.velocity.add(0, -gravity, 0);
        }
        sendMotion(player, dash);
        dash.lastSent = now(player);
    }
    /** Called after an accepted native position update: sweep the body, not the camera ray. */
    public static void moved(ServerPlayer player) {
        var dash = ACTIVE.get(player);
        if (dash == null || dash.level != player.level()) return;
        Vec3 current = player.position();
        Vec3 previous = dash.previousFeet;
        dash.previousFeet = current;
        if (previous == null) return;
        if (immune(player)) contacts(player, dash, previous, current);
        if (!dash.inertia) return;
        Vec3 step = current.subtract(previous), v = dash.velocity;
        double x = v.x, y = v.y, z = v.z;
        if (player.horizontalCollision) {
            if (Math.abs(step.x) + 1E-4 < Math.abs(x) * .99) x = 0;
            if (Math.abs(step.z) + 1E-4 < Math.abs(z) * .99) z = 0;
        }
        if (player.verticalCollision && Math.abs(step.y) + 1E-4 < Math.abs(y) * .99) y = 0;
        dash.velocity = new Vec3(x, y, z);
        if (dash.velocity.lengthSqr() < 1E-6) stopInertia(player, dash);
    }
    /** Preserve other server-issued impulses and never sweep an administrative teleport. */
    public static void beforeSend(ServerPlayer player, Packet<?> packet) {
        if (!player.level().getServer().isSameThread()) return;
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket bundle) {
            for (var nested : bundle.subPackets()) beforeSend(player, nested);
            return;
        }
        var dash = ACTIVE.get(player);
        if (dash == null || dash.sending) return;
        if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == player.getId() && dash.inertia)
            dash.velocity = motion.movement();
        else if (packet instanceof ClientboundPlayerPositionPacket) {
            stopInertia(player, dash); dash.previousFeet = null;
        }
    }
    private static void sendMotion(ServerPlayer player, Dash dash) {
        dash.sending = true;
        try {
            player.setDeltaMovement(dash.velocity);
            player.syncVelocity = true;
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
        } finally { dash.sending = false; }
    }
    private static void stopInertia(ServerPlayer player, Dash dash) {
        if (!dash.inertia) return;
        dash.inertia = false;
        player.setDiscardFriction(dash.previousFriction);
    }
    private static void clear(ServerPlayer player) {
        var dash = ACTIVE.remove(player);
        if (dash != null) stopInertia(player, dash);
        if (HUD.remove(player) != null) AbilityHud.set(player, AbilityHud.Channel.KATANA, null);
    }
    static boolean combatTarget(Entity target) { return target instanceof Mob || target instanceof Player; }
    static boolean intersects(AABB playerBox, Vec3 fromFeet, Vec3 toFeet, AABB target) {
        Vec3 center = playerBox.getCenter(), offset = toFeet.subtract(fromFeet);
        AABB expanded = target.inflate(playerBox.getXsize()/2, playerBox.getYsize()/2, playerBox.getZsize()/2);
        Vec3 from = center.subtract(offset);
        return expanded.contains(from) || expanded.contains(center) || expanded.clip(from, center).isPresent();
    }
    private static void contacts(ServerPlayer player, Dash dash, Vec3 from, Vec3 to) {
        AABB box = player.getBoundingBox();
        AABB sweep = box.expandTowards(from.subtract(to));
        for (var entity : dash.level.getEntities(player, sweep, target -> combatTarget(target)
                && target.isAlive() && !target.isSpectator() && PiercingWeapon.canHitEntity(player, target))) {
            if (!intersects(box, from, to, entity.getBoundingBox())) continue;
            long tick = now(player);
            var kinetic = SpearProfile.VALUE;
            Long lastHit = dash.hits.get(entity.getId());
            if (lastHit != null && tick - lastHit < kinetic.contactCooldownTicks()) continue;
            Vec3 motion = KineticWeapon.getMotion(player);
            Vec3 forward = player.getLookAngle();
            double own = forward.dot(motion), relative = Math.max(0, own - forward.dot(KineticWeapon.getMotion(entity)));
            int age = (int) (tick - dash.started);
            if (!kinetic.damageConditions().orElseThrow().test(age, own, relative, 1)) continue;
            float damage = (float) player.getAttributeBaseValue(Attributes.ATTACK_DAMAGE)
                    + Mth.floor(relative * kinetic.damageMultiplier());
            boolean push = kinetic.knockbackConditions().map(condition -> condition.test(age, own, relative, 1)).orElse(false);
            Vec3 preserved = player.getDeltaMovement();
            boolean hit;
            try {
                hit = ScopedValue.where(ATTACK, new Attack(player, dash.weapon)).call(() ->
                        player.stabAttack(dash.slot, entity, damage, true, push, false));
            } finally { player.setDeltaMovement(preserved); }
            if (hit) dash.hits.put(entity.getId(), tick);
        }
    }
    public static Attack attack(Player player) {
        return ATTACK.isBound() && ATTACK.get().player == player ? ATTACK.get() : null;
    }
    private static Component icon(String glyph) {
        return Component.literal(glyph).withStyle(style -> style.withFont(
                new FontDescription.Resource(Govnoshevanie2.id("katana_hud"))).withColor(0x4E5C24).withoutShadow());
    }
    static void hud(ServerPlayer player) {
        ItemStack held = katana(player.getMainHandItem()) ? player.getMainHandItem()
                : katana(player.getOffhandItem()) ? player.getOffhandItem() : ItemStack.EMPTY;
        if (held.isEmpty()) {
            if (HUD.remove(player) != null) AbilityHud.set(player, AbilityHud.Channel.KATANA, null);
            return;
        }
        int seconds = Mth.ceil(player.getCooldowns().getCooldownPercent(held, 0) * COOLDOWN_TICKS / 20);
        if (Objects.equals(HUD.put(player, seconds), seconds)) return;
        AbilityHud.set(player, AbilityHud.Channel.KATANA, Component.empty().append(icon("\uE103"))
                .append(Component.literal(" ")).append(icon(seconds > 0 ? "\uE105" : "\uE104"))
                .append(Component.literal(" ")).append(seconds > 0
                        ? Component.translatable("text.govnoshevanie2.katana.cooldown", seconds).withStyle(ChatFormatting.WHITE)
                        : Component.translatable("text.govnoshevanie2.katana.ready").withStyle(ChatFormatting.GREEN)));
    }
}
