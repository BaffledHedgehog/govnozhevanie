package dev.govnoshevanie2;

import com.google.gson.Gson;
import dev.vox.lss.networking.server.LSSServerNetworking;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Reversible distant wall proving the native LSS client consumes asynchronous columns. */
public final class LssAsyncVisualFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.lssClientWork"));
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final Map<Long, Boolean> forced = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel world, oldWorld;
    private ServerPlayer player;
    private Vec3 oldPosition;
    private GameType oldMode;
    private float oldYaw, oldPitch;
    private boolean oldGravity, oldInvulnerable, installed, cleaned;
    private int age;
    private String phase="";
    private long oldTime;
    private boolean repainted;
    private long consumedBeforeRepaint,dirtyBeforeRepaint;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> { server=s; world=s.getLevel(Level.OVERWORLD); oldTime=world.getDefaultClockTime(); });
        ServerTickEvents.END_SERVER_TICK.register(s -> { if(s==server) tick(); });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if(s==server) cleanup(false, "server stopping"); });
    }

    private void tick() {
        if(cleaned) return;
        try {
            if(++age > 3000) throw new IllegalStateException("LSS async visual fixture timed out");
            if(Files.exists(WORK.resolve("finish"))) { cleanup(true, null); return; }
            if(player==null) {
                player=server.getPlayerList().getPlayerByName("GV2LssAsync");
                if(player==null) return;
                oldWorld=(ServerLevel)player.level(); oldPosition=player.position();
                oldMode=player.gameMode.getGameModeForPlayer(); oldYaw=player.getYRot(); oldPitch=player.getXRot();
                oldGravity=player.isNoGravity(); oldInvulnerable=player.isPermanentlyInvulnerable();
                install();
                player.setGameMode(GameType.SPECTATOR); player.setNoGravity(true); player.setPermanentlyInvulnerable(true);
                player.teleportTo(world,.5,303,128.5,Set.of(),0,0,false);
                publish("waiting_for_lss");
            }
            var service=LSSServerNetworking.getRequestService();
            var stats=service==null?null:LssAsyncColumns.statistics(service.getOffThreadProcessor());
            if(!repainted && stats!=null && stats.completed()>=4 && stats.consumed()>=4 && !stats.failed()) publish("ready");
            String command=Files.exists(WORK.resolve("command.txt"))?Files.readString(WORK.resolve("command.txt")).trim():"";
            if(command.equals("repaint")&&!repainted&&stats!=null){
                consumedBeforeRepaint=stats.consumed();dirtyBeforeRepaint=LssLiveUpdates.notifications();
                repaint();repainted=true;publish("updating");
            }
            if(repainted&&stats!=null&&stats.consumed()>=consumedBeforeRepaint+3&&!stats.failed())publish("updated");
            if(command.equals("complete"))cleanup(repainted&&phase.equals("updated")&&stats!=null&&!stats.failed(), null);
        } catch(Throwable failure) {
            try { Files.writeString(WORK.resolve("error.txt"),failure.toString()); } catch(Exception ignored) {}
            cleanup(false,failure.toString());
        }
    }

    private void repaint(){
        // Same coordinates and same client cache: this must update OLD LOD columns, not discover new chunks.
        for(int x=-16;x<=31;x++)for(int y=300;y<=312;y++)for(int z=252;z<=255;z++){
            var state=Blocks.CONCRETE.pick((((x+16)/8)&1)==0?net.minecraft.world.item.DyeColor.YELLOW:net.minecraft.world.item.DyeColor.BLUE).defaultBlockState();
            world.setBlock(new BlockPos(x,y,z),state,Block.UPDATE_CLIENTS);
        }
    }

    private void install() {
        installed=true;
        world.clockManager().setTotalTicks(world.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK)
                .getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),6000);
        // Explicitly load and hold only the six requested chunks.
        for(int x=-1;x<=1;x++) for(int z=15;z<=16;z++) {
            long key=new net.minecraft.world.level.ChunkPos(x,z).pack();
            forced.put(key,world.getForceLoadedChunks().contains(key));
            world.setChunkForced(x,z,true);
            world.getChunk(x,z);
        }
        var white=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("white_concrete")).defaultBlockState();
        var red=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_concrete")).defaultBlockState();
        for(int x=-16;x<=31;x++) for(int y=300;y<=312;y++) for(int z=252;z<=255;z++) {
            BlockState state=(((x+16)/8)&1)==0?white:red;
            BlockPos pos=new BlockPos(x,y,z);
            if(world.getBlockEntity(pos)!=null) throw new IllegalStateException("unexpected block entity in fixture area: "+pos);
            originals.putIfAbsent(pos.immutable(),world.getBlockState(pos));
            world.setBlock(pos,state,Block.UPDATE_CLIENTS);
        }
    }

    private void publish(String next) throws Exception {
        if(phase.equals(next))return;
        phase=next;
        Path tmp=WORK.resolve("phase.json.tmp");
        Files.writeString(tmp,new Gson().toJson(Map.of("phase",phase)));
        Files.move(tmp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);
    }

    private void cleanup(boolean passed,String error) {
        if(cleaned || server==null) return;
        cleaned=true;
        Throwable restoreError=null;
        try {
            if(installed) {
                for(long key:forced.keySet()) { var cp=net.minecraft.world.level.ChunkPos.unpack(key); world.setChunkForced(cp.x(),cp.z(),true); }
                for(var entry:originals.entrySet()) world.setBlock(entry.getKey(),entry.getValue(),Block.UPDATE_CLIENTS);
                for(var entry:originals.entrySet()) if(!world.getBlockState(entry.getKey()).equals(entry.getValue()))
                    throw new IllegalStateException("block restore failed at "+entry.getKey());
                for(var entry:forced.entrySet()) { var cp=net.minecraft.world.level.ChunkPos.unpack(entry.getKey()); world.setChunkForced(cp.x(),cp.z(),entry.getValue()); }
            }
            restorePlayer();
            world.clockManager().setTotalTicks(world.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK)
                    .getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),oldTime);
        } catch(Throwable failure) { restoreError=failure; passed=false; }
        var service=LSSServerNetworking.getRequestService();
        var stats=service==null?null:LssAsyncColumns.statistics(service.getOffThreadProcessor());
        var result=new LinkedHashMap<String,Object>(); result.put("passed",passed&&restoreError==null);
        result.put("blocks_restored",originals.size()); result.put("forced_chunks_restored",restoreError==null);
        result.put("player_restored",oldPosition==null||restoreError==null); result.put("statistics",stats);
        result.put("repainted_existing_columns",repainted);result.put("consumed_before_repaint",consumedBeforeRepaint);
        result.put("live_dirty_notifications",LssLiveUpdates.notifications()-dirtyBeforeRepaint);
        result.put("dirty_broadcast_interval_ticks",service==null?-1:service.settingsConfig().dirtyBroadcastIntervalTicks());
        if(error!=null) result.put("error",error); if(restoreError!=null) result.put("restore_error",restoreError.toString());
        try { Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(result)); }
        catch(Exception failure) { System.err.println("[lss-async-visual] result write failed: "+failure); }
    }

    private void restorePlayer() {
        if(player==null||oldPosition==null) return;
        player.setGameMode(oldMode); player.setNoGravity(oldGravity); player.setPermanentlyInvulnerable(oldInvulnerable);
        player.teleportTo(oldWorld,oldPosition.x,oldPosition.y,oldPosition.z,Set.of(),oldYaw,oldPitch,false);
    }
}
