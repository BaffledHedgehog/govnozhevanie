package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Serial native dispenser/item-physics trials in Swarog's one-cell water chamber. */
public final class OrbChamberProbe implements ModInitializer {
    private static final BlockPos WATER = new BlockPos(1576, 240, 1576), DISPENSER = WATER.west(), HOPPER = WATER.below();
    private static final AABB AREA = new AABB(1571, 235, 1571, 1582, 246, 1582);
    private static final int TRIALS = 96, STEPS = 80;
    private static final boolean WATERLOGGED=Boolean.getBoolean("gv2.orbWaterlogged");
    private static OrbChamberProbe active;
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final HashSet<UUID> initialItems = new HashSet<>();
    private final List<Map<String,Object>> examples = new ArrayList<>();
    private final List<Map<String,Object>> trace = new ArrayList<>();
    private final List<ItemEntity> trialItems = new ArrayList<>();
    private final int[] failures = new int[3], collected = new int[3], explosions = new int[3], escaped = new int[3];
    private final int[] sourceLosses=new int[3],embeddedSpawns=new int[3];
    private ServerLevel level;
    private ItemEntity orb;
    private int age, trial, step;
    private boolean forced, done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> level = server.overworld());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || ++age < 20) return;
            try {
                if (active == null) setup();
                for (int batch = 0; batch < 4 && trial < TRIALS * 3; batch++, trial++) runTrial();
                if (trial >= TRIALS * 3) finish(null);
            } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("orb chamber probe stopped early"));
        });
    }

    private void setup() {
        active = this;
        long packed = ChunkPos.pack(WATER.getX() >> 4, WATER.getZ() >> 4);
        forced = !level.getForceLoadedChunks().contains(packed);
        if (forced) level.setChunkForced(WATER.getX() >> 4, WATER.getZ() >> 4, true);
        level.getChunk(WATER.getX() >> 4, WATER.getZ() >> 4);
        for (var item : level.getEntities((Entity)null, AREA, e -> e instanceof ItemEntity)) initialItems.add(item.getUUID());
        for (int x = 1572; x <= 1581; x++) for (int y = 236; y <= 245; y++) for (int z = 1572; z <= 1581; z++) {
            var pos = new BlockPos(x,y,z);
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new AssertionError("water-chamber fixture requires empty private sky at " + pos);
            originals.put(pos, level.getBlockState(pos));
        }
    }

    private void runTrial() {
        int mode = trial / TRIALS;
        trace.clear();
        if(WATERLOGGED)for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)
            level.setBlock(WATER.offset(dx,-2,dz),Blocks.DEEPSLATE_BRICKS.defaultBlockState(),2);
        level.getRandom().setSeed(0x71b0a11L+trial);
        var source = (WATERLOGGED?Blocks.DROPPER:Blocks.DISPENSER).defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
        level.setBlock(DISPENSER, source, 2);
        for (var pos : List.of(WATER.east(), WATER.north(), WATER.south(), WATER.above()))
            level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), 2);
        if(mode==0)level.setBlock(HOPPER.below(),Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
        level.setBlock(HOPPER, Blocks.HOPPER.defaultBlockState().setValue(BlockStateProperties.ENABLED, mode != 0), 2);
        if(level.getBlockState(HOPPER).getValue(BlockStateProperties.ENABLED)!=(mode!=0))throw new AssertionError("hopper control power does not match mode "+mode);
        var hopper = (Container)level.getBlockEntity(HOPPER);
        if (mode == 2) for (int slot = 0; slot < hopper.getContainerSize(); slot++) hopper.setItem(slot, new ItemStack(Items.DIAMOND,64));
        level.setBlock(WATER, WATERLOGGED?Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED,true)
                .setValue(net.minecraft.world.level.block.SlabBlock.TYPE,net.minecraft.world.level.block.state.properties.SlabType.BOTTOM)
                :Blocks.WATER.defaultBlockState(), 2);
        var sourceEntity = (DispenserBlockEntity)level.getBlockEntity(DISPENSER);
        new DefaultDispenseItemBehavior().dispense(new BlockSource(level,DISPENSER,source,sourceEntity), new ItemStack(Content.OBSCENE_BALL));
        if (orb == null) throw new AssertionError("native dispenser did not emit an orb");
        var launch = orb.position(); var velocity = orb.getDeltaMovement();
        if(!level.noCollision(orb,orb.getBoundingBox()))embeddedSpawns[mode]++;
        for (step = 0; step < STEPS && orb.isAlive(); step++) {
            level.tickNonPassenger(orb);
            if (!level.getBlockState(HOPPER).is(Blocks.HOPPER)||!level.getBlockState(DISPENSER).is(source.getBlock())) {
                if(!level.getBlockState(HOPPER).is(Blocks.HOPPER))failures[mode]++;
                if(!level.getBlockState(DISPENSER).is(source.getBlock()))sourceLosses[mode]++;
                if (examples.size() < 8) examples.add(Map.of("mode",mode,"trial",trial,"tick",step,
                        "launch",launch.toString(),"velocity",velocity.toString(),"impacts",List.copyOf(trace),
                        "dispenser_survives",level.getBlockState(DISPENSER).is(source.getBlock())));
                break;
            }
        }
        if (!orb.isAlive() && level.getBlockState(HOPPER).is(Blocks.HOPPER)) collected[mode]++;
        if (orb.isAlive() && level.getBlockState(HOPPER).is(Blocks.HOPPER)
                && !new AABB(WATER.getX()-.01,HOPPER.getY()+.61,WATER.getZ()-.01,
                WATER.getX()+1.01,WATER.getY()+1.01,WATER.getZ()+1.01).contains(orb.position())) {
            escaped[mode]++;
            if(examples.size()<8)examples.add(Map.of("mode",mode,"trial",trial,"escaped_position",orb.position().toString(),
                    "launch",launch.toString(),"velocity",velocity.toString(),"impacts",List.copyOf(trace)));
        }
        orb.discard(); orb = null;
        restore();
    }

    public static void spawned(Entity entity) {
        var probe=active;
        if(probe==null || entity.level()!=probe.level || !(entity instanceof ItemEntity item) || !AREA.contains(entity.position()))return;
        probe.trialItems.add(item);
        if(probe.orb==null && item.getItem().is(Content.OBSCENE_BALL))probe.orb=item;
    }

    public static void impact(ItemEntity ball, Vec3 incoming, Vec3 blocked, Vec3 beforeMove) {
        var probe = active;
        if (probe == null || probe.orb != ball || blocked.lengthSqr() == 0) return;
        int mode = probe.trial / TRIALS; probe.explosions[mode]++;
        if (probe.trace.size() == 4) probe.trace.removeFirst();
        var previous = BlockPos.containing(beforeMove);
        probe.trace.add(Map.of("step",probe.step,"position",ball.position().toString(),"before_move",beforeMove.toString(),
                "center",ObsceneBallItem.explosionCenter(ball,beforeMove).toString(),
                "wet_now",ObsceneBallItem.wetAtImpact(probe.level,ball),
                "previous_fluid",probe.level.getFluidState(previous).getType().toString(),
                "center_block",probe.level.getBlockState(BlockPos.containing(ObsceneBallItem.explosionCenter(ball,beforeMove))).getBlock().toString(),
                "blocked",blocked.toString(),"no_physics",ball.noPhysics));
    }

    private void restore() {
        for(var item:trialItems)item.discard();trialItems.clear();
        for (var pos : List.of(HOPPER,DISPENSER)) if (level.getBlockEntity(pos) instanceof Container container) container.clearContent();
        for (var e : originals.entrySet()) if (!level.getBlockState(e.getKey()).equals(e.getValue())) level.setBlock(e.getKey(),e.getValue(),2);
        for (var item : level.getEntitiesOfClass(ItemEntity.class, AREA)) if (!initialItems.contains(item.getUUID())) item.discard();
    }

    private void finish(Throwable failure) {
        if (done) return; done = true;
        if (failure != null) failure.printStackTrace();
        if (orb != null) orb.discard();
        if (level != null) {
            restore();
            if (forced) level.setChunkForced(WATER.getX() >> 4, WATER.getZ() >> 4, false);
        }
        active = null;
        try {
            int total = failures[0]+failures[1]+failures[2]+escaped[0]+escaped[1]+escaped[2];
            for(int count:sourceLosses)total+=count;
            for(int count:embeddedSpawns)total+=count;
            var report = new LinkedHashMap<String,Object>();
            report.put("status",failure == null && total == 0 ? "PASS" : "FAIL");
            report.put("checks",List.of("native dispenser behavior and item ticks in a one-block water chamber",
                    "obsidian sides and ceiling with native hopper below", "locked, open and full hopper controls"));
            report.put("modes",List.of("redstone-locked","open","full inventory"));report.put("trials_per_mode",TRIALS); report.put("max_item_ticks_per_trial",STEPS);
            report.put("hopper_losses",failures); report.put("collected",collected); report.put("explosions",explosions);
            report.put("waterlogged_bottom_slab",WATERLOGGED);report.put("source_losses",sourceLosses);report.put("embedded_spawns",embeddedSpawns);
            report.put("escaped_with_intact_hopper",escaped);
            report.put("failure_examples",examples);
            if (failure != null) report.put("error",failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n");
        } catch (Exception problem) { throw new RuntimeException(problem); }
    }
}
