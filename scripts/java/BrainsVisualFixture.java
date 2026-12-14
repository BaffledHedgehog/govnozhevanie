package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.item.ItemEntity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

/** Reversible private-client scene for real brain mining and local-profile rendering. */
public final class BrainsVisualFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2BrainVision";
    private static final BlockPos SUPPORT = new BlockPos(10, 239, 8);
    private static final BlockPos SIGN = new BlockPos(10, 240, 8);
    private static final String SIGN_TEXT = "Brainless projection sign!";
    private static final String BOOK_TEXT = "Brainless projection test page with unchanged length.";

    private final Path work = Path.of(System.getProperty("gv2.brainsVisualWork"));
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> originalBlocks = new LinkedHashMap<>();
    private final List<ItemStack> originalInventory = new ArrayList<>();
    private final Map<EquipmentSlot, ItemStack> originalEquipment = new EnumMap<>(EquipmentSlot.class);
    private final Set<UUID> preexistingBrainDrops = new HashSet<>();
    private final Set<UUID> machinegunArrowIds = new HashSet<>();
    private final List<Long> machinegunShotTicks = new ArrayList<>();

    private MinecraftServer server;
    private ServerLevel world, originalLevel;
    private ServerPlayer player, target;
    private Vec3 originalPosition;
    private float originalYaw, originalPitch;
    private GameType originalGameMode;
    private MobEffectInstance originalPoison;
    private int originalSelectedSlot, age, preparedAge, miningWait, machinegunChargeDuration, machinegunWait;
    private int originalFoodLevel, foreignPoisonDuration, foreignPoisonAmplifier, foreignStackCountAfter;
    private float originalFoodSaturation;
    private long machinegunFirstShotTick = -1, machinegunLastShotTick = -1, machinegunFirstUseTick = -1,
            machinegunChargeElapsed;
    private long foreignFoodStartTick = -1, ownFoodStartTick = -1;
    private String lastServerStage;
    private boolean originalInvulnerable, originalNoGravity, originalMayFly, originalFlying, originalMissingBrains;
    private boolean originalHarvested, forcedChunk, savedPlayer, prepared, readyPublished, textStage,
            machinegunPrepared, machinegunPassed, foreignFoodPrepared, foreignFoodPassed, ownFoodPrepared,
            ownFoodConsumed, foodsPassed, cleaned, done;
    private ItemStack expectedForeignFood = ItemStack.EMPTY, expectedOwnFood = ItemStack.EMPTY;
    private boolean ownHarvestFlagCleared;

    @Override public void onInitialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (world == null || level != world || player == null || !(entity instanceof AbstractArrow arrow)
                    || arrow.getOwner() != player || !arrow.entityTags().contains(Machinegun.ARROW_TAG)) return;
            long tick = level.getGameTime();
            if (machinegunFirstShotTick < 0) machinegunFirstShotTick = tick;
            machinegunLastShotTick = tick;
            machinegunShotTicks.add(tick);
            machinegunArrowIds.add(arrow.getUUID());
        });
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            world = server.overworld();
            try {
                Files.createDirectories(work);
                for (String file : new String[]{"ready.txt", "client-ready.txt", "client-stage.txt",
                        "server-stage.txt", "result.json", "server-result.json"}) Files.deleteIfExists(work.resolve(file));
            } catch (Exception failure) { fail(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server && !done) fail(new IllegalStateException("server stopped before brain visual fixture completed"));
            if (stopping == server) cleanup();
        });
    }

    private void prepare() throws Exception {
        var chunk = new net.minecraft.world.level.ChunkPos(0, 0);
        forcedChunk = !world.getForceLoadedChunks().contains(chunk.pack());
        if (forcedChunk) world.setChunkForced(0, 0, true);
        world.getChunk(0, 0);
        if (!world.getBlockState(SUPPORT).isAir() || world.getBlockEntity(SUPPORT) != null
                || !world.getBlockState(SIGN).isAir() || world.getBlockEntity(SIGN) != null)
            throw new IllegalStateException("brain visual sign cells are occupied");
        originalPosition = player.position(); originalLevel = (ServerLevel) player.level();
        originalYaw = player.getYRot(); originalPitch = player.getXRot();
        originalGameMode = player.gameMode.getGameModeForPlayer();
        originalInvulnerable = player.isPermanentlyInvulnerable(); originalNoGravity = player.isNoGravity();
        originalMayFly = player.getAbilities().mayfly; originalFlying = player.getAbilities().flying;
        originalMissingBrains = Brains.missing(player);
        originalHarvested = Brains.harvested(player);
        originalFoodLevel = player.getFoodData().getFoodLevel();
        originalFoodSaturation = player.getFoodData().getSaturationLevel();
        originalPoison = player.getEffect(MobEffects.POISON);
        if (originalPoison != null) originalPoison = new MobEffectInstance(originalPoison);
        originalSelectedSlot = player.getInventory().getSelectedSlot();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) originalInventory.add(player.getInventory().getItem(i).copy());
        for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND)) originalEquipment.put(slot, player.getItemBySlot(slot).copy());
        savedPlayer = true;
        originalBlocks.put(SUPPORT, world.getBlockState(SUPPORT)); originalBlocks.put(SIGN, world.getBlockState(SIGN));
        world.setBlock(SUPPORT, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        world.setBlock(SIGN, Blocks.OAK_SIGN.defaultBlockState(), Block.UPDATE_ALL);
        world.getEntitiesOfClass(ItemEntity.class, new AABB(5, 238, 5, 12, 243, 12),
                entity -> entity.getItem().is(Content.BRAIN_BLOCK)).forEach(entity -> preexistingBrainDrops.add(entity.getUUID()));
        target = ProbeActors.create(world, new GameProfile(java.util.UUID.randomUUID(), "GV2BrainTarget"));
        target.setPos(8.5, 240, 8.5); target.setYRot(180); target.setYHeadRot(180);
        String helmet = System.getProperty("gv2.brainHelmet", "diamond");
        ItemStack helmetStack = switch (helmet) {
            case "none" -> ItemStack.EMPTY;
            case "diamond" -> new ItemStack(Items.DIAMOND_HELMET);
            case "advanced" -> new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD));
            default -> throw new IllegalArgumentException("unknown brain helmet fixture: " + helmet);
        };
        target.setItemSlot(EquipmentSlot.HEAD, helmetStack);
        target.setNoGravity(true); target.setPermanentlyInvulnerable(true); target.setGameMode(GameType.SURVIVAL);
        player.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target)));
        world.addNewPlayer(target);
        player.stopUsingItem(); player.closeContainer(); player.setGameMode(GameType.SURVIVAL);
        player.setPermanentlyInvulnerable(true); player.setNoGravity(true);
        player.teleportTo(world, 8.5, 240, 6.5, Set.of(), 0, 0, false); player.setDeltaMovement(Vec3.ZERO);
        player.getAbilities().mayfly = true; player.getAbilities().flying = true; player.onUpdateAbilities();
        player.getInventory().setSelectedSlot(0); player.getInventory().setItem(0, new ItemStack(Content.PHANTOM_PICKAXE));
        player.getInventory().setItem(1, BrainBlockItem.forPlayer(target)); player.inventoryMenu.broadcastFullState();
        player.getInventory().setItem(3,new ItemStack(Content.STEEL_FLINT_AND_STEEL));
        player.getInventory().setItem(4,new ItemStack(Content.END_SKY_BLOCK_ITEM));
        player.inventoryMenu.broadcastFullState();
        var sign = (SignBlockEntity) world.getBlockEntity(SIGN);
        sign.setText(signText(SIGN_TEXT), SignTextSlot.FRONT);
        sign.setText(signText("Back projection check!"), SignTextSlot.BACK); sign.setChanged();
        prepared = true; preparedAge = age;
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++age > 1800) { fail(new AssertionError("brain visual fixture timed out")); return; }
        try {
            if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (player == null || !player.connection.hasClientLoaded() || !Files.exists(work.resolve("client-ready.txt"))) return;
            if (!prepared) prepare();
            if (!readyPublished && age - preparedAge >= 45) {
                Files.writeString(work.resolve("ready.txt"), Integer.toString(target.getId()));
                writeStage("awaiting-attack"); readyPublished = true;
            }
            if (!readyPublished) return;
            String clientStage = readStage("client-stage.txt");
            if (clientStage.equals("client-failed")) {
                JsonObject result = JsonParser.parseString(Files.readString(work.resolve("result.json"))).getAsJsonObject();
                String error = result.has("error") && !result.get("error").isJsonNull() ? result.get("error").getAsString() : "client failure";
                cleanup(); done = true;
                Files.writeString(work.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                        "passed", false, "client_error", error, "player_and_world_restored", cleaned,
                        "machinegun_arrows_removed", machinegunArrowIds.size(),
                        "player_brains_state_reset_by_simulated_respawn_event", textStage && cleaned)));
                return;
            }
            if (clientStage.equals("attack-started") && PhantomMining.isMining(player)) {
                writeStage("cracks-ready");
            } else if (clientStage.equals("cracks-captured")) {
                if (Brains.missing(target)) writeStage("head-ready");
                else if (++miningWait > 240) throw new AssertionError("real held attack did not harvest player target");
            } else if (clientStage.equals("head-captured") && !textStage) {
                prepareTextProjection();
            }
            if (clientStage.equals("projections-captured") && !machinegunPrepared) {
                prepareMachinegun();
            }
            if (clientStage.equals("mg-clicked") && machinegunPrepared && !machinegunPassed) {
                tickMachinegun();
            }
            if (clientStage.equals("mg-released") && machinegunPassed && !foreignFoodPrepared) {
                prepareForeignFood();
            }
            if (clientStage.equals("foreign-eating") && foreignFoodPrepared && !foreignFoodPassed) {
                tickForeignFood();
            }
            if (clientStage.equals("foreign-released") && foreignFoodPassed && !ownFoodPrepared) {
                prepareOwnFood();
            }
            if (clientStage.equals("own-eating") && ownFoodPrepared && !foodsPassed) {
                tickOwnFood();
            }
            if (clientStage.equals("projections-captured") && foodsPassed) {
                JsonObject result = JsonParser.parseString(Files.readString(work.resolve("result.json"))).getAsJsonObject();
                String error = result.has("error") && !result.get("error").isJsonNull() ? result.get("error").getAsString() : "";
                cleanup(); done = true;
                Map<String,Object> output = new LinkedHashMap<>();
                output.put("passed", error.isEmpty() && machinegunPassed && cleaned); output.put("client_error", error);
                output.put("player_and_world_restored", cleaned);
                output.put("player_target_removed", target == null || target.isRemoved());
                output.put("temporary_forceload_removed", !forcedChunk);
                output.put("player_brains_state_reset_by_simulated_respawn_event", textStage && cleaned);
                output.put("player_brains_state_restored_to_snapshot", player != null && !player.isRemoved()
                        && Brains.missing(player) == originalMissingBrains && Brains.harvested(player) == originalHarvested);
                output.put("machinegun_arrows", machinegunShotTicks.size());
                output.put("machinegun_arrow_ticks", machinegunShotTicks);
                output.put("machinegun_first_shot_tick", machinegunFirstShotTick);
                output.put("machinegun_last_shot_tick", machinegunLastShotTick);
                output.put("machinegun_first_use_tick", machinegunFirstUseTick);
                output.put("machinegun_charge_ticks", machinegunChargeDuration);
                output.put("machinegun_charge_elapsed", machinegunChargeElapsed);
                output.put("foreign_food_stack_count_after", foreignStackCountAfter);
                output.put("foreign_poison_amplifier", foreignPoisonAmplifier);
                output.put("foreign_poison_duration_at_rejection", foreignPoisonDuration);
                output.put("foreign_food_use_start_tick", foreignFoodStartTick);
                output.put("own_food_use_start_tick", ownFoodStartTick);
                output.put("own_food_consumed", ownFoodConsumed);
                output.put("player_brains_restored", foodsPassed && !Brains.missing(player));
                output.put("own_harvest_flag_cleared_after_eating", ownHarvestFlagCleared);
                Files.writeString(work.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(output));
            }
        } catch (Throwable failure) { fail(failure); }
    }

    private void prepareTextProjection() throws Exception {
        textStage = true;
        Brains.take(player);
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                Filterable.passThrough("Projection"), "GV2", 0,
                List.of(Filterable.passThrough(Component.literal(BOOK_TEXT))), true));
        player.getInventory().setItem(2, book);
        player.inventoryMenu.broadcastFullState();
        SignBlockEntity sign = (SignBlockEntity) world.getBlockEntity(SIGN);
        if (sign == null) throw new IllegalStateException("temporary sign block entity missing");
        sign.setChanged();
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(SIGN, world.getBlockState(SIGN)));
        var update = sign.getUpdatePacket();
        if (update != null) player.connection.send(update);
        writeStage("projections-ready");
    }

    private void prepareMachinegun() throws Exception {
        var enchantments = world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemStack crossbow = new ItemStack(Items.CROSSBOW);
        crossbow.enchant(enchantments.getOrThrow(Content.MACHINEGUN), 4);
        player.getInventory().setItem(0, crossbow);
        player.getInventory().setItem(9, new ItemStack(Items.ARROW, 16));
        player.getInventory().setSelectedSlot(0);
        crossbow.use(world, player, InteractionHand.MAIN_HAND);
        machinegunChargeDuration = CrossbowItem.getChargeDuration(crossbow, player);
        crossbow.getItem().onUseTick(world, player, crossbow,
                crossbow.getUseDuration(player) - machinegunChargeDuration);
        if (player.isUsingItem()) player.stopUsingItem();
        var loaded = crossbow.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY)
                .itemCopies().toList();
        if (loaded.size() != 5 || loaded.stream().anyMatch(stack -> !stack.is(Items.ARROW)))
            throw new AssertionError("Machinegun IV crossbow must start with five native loaded arrows: " + loaded);
        if (machinegunChargeDuration != 50)
            throw new AssertionError("Machinegun IV native charge duration must be 50 ticks, got " + machinegunChargeDuration);
        player.inventoryMenu.broadcastFullState();
        machinegunPrepared = true;
        machinegunWait = 0;
        writeStage("mg-ready");
    }

    private void tickMachinegun() throws Exception {
        long now = world.getGameTime();
        if (machinegunShotTicks.size() > 5)
            throw new AssertionError("Machinegun IV launched more than five arrows: " + machinegunShotTicks);
        if (machinegunFirstUseTick < 0 && player.isUsingItem()
                && player.getUseItem().is(Items.CROSSBOW)) {
            if (machinegunShotTicks.size() != 5 || machinegunLastShotTick < 0)
                throw new AssertionError("crossbow charging started before the entire five-arrow volley fired: "
                        + machinegunShotTicks);
            machinegunFirstUseTick = now;
            if (machinegunFirstUseTick <= machinegunLastShotTick)
                throw new AssertionError("native charging began before the last queued arrow spawned");
            int measured = CrossbowItem.getChargeDuration(player.getUseItem(), player);
            if (measured != 50) throw new AssertionError("Machinegun IV charge duration is " + measured + ", expected 50");
        }
        if (machinegunFirstUseTick < 0) {
            if (++machinegunWait > 300) throw new AssertionError("held RMB did not begin native crossbow charging after the volley");
            return;
        }
        if (machinegunShotTicks.size() != 5)
            throw new AssertionError("native crossbow charging began without five arrows: " + machinegunShotTicks);
        for (int i = 1; i < machinegunShotTicks.size(); i++)
            if (machinegunShotTicks.get(i) - machinegunShotTicks.get(i - 1) != 5)
                throw new AssertionError("queued arrow cadence changed: " + machinegunShotTicks);

        long elapsed = now - machinegunFirstUseTick;
        boolean using = player.isUsingItem() && player.getUseItem().is(Items.CROSSBOW);
        if (elapsed < machinegunChargeDuration) {
            if (!using) throw new AssertionError("native crossbow use stopped before its full 50-tick charge");
            return;
        }
        var loaded = player.getInventory().getItem(0)
                .getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).itemCopies().toList();
        if (loaded.isEmpty()) {
            if (elapsed > machinegunChargeDuration + 5)
                throw new AssertionError("held crossbow did not complete its native 50-tick reload");
            return;
        }
        if (loaded.size() != 5) throw new AssertionError("native reload produced " + loaded.size() + " arrows instead of five");
        machinegunChargeElapsed = elapsed;
        machinegunPassed = true;
        writeStage("mg-pass");
    }

    private void prepareForeignFood() throws Exception {
        if (!Brains.missing(player) || !Brains.harvested(player))
            throw new AssertionError("real test player must begin the food phase brainless and harvested");
        if (player.isUsingItem()) player.stopUsingItem();
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0F);
        player.removeEffect(MobEffects.POISON);
        ItemStack foreign = BrainBlockItem.forPlayer(target);
        BrainFood.prepare(foreign);
        expectedForeignFood = foreign.copy();
        player.getInventory().setItem(0, foreign);
        player.getInventory().setSelectedSlot(0);
        player.inventoryMenu.broadcastFullState();
        foreignFoodPrepared = true;
        writeStage("foreign-ready");
    }

    private void tickForeignFood() throws Exception {
        long now = world.getGameTime();
        if (foreignFoodStartTick < 0 && player.isUsingItem() && player.getUseItem().is(Content.BRAIN_BLOCK))
            foreignFoodStartTick = now;
        ItemStack current = player.getInventory().getItem(0);
        MobEffectInstance poison = player.getEffect(MobEffects.POISON);
        if (poison != null && poison.getAmplifier() == 1 && poison.getDuration() >= 55 && poison.getDuration() <= 60
                && ItemStack.matches(current, expectedForeignFood) && Brains.missing(player) && Brains.harvested(player)
                && player.getFoodData().getFoodLevel() == 20) {
            long elapsed = foreignFoodStartTick < 0 ? -1 : now - foreignFoodStartTick;
            if (elapsed < 30 || elapsed > 40)
                throw new AssertionError("foreign brain rejection did not finish near the native 32-tick consume duration: " + elapsed);
            foreignStackCountAfter = current.getCount();
            foreignPoisonAmplifier = poison.getAmplifier();
            foreignPoisonDuration = poison.getDuration();
            foreignFoodPassed = true;
            writeStage("foreign-pass");
            return;
        }
        if (foreignFoodStartTick >= 0 && now - foreignFoodStartTick > 60)
            throw new AssertionError("native foreign brain consumption did not reject with Poison II");
    }

    private void prepareOwnFood() throws Exception {
        if(player.isUsingItem())player.stopUsingItem();
        // Remove only the effect created by the rejected foreign food. Cleanup restores any prior effect.
        player.removeEffect(MobEffects.POISON);
        ItemStack own = BrainBlockItem.forPlayer(player);
        BrainFood.prepare(own);
        expectedOwnFood = own.copy();
        player.getInventory().setItem(0, own);
        player.getInventory().setSelectedSlot(0);
        player.inventoryMenu.broadcastFullState();
        ownFoodPrepared = true;
        writeStage("own-ready");
    }

    private void tickOwnFood() throws Exception {
        long now = world.getGameTime();
        if (ownFoodStartTick < 0 && player.isUsingItem() && player.getUseItem().is(Content.BRAIN_BLOCK))
            ownFoodStartTick = now;
        ItemStack current = player.getInventory().getItem(0);
        if (current.isEmpty() && !Brains.missing(player) && !Brains.harvested(player)) {
            if (ownFoodStartTick < 0 || now - ownFoodStartTick < 30 || now - ownFoodStartTick > 45)
                throw new AssertionError("own brain should finish through native 32-tick consumption: start=" + ownFoodStartTick);
            ownFoodConsumed = true;
            ownHarvestFlagCleared = true;
            foodsPassed = true;
            writeStage("own-pass");
            return;
        }
        if (ownFoodStartTick >= 0 && now - ownFoodStartTick > 60)
            throw new AssertionError("own brain food was not consumed or did not restore the player brain state");
    }

    private static SignText signText(String line) {
        List<Component> messages = new ArrayList<>(), filtered = new ArrayList<>();
        messages.add(Component.literal(line)); filtered.add(Component.literal(line));
        for (int i = 1; i < SignText.LINES; i++) { messages.add(Component.empty()); filtered.add(Component.empty()); }
        return new SignText(List.copyOf(messages), List.copyOf(filtered), net.minecraft.world.item.DyeColor.BLACK, false);
    }

    private String readStage(String name) throws Exception {
        Path file = work.resolve(name);
        return Files.exists(file) ? Files.readString(file).trim() : "";
    }

    private void writeStage(String value) throws Exception {
        if (value.equals(lastServerStage)) return;
        Files.writeString(work.resolve("server-stage.txt"), value);
        lastServerStage = value;
    }

    private void cleanup() {
        if (cleaned) return;
        try {
            if (player != null && target != null && !player.isRemoved())
                player.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(target.getUUID())));
            if (world != null) for (UUID id : machinegunArrowIds)
                if (world.getEntity(id) instanceof AbstractArrow arrow) arrow.discard();
            if (world != null) world.getEntitiesOfClass(ItemEntity.class, new AABB(5, 238, 5, 12, 243, 12),
                    entity -> entity.getItem().is(Content.BRAIN_BLOCK) && !preexistingBrainDrops.contains(entity.getUUID()))
                    .forEach(ItemEntity::discard);
            if (target != null && !target.isRemoved()) target.discard();
            if (world != null) {
                var restoredBlocks=new ArrayList<>(originalBlocks.entrySet());java.util.Collections.reverse(restoredBlocks);
                for (var entry : restoredBlocks)
                    world.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
                originalBlocks.clear();
                if (forcedChunk) { world.setChunkForced(0, 0, false); forcedChunk = false; }
            }
            if (savedPlayer && player != null && !player.isRemoved()) {
                player.stopUsingItem(); player.closeContainer();
                player.setPermanentlyInvulnerable(originalInvulnerable); player.setNoGravity(originalNoGravity);
                player.setGameMode(originalGameMode == null ? GameType.SURVIVAL : originalGameMode);
                player.getInventory().clearContent();
                for (int i = 0; i < originalInventory.size(); i++) player.getInventory().setItem(i, originalInventory.get(i));
                originalEquipment.forEach(player::setItemSlot);
                player.getInventory().setSelectedSlot(originalSelectedSlot);
                player.getAbilities().mayfly = originalMayFly; player.getAbilities().flying = originalFlying;
                player.onUpdateAbilities();
                player.teleportTo(originalLevel, originalPosition.x, originalPosition.y, originalPosition.z,
                        Set.of(), originalYaw, originalPitch, false);
                player.setDeltaMovement(Vec3.ZERO);
                player.getFoodData().setFoodLevel(originalFoodLevel);
                player.getFoodData().setSaturation(originalFoodSaturation);
                player.removeEffect(MobEffects.POISON);
                if (originalPoison != null) player.addEffect(new MobEffectInstance(originalPoison));
                if (textStage) {
                    ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
                    if (originalMissingBrains || originalHarvested) {
                        Brains.take(player);
                        if (!originalMissingBrains) Brains.restore(player);
                    }
                }
                player.inventoryMenu.broadcastFullState();
            }
            cleaned = true;
        } catch (Throwable failure) {
            System.err.println("GV2_BRAINS_VISUAL cleanup_failed=" + failure);
        }
    }

    private void fail(Throwable failure) {
        if (done) return;
        done = true;
        System.err.println("GV2_BRAINS_VISUAL failed=" + failure);
        cleanup();
        try {
            Map<String,Object> output = new LinkedHashMap<>();
            output.put("passed", false); output.put("error", failure.toString());
            output.put("player_and_world_restored", cleaned);
            output.put("player_brains_state_reset_by_simulated_respawn_event", textStage && cleaned);
            Files.writeString(work.resolve("server-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(output));
        } catch (Exception writeFailure) { failure.addSuppressed(writeFailure); }
    }
}
