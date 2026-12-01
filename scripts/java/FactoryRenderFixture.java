package dev.govnoshevanie2;

import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Disposable server half of the staged steel, translucent-circle and beam render check. */
public final class FactoryRenderFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.beamWork"));
    private static final BlockPos AUDIO_FACTORY = new BlockPos(4, 88, -7);
    private static final BlockPos AUDIO_ROD = new BlockPos(6, 89, -7);
    private static final int DARK_BLUE = 0x0e345b, ORANGE = 0xff8000;
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final LinkedHashMap<BlockPos, BlockState> audioOriginals = new LinkedHashMap<>();
    private final List<WorldEffect> effects = new ArrayList<>();
    private final List<Entity> spawned = new ArrayList<>();
    private ServerPlayer viewer;
    private ServerLevel level;
    private WorldBeam beam;
    private WorldBeam creeperFadeBeam;
    private final List<WorldBeam> otherBeams = new ArrayList<>();
    private CrimsonCircle fountain;
    private int fountainAge;
    private long creeperFadeStart = -1;
    private int ticks;
    private final long started = System.currentTimeMillis();
    private boolean ready, orange, occluded, stageB, stageC, audioStopped;

    @Override public void onInitialize() {
        PolymerResourcePackUtils.addModAssets("gv2_factory_render_probe");
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (handler.player.getGameProfile().name().equals("GV2BloomTest")) {
                viewer = handler.player;
                level = (ServerLevel) viewer.level();
                viewer.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                viewer.setHealth(viewer.getMaxHealth());
                viewer.setNoGravity(true);
                viewer.getAbilities().flying = true;
                viewer.onUpdateAbilities();
                ticks = 0;
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (viewer == handler.player) server.execute(this::cleanup);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            if (level != null && ready && !audioStopped && level.hasChunkAt(AUDIO_ROD))
                level.getBlockTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(AUDIO_ROD));
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                if (fresh(WORK.resolve("factory-render-stop.flag"))) { server.halt(false); return; }
                if (viewer == null || viewer.isRemoved()) return;
                if (!ready && ++ticks >= 120) prepareA(server);
                if (!ready) return;
                if (fountain == null && fresh(WORK.resolve("factory-render-fountain"))) {
                    var caster = EntityTypes.WITHER_SKELETON.create(level, EntitySpawnReason.TRIGGERED);
                    if (caster == null) throw new IllegalStateException("fountain caster missing");
                    fountain = new CrimsonCircle(caster, new Vec3(.5, 81.02, 4.5), 2);
                }
                if (fountain != null) {
                    boolean finished = fountain.tick();
                    if (++fountainAge == CrimsonCircle.CHARGE_TICKS)
                        Files.writeString(WORK.resolve("factory-render-fountain-ready"), "ready");
                    if (finished) fountain.close();
                }
                if (creeperFadeBeam == null && fresh(WORK.resolve("factory-render-creeper-fade"))) {
                    // The comparison beams otherwise occlude this thin ray in projection.
                    if (beam != null) { beam.close();beam = null; }
                    otherBeams.forEach(WorldBeam::close);otherBeams.clear();
                    // Give the client time to observe the test entity before its five-tick shader fade starts.
                    creeperFadeStart = level.getGameTime() + 5;
                    creeperFadeBeam = new WorldBeam(viewer, Govnoshevanie2.id("creeper_attack_laser"));
                    creeperFadeBeam.style(.24f, 0xff8e32);
                    creeperFadeBeam.startFade(creeperFadeStart);
                    creeperFadeBeam.update(new Vec3(-4, 82.25, 5.5), new Vec3(4, 82.25, 5.5));
                    Files.writeString(WORK.resolve("factory-render-creeper-fade-ready"),
                            Long.toString(creeperFadeStart));
                }
                if (!audioStopped && fresh(WORK.resolve("factory-render-sound-stop"))) {
                    audioStopped = true;
                    if (level.getBlockEntity(AUDIO_FACTORY) instanceof SteelFurnaceBlockEntity furnace)
                        furnace.clearContent();
                    level.setBlock(AUDIO_ROD, level.getBlockState(AUDIO_ROD)
                            .setValue(BlockStateProperties.POWERED, false), Block.UPDATE_ALL);
                }
                if (!orange && fresh(WORK.resolve("factory-render-a-orange"))) {
                    beam.style(2.8f, ORANGE);
                    beam.update(new Vec3(-4, 83.5, 3.5), new Vec3(4, 83.5, 3.5));
                    orange = true;
                    Files.writeString(WORK.resolve("factory-render-a-orange-ready"), "ready");
                }
                if (!occluded && fresh(WORK.resolve("factory-render-a-occlude"))) {
                    put(new BlockPos(0, 81, 4), Blocks.STONE.defaultBlockState());
                    put(new BlockPos(0, 82, 4), Blocks.STONE.defaultBlockState());
                    occluded = true;
                    Files.writeString(WORK.resolve("factory-render-a-occluded"), "ready");
                }
                if (!stageB && fresh(WORK.resolve("factory-render-b-prepare"))) prepareB();
                if (stageB && !stageC && fresh(WORK.resolve("factory-render-c-prepare"))) prepareC();
                for (int i = 0; i < effects.size(); i++) effects.get(i).tick(ticks++);
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
        });
    }

    private boolean fresh(Path path) {
        try { return Files.getLastModifiedTime(path).toMillis() >= started; }
        catch (java.io.IOException missing) { return false; }
    }

    private void prepareA(net.minecraft.server.MinecraftServer server) throws Exception {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear 1000000");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamerule minecraft:advance_time false");
        viewer.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        viewer.getAbilities().flying = true;
        viewer.onUpdateAbilities();
        viewer.getInventory().clearContent();
        viewer.getInventory().setItem(0, new ItemStack(Content.PENCILS.get(DyeColor.RED)));
        var cyanPencil = new ItemStack(Content.PENCILS.get(DyeColor.WHITE));
        cyanPencil.set(DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(0x12ABCD));
        viewer.getInventory().setItem(1, cyanPencil);
        var orangePencil = cyanPencil.copy();
        orangePencil.set(DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(0xF09A31));
        viewer.getInventory().setItem(2, orangePencil);
        viewer.inventoryMenu.broadcastFullState();
        viewer.teleportTo(level, .5, 89, -10, java.util.Set.of(), 0, 31, true);
        for (int x = -6; x <= 6; x++) for (int z = -2; z <= 10; z++) {
            put(new BlockPos(x, 79, z), vanillaBlock("white_concrete").defaultBlockState());
            var glass = vanillaBlock(x < 0 ? "red_stained_glass" : "cyan_stained_glass");
            put(new BlockPos(x, 80, z), glass.defaultBlockState());
        }
        var effect = new WorldEffect(level, new Vec3(.5, 81.02, 4.5));
        var ring = effect.model("crimson_ring", new Vector3f(8, 1, 8));
        var fill = effect.model("crimson_charge", new Vector3f(8, 1, 8));
        var fillFrame = fill.getItem().copy();
        fillFrame.set(DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(
                List.of(16F), List.of(), List.of(), List.of()));
        fill.setItem(fillFrame);
        fill.setTranslation(new Vector3f(0, .00002f, 0));
        effect.tick(0);
        effects.add(effect);
        beam = new WorldBeam(viewer, Govnoshevanie2.id("explosion_laser"));
        beam.style(2.8f, DARK_BLUE);
        beam.update(new Vec3(-4, 83.5, 3.5), new Vec3(4, 83.5, 3.5));
        var cyan = new WorldBeam(viewer, Govnoshevanie2.id("miner_laser"));
        cyan.style(2.8f, 0x0fe1ff);
        cyan.update(new Vec3(-4, 82.75, 3.5), new Vec3(4, 82.75, 3.5));
        otherBeams.add(cyan);
        var red = new WorldBeam(viewer, Govnoshevanie2.id("laser_link_red"));
        red.style(2.8f, 0xff231e);
        red.update(new Vec3(-4, 82, 3.5), new Vec3(4, 82, 3.5));
        otherBeams.add(red);
        var yellow = new WorldBeam(viewer, Govnoshevanie2.id("laser_link_yellow"));
        yellow.style(2.8f, 0xffeb24);
        yellow.update(new Vec3(-4, 84.25, 3.5), new Vec3(4, 84.25, 3.5));
        otherBeams.add(yellow);
        var longRelay = new WorldBeam(viewer, true);
        longRelay.update(new Vec3(-128, 85.25, 3.5), new Vec3(128, 85.25, 3.5));
        otherBeams.add(longRelay);
        audioPut(AUDIO_FACTORY, Content.STEEL_FURNACE.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        audioPut(AUDIO_FACTORY.east(), Content.MECHANISM_HEART.defaultBlockState());
        audioPut(AUDIO_FACTORY.east(2), vanillaBlock("copper_block").defaultBlockState());
        audioPut(AUDIO_ROD, vanillaBlock("lightning_rod").defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.UP).setValue(BlockStateProperties.POWERED, true));
        var furnace = (SteelFurnaceBlockEntity) level.getBlockEntity(AUDIO_FACTORY);
        furnace.setItem(0, new ItemStack(net.minecraft.world.item.Items.COAL, 16));
        furnace.setItem(1, new ItemStack(net.minecraft.world.item.Items.IRON_INGOT, 8));
        furnace.setChanged();
        ready = true;
        Files.writeString(WORK.resolve("factory-render-a-ready"), "ready\nviewer=" + viewer.position()
                + "\nyaw=" + viewer.getYRot() + "\npitch=" + viewer.getXRot() + "\neye=" + viewer.getEyePosition());
    }

    private void prepareB() throws Exception {
        clearScene();
        for (int x = -8; x <= 10; x++) for (int z = 0; z <= 8; z++)
            put(new BlockPos(x, 79, z), vanillaBlock("light_gray_concrete").defaultBlockState());
        var idle = Content.STEEL_FURNACE.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                .setValue(BlockStateProperties.LIT, false);
        put(new BlockPos(-5, 80, 3), idle);
        put(new BlockPos(-2, 80, 3), idle.setValue(BlockStateProperties.LIT, true));

        var models = new WorldEffect(level, new Vec3(0, 82, 3));
        display(models, Content.STEEL_BLOCK_ITEM, new Vector3f(1.25f), new Vector3f(1.5f, 0, 0));
        display(models, Content.STEEL_INGOT, new Vector3f(1.5f), new Vector3f(4.5f, 0, 0));
        models.tick(0);
        effects.add(models);

        var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.TRIGGERED);
        if (zombie == null) throw new IllegalStateException("Zombie factory returned null");
        equipZombie(zombie, 6.5, new ItemStack(requiredGear("steel_shield")));

        var decoratedZombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.TRIGGERED);
        if (decoratedZombie == null) throw new IllegalStateException("Decorated zombie factory returned null");
        var decoratedShield = new ItemStack(requiredGear("steel_shield"));
        var patterns = new BannerPatternLayers.Builder().addIfRegistered(
                level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN), BannerPatterns.STRIPE_LEFT, DyeColor.RED).build();
        decoratedShield.set(DataComponents.BASE_COLOR, DyeColor.BLUE);
        decoratedShield.set(DataComponents.BANNER_PATTERNS, patterns);
        equipZombie(decoratedZombie, 10, decoratedShield);

        var barrelPos = new BlockPos(0, 83, 5);
        put(barrelPos, Blocks.BARREL.defaultBlockState());
        var framePos = barrelPos.relative(Direction.NORTH);
        var frame = new ItemFrame(level, framePos, Direction.NORTH);
        frame.setItem(new ItemStack(net.minecraft.world.item.Items.ARROW), false);
        UnloadingFrames.mark(frame);
        level.addFreshEntity(frame);
        spawned.add(frame);
        viewer.teleportTo(level, .5, 89, -10, java.util.Set.of(), 0, 0, true);
        stageB = true;
        Files.writeString(WORK.resolve("factory-render-b-ready"), "ready");
    }

    private void prepareC() throws Exception {
        clearScene();
        for (int x = -4; x <= 4; x++) for (int y = 80; y <= 88; y++)
            put(new BlockPos(x, y, 1), vanillaBlock("white_concrete").defaultBlockState());
        viewer.getInventory().clearContent();
        viewer.getInventory().setItem(0, new ItemStack(requiredGear("steel_bow")));
        viewer.getInventory().setItem(1, new ItemStack(requiredGear("steel_fishing_rod")));
        viewer.getInventory().setItem(2, new ItemStack(requiredGear("steel_shield")));
        viewer.getInventory().setSelectedSlot(0);
        viewer.inventoryMenu.broadcastFullState();
        viewer.getInventory().setItem(9, new ItemStack(net.minecraft.world.item.Items.ARROW, 64));
        viewer.inventoryMenu.broadcastFullState();
        viewer.teleportTo(level, .5, 82, -5, java.util.Set.of(), 0, 0, true);
        stageC = true;
        Files.writeString(WORK.resolve("factory-render-c-ready"), "ready");
    }

    private Item requiredGear(String id) {
        var item = Content.STEEL_EQUIPMENT.get(id);
        if (item == null) throw new IllegalStateException("Missing required steel item registration: " + id);
        return item;
    }

    private void equipZombie(net.minecraft.world.entity.Mob zombie, double x, ItemStack shield) {
        zombie.setPos(x, 80, 3.5);
        zombie.setYRot(180);
        zombie.setYHeadRot(180);
        zombie.setNoAi(true);
        zombie.setSilent(true);
        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(requiredGear("steel_helmet")));
        zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(requiredGear("steel_chestplate")));
        zombie.setItemSlot(EquipmentSlot.LEGS, new ItemStack(requiredGear("steel_leggings")));
        zombie.setItemSlot(EquipmentSlot.FEET, new ItemStack(requiredGear("steel_boots")));
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(requiredGear("steel_sword")));
        zombie.setItemSlot(EquipmentSlot.OFFHAND, shield);
        level.addFreshEntity(zombie);
        spawned.add(zombie);
    }

    private void display(WorldEffect effect, Item item, Vector3f scale, Vector3f offset) {
        ItemDisplayElement display = effect.model("steel_block", scale);
        display.setItem(new ItemStack(item));
        display.setTranslation(offset);
    }

    private void put(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, Block.UPDATE_ALL);
    }

    private void audioPut(BlockPos pos, BlockState state) {
        audioOriginals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, Block.UPDATE_ALL);
    }

    private Block vanillaBlock(String path) {
        var block = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(path));
        if (block == null) throw new IllegalStateException("Missing vanilla block: " + path);
        return block;
    }

    private void clearScene() {
        if (beam != null) { beam.close(); beam = null; }
        if (creeperFadeBeam != null) { creeperFadeBeam.close(); creeperFadeBeam = null; }
        for (var otherBeam : otherBeams) otherBeam.close();
        otherBeams.clear();
        for (var effect : effects) effect.close();
        effects.clear();
        for (var entity : spawned) entity.discard();
        spawned.clear();
        for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
        originals.clear();
    }

    private void cleanup() {
        if (level != null) {
            clearScene();
            if (level.getBlockEntity(AUDIO_FACTORY) instanceof SteelFurnaceBlockEntity furnace) furnace.clearContent();
            for (var entry : audioOriginals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            audioOriginals.clear();
            for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(AUDIO_FACTORY).inflate(2, 8, 2))) item.discard();
        }
        if (viewer != null) viewer.setNoGravity(false);
        viewer = null;
        level = null;
    }
}
