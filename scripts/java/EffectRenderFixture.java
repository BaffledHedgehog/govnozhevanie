package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Real framebuffer stages for near/far laser edges and native/custom creeper day/night lighting. */
public final class EffectRenderFixture implements ModInitializer {
    private static final String[] STAGES = {"far", "red-close", "cyan-close", "yellow-close", "blue-close", "orange-close", "occluded", "day", "night"};
    private static final double[] HEIGHTS = {205.1,204.3,203.5,202.7,201.9};
    private final Path work = Path.of(System.getProperty("gv2.effectWork"));
    private final long started = System.currentTimeMillis();
    private final List<WorldBeam> beams = new ArrayList<>();
    private final List<Entity> mobs = new ArrayList<>();
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private ServerPlayer player;
    private net.minecraft.server.level.ServerLevel level;
    private int stage = -1, age;
    private long stageAt, oldTime;
    private boolean done;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done) return;
            try {
                if (++age > 1800) throw new AssertionError("effect render timeout");
                level = server.overworld();
                if (player == null) {
                    player = server.getPlayerList().getPlayerByName("GV2FxRender");
                    if (player == null) return;
                    ((xyz.nikitacartes.easyauth.interfaces.PlayerAuth)player).easyAuth$setAuthenticated(true);
                    oldTime = level.getOverworldClockTime(); time(6000);
                    player.setGameMode(GameType.CREATIVE); player.getAbilities().flying = true; player.onUpdateAbilities();
                    for (int x = 3; x <= 13; x++) for (int z = 4; z <= 14; z++) place(new BlockPos(x,200,z),Blocks.STONE.defaultBlockState());
                    camera(203.5, .5);
                }
                Path ready = work.resolve("effect-client-ready");
                if (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis() < started || !player.connection.hasClientLoaded()) return;
                if (stage < 0) {
                    if (Boolean.getBoolean("gv2.effectMobsOnly")) { stage=6; next(); }
                    else {
                    String[] models = {"laser_link_red","miner_laser","laser_link_yellow","explosion_laser","explosion_laser"};
                    int[] colors = {0xff231e,0x0fe1ff,0xffeb24,0x1b3e68,0xff8a20};
                    for (int i=0;i<models.length;i++) { var beam=new WorldBeam(player,Govnoshevanie2.id(models[i]));beam.style(.34f,colors[i]);beams.add(beam); }
                    next();
                    }
                }
                for (int i=0;i<beams.size();i++) beams.get(i).update(new Vec3(-4,HEIGHTS[i],8.5),new Vec3(20,HEIGHTS[i],8.5));
                Path captured = work.resolve("effect-captured-"+stage);
                if (Files.exists(captured) && Files.getLastModifiedTime(captured).toMillis() >= stageAt) {
                    if (stage == STAGES.length-1) { done=true; cleanup(); return; }
                    next();
                }
            } catch (Throwable failure) {
                failure.printStackTrace(); done=true;
                try { Files.writeString(work.resolve("effect-server-error"),failure.toString()); } catch(Exception ignored) {}
                cleanup();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }
    private void next() throws Exception {
        stage++;
        if (stage==0 || stage==6) camera(203.5,.5);
        else if (stage<=5) camera(HEIGHTS[stage-1],8.35);
        if (stage==6) for(int y=201;y<=205;y++) place(new BlockPos(8,y,8),Blocks.STONE.defaultBlockState());
        if (stage==7) {
            beams.forEach(WorldBeam::close);beams.clear();
            if (!Boolean.getBoolean("gv2.effectMobsOnly"))
                for(int y=201;y<=205;y++) level.setBlock(new BlockPos(8,y,8),Blocks.AIR.defaultBlockState(),3);
            var ordinary=EntityTypes.CREEPER.create(level,EntitySpawnReason.COMMAND);
            ordinary.setPos(6.5,201,12.5);ordinary.setNoAi(true);ordinary.setYRot(180);ordinary.yBodyRot=180;ordinary.yHeadRot=180;
            mobs.add(ordinary);level.addFreshEntity(ordinary);
            var special=EntityTypes.CREEPER.create(level,EntitySpawnReason.COMMAND);
            var tag=new CompoundTag();ResonantCreeper.prepareSummon(tag);
            special.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));
            special.setPos(10.5,201,12.5);special.setNoAi(true);special.setYRot(180);special.yBodyRot=180;special.yHeadRot=180;
            mobs.add(special);level.addFreshEntity(special);
            ResonantCreeper.prepareTracking(special);
            if (!ResonantCreeper.isResonant(special)
                    || !(eu.pb4.polymer.core.api.entity.PolymerEntity.get(special) instanceof ResonantCreeperPresentation))
                throw new AssertionError("custom creeper presentation absent");
            player.teleportTo(level,8.5,201,6.5,java.util.Set.of(),0,0,false);
        }
        if(stage==8)time(18000);
        stageAt=System.currentTimeMillis();
        Files.writeString(work.resolve("effect-stage.json"),new Gson().toJson(Map.of("stage",stage,"label",STAGES[stage])));
    }
    private void time(long value) { level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "time set "+value); }
    private void camera(double eyeY,double z) { player.teleportTo(level,8.5,eyeY-player.getEyeHeight(),z,java.util.Set.of(),0,0,false); }
    private void place(BlockPos at,BlockState value) {
        if(level.getBlockEntity(at)!=null)throw new AssertionError("occupied fixture block entity");
        blocks.putIfAbsent(at,level.getBlockState(at));level.setBlock(at,value,3);
    }
    private void cleanup() {
        beams.forEach(WorldBeam::close);beams.clear();mobs.forEach(Entity::discard);mobs.clear();
        if(level!=null){blocks.forEach((at,value)->level.setBlock(at,value,3));blocks.clear();time(oldTime);}
    }
}
