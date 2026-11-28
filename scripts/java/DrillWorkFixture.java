package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Disposable native-piston and continuous-work audio fixture for a real client. */
public final class DrillWorkFixture implements ModInitializer {
    private static final BlockPos CORE=new BlockPos(-600,308,484), TARGET=CORE.offset(-2,-5,1);
    private static final BlockPos PISTON=new BlockPos(-606,311,485), SOURCE=PISTON.east(), DEST=SOURCE.east();
    private static final BlockPos POWER=PISTON.north(), HEART=new BlockPos(-603,311,486);
    private final LinkedHashMap<BlockPos,BlockState> saved=new LinkedHashMap<>();
    private final List<BlockPos> pistonCells=new ArrayList<>();
    private final List<Integer> positiveTicks=new ArrayList<>();
    private final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private final List<WarningSphere> spheres=new ArrayList<>();
    private MinecraftServer server; private ServerLevel level; private ServerPlayer player;
    private Vec3 oldPosition; private GameType oldMode; private boolean oldFlying,forcedBefore,setup,done,passed;
    private int warmup,age,ticks,workTicks,maxVoltage; private boolean sawExtension,sawRetraction;
    private MechanismMiner.State miner;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();
            long key=net.minecraft.world.level.ChunkPos.pack(-38,30);
            forcedBefore=level.getForceLoadedChunks().contains(key); if(!forcedBefore)level.setChunkForced(-38,30,true);});
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish("stopped before client completed");});
        ServerPlayConnectionEvents.DISCONNECT.register((handler,s)->{
            if(handler.player==player)s.execute(()->{if(!done)finish(passed?null:"client left early");});});
    }
    private void tick(MinecraftServer s) {
        if(done || server!=s)return;
        if(++ticks>6000){finish("timeout");return;}
        try {
            if(player==null) {
                var candidate=s.getPlayerList().getPlayerByName("GV2RenderTest");
                if(candidate==null || !candidate.isAlive())return; player=candidate;
                oldPosition=player.position();oldMode=player.gameMode.getGameModeForPlayer();oldFlying=player.getAbilities().flying;
                player.setGameMode(GameType.CREATIVE);player.getAbilities().flying=true;player.onUpdateAbilities();
                player.teleportTo(level,-600,307,480,Set.of(),0,0,false);
            }
            if(++warmup<120 || level.getChunkSource().getChunkNow(-38,30)==null)return;
            if(!setup){prepare();return;}
            age++;
            if(age<=65) pistonTick();
            if(age>=80 && age<360) {
                require(MechanismMiner.work(level,CORE,miner,List.of()),"continuous productive mining"); workTicks++;
            }
            if(age>=360 && age<=400 && (age-360)%10==0) spheres.add(new WarningSphere(level,new Vec3(-599.5,307,482.5)));
            for(var it=spheres.iterator();it.hasNext();) {var sphere=it.next();if(sphere.tick()){sphere.close();it.remove();}}
            if(age==405) {
                require(workTicks==280,"280 consecutive real work ticks");
                require(level.getBlockState(TARGET).is(Blocks.OBSIDIAN),"underwater obsidian lasts through the entire audio test");
                passed=true;System.out.println("GV2_DRILL_FIXTURE checks passed");
            }
            if(age>500)finish(passed?null:"incomplete fixture");
        }catch(Throwable e){e.printStackTrace();finish(e.toString());}
    }
    private void prepare() {
        pistonCells.addAll(List.of(PISTON,SOURCE,DEST,POWER,HEART,HEART.west(),HEART.west(2),SOURCE.below(),DEST.below(),SOURCE.below().south(),DEST.below().south()));
        for(var p:pistonCells)remember(p);
        remember(CORE);remember(TARGET);
        for(int y=1;y<=2;y++) for(var d:Direction.Plane.HORIZONTAL)remember(TARGET.above(y).relative(d));
        remember(TARGET.above());remember(TARGET.above(2));
        level.setBlock(PISTON,Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING,Direction.EAST),3);
        level.setBlock(SOURCE,Blocks.LODESTONE.defaultBlockState(),3);
        for(var p:List.of(HEART.west(),HEART.west(2),SOURCE.below(),DEST.below(),SOURCE.below().south(),DEST.below().south()))
            level.setBlock(p,Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState(),3);
        level.setBlock(HEART,Content.MECHANISM_HEART.defaultBlockState(),3);
        level.setBlock(CORE,Content.MINER_CORE.defaultBlockState(),3);
        level.setBlock(TARGET,Blocks.OBSIDIAN.defaultBlockState(),3);
        for(int y=1;y<=2;y++) for(var d:Direction.Plane.HORIZONTAL)level.setBlock(TARGET.above(y).relative(d),Blocks.GLASS.defaultBlockState(),3);
        level.setBlock(TARGET.above(),Blocks.WATER.defaultBlockState(),3);level.setBlock(TARGET.above(2),Blocks.WATER.defaultBlockState(),3);
        int cursor=(CORE.getY()-1-TARGET.getY())*49+(TARGET.getZ()-CORE.getZ()+3)*7+TARGET.getX()-CORE.getX()+3;
        miner=new MechanismMiner.State(cursor,-1,0,Optional.empty(),Optional.empty()); setup=true;
        System.out.println("GV2_DRILL_FIXTURE ready");
    }
    private void pistonTick() {
        if(age==20)level.setBlock(POWER,Blocks.REDSTONE_BLOCK.defaultBlockState(),3);
        if(age==40)level.setBlock(POWER,Blocks.AIR.defaultBlockState(),3);
        boolean moving=false;
        for(var pos:List.of(SOURCE,DEST))if(level.getBlockEntity(pos) instanceof PistonMovingBlockEntity m && m.getMovedState().is(Blocks.LODESTONE))moving=true;
        int voltage=CopperNetworks.voltage(level,HEART);maxVoltage=Math.max(maxVoltage,voltage);
        require(voltage<=25,"parallel copper contacts never double the 25-point pulse");
        if(moving) {
            if(age<40)sawExtension=true;else sawRetraction=true;
            require(voltage==0,"disconnecting and moving lodestone supplies no energy");
        }
        if(voltage>0)positiveTicks.add(age);
        if(age==60) {
            require(sawExtension && sawRetraction,"native piston extension and sticky pull both completed");
            require(level.getBlockState(SOURCE).is(Blocks.LODESTONE),"sticky piston returned lodestone to its source");
            require(maxVoltage==25 && positiveTicks.size()==10,"two connections supply exactly two five-tick 25-point pulses");
            require(positiveTicks.get(4)-positiveTicks.get(0)==4 && positiveTicks.get(9)-positiveTicks.get(5)==4,"both five-tick pulses are continuous");
            for(var p:pistonCells)level.setBlock(p,Blocks.AIR.defaultBlockState(),3);
        }
    }
    private void remember(BlockPos p) {
        if(saved.containsKey(p))return;
        if(!level.getBlockState(p).isAir() || level.getBlockEntity(p)!=null)throw new IllegalStateException("occupied fixture cell "+p);
        saved.put(p,level.getBlockState(p));
    }
    private void require(boolean ok,String label){if(!ok)throw new AssertionError(label);if(!checks.contains(label))checks.add(label);}
    private void finish(String failure) {
        if(done)return;done=true;if(failure!=null)failures.add(failure);
        if(miner!=null)miner.stopLaser();for(var sphere:spheres)sphere.close();spheres.clear();
        if(level!=null){for(var entry:saved.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);if(!forcedBefore)level.setChunkForced(-38,30,false);}
        if(player!=null && server.getPlayerList().getPlayer(player.getUUID())==player && oldPosition!=null) {
            player.teleportTo(level,oldPosition.x,oldPosition.y,oldPosition.z,Set.of(),0,0,false);player.setGameMode(oldMode);
            player.getAbilities().flying=oldFlying;player.onUpdateAbilities();
        }
        var report=new LinkedHashMap<String,Object>();report.put("status",failures.isEmpty()?"PASS":"FAIL");report.put("checks",checks);
        report.put("failures",failures);report.put("max_voltage",maxVoltage);report.put("powered_ticks",positiveTicks);report.put("work_ticks",workTicks);
        try{Files.writeString(Path.of("../.tools/drill-work-result.json"),new Gson().toJson(report));}catch(Exception e){e.printStackTrace();}
        System.out.println("GV2_DRILL_FIXTURE "+new Gson().toJson(report));
    }
}
