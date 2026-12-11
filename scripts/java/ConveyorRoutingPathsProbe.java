package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Real native item movement through seven mixed mechanical and routing paths. */
public final class ConveyorRoutingPathsProbe implements ModInitializer {
    private static final BlockPos BASE = new BlockPos(40, 290, 8);
    private final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    private final List<BlockPos> belts = new ArrayList<>();
    private final List<String> checks = new ArrayList<>(), traces = new ArrayList<>();
    private ServerLevel level;
    private ItemEntity item;
    private net.minecraft.world.entity.Mob mob;
    private BlockPos output;
    private Container container;
    private boolean forced, ready, done;
    private int phase = -1, age;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            forced = level.getForceLoadedChunks().contains(ChunkPos.pack(2, 0));
            if (!forced) level.setChunkForced(2, 0, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || level.getChunkSource().getChunkNow(2, 0) == null
                    || !level.areEntitiesLoaded(ChunkPos.pack(2, 0))
                    || !level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(2, 0))) return;
            try {
                if (!ready) {
                    ready = true;
                    for (int x = 37; x <= 45; x++) for (int z = 4; z <= 12; z++)
                        for (int y = 286; y <= 295; y++) {
                            BlockPos pos = new BlockPos(x, y, z);
                            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                                throw new AssertionError("occupied fixture: " + pos);
                        }
                    begin();
                } else tick();
            } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("stopped before native routing paths completed"));
        });
    }

    private void tick() {
        age++;
        if (item != null && item.isAlive() && traces.size() < 80)
            traces.add("phase=" + phase + " age=" + age + " pos=" + item.position() + " velocity=" + item.getDeltaMovement()+" flow="+Conveyors.flowDirection(item));

        if(mob!=null){
            if(traces.size()<30)traces.add("mob="+mob.position()+", velocity="+mob.getDeltaMovement()+", flow="+Conveyors.flowDirection(mob));
            if(mob.getX()>=BASE.getX()+3.1){
                checks.add("path "+(phase+1)+" naturally transfers a living mob through routing blocks");
                if(phase==8)finish(null);else begin();return;
            }
            if(age>80)throw failed("mob path "+(phase+1)+" stalled at "+mob.position()+", flow="+Conveyors.flowDirection(mob));
            moveBelts();return;
        }
        int carried = item != null && !item.isRemoved() ? item.getItem().getCount() : 0;
        int stored = container == null ? 0 : container.countItem(Items.IRON_ORE);
        if (carried + stored != 17) throw failed("phase " + phase + " item conservation failed: carried=" + carried + ", stored=" + stored);
        if (container != null && stored == 17) {
            if (item.isRemoved() && carried == 0) {
                checks.add("path " + (phase + 1) + " naturally delivered all 17 ores to its final barrel");
                begin();
                return;
            }
            throw failed("path " + (phase + 1) + " barrel received the stack without removing the entity");
        }
        if (age > 80) throw failed("path " + (phase + 1) + " timed out; item="
                + (item == null ? "null" : item.position() + " velocity=" + item.getDeltaMovement()));

        moveBelts();
    }
    private void moveBelts(){
        if ((phase & 1) == 0) {
            for (BlockPos pos : belts) Conveyors.work(level, pos, level.getBlockState(pos));
        } else {
            for (int i = belts.size() - 1; i >= 0; i--) {
                BlockPos pos = belts.get(i);
                Conveyors.work(level, pos, level.getBlockState(pos));
            }
        }
    }

    private void begin() {
        cleanupCase();
        phase++;
        age = 0;
        traces.clear();
        BlockPos start;
        double y;
        double z = BASE.getZ() + .5;
        switch (phase) {
            case 0 -> {
                BlockPos normal = at(0, 0, 0), crossing = at(1, 0, 0), router = at(2, 0, 0);
                belt(normal, Direction.EAST); crossing(crossing); router(router);
                output = at(3, 0, 0); barrel(output);
                start = normal; y = normal.getY() + 1.01;
            }
            case 1 -> {
                BlockPos normal = at(0, 0, 0), crossing = at(0, 1, 0), router = at(0, 2, 0);
                belt(normal, Direction.UP); crossing(crossing); router(router);
                output = at(0, 3, 0); barrel(output);
                start = normal; y = normal.getY() + .05; z = BASE.getZ() - .126;
            }
            case 2 -> {
                BlockPos normal = at(0, 2, 0), crossing = at(0, 1, 0), router = at(0, 0, 0);
                belt(normal, Direction.DOWN); crossing(crossing); router(router);
                output = at(0, -1, 0); barrel(output);
                start = normal; y = normal.getY() + .95; z = BASE.getZ() - .126;
            }
            case 3 -> {
                BlockPos normal = at(0, -2, 0), router = at(0, -1, 0);
                BlockPos crossing = at(1, -1, 0);
                belt(normal, Direction.UP); router(router); crossing(crossing);
                output = at(2, -1, 0); barrel(output);
                start = normal; y = normal.getY() + .05; z = BASE.getZ() - .126;
            }
            case 4 -> {
                BlockPos normal = at(0, 0, 0), router = at(1, 0, 0), crossing = at(1, -1, 0);
                belt(normal, Direction.EAST); router(router); crossing(crossing);
                output = at(1, -2, 0); barrel(output);
                start = normal; y = normal.getY() + 1.01;
            }
            case 5 -> {
                BlockPos normal = at(0, 0, 0), router = at(1, 0, 0), crossing = at(1, 1, 0);
                belt(normal, Direction.EAST); router(router); crossing(crossing);
                output = at(1, 2, 0); barrel(output);
                start = normal; y = normal.getY() + 1.01;
            }
            case 6 -> {
                BlockPos normal = at(0, -2, 0), crossing = at(0, -1, 0), cap = at(0, 0, 0);
                belt(normal, Direction.UP); crossing(crossing); belt(cap, Direction.EAST);
                output = at(1, 0, 0); barrel(output);
                start = normal; y = normal.getY() + .05; z = BASE.getZ() - .126;
            }
            case 7,8 -> {
                BlockPos normal=at(0,phase==8?-1:0,0);
                belt(normal,phase==8?Direction.UP:Direction.EAST);
                if(phase==8){router(at(0,0,0));crossing(at(1,0,0));}
                else{crossing(at(1,0,0));router(at(2,0,0));}
                belt(at(3,0,0),Direction.EAST);
                // The elevated case needs a connected horizontal exit after the crossing.
                if(phase==8)belt(at(2,0,0),Direction.EAST);
                mob=net.minecraft.world.entity.EntityTypes.PIG.create(level,net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                if(mob==null)throw new AssertionError("pig fixture unavailable");
                mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0);
                mob.setPos(normal.getX()+.5,normal.getY()+(phase==8?.05:1.01),
                        phase==8?normal.getZ()-mob.getBbWidth()/2-.001:normal.getZ()+.5);
                if(!level.addFreshEntity(mob))throw new AssertionError("pig fixture spawn failed");
                return;
            }
            default -> throw new AssertionError("unexpected path " + phase);
        }
        container = (Container) level.getBlockEntity(output);
        item = new ItemEntity(level, start.getX() + .5, y, z, new ItemStack(Items.IRON_ORE, 17));
        item.setDeltaMovement(Vec3.ZERO);
        if (!level.addFreshEntity(item)) throw new AssertionError("could not spawn path item " + phase);
    }

    private BlockPos at(int dx, int dy, int dz) { return BASE.offset(dx, dy, dz); }
    private void belt(BlockPos pos, Direction direction) {
        set(pos, Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING, direction));
        belts.add(pos);
    }
    private void crossing(BlockPos pos) { set(pos, Content.CONVEYOR_CROSSING.defaultBlockState()); belts.add(pos); }
    private void router(BlockPos pos) { set(pos, Content.CONVEYOR_ROUTER.defaultBlockState()); belts.add(pos); }
    private void barrel(BlockPos pos) { set(pos, Blocks.BARREL.defaultBlockState()); }
    private void set(BlockPos pos, BlockState state) {
        if (!saved.containsKey(pos)) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new AssertionError("fixture cell not clear: " + pos);
            saved.put(pos, level.getBlockState(pos));
        }
        level.setBlock(pos, state, 3);
    }
    private AssertionError failed(String message) { return new AssertionError(message); }
    private void cleanupCase() {
        if (item != null) { item.discard(); item = null; }
        if (mob != null) { mob.discard(); mob = null; }
        if (container != null) container.clearContent();
        container = null; output = null;
        saved.forEach((pos, state) -> level.setBlock(pos, state, 3));
        saved.clear(); belts.clear();
    }
    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        cleanupCase();
        if (!forced) level.setChunkForced(2, 0, false);
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", failure == null ? "PASS" : "FAIL", "checks", checks,
                            "trace", traces, "error", failure == null ? "" : failure.toString())) + "\n");
        } catch (Exception error) { throw new RuntimeException(error); }
    }
}
