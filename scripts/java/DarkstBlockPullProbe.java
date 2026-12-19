package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Real block/BE/tick handoffs, failed-write rollback, projectile integration and sampled radial law. */
public final class DarkstBlockPullProbe implements ModInitializer {
    public static BlockPos failWrite;
    private static final BlockPos CASE = new BlockPos(8, 280, 8);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private ServerLevel level;
    private boolean forced, done;
    private int age;
    private Set<UUID> initialItems;
    private net.minecraft.world.entity.monster.Ghast ghast;
    private long samplerNanos;
    private int selected;

    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level=server.overworld(); forced=level.getForceLoadedChunks().contains(0L);
            level.setChunkForced(0,0,true);level.getChunk(0,0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if(done || ++age<40)return;
            try {
                if(age==40) {
                    initialItems=new HashSet<>();level.getEntitiesOfClass(ItemEntity.class,new AABB(CASE).inflate(6)).forEach(e->initialItems.add(e.getUUID()));
                    run(); sampler(); integration();
                }
                if(age==41) {
                    check(level.getBlockState(CASE).isAir() && level.getBlockState(CASE.west()).is(Blocks.STONE),"actual Hole.tick attracts the core block through END_LEVEL_TICK");
                    check(level.getEntitiesOfClass(ItemEntity.class,new AABB(CASE).inflate(6)).stream().allMatch(e->initialItems.contains(e.getUUID())),"no unexpected native break/container drops");
                    finish("");
                }
            } catch(Throwable error) {error.printStackTrace();finish(error.toString());}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {if(!done)finish("early stop");});
    }
    private void run() {
        for(Direction direction:Direction.values())for(var block:List.of(Blocks.STONE,Blocks.OBSIDIAN,Blocks.BARREL,Blocks.CHEST,Blocks.SHULKER_BOX,Blocks.FURNACE,Blocks.HOPPER,Content.LINKED_BARREL)) {
            clear(); put(CASE,block.defaultBlockState());BlockPos target=CASE.relative(direction);remember(target);
            var before=level.getBlockEntity(CASE);
            if(before instanceof Container container) {
                ItemStack cargo=new ItemStack(Items.DIAMOND,13);cargo.set(DataComponents.CUSTOM_NAME,Component.literal("relocation cargo"));container.setItem(0,cargo);
            }
            level.scheduleTick(CASE,block,100);
            boolean moved=SafeBlockRelocation.move(level,CASE,direction);
            check(moved && level.getBlockState(CASE).isAir() && level.getBlockState(target).is(block),"one-cell native relocation "+block+" "+direction);
            if(before instanceof Container) {
                var after=(Container)level.getBlockEntity(target);
                check(after!=null && after.getItem(0).is(Items.DIAMOND) && after.getItem(0).getCount()==13
                        && after.getItem(0).getHoverName().getString().equals("relocation cargo"),"inventory/components preserved "+block+" "+direction);
            }
            check(PistonBlockEntities.pendingTicks(level,CASE).isEmpty() && PistonBlockEntities.pendingTicks(level,target).stream().anyMatch(t->t.type()==block),"scheduled tick transferred once "+block+" "+direction);
        }
        for(var block:List.of(Blocks.BEDROCK,Blocks.BARRIER,Blocks.END_PORTAL_FRAME)) {
            clear();put(CASE,block.defaultBlockState());remember(CASE.east());
            check(!SafeBlockRelocation.move(level,CASE,Direction.EAST)&&level.getBlockState(CASE).is(block),"unbreakable stays "+block);
        }
        for(var block:List.of(Blocks.STONE,Blocks.WATER,Blocks.LAVA,Blocks.TALL_GRASS)) {
            clear();put(CASE,Blocks.BARREL.defaultBlockState());put(CASE.east(),block.defaultBlockState());
            ((Container)level.getBlockEntity(CASE)).setItem(0,new ItemStack(Items.DIAMOND,13));
            check(!SafeBlockRelocation.move(level,CASE,Direction.EAST)&&((Container)level.getBlockEntity(CASE)).getItem(0).getCount()==13
                    && level.getBlockState(CASE.east()).is(block),"occupied destination is never replaced "+block);
        }
        for(var block:List.of(Blocks.BARREL,Blocks.CHEST,Blocks.SHULKER_BOX,Blocks.HOPPER,Content.LINKED_BARREL))for(boolean destination:new boolean[]{false,true}) {
            clear();put(CASE,block.defaultBlockState());remember(CASE.east());
            ((Container)level.getBlockEntity(CASE)).setItem(0,new ItemStack(Items.DIAMOND,13));
            failWrite=destination?CASE.east():CASE;
            check(!SafeBlockRelocation.move(level,CASE,Direction.EAST)&&level.getBlockState(CASE).is(block)
                    && level.getBlockState(CASE.east()).isAir()&&((Container)level.getBlockEntity(CASE)).getItem(0).getCount()==13,
                    "failed "+(destination?"destination":"source")+" write restores exactly one filled "+block);
        }
        clear();put(CASE,Blocks.STONE.defaultBlockState());put(CASE.above(),Blocks.TORCH.defaultBlockState());remember(CASE.east());
        check(!SafeBlockRelocation.move(level,CASE,Direction.EAST)&&level.getBlockState(CASE.above()).is(Blocks.TORCH),"supporting block cannot destroy attached torch");
        clear();put(CASE,Blocks.TORCH.defaultBlockState());put(CASE.below(),Blocks.STONE.defaultBlockState());remember(CASE.east());
        check(!SafeBlockRelocation.move(level,CASE,Direction.EAST)&&level.getBlockState(CASE).is(Blocks.TORCH),"torch cannot be moved to unsupported air");
        put(CASE.east().below(),Blocks.STONE.defaultBlockState());
        check(SafeBlockRelocation.move(level,CASE,Direction.EAST)&&level.getBlockState(CASE.east()).is(Blocks.TORCH),"supported torch can be moved without drops");
        for(boolean fail:new boolean[]{false,true}) {
            clear();put(CASE,Content.ORE.defaultBlockState());remember(CASE.east());OreOrigins.markNatural(level,CASE);
            if(fail)failWrite=CASE.east();
            boolean result=SafeBlockRelocation.move(level,CASE,Direction.EAST);
            check(result!=fail&&OreOrigins.isNatural(level,fail?CASE:CASE.east(),Content.ORE.defaultBlockState()),
                    "natural ore provenance preserved after "+(fail?"rollback":"successful move"));
        }
        clear();put(CASE,Blocks.STONE.defaultBlockState());remember(CASE.west());remember(CASE.west(2));
        var moved=new LongOpenHashSet();DarkstBlockPull.tick(level,Vec3.atCenterOf(CASE.west(3)),moved);
        DarkstBlockPull.tick(level,Vec3.atCenterOf(CASE.west(3)),moved);
        check(level.getBlockState(CASE.west()).is(Blocks.STONE)&&level.getBlockState(CASE.west(2)).isAir(),"overlapping projectiles cannot move a block twice in one tick");
        clear();BlockPos edge=null;
        search:for(int x=-24;x<=24;x++)for(int z=-24;z<=24;z++) {
            var candidate=new BlockPos(x*16+15,280,z*16+8);
            if(PistonChunkGuard.isLoaded(level,candidate)&&!PistonChunkGuard.isLoaded(level,candidate.east())
                    &&level.getBlockEntity(candidate)==null&&level.getBlockState(candidate).isAir()) {edge=candidate;break search;}
        }
        if(edge==null)throw new AssertionError("no loaded/unloaded boundary in bounded fixture search");
        put(edge,Blocks.BARREL.defaultBlockState());
        ((Container)level.getBlockEntity(edge)).setItem(0,new ItemStack(Items.DIAMOND,13));
        check(!SafeBlockRelocation.move(level,edge,Direction.EAST)&&!PistonChunkGuard.isLoaded(level,edge.east())
                &&((Container)level.getBlockEntity(edge)).getItem(0).getCount()==13,"missing destination chunk is never requested; source inventory intact");
    }
    private void sampler() {
        for(double distance:new double[]{0,1,4.999,5})check(DarkstBlockPull.chance(distance)==1,"core chance 100% at "+distance);
        check(DarkstBlockPull.chance(6)>DarkstBlockPull.chance(10)&&DarkstBlockPull.chance(10)>DarkstBlockPull.chance(20)
                &&DarkstBlockPull.chance(48)==0,"chance decreases strictly outside damage radius and ends at 48");
        var random=RandomSource.create(13822);long started=System.nanoTime();
        int[] observed=new int[4];double[] expected=new double[4];
        Vec3 centre=new Vec3(8.13,280.78,8.35);
        for(int x=-48;x<=48;x++)for(int y=-48;y<=48;y++)for(int z=-48;z<=48;z++) {
            double distance=Vec3.atCenterOf(BlockPos.containing(centre).offset(x,y,z)).distanceTo(centre);
            expected[band(distance)]+=DarkstBlockPull.chance(distance);
        }
        for(int trial=0;trial<1000;trial++) {
            var seen=new LongOpenHashSet();
            DarkstBlockPull.candidates(centre,random,pos->{selected++;if(!seen.add(pos.asLong()))throw new AssertionError("duplicate candidate");
                observed[band(Vec3.atCenterOf(pos).distanceTo(centre))]++;
                if(Vec3.atCenterOf(pos).distanceToSqr(centre)>=48*48)throw new AssertionError("outside influence");});
            if(trial==0)for(int x=4;x<=12;x++)for(int y=277;y<=284;y++)for(int z=4;z<=12;z++) {
                var pos=new BlockPos(x,y,z);
                if(Vec3.atCenterOf(pos).distanceToSqr(centre)<=25)check(seen.contains(pos.asLong()),"every core cell selected "+pos);
            }
        }
        samplerNanos=System.nanoTime()-started;
        for(int band=0;band<4;band++)check(Math.abs(observed[band]/1000.0-expected[band])<Math.max(1,expected[band]*.06),
                "sampled radial band "+band+" matches per-cell chance: expected="+expected[band]+" observed="+observed[band]/1000.0);
        check(selected<2_000_000,"outer sampling is sparse: "+selected+" candidates per 1000 ticks, not full 97-cubes");
    }
    private static int band(double distance){return distance<=5?0:distance<=8?1:distance<=16?2:3;}
    private void integration() {
        clear();put(CASE,Blocks.STONE.defaultBlockState());remember(CASE.west());
        ghast=EntityTypes.GHAST.create(level,EntitySpawnReason.COMMAND);ghast.setNoAi(true);ghast.setPos(Vec3.atCenterOf(CASE.west(3)));level.addFreshEntity(ghast);
        DarkstBlackHoles.fire(ghast,ghast.position(),new Vec3(0,0,1));
    }
    private void remember(BlockPos pos) {if(!originals.containsKey(pos)){if(level.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture "+pos);originals.put(pos,level.getBlockState(pos));}}
    private void put(BlockPos pos,BlockState state) {remember(pos);level.setBlock(pos,state,2|16);}
    private void clear() {for(var pos:originals.keySet()){if(level.getBlockEntity(pos)instanceof Container c)c.clearContent();PistonBlockEntities.clearTicks(level,pos);level.setBlock(pos,Blocks.AIR.defaultBlockState(),2|16);}}
    private void check(boolean passed,String detail){(passed?checks:failures).add(detail);}
    private void finish(String error) {
        if(done)return;done=true;failWrite=null;if(ghast!=null)ghast.discard();clear();originals.forEach((p,s)->level.setBlock(p,s,2|16));
        if(!forced&&level!=null)level.setChunkForced(0,0,false);
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                "status",error.isEmpty()&&failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures,"error",error,"sampler_candidates",selected,"sampler_ms",samplerNanos/1e6))+"\n");}
        catch(Exception failure){throw new RuntimeException(failure);}
    }
}
