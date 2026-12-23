package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only native piston/block-entity regression probe for a disposable server. */
public final class PistonBlockEntityProbe implements ModInitializer {
    private static final int CHUNK_X = -38, CHUNK_Z = 30;
    private static final int BASE_X = -600, BASE_Z = 480;
    private static final Path RESULT = Path.of(System.getProperty("gv2.pistonBeReport", "../.tools/piston-be-result.json"));
    private static final List<BlockState> CASES = List.of(
            Blocks.BARREL.defaultBlockState(), Blocks.FURNACE.defaultBlockState(),
            Blocks.BLAST_FURNACE.defaultBlockState(), Blocks.SMOKER.defaultBlockState(),
            Blocks.HOPPER.defaultBlockState(), Blocks.DROPPER.defaultBlockState(),
            Blocks.DISPENSER.defaultBlockState(), Blocks.BREWING_STAND.defaultBlockState(),
            Blocks.CRAFTER.defaultBlockState(),
            Blocks.LECTERN.defaultBlockState(), Blocks.OAK_SIGN.defaultBlockState(),
            Blocks.OAK_HANGING_SIGN.defaultBlockState(), Blocks.BANNER.white().defaultBlockState(),
            Blocks.PLAYER_HEAD.defaultBlockState(), Blocks.BEACON.defaultBlockState(),
            Blocks.SPAWNER.defaultBlockState(), Blocks.TRIAL_SPAWNER.defaultBlockState(),
            Blocks.VAULT.defaultBlockState(), Blocks.ENCHANTING_TABLE.defaultBlockState(),
            Blocks.END_GATEWAY.defaultBlockState(), Blocks.ENDER_CHEST.defaultBlockState(),
            Blocks.JUKEBOX.defaultBlockState(), Blocks.CAMPFIRE.defaultBlockState(),
            Blocks.BEEHIVE.defaultBlockState(), Blocks.DECORATED_POT.defaultBlockState(),
            Blocks.COMMAND_BLOCK.defaultBlockState(), Blocks.STRUCTURE_BLOCK.defaultBlockState(),
            Blocks.JIGSAW.defaultBlockState());

    @Override public void onInitialize() {
        if(Boolean.getBoolean("gv2.pistonCarpet"))carpet.CarpetSettings.movableBlockEntities=true;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private final Map<Long, Boolean> forceBefore = new LinkedHashMap<>();
        private final Map<BlockPos, BlockState> originalStates = new LinkedHashMap<>();
        private final Map<BlockPos, CompoundTag> originalEntities = new LinkedHashMap<>();
        private boolean done;
        private int ticks;

        Session(MinecraftServer server) { this.server = server; this.level = server.overworld(); }

        void start() {
            long key = new ChunkPos(CHUNK_X, CHUNK_Z).pack();
            forceBefore.put(key, level.getForceLoadedChunks().contains(key));
            if (!forceBefore.get(key)) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_SERVER_TICK.register(s -> {
                if (s != server || done) return;
                if (++ticks > 200) { fail("fixture chunk did not load within 200 ticks"); finish(); return; }
                if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
                try { run(); } catch (Throwable t) { t.printStackTrace(); fail(t.toString()); }
                finally { finish(); }
            });
            ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (s == server && !done) { fail("stopped early"); finish(); } });
            System.out.println("GV2_PISTON_BE_PROBE waiting for fixture chunk");
        }

        private void run() {
            int y = level.getMaxY() - 8;
            // Fixture occupies one compact, preloaded chunk and refuses to overwrite user blocks.
            for (int x = 0; x <= 10; x++) for (int z = 0; z <= 4; z++) for (int dy = -1; dy <= 1; dy++) {
                BlockPos p = new BlockPos(BASE_X + x, y + dy, BASE_Z + z);
                if (dy >= 0 && (!level.getBlockState(p).isAir() || level.getBlockEntity(p) != null))
                    throw new IllegalStateException("occupied fixture: " + p);
                originalStates.put(p, level.getBlockState(p));
                BlockEntity original = level.getBlockEntity(p);
                if (original != null) originalEntities.put(p, original.saveWithFullMetadata(level.registryAccess()));
            }
            for (int x = 0; x <= 10; x++) for (int z = 0; z <= 4; z++)
                level.setBlock(new BlockPos(BASE_X + x, y - 1, BASE_Z + z), Blocks.STONE.defaultBlockState(), 3);
            for (int x = 0; x <= 10; x++) for (int z = 0; z <= 4; z++)
                level.setBlock(new BlockPos(BASE_X + x, y + 1, BASE_Z + z), Blocks.STONE.defaultBlockState(), 3);
            int index = 0;
            for (BlockState state : CASES) {
                int x = 2 + (index % 8), z = 1 + (index / 8);
                runPushCase(state, new BlockPos(BASE_X + x, y, BASE_Z + z));
                index++;
            }
            for (BlockState excluded : BuiltInRegistries.BLOCK.stream().filter(ChestBlock.class::isInstance)
                    .map(block -> block.defaultBlockState()).toList())
                runExcludedCase(excluded, new BlockPos(BASE_X + 2, y, BASE_Z + 4));
            runBedReactionCase(new BlockPos(BASE_X + 2, y, BASE_Z + 4));
            for (BlockState state : List.of(Blocks.BARREL.defaultBlockState(), Blocks.DISPENSER.defaultBlockState(),
                    Blocks.DROPPER.defaultBlockState(), Blocks.HOPPER.defaultBlockState(), Blocks.FURNACE.defaultBlockState(),
                    Blocks.CRAFTER.defaultBlockState())) {
                BlockPos pushSource = new BlockPos(BASE_X + 2, y, BASE_Z + 4);
                runCargoCase(state, pushSource, false);
                runCargoCase(state, pushSource, true);
            }
            runAdjacentPair(new BlockPos(BASE_X + 2, y, BASE_Z + 4));
            runAllAxes(new BlockPos(BASE_X + 3, level.getMaxY() - 14, BASE_Z + 4));
            runBlockedBarrel(new BlockPos(BASE_X + 6, y, BASE_Z + 2));
            PistonShulkerChecks.run(level,new BlockPos(BASE_X + 2,y,BASE_Z + 4),this::require);
        }

        private void runBedReactionCase(BlockPos source) {
            BlockPos piston = source.west();
            BlockState pistonState = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
            level.setBlock(piston, pistonState, 3); level.setBlock(source, Blocks.BED.white().defaultBlockState(), 3);
            PistonStructureResolver resolver = new PistonStructureResolver(level, piston, Direction.EAST, true);
            require(resolver.resolve() && !resolver.getToPush().contains(source) && resolver.getToDestroy().contains(source),
                    "native bed destroy reaction remains a destroy target rather than BE cargo");
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 3); level.setBlock(piston, Blocks.AIR.defaultBlockState(), 3);
        }

        private void runAllAxes(BlockPos center) {
            // Dedicated 7-cube at a second Y level keeps vertical test space clear of the main matrix.
            for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) for (int dz = -3; dz <= 3; dz++) {
                BlockPos p = center.offset(dx, dy, dz);
                if (!level.getBlockState(p).isAir() || level.getBlockEntity(p) != null)
                    throw new IllegalStateException("occupied axis fixture: " + p);
                originalStates.putIfAbsent(p, level.getBlockState(p));
                BlockEntity old = level.getBlockEntity(p);
                if (old != null) originalEntities.putIfAbsent(p, old.saveWithFullMetadata(level.registryAccess()));
            }
            for (Direction direction : Direction.values()) {
                BlockPos source = center;
                runAxisCargoCase(source, direction, false);
                runAxisCargoCase(source, direction, true);
            }
        }

        private void runAxisCargoCase(BlockPos source, Direction direction, boolean pull) {
            BlockPos piston = pull ? source.relative(direction.getOpposite(), 2) : source.relative(direction.getOpposite());
            BlockPos movingPos = pull ? source.relative(direction.getOpposite()) : source.relative(direction);
            BlockState pistonState = (pull ? Blocks.STICKY_PISTON : Blocks.PISTON).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, direction)
                    .setValue(BlockStateProperties.EXTENDED, pull);
            level.setBlock(piston, pistonState, 3);
            BlockPos axisPower=piston.relative(direction.getOpposite());
            if(!pull)level.setBlock(axisPower,Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
            if (pull) level.setBlock(movingPos, Blocks.PISTON_HEAD.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, direction)
                    .setValue(BlockStateProperties.PISTON_TYPE, net.minecraft.world.level.block.state.properties.PistonType.STICKY)
                    .setValue(BlockStateProperties.SHORT, false), 3);
            level.setBlock(source, Blocks.BARREL.defaultBlockState(), 3);
            Container barrel = (Container) level.getBlockEntity(source);
            ItemStack cargo = new ItemStack(Items.DIAMOND_PICKAXE);
            cargo.set(DataComponents.CUSTOM_NAME, Component.literal("axis cargo " + direction + " " + pull));
            var enchantment = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING);
            var enchants = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY); enchants.set(enchantment, 7);
            cargo.set(DataComponents.ENCHANTMENTS, enchants.toImmutable());
            barrel.setItem(0, cargo);
            CompoundTag expected = normalized(level.getBlockEntity(source).saveWithFullMetadata(level.registryAccess()));
            boolean triggered = pistonState.triggerEvent(level, piston, pull ? 1 : 0, direction.get3DDataValue());
            BlockEntity moving = level.getBlockEntity(movingPos);
            if (!(moving instanceof PistonMovingBlockEntity carrier) || !triggered)
                throw new AssertionError("native " + direction + " " + (pull ? "pull" : "push") + " failed to start");
            if (!(carrier instanceof PistonCargo privateCargo) || privateCargo.gv2$cargo() == null)
                throw new AssertionError("private payload missing for " + direction + " " + pull);
            CompoundTag update = carrier.getUpdateTag(level.registryAccess());
            require(!update.contains(PistonBlockEntities.KEY), "private cargo omitted from update tag: " + direction + " pull=" + pull);
            CompoundTag savedMoving = carrier.saveWithFullMetadata(level.registryAccess());
            level.removeBlockEntity(movingPos);
            BlockEntity loadedBe = BlockEntity.loadStatic(movingPos, level.getBlockState(movingPos), savedMoving, level.registryAccess());
            if (!(loadedBe instanceof PistonMovingBlockEntity loaded)) throw new AssertionError("axis moving BE load failed");
            loaded.setLevel(level); level.setBlockEntity(loaded); loaded.finalTick(); loaded.finalTick();
            BlockEntity arrived = level.getBlockEntity(movingPos);
            require(arrived instanceof Container c && c.getItem(0).get(DataComponents.CUSTOM_NAME) != null
                            && c.getItem(0).get(DataComponents.ENCHANTMENTS).equals(cargo.get(DataComponents.ENCHANTMENTS))
                            && normalized(arrived.saveWithFullMetadata(level.registryAccess())).equals(expected),
                    "named enchanted barrel survives native " + direction + " " + (pull ? "pull" : "push"));
            if (arrived instanceof Container c) c.clearContent();
            level.setBlock(movingPos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(axisPower,Blocks.AIR.defaultBlockState(),2);
        }

        private void runBlockedBarrel(BlockPos source) {
            BlockPos piston = source.west(), destination = source.east();
            BlockState pistonState = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
            level.setBlock(piston, pistonState, 3); level.setBlock(source, Blocks.BARREL.defaultBlockState(), 3);
            level.setBlock(piston.west(),Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
            level.setBlock(destination, Blocks.OBSIDIAN.defaultBlockState(), 3);
            Container barrel = (Container) level.getBlockEntity(source);
            ItemStack cargo = new ItemStack(Items.DIAMOND, 19);
            cargo.set(DataComponents.CUSTOM_NAME, Component.literal("blocked barrel")); barrel.setItem(0, cargo);
            CompoundTag before = normalized(level.getBlockEntity(source).saveWithFullMetadata(level.registryAccess()));
            AABB area = new AABB(source).inflate(2);
            int dropsBefore = level.getEntitiesOfClass(ItemEntity.class, area).size();
            boolean triggered = pistonState.triggerEvent(level, piston, 0, Direction.EAST.get3DDataValue());
            CompoundTag after = normalized(level.getBlockEntity(source).saveWithFullMetadata(level.registryAccess()));
            require(!triggered && before.equals(after) && level.getBlockState(destination).is(Blocks.OBSIDIAN)
                            && level.getEntitiesOfClass(ItemEntity.class, area).size() == dropsBefore,
                    "blocked piston leaves populated barrel and world drops unchanged");
            barrel.clearContent(); level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 3); level.setBlock(destination, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston.west(),Blocks.AIR.defaultBlockState(),2);
        }

        private void runCargoCase(BlockState state, BlockPos source, boolean pull) {
            BlockPos piston = pull ? source.west().west() : source.west();
            // Pull fixture: sticky piston at source-2 with its extended head at source-1.
            Direction east = Direction.EAST;
            BlockState pistonState = (pull ? Blocks.STICKY_PISTON : Blocks.PISTON).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, east)
                    .setValue(BlockStateProperties.EXTENDED, pull);
            BlockPos movingPos = pull ? piston.east() : source.east();
            level.setBlock(piston.below(), (pull?Blocks.STONE:Blocks.REDSTONE_BLOCK).defaultBlockState(), 3);
            level.setBlock(piston, pistonState, 3);
            if (pull) level.setBlock(movingPos, Blocks.PISTON_HEAD.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, east).setValue(BlockStateProperties.PISTON_TYPE,
                            net.minecraft.world.level.block.state.properties.PistonType.STICKY)
                    .setValue(BlockStateProperties.SHORT, false), 3);
            level.setBlock(source, state, 3);
            if (!(level.getBlockEntity(source) instanceof Container container)) throw new AssertionError("container missing: " + state);
            ItemStack cargo = new ItemStack(Items.DIAMOND_PICKAXE, 1);
            cargo.set(DataComponents.CUSTOM_NAME, Component.literal("piston cargo " + state.getBlock()));
            var enchantment = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING);
            var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY); enchantments.set(enchantment, 5);
            cargo.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
            container.setItem(0, cargo); level.getBlockEntity(source).setChanged();
            CompoundTag expected = normalized(level.getBlockEntity(source).saveWithFullMetadata(level.registryAccess()));
            boolean triggered = pistonState.triggerEvent(level, piston, pull ? 1 : 0, east.get3DDataValue());
            BlockEntity moving = level.getBlockEntity(movingPos);
            if (!(moving instanceof PistonMovingBlockEntity m) || !triggered) throw new AssertionError("container move did not start: " + state + " pull=" + pull);
            if (!(m instanceof PistonCargo privateCargo) || privateCargo.gv2$cargo() == null)
                throw new AssertionError("private carried BE payload missing for " + state);
            CompoundTag update = m.getUpdateTag(level.registryAccess());
            require(!update.contains("govnoshevanie2_carried_block_entity"), "cargo key absent from client update tag for " + state.getBlock());
            CompoundTag savedMoving = m.saveWithFullMetadata(level.registryAccess());
            level.removeBlockEntity(movingPos);
            BlockEntity restoredMoving = BlockEntity.loadStatic(movingPos, level.getBlockState(movingPos), savedMoving, level.registryAccess());
            if (!(restoredMoving instanceof PistonMovingBlockEntity loaded)) throw new AssertionError("moving piston BE save/load failed");
            loaded.setLevel(level); level.setBlockEntity(loaded);
            loaded.finalTick(); loaded.finalTick();
            BlockPos destination = movingPos;
            BlockEntity arrived = level.getBlockEntity(destination);
            require(arrived instanceof Container c && c.getItem(0).getCount() == 1
                            && c.getItem(0).get(DataComponents.CUSTOM_NAME) != null
                            && c.getItem(0).get(DataComponents.ENCHANTMENTS).equals(cargo.get(DataComponents.ENCHANTMENTS)),
                    "named enchanted item survives " + (pull ? "sticky pull" : "push") + " and repeated finalTick for " + state.getBlock());
            require(arrived != null && normalized(arrived.saveWithFullMetadata(level.registryAccess())).equals(expected),
                    "full populated container NBT survives moving save/load for " + state.getBlock() + " pull=" + pull);
            if (arrived instanceof Container movedContainer) movedContainer.clearContent();
            level.setBlock(destination, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(movingPos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston.east(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston.below(), Blocks.AIR.defaultBlockState(), 3);
        }

        private void runAdjacentPair(BlockPos left) {
            BlockPos right = left.east(), piston = left.west(), moving = left.west();
            BlockState ps = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
            level.setBlock(piston.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3); level.setBlock(piston, ps, 3);
            level.setBlock(left, Blocks.BARREL.defaultBlockState(), 3); level.setBlock(right, Blocks.DROPPER.defaultBlockState(), 3);
            ((Container)level.getBlockEntity(left)).setItem(0, new ItemStack(Items.EMERALD, 13));
            ((Container)level.getBlockEntity(right)).setItem(0, new ItemStack(Items.GOLD_INGOT, 29));
            CompoundTag a = normalized(level.getBlockEntity(left).saveWithFullMetadata(level.registryAccess()));
            CompoundTag b = normalized(level.getBlockEntity(right).saveWithFullMetadata(level.registryAccess()));
            if (!ps.triggerEvent(level, piston, 0, Direction.EAST.get3DDataValue())) throw new AssertionError("adjacent BE chain did not start");
            for (BlockPos p : List.of(left, right)) if (level.getBlockEntity(p.east()) instanceof PistonMovingBlockEntity m) m.finalTick();
            require(normalized(level.getBlockEntity(left.east()).saveWithFullMetadata(level.registryAccess())).equals(a)
                            && normalized(level.getBlockEntity(right.east()).saveWithFullMetadata(level.registryAccess())).equals(b),
                    "adjacent barrel/dropper chain preserves each ordered inventory");
            if (level.getBlockEntity(left.east()) instanceof Container c) c.clearContent();
            if (level.getBlockEntity(right.east()) instanceof Container c) c.clearContent();
            level.setBlock(left.east(), Blocks.AIR.defaultBlockState(), 3); level.setBlock(right.east(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(left, Blocks.AIR.defaultBlockState(), 3); level.setBlock(right, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(moving, Blocks.AIR.defaultBlockState(), 3); level.setBlock(piston.east(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston.below(), Blocks.AIR.defaultBlockState(), 3);
        }

        private void runExcludedCase(BlockState carried, BlockPos source) {
            BlockPos piston = source.west();
            BlockState pistonState = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
            level.setBlock(piston.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            level.setBlock(piston, pistonState, 3); level.setBlock(source, carried, 3);
            boolean triggered = pistonState.triggerEvent(level, piston, 0, Direction.EAST.get3DDataValue());
            require(!triggered && level.getBlockState(source).is(carried.getBlock()) && level.getBlockEntity(source) != null,
                    "native piston leaves excluded block in place: " + carried.getBlock());
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston.below(), Blocks.AIR.defaultBlockState(), 3);
        }

        private void runPushCase(BlockState carried, BlockPos source) {
            BlockPos piston = source.west(), movingPos = source.east();
            BlockPos support = piston.below();
            BlockState pistonState = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
            level.setBlock(support, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            level.setBlock(piston, pistonState, 3);
            level.setBlock(source, carried, 3);
            BlockEntity beforeEntity = level.getBlockEntity(source);
            if (beforeEntity == null) throw new AssertionError("no block entity for " + carried);
            if(beforeEntity instanceof ElapsedMachine machine)machine.catchUpBeforeInteraction();
            CompoundTag expected = normalized(beforeEntity.saveWithFullMetadata(level.registryAccess()));
            boolean triggered = pistonState.triggerEvent(level, piston, 0, Direction.EAST.get3DDataValue());
            BlockEntity moving = level.getBlockEntity(movingPos);
            if (!(moving instanceof PistonMovingBlockEntity pistonEntity)) throw new AssertionError("no native moving piston for " + carried);
            CompoundTag movingTag = normalized(pistonEntity.saveWithFullMetadata(level.registryAccess()));
            require(triggered && movingTag.contains(PistonBlockEntities.KEY), "native moving entity persists private state for " + carried.getBlock());
            pistonEntity.finalTick();
            BlockEntity arrived = level.getBlockEntity(movingPos);
            if (arrived == null) throw new AssertionError("moved block entity missing after finalTick: " + carried);
            CompoundTag actual = normalized(arrived.saveWithFullMetadata(level.registryAccess()));
            if(!expected.equals(actual))System.err.println("PISTON_BE_DIFF "+carried+" expected="+expected+" actual="+actual);
            require(expected.equals(actual), "native push preserves full block-entity NBT for " + carried.getBlock());
            CompoundTag persisted = arrived.saveWithFullMetadata(level.registryAccess());
            BlockEntity reloaded = BlockEntity.loadStatic(movingPos, level.getBlockState(movingPos), persisted, level.registryAccess());
            require(reloaded != null && normalized(reloaded.saveWithFullMetadata(level.registryAccess())).equals(expected),
                    "saved/reloaded moved block-entity NBT for " + carried.getBlock());
            level.setBlock(movingPos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(source.west(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(support, Blocks.AIR.defaultBlockState(), 3);
        }

        private CompoundTag normalized(CompoundTag tag) {
            CompoundTag copy = tag.copy(); copy.remove("x"); copy.remove("y"); copy.remove("z"); return copy;
        }
        private void require(boolean ok, String name) { if (!ok) throw new AssertionError(name); checks.add(name); }
        private void fail(String message) { failures.add(message); System.err.println("GV2_PISTON_BE_PROBE_FAIL " + message); }
        private void finish() {
            if (done) return; done = true;
            try {
                for (var entry : originalStates.entrySet()) {
                    BlockPos pos = entry.getKey();
                    level.setBlock(pos, entry.getValue(), 3);
                    CompoundTag saved = originalEntities.get(pos);
                    if (saved != null) {
                        BlockEntity entity = BlockEntity.loadStatic(pos, entry.getValue(), saved, level.registryAccess());
                        if (entity == null) throw new IllegalStateException("cannot restore original block entity at " + pos);
                        entity.setLevel(level); level.setBlockEntity(entity);
                    }
                }
            } catch (Throwable t) { failures.add("fixture restoration: " + t); }
            for (var entry : forceBefore.entrySet()) if (!entry.getValue()) level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            JsonObject report = new JsonObject(); report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.add("checks", new Gson().toJsonTree(checks)); report.add("failures", new Gson().toJsonTree(failures));
            try { Files.writeString(RESULT, report.toString()); } catch (Exception e) { System.err.println("GV2_PISTON_BE_RESULT_WRITE_FAILED " + e); }
            System.out.println("GV2_PISTON_BE_PROBE " + report);
        }
    }
}
