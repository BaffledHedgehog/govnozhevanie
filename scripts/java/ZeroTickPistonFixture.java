package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.*;
import java.nio.file.*;
import java.util.*;

/** Same-tick native extension/retraction, plus an ordinary sticky pull control. */
public final class ZeroTickPistonFixture implements ModInitializer {
    public static final BlockPos PISTON = new BlockPos(8,270,24);
    private static final BlockPos SOURCE = PISTON.east(), DEST = SOURCE.east(), POWER = PISTON.north();
    private static final Path WORK = Path.of(System.getProperty("gv2.zeroTickWork"));
    private static ZeroTickPistonFixture instance;
    private final Map<BlockPos,BlockState> saved = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final Block[] cases = {Blocks.STONE,Blocks.LODESTONE,Content.STEEL_BLOCK,Blocks.FURNACE,Blocks.LODESTONE};
    private ServerLevel level, oldLevel;
    private ServerPlayer player;
    private net.minecraft.world.phys.Vec3 oldPos;
    private float oldYaw,oldPitch;
    private GameType oldMode;
    private boolean forced,ready,done;
    private int age,warmup,caseIndex,stage;
    private long extended=-1,retracted=-1;

    @Override public void onInitialize() {
        instance=this;
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done) finish(new IllegalStateException("early stop")); });
    }
    public static void event(Level world,BlockPos pos,int type,boolean succeeded) {
        var fixture=instance;
        if(fixture==null || !fixture.ready || fixture.done || world!=fixture.level || !pos.equals(PISTON) || !succeeded)return;
        if(type==0) {
            fixture.extended=world.getGameTime();
            // Removing power during this event queues vanilla's type-2 zero-tick drop
            // in the same runBlockEvents loop, just like a zero-tick redstone circuit.
            if(fixture.caseIndex<4) fixture.level.setBlock(POWER,Blocks.AIR.defaultBlockState(),3);
        } else if(type==1 || type==2) fixture.retracted=world.getGameTime();
    }
    private void tick(MinecraftServer server) {
        if(done)return;
        try {
            if(++age>2400)throw new IllegalStateException("fixture timeout");
            if(player==null) {
                player=server.getPlayerList().getPlayerByName("GV2RenderTest"); if(player==null)return;
                level=player.level(); oldLevel=level; oldPos=player.position(); oldYaw=player.getYRot(); oldPitch=player.getXRot(); oldMode=player.gameMode.getGameModeForPlayer();
                if(level!=server.overworld())throw new IllegalStateException("expected overworld test player");
                long chunk=ChunkPos.pack(0,1); forced=!level.getForceLoadedChunks().contains(chunk);
                if(forced)level.setChunkForced(0,1,true);
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(level,9.5,272,18.5,Set.of(),0,20,false);
            }
            if(!ready) {
                if(++warmup<100 || level.getChunkSource().getChunkNow(0,1)==null)return;
                for(var pos:List.of(PISTON,SOURCE,DEST,POWER,PISTON.below(),DEST.east())) {
                    var state=level.getBlockState(pos);
                    if(!state.isAir() || level.getBlockEntity(pos)!=null)throw new IllegalStateException("occupied fixture: "+pos);
                    saved.put(pos,state);
                }
                ready=true; setup(); return;
            }
            if(stage==0 && ++warmup>=30) {level.setBlock(POWER,Blocks.REDSTONE_BLOCK.defaultBlockState(),3);stage=1;warmup=0;}
            else if(stage==1) {
                warmup++;
                if(caseIndex==4 && warmup==12)level.setBlock(POWER,Blocks.AIR.defaultBlockState(),3);
                if(warmup>=35) {
                    if(extended<0 || retracted<0)throw new IllegalStateException("missing native events in case "+caseIndex);
                    if(caseIndex<4 && extended!=retracted)throw new IllegalStateException("pulse was not zero-tick");
                    var target=caseIndex<4?DEST:SOURCE;
                    if(!level.getBlockState(target).is(cases[caseIndex]))throw new IllegalStateException("wrong final server block "+caseIndex);
                    if(caseIndex==3) {
                        if(!(level.getBlockEntity(DEST) instanceof FurnaceBlockEntity furnace) || furnace.getItem(0).getCount()!=17 || furnace.getItem(2).getCount()!=3)
                            throw new IllegalStateException("furnace contents changed");
                        checks.add("zero-tick furnace preserves both inventory stacks");
                    }
                    checks.add((caseIndex<4?"same-tick extension/drop: ":"ordinary sticky push/pull: ")+cases[caseIndex]);
                    phase("settled"); stage=2;
                }
            } else if(stage==2 && Files.exists(WORK.resolve("next.txt"))) {
                Files.delete(WORK.resolve("next.txt"));
                if(++caseIndex==cases.length){finish(null);return;}
                setup();
            }
        }catch(Throwable failure){finish(failure);}
    }
    private void setup() throws Exception {
        for(var pos:saved.keySet()) {level.removeBlockEntity(pos);level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);}
        level.setBlock(PISTON.below(),Blocks.STONE.defaultBlockState(),3);
        level.setBlock(PISTON,Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING,Direction.EAST),3);
        level.setBlock(SOURCE,cases[caseIndex].defaultBlockState(),3);
        if(caseIndex==3 && level.getBlockEntity(SOURCE) instanceof FurnaceBlockEntity furnace) {
            furnace.setItem(0,new ItemStack(Items.RAW_IRON,17));furnace.setItem(2,new ItemStack(Items.COPPER_INGOT,3));
        }
        extended=-1;retracted=-1;warmup=0;stage=0;phase("active");
    }
    private void phase(String phase) throws Exception {
        var json=new JsonObject();json.addProperty("phase",phase);json.addProperty("case",caseIndex);
        json.addProperty("zero",caseIndex<4);json.addProperty("server_block",cases[caseIndex].toString());
        json.addProperty("expected_final",eu.pb4.polymer.core.api.block.PolymerBlockUtils.getPolymerBlockState(cases[caseIndex].defaultBlockState(),null).toString());
        Files.writeString(WORK.resolve("phase.json"),json.toString());
    }
    private void finish(Throwable failure) {
        if(done)return;done=true;
        try {
            if(level!=null) {
                if(ready)level.setBlock(POWER,Blocks.AIR.defaultBlockState(),3);
                for(var entry:saved.entrySet()){level.removeBlockEntity(entry.getKey());level.setBlock(entry.getKey(),entry.getValue(),3);}
                if(player!=null && oldPos!=null) {
                    player.teleportTo(oldLevel,oldPos.x,oldPos.y,oldPos.z,Set.of(),oldYaw,oldPitch,false);player.setGameMode(oldMode);
                }
                if(forced)level.setChunkForced(0,1,false);
            }
            Files.createDirectories(WORK);
            Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",failure==null,"checks",checks,"error",failure==null?"":failure.toString(),"fixture_restored",true)));
        }catch(Exception error){throw new RuntimeException(error);}
    }
}
