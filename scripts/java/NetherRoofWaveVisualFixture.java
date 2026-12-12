package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/** Bounded real-client observation of one naturally generated moving roof column. */
public final class NetherRoofWaveVisualFixture implements ModInitializer {
    private static final String PLAYER = "GV2RenderTest";
    private final Path work = Path.of(System.getProperty("gv2.roofWaveWork"));
    private ServerPlayer player;
    private ServerLevel nether, oldLevel;
    private Vec3 oldPosition;
    private GameType oldMode;
    private float oldYaw, oldPitch;
    private boolean oldFlying, oldMayFly, ready, cleaned;
    private BlockPos hole, sample;
    private int initialTop, chosenTop, age, stage;
    private long watchStarted;
    private double initialPlayerY;
    private double finalPlayerY;
    private long idleStarted;
    private int[] idleTops;
    private boolean oldMobSpawning;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup(server));
    }

    private void tick(MinecraftServer server) {
        if (cleaned) return;
        try {
            if (++age > 2400) throw new AssertionError("roof wave visual timeout at stage " + stage);
            if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER);
            if (player == null || !player.connection.hasClientLoaded()) return;
            if (!ready) { setup(server); return; }
            String command = read("command.txt");
            if (stage == 1 && !Files.exists(work.resolve("before-top.txt"))) {
                initialTop = surface(nether, sample.getX(), sample.getZ());
                write("phase.json", Map.of("phase", "ready", "x", sample.getX(), "z", sample.getZ(), "initial", initialTop));
            } else if (stage == 1 && command.equals("initial-captured")) {
                int capturedTop = Integer.parseInt(read("before-top.txt"));
                if (surface(nether, sample.getX(), sample.getZ()) != capturedTop) {
                    Files.deleteIfExists(work.resolve("before-top.txt"));
                    Files.deleteIfExists(work.resolve("before-player-y.txt"));
                    initialTop = surface(nether, sample.getX(), sample.getZ());
                    write("phase.json", Map.of("phase", "ready", "x", sample.getX(), "z", sample.getZ(), "initial", initialTop));
                    return;
                }
                initialTop = capturedTop;
                initialPlayerY = Double.parseDouble(read("before-player-y.txt"));
                stage = 2;
                watchStarted = server.overworld().getGameTime();
                write("phase.json", Map.of("phase", "watch", "x", sample.getX(), "z", sample.getZ(), "initial", initialTop));
            } else if (stage == 2) {
                if (server.overworld().getGameTime() - watchStarted > 1200)
                    throw new AssertionError("no upward roof movement within 1200 world ticks: playerY="
                            +player.getY()+", top="+surface(nether,sample.getX(),sample.getZ())+", initial="+initialTop
                            +", target="+NetherRoofTerrainRules.dynamicSurfaceY(nether.getSeed(),sample.getX(),sample.getZ(),
                                server.overworld().getGameTime()/5,nether.getMaxY(),
                                NetherRoofTerrainRules.surfaceY(nether.getSeed(),sample.getX(),sample.getZ(),nether.getMaxY())));
                int top = surface(nether, sample.getX(), sample.getZ());
                if(top<initialTop){
                    // A coherent wave may fall before its next rise. Capture
                    // that actual lower surface as the baseline, without
                    // changing the clock, terrain or player's movement.
                    Files.deleteIfExists(work.resolve("before-top.txt"));
                    Files.deleteIfExists(work.resolve("before-player-y.txt"));
                    initialTop=top;stage=1;
                    write("phase.json",Map.of("phase","ready","x",sample.getX(),"z",sample.getZ(),"initial",top));
                    return;
                }
                if (top > initialTop) {
                    chosenTop = top;
                    stage = 3;
                    write("phase.json", Map.of("phase", "moved", "x", sample.getX(), "z", sample.getZ(),
                            "initial", initialTop, "final", top, "serverY", player.getY(), "initialPlayerY", initialPlayerY,
                            "safe", player.getY() >= top + 1.0));
                }
            } else if (stage == 3) {
                int top = surface(nether, sample.getX(), sample.getZ());
                if (top > chosenTop) {
                    chosenTop = top;
                    write("phase.json", Map.of("phase", "moved", "x", sample.getX(), "z", sample.getZ(),
                            "initial", initialTop, "final", top, "serverY", player.getY(), "initialPlayerY", initialPlayerY,
                            "safe", player.getY() >= top + 1.0));
                }
                if (!command.equals("final-captured")) return;
                require(chosenTop > initialTop, "server owned bedrock column moved upward");
                require(player.level() == nether && player.getY() >= chosenTop + 1.0,
                        "player stayed above the moving bedrock surface");
                require(player.getY() > initialPlayerY + .5, "server entity was lifted with the rising roof");
                finalPlayerY = player.getY();
                player.teleportTo(nether,sample.getX()+.5,80,sample.getZ()+.5,Set.of(),0,0,false);
                player.getAbilities().flying=true;player.onUpdateAbilities();
                idleTops = roofTops();idleStarted=server.overworld().getGameTime();stage=4;
            } else if(stage==4) {
                require(nether.players().stream().noneMatch(p->!p.isSpectator()
                                && Math.max(p.getY(),p.getRootVehicle().getY())>=128),
                        "no player remains on the roof during the idle check");
                require(java.util.Arrays.equals(idleTops,roofTops()),
                        "loaded roof stays unchanged while its player is below bedrock");
                if(server.overworld().getGameTime()-idleStarted<25)return;
                cleanup(server);
                write("server-result.json", Map.of("passed", true, "dimension", "nether",
                        "x", sample.getX(), "z", sample.getZ(), "initialTop", initialTop,
                        "finalTop", chosenTop, "playerY", finalPlayerY, "ticks", age,
                        "idleBelowRoofTicks",25));
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            try { cleanup(server); write("server-result.json", Map.of("passed", false, "error", failure.toString())); }
            catch (Exception ignored) {}
        }
    }

    private void setup(MinecraftServer server) throws Exception {
        nether = server.getLevel(Level.NETHER);
        hole = NetherRoofHoles.candidate(nether, 0, 0);
        nether.getChunk(hole.getX() >> 4, hole.getZ() >> 4);
        if (!NetherRoofHoles.isHole(nether, hole.getX(), hole.getZ()))
            throw new AssertionError("fixture candidate is not a generated Nether roof shaft");
        // A single previously observed chunk can be resting at the crest of
        // its coherent wave. Search one bounded 3x3 neighborhood instead.
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)
            nether.getChunk((hole.getX()>>4)+dx,(hole.getZ()>>4)+dz);
        sample = chooseColumn(nether, hole);
        initialTop = surface(nether, sample.getX(), sample.getZ());
        oldLevel = player.level(); oldPosition = player.position(); oldMode = player.gameMode.getGameModeForPlayer();
        oldYaw = player.getYRot(); oldPitch = player.getXRot();
        oldFlying = player.getAbilities().flying; oldMayFly = player.getAbilities().mayfly;
        oldMobSpawning = nether.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS);
        nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, false, server);
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = false; player.getAbilities().mayfly = true; player.onUpdateAbilities();
        // Make a genuine segment through the naturally generated shaft so the normal roof trip is retained.
        player.teleportTo(nether, hole.getX() + .5, 127.5, hole.getZ() + .5, Set.of(), 0, 0, false);
        player.setPos(hole.getX() + .5, 127.5, hole.getZ() + .5);
        NetherRoofAccess.allow(player);
        player.setPos(hole.getX() + .5, 128.1, hole.getZ() + .5);
        if (!NetherRoofAccess.allow(player)) throw new AssertionError("natural shaft crossing did not grant roof trip");
        player.teleportTo(nether, sample.getX() + .5, initialTop + 1.01, sample.getZ() + .5, Set.of(), 0, 0, false);
        player.setDeltaMovement(Vec3.ZERO);
        stage = 1; ready = true;
        write("phase.json", Map.of("phase", "ready", "x", sample.getX(), "z", sample.getZ(), "initial", initialTop));
    }

    private BlockPos chooseColumn(ServerLevel level, BlockPos near) {
        long seed = level.getSeed(), phase = level.getServer().overworld().getGameTime() / 5L;
        int surfaces=0,owned=0;var details=new java.util.ArrayList<String>();
        for (int radius = 0; radius <= 24; radius++) for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                int x = near.getX() + dx, z = near.getZ() + dz;
                if (!level.hasChunkAt(new BlockPos(x, 128, z)) || NetherRoofTerrainRules.isSpikeColumn(seed, x, z, level.getMaxY())) continue;
                int top = surface(level, x, z);
                if (top < 128) continue;
                surfaces++;
                var chunk=level.getChunk(x>>4,z>>4);
                int ownedTop=NetherRoofDynamicTerrain.ownedTop(chunk,x,z);
                if(details.size()<3)details.add(x+","+z+":top="+top+",owner="+ownedTop);
                if(ownedTop!=top) continue;
                owned++;
                int forecastLow=top;
                for (int ahead = 1; ahead <= 240; ahead++) {
                    int target = NetherRoofTerrainRules.dynamicSurfaceY(seed, x, z, phase + ahead,
                            level.getMaxY(), NetherRoofTerrainRules.surfaceY(seed, x, z, level.getMaxY()));
                    if (target > forecastLow) return new BlockPos(x, top, z);
                    forecastLow=Math.min(forecastLow,target);
                }
            }
        throw new AssertionError("no nearby non-spike surface changes in the bounded phase window: surfaces="+surfaces+", owned="+owned+", samples="+details);
    }

    private static int surface(ServerLevel level, int x, int z) {
        for (int y = level.getMaxY() - 1; y >= 128; y--)
            if (level.getBlockState(new BlockPos(x, y, z)).is(Blocks.BEDROCK)) return y;
        return -1;
    }

    private int[] roofTops() {
        int[] tops=new int[256];int minX=sample.getX()&~15,minZ=sample.getZ()&~15;
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)tops[x*16+z]=surface(nether,minX+x,minZ+z);
        return tops;
    }

    private String read(String name) { try { return Files.readString(work.resolve(name)).trim(); } catch (Exception ignored) { return ""; } }
    private void write(String name, Object data) throws Exception {
        Files.writeString(work.resolve(name), new GsonBuilder().setPrettyPrinting().create().toJson(data));
    }
    private void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }

    private void cleanup(MinecraftServer server) {
        if (cleaned || player == null || oldLevel == null) return;
        cleaned = true;
        try {
            if (nether != null) nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, oldMobSpawning, server);
            player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z, Set.of(), oldYaw, oldPitch, false);
            player.setGameMode(oldMode); player.getAbilities().flying = oldFlying;
            player.getAbilities().mayfly = oldMayFly; player.onUpdateAbilities();
        } catch (Throwable failure) { failure.printStackTrace(); }
    }
}
