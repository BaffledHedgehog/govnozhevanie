package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only native mob tick regression for combat transport escape. */
public final class MobTransportProbe implements ModInitializer {
    private static final int X = 432, Y = 249, Z = 432;
    private final Path result = Path.of(System.getProperty("gv2.edgeReport"));
    private final List<Entity> entities = new ArrayList<>();
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>(), errors = new ArrayList<>();
    private final Map<Mob,net.minecraft.world.phys.Vec3> starts = new LinkedHashMap<>();
    private final List<Cow> controls = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private boolean forcedBefore, done, spawned;
    private int ticks;
    private Enderman targetedRonin, idleRonin;
    private Cow target;
    private ServerPlayer actor;
    private boolean sawRoninDash;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s; level = s.overworld();
            forcedBefore = level.getForceLoadedChunks().contains(new ChunkPos(X >> 4, Z >> 4).pack());
            if (!forcedBefore) level.setChunkForced(X >> 4, Z >> 4, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (s == server && !done) finish("FAIL", "stopped before checks"); });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        try {
            level.getChunk(X >> 4, Z >> 4);
            ticks++;
            if (!spawned && ticks < 20) return; // Wait for native entity ticking publication.
            if (!spawned) { spawnCases(); spawned = true; ticks = 0; return; }
            if(targetedRonin!=null&&!targetedRonin.isPassenger()&&Ronin.state(targetedRonin).phase==Ronin.Phase.DASH_CHARGE)sawRoninDash=true;
            if(entities.stream().anyMatch(entity->entity.tickCount<4)){
                if(ticks>80)throw new AssertionError("fixture entities never entered native ticking");return;
            }
            evaluate();
            finish("PASS", null);
        } catch (Throwable failure) {
            failure.printStackTrace(); finish("FAIL", failure.toString());
        }
    }

    private void spawnCases() {
        var profile=new GameProfile(java.util.UUID.randomUUID(),"GV2MobTransport");ProbeActors.create(level,profile).discard();
        actor=new ServerPlayer(server,level,profile,ClientInformation.createDefault());new ProbePackets(actor);
        actor.setGameMode(GameType.SPECTATOR);actor.setPos(X+8.5,Y+5,Z+8.5);
        server.getPlayerList().getPlayers().add(actor);level.addNewPlayer(actor);
        for(int x=X;x<X+16;x++)for(int z=Z;z<Z+16;z++)for(int y=Y;y<Y+5;y++){
            var pos=new BlockPos(x,y,z);originals.putIfAbsent(pos,level.getBlockState(pos));
            level.setBlock(pos,y==Y?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        }
        int i = 0;
        for (boolean boat : List.of(true, false)) {
            for (String variant : List.of("resonant", "crimson", "phaseleon", "ronin", "clone")) {
                double x = X + 2.5 + (i % 5) * 3.0, z = Z + 2.5 + (i / 5) * 5.0;
                floor(x, z);
                Entity vehicle = boat ? create(EntityTypes.OAK_BOAT, x, Y + 1, z)
                        : create(EntityTypes.FURNACE_MINECART, x, Y + 1, z);
                Mob mob = switch (variant) {
                    case "resonant" -> variant(EntityTypes.CREEPER, x, Y + 1, z, ResonantCreeper::prepareSummon,
                            ResonantCreeper::prepareTracking);
                    case "crimson" -> variant(EntityTypes.WITHER_SKELETON, x, Y + 1, z, CrimsonWitherSkeleton::prepareSummon,
                            CrimsonWitherSkeleton::prepareTracking);
                    case "phaseleon" -> variant(EntityTypes.ZOMBIE, x, Y + 1, z, PhaseleonZombie::prepareSummon,
                            PhaseleonZombie::prepareTracking);
                    case "clone" -> variant(EntityTypes.ENDERMAN, x, Y + 1, z, Ronin::prepareCloneSummon, Ronin::prepareTracking);
                    default -> variant(EntityTypes.ENDERMAN, x, Y + 1, z, Ronin::prepareSummon, Ronin::prepareTracking);
                };
                if (!mob.startRiding(vehicle)) throw new IllegalStateException("mob failed to mount " + variant + " " + boat);
                starts.put(mob,mob.position());
                if (variant.equals("ronin")) {
                    if (boat) { targetedRonin = (Enderman) mob; target = create(EntityTypes.COW, x + 1, Y + 1, z + 1); target.setNoAi(true); targetedRonin.setTarget(target); }
                    else idleRonin = (Enderman) mob;
                }
                i++;
            }
        }
        // Vanilla passengers are control cases: transport escape is variant-specific.
        double x = X + 8.5, z = Z + 7.5;
        floor(x, z);
        Entity boat = create(EntityTypes.OAK_BOAT, x, Y + 1, z);
        Cow vanilla = create(EntityTypes.COW, x, Y + 1, z);
        controls.add(vanilla);
        if (!vanilla.startRiding(boat)) throw new IllegalStateException("vanilla boat mount failed");
        Entity cart = create(EntityTypes.FURNACE_MINECART, x + 2, Y + 1, z);
        Cow cartVanilla = create(EntityTypes.COW, x + 2, Y + 1, z);
        controls.add(cartVanilla);
        if (!cartVanilla.startRiding(cart)) throw new IllegalStateException("vanilla cart mount failed");
    }

    private <T extends Mob> T variant(EntityType<T> type, double x, double y, double z,
                                      java.util.function.Consumer<CompoundTag> prepare,
                                      java.util.function.Consumer<Entity> tracking) {
        T mob = type.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) throw new IllegalStateException("missing entity " + type);
        CompoundTag tag = new CompoundTag(); prepare.accept(tag);
        mob.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        mob.setPos(x, y, z);
        if (!level.addFreshEntity(mob)) throw new IllegalStateException("could not add " + type);
        entities.add(mob); tracking.accept(mob);
        return mob;
    }

    private <T extends Entity> T create(EntityType<T> type, double x, double y, double z) {
        T entity = type.create(level, EntitySpawnReason.COMMAND);
        if (entity == null) throw new IllegalStateException("missing entity " + type);
        entity.setPos(x, y, z);
        if (!level.addFreshEntity(entity)) throw new IllegalStateException("could not add " + type);
        entities.add(entity); return entity;
    }

    private void floor(double x, double z) {
        BlockPos pos = BlockPos.containing(x, Y, z);
        originals.putIfAbsent(pos, level.getBlockState(pos));
        level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
    }

    private void evaluate() {
        for (Entity entity : entities) {
            if(entity instanceof Enderman enderman&&Ronin.isClone(enderman))
                require(!entity.isPassenger()&&entity.position().distanceToSqr(starts.get(enderman))<9,
                        "shadow clone jumps out without teleporting");
            if (entity instanceof Creeper creeper && ResonantCreeper.isResonant(creeper)
                    || entity instanceof WitherSkeleton skeleton && CrimsonWitherSkeleton.isCrimson(skeleton)
                    || entity instanceof Zombie zombie && PhaseleonZombie.isPhase(zombie)) {
                require(!entity.isPassenger(), "combat variant escaped " + entity.getType()+" ticks="+entity.tickCount+" pos="+entity.position()
                        +" motion="+entity.getDeltaMovement()+" vehicle="+entity.getVehicle());
                if(entity instanceof Zombie)require(entity.position().distanceToSqr(starts.get((Mob)entity))>1,
                        "phaseleon actually teleports out of transport");
            }
        }
        require(targetedRonin != null && !targetedRonin.isPassenger()
                        && sawRoninDash,
                "targeted Ronin dismounts and starts DASH_CHARGE");
        require(targetedRonin.position().distanceToSqr(starts.get(targetedRonin))>1,"targeted Ronin teleports before preparing its dash");
        require(idleRonin != null && !idleRonin.isPassenger() && Ronin.state(idleRonin).target == null,
                "targetless Ronin dismounts without inventing a target");
        long vanillaRiders = controls.stream().filter(Entity::isPassenger).count();
        require(vanillaRiders == 2, "vanilla controls remain mounted in boat and furnace minecart");
    }

    private void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
        checks.add(message);
    }

    private void finish(String status, String error) {
        if (done) return;
        done = true;
        if (error != null) errors.add(error);
        for (Entity entity : entities) {if(entity instanceof Enderman enderman&&Ronin.state(enderman)!=null)Ronin.state(enderman).close();entity.discard();}
        if(actor!=null){server.getPlayerList().getPlayers().remove(actor);actor.discard();}
        for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (!forcedBefore) level.setChunkForced(X >> 4, Z >> 4, false);
        try {
            var report = new LinkedHashMap<String, Object>();
            report.put("status", status); report.put("checks", checks); report.put("errors", errors);
            report.put("error",error==null?"":error);
            Files.writeString(result, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception failure) { failure.printStackTrace(); }
    }
}
