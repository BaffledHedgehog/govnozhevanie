package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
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

/** Native item ticks exercise routing nodes without loading chunks or retaining fixture state. */
public final class ConveyorRoutingProbe implements ModInitializer {
    private static final BlockPos NODE = new BlockPos(40, 290, 8);
    private static final Direction[] ALL = Direction.values();
    private final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    private final List<ItemEntity> owned = new ArrayList<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final List<Direction> routerRoutes = new ArrayList<>();
    private ServerLevel level;
    private boolean forced, ready, done;
    private int phase, age, axis,totalTicks;
    private ItemEntity item;
    private ItemEntity incomingLeft, incomingRight;
    private Container output;
    private Direction selectedRoute;
    private java.util.Set<Integer> previousCraftDrops=java.util.Set.of();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            forced = level.getForceLoadedChunks().contains(ChunkPos.pack(2, 0));
            if (!forced) level.setChunkForced(2, 0, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || level.getChunkSource().getChunkNow(2, 0) == null
                    || !level.areEntitiesLoaded(ChunkPos.pack(2,0))
                    || !level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(2,0))) return;
            try {
                if(++totalTicks>300)throw new AssertionError("routing fixture timed out at phase="+phase+", age="+age);
                if (!ready) {
                    ready = true;
                    for (int x = 36; x <= 44; x++) for (int z = 4; z <= 12; z++)
                        for (int y = 287; y <= 294; y++) {
                            BlockPos pos = new BlockPos(x, y, z);
                            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                                throw new AssertionError("occupied fixture: " + pos);
                        }
                    check(server.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE,
                            Govnoshevanie2.id("conveyor_crossing"))).isPresent(), "crossing recipe loaded");
                    check(server.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE,
                            Govnoshevanie2.id("conveyor_router"))).isPresent(), "router recipe loaded");
                    check(Content.CONVEYOR_CROSSING.defaultBlockState().is(BlockTags.MINEABLE_WITH_PICKAXE)
                            && Content.CONVEYOR_ROUTER.defaultBlockState().is(BlockTags.MINEABLE_WITH_PICKAXE),
                            "both routing blocks are mineable with a pickaxe");
                    check(blockTag("copper_conductors") && blockTag("insulated_mechanisms")
                            && blockTag("resonator_metals"), "both routing blocks retain native mechanic tags");
                    begin();
                } else tick();
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("stopped before routing probe completed"));
        });
    }

    private void tick() {
        age++;
        if (phase == 0) {
            Direction direction = ALL[axis];
            if (age == 1) {
                BlockPos source = NODE.relative(direction.getOpposite());
                set(NODE, Content.CONVEYOR_CROSSING.defaultBlockState());
                set(source, belt(direction));
                double sourceY = direction.getAxis().isVertical()
                        ? source.getY() + .05 : source.getY() + 1.01;
                item = spawn(source.getX() + .5, sourceY,
                        source.getZ() + .5, 1, "axis-" + direction);
                Conveyors.work(level, source, level.getBlockState(source));
                check(Conveyors.flowDirection(item)==direction,"source belt records "+direction+", actual="+Conveyors.flowDirection(item));
            } else if (age == 2) {
                item.teleportTo(NODE.getX() + .5, NODE.getY() + 1.01, NODE.getZ() + .5);
                Conveyors.work(level, NODE, level.getBlockState(NODE));
                check(Conveyors.flowDirection(item) == direction,
                        "crossing inherits " + direction + " from prior mechanical belt, actual="+Conveyors.flowDirection(item));
                if (++axis == ALL.length) next(1); else { clean(); age = 0; }
            }
        } else if (phase == 1) {
            if (age == 1) {
                if (routerRoutes.isEmpty()) {
                    set(NODE, Content.CONVEYOR_ROUTER.defaultBlockState());
                    setRouterOutlets(Direction.EAST);
                    set(NODE.west(), belt(Direction.EAST));
                }
                item = spawn(NODE.west().getX() + .5, NODE.getY() + 1.01, NODE.west().getZ() + .5,
                        1, "route-" + (routerRoutes.size() + 1));
                Conveyors.work(level, NODE.west(), level.getBlockState(NODE.west()));
            } else if (age == 2) {
                item.teleportTo(NODE.getX() + .5, NODE.getY() + .4, NODE.getZ() - .126);
                Conveyors.work(level, NODE, level.getBlockState(NODE));
                selectedRoute = Conveyors.flowDirection(item);
                check(selectedRoute != null && selectedRoute != Direction.WEST, "router excludes incoming/back side");
            } else if (age == 3) {
                Conveyors.work(level, NODE, level.getBlockState(NODE));
                check(Conveyors.flowDirection(item) == selectedRoute, "router keeps a stable route for one entry");
                routerRoutes.add(selectedRoute);
                if (routerRoutes.size() == 5) {
                    check(routerRoutes.stream().distinct().count() == 5,
                            "router cycles through all five eligible exits before repeating");
                    next(2);
                } else { item.discard(); owned.clear(); age = 0; }
            }
        } else if (phase == 2) {
            if (age == 1) {
                set(NODE, Content.CONVEYOR_ROUTER.defaultBlockState());
                set(NODE.west(), belt(Direction.EAST));
                item = spawn(NODE.west().getX() + .5, NODE.getY() + 1.01, NODE.west().getZ() + .5, 1, "no-outlet");
                Conveyors.work(level, NODE.west(), level.getBlockState(NODE.west()));
            } else if (age == 2) {
                item.teleportTo(NODE.getX() + .5, NODE.getY() + .4, NODE.getZ() - .126);
                Conveyors.work(level, NODE, level.getBlockState(NODE));
                check(item.isAlive() && item.getDeltaMovement().equals(Vec3.ZERO),
                        "router with only air outlets holds the item");
                checkConserves(1, "air outlets never consume item");
                next(3);
            }
        } else if (phase == 3) {
            if (age == 1) {
                set(NODE, Content.CONVEYOR_CROSSING.defaultBlockState());
                set(NODE.below(), belt(Direction.UP));
                set(NODE.above(), Blocks.BARREL.defaultBlockState());
                output = (Container) level.getBlockEntity(NODE.above());
                item = spawn(NODE.below().getX() + .5, NODE.below().getY() + .05,
                        NODE.below().getZ() - .126, 17, "vertical-container");
                Conveyors.work(level, NODE.below(), level.getBlockState(NODE.below()));
            } else if (age == 2) {
                item.teleportTo(NODE.getX() + .5, NODE.getY() + .4, NODE.getZ() - .126);
                Conveyors.work(level, NODE, level.getBlockState(NODE));
                check(output.countItem(Items.IRON_ORE) == 17 && item.isRemoved(),
                        "crossing sends the full stack into the vertical container");
                next(4);
            }
        } else if (phase == 4) {
            if (age == 1) {
                set(NODE, Content.CONVEYOR_CROSSING.defaultBlockState());
                set(NODE.above(), belt(Direction.DOWN));
                set(NODE.below(), Blocks.BARREL.defaultBlockState());
                output = (Container) level.getBlockEntity(NODE.below());
                item = spawn(NODE.above().getX() + .5, NODE.above().getY() + .05,
                        NODE.above().getZ() - .126, 17, "vertical-below");
                Conveyors.work(level, NODE.above(), level.getBlockState(NODE.above()));
            } else if (age == 2) {
                item.teleportTo(NODE.getX() + .5, NODE.getY() + .4, NODE.getZ() - .126);
                Conveyors.work(level, NODE, level.getBlockState(NODE));
                check(output.countItem(Items.IRON_ORE) == 17 && item.isRemoved(),
                        "crossing sends the full stack into the lower vertical container");
                next(5);
            }
        } else if (phase == 5) {
            if (age == 1) {
                set(NODE, Content.CONVEYOR_CROSSING.defaultBlockState());
                set(NODE.west(), belt(Direction.EAST)); set(NODE.east(), belt(Direction.WEST));
                incomingLeft = spawn(NODE.west().getX() + .5, NODE.getY() + 1.01, NODE.west().getZ() + .5, 1, "same");
                incomingRight = spawn(NODE.east().getX() + .5, NODE.getY() + 1.01, NODE.east().getZ() + .5, 1, "same");
                // Seed distinct incoming directions on separate previous-tick belts.
                Conveyors.work(level, NODE.west(), level.getBlockState(NODE.west()));
                Conveyors.work(level, NODE.east(), level.getBlockState(NODE.east()));
            } else if (age == 2) {
                incomingLeft.teleportTo(NODE.getX() + .5, NODE.getY() + 1.01, NODE.getZ() + .35);
                incomingRight.teleportTo(NODE.getX() + .5, NODE.getY() + 1.01, NODE.getZ() + .65);
                Conveyors.work(level, NODE, level.getBlockState(NODE));
                check(Conveyors.flowDirection(incomingLeft) != Conveyors.flowDirection(incomingRight),
                        "different incoming crossing flows retain separate routing identity");
                check(incomingLeft.isAlive() && incomingRight.isAlive(), "different incoming flows do not merge");
                axis=0;next(6);
            }
        } else if(phase==6){
            if(age==1){
                set(NODE,(axis==0?Content.CONVEYOR_CROSSING:Content.CONVEYOR_ROUTER).defaultBlockState());
                set(NODE.east(),Blocks.CRAFTER.defaultBlockState());
                var crafter=(net.minecraft.world.level.block.entity.CrafterBlockEntity)level.getBlockEntity(NODE.east());
                output=crafter;
                for(int slot=0;slot<9;slot++)crafter.setSlotState(slot,slot==0);
                crafter.setItem(0,new ItemStack(Items.OAK_LOG));
                previousCraftDrops=craftDrops().stream().map(ItemEntity::getId).collect(java.util.stream.Collectors.toSet());
                check(MachineInventory.insertCrafter(crafter,new ItemStack(Items.OAK_LOG),level,Direction.WEST)==1,
                        "mark crafter as conveyor-automated before pausing input");
                captureCraftDrops();
                crafter.setItem(0,new ItemStack(Items.OAK_LOG,64));
            }else if(age==2){
                Conveyors.work(level,NODE,level.getBlockState(NODE));captureCraftDrops();
                check(output.getItem(0).getCount()==1,"empty "+(axis==0?"crossing":"router")+" resumes the waiting crafter and preserves its sample");
                check(owned.stream().filter(e->!e.isRemoved()&&e.getItem().is(Items.OAK_PLANKS))
                        .mapToInt(e->e.getItem().getCount()).sum()==256,"resumed crafter creates exactly 256 planks");
                if(++axis==2)finish(null);else{clean();age=0;}
            }
        }
    }

    private List<ItemEntity> craftDrops(){return level.getEntitiesOfClass(ItemEntity.class,new net.minecraft.world.phys.AABB(NODE).inflate(4),e->e.getItem().is(Items.OAK_PLANKS));}
    private void captureCraftDrops(){for(var drop:craftDrops())if(!previousCraftDrops.contains(drop.getId())&&!owned.contains(drop))owned.add(drop);}

    private void begin() { age = 0; }
    private void next(int next) { clean(); phase = next; age = 0; }
    private void setRouterOutlets(Direction excluded) {
        for (Direction direction : ALL) if (direction != excluded.getOpposite())
            set(NODE.relative(direction), belt(direction));
    }
    private BlockState belt(Direction direction) {
        return Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING, direction);
    }
    private boolean blockTag(String name) {
        TagKey<Block> tag = TagKey.create(Registries.BLOCK, Govnoshevanie2.id(name));
        return Content.CONVEYOR_CROSSING.defaultBlockState().is(tag)
                && Content.CONVEYOR_ROUTER.defaultBlockState().is(tag);
    }
    private void set(BlockPos pos, BlockState state) {
        if (!saved.containsKey(pos)) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new AssertionError("fixture cell not clear: " + pos);
            saved.put(pos, level.getBlockState(pos));
        }
        level.setBlock(pos, state, 3);
    }
    private ItemEntity spawn(double x, double y, double z, int count, String name) {
        var stack = new ItemStack(Items.IRON_ORE, count);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal(name));
        var entity = new ItemEntity(level, x, y, z, stack);
        entity.setNoGravity(true); entity.setDeltaMovement(Vec3.ZERO);
        if (!level.addFreshEntity(entity)) throw new AssertionError("item add failed");
        owned.add(entity); return entity;
    }
    private void checkConserves(int count, String message) {
        int total = owned.stream().filter(entity -> !entity.isRemoved()).mapToInt(entity -> entity.getItem().getCount()).sum();
        if (output != null) total += output.countItem(Items.IRON_ORE);
        check(total == count, message + " (total=" + total + ")");
    }
    private void check(boolean valid, String message) { (valid ? checks : failures).add(message); }
    private void clean() {
        owned.forEach(ItemEntity::discard); owned.clear();
        if (output != null) output.clearContent(); output = null;
        saved.forEach((pos, state) -> level.setBlock(pos, state, 3)); saved.clear();
    }
    private void finish(Throwable failure) {
        if (done) return; done = true;
        if (failure != null) failures.add(failure.toString());
        if (level != null) { clean(); if (!forced) level.setChunkForced(2, 0, false); }
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures)) + "\n");
        } catch (Exception error) { throw new RuntimeException(error); }
    }
}
