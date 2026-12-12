package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.zombie.Zombie;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import dev.govnoshevanie2.terrainprobe.mixin.NetherRoofHoleTerrainProbeAccess;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only native combat, loot, and Darkst roof-collision probe. */
public final class NetherRoofMobsProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<Entity> owned = new ArrayList<>();
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> oldBlocks = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel nether;
    private ServerPlayer actor;
    private long waitUntil;
    private boolean done;
    private Boolean oldMobDrops;
    private Vec3 lootPosition;
    private int previousBedrockDrops;
    private boolean combatPrepared;
    private boolean forced;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            try { setup(); } catch (Throwable failure) { finish(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (done || server == null || nether == null || nether.getGameTime() < waitUntil || nether.getGameTime()%20!=0) return;
            if(!combatPrepared) {
                try { setupCombat(); combatPrepared=true; } catch(Throwable failure) { finish(failure); }
                return;
            }
            try { checkActualDrop(); checkNoPlayerSpawner(); checkHoleDamage(); checkNativeSpeed(); checkDarkstShoot(); checkLongRangeSight(); checkSpawnSurfaceAndLight(); DarkstSpikeSpawnChecks.verify(nether,actor,checks::add); checkLiveSpawner(); finish(null); } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!done) finish(new AssertionError("Nether roof mobs probe stopped before completion"));
        });
    }

    private void setup() {
        nether = server.getLevel(Level.NETHER);
        if (nether == null) throw new AssertionError("Nether level is unavailable");
        oldMobDrops=nether.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.MOB_DROPS);
        nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.MOB_DROPS,true,server);
        var profile=new GameProfile(java.util.UUID.randomUUID(), "GV2RoofMobs");
        ProbeActors.create(nether,profile);
        actor = new VulnerableProbePlayer(nether, profile);
        new LoadedPackets(actor);
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        actor.setNoGravity(true);
        actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
        server.getPlayerList().getPlayers().add(actor);
        actor.setPos(1506.5, 0, 1508);
        actor.updateOptions(new net.minecraft.server.level.ClientInformation("en_us",2,net.minecraft.world.entity.player.ChatVisiblity.FULL,true,0,net.minecraft.world.entity.HumanoidArm.RIGHT,false,true,net.minecraft.server.level.ParticleStatus.ALL));
        nether.addNewPlayer(actor);

        forced=!nether.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(1500>>4,1500>>4));
        if(forced)nether.setChunkForced(1500>>4,1500>>4,true);
        drainQueuedTerrain(nether,nether.getChunk(1500>>4,1500>>4));
        waitUntil=nether.getGameTime()+21;
    }

    static void drainQueuedTerrain(ServerLevel level,LevelChunk chunk) {
        AttachmentTarget target=(AttachmentTarget)chunk;
        for(int calls=0;calls<2048&&!Boolean.TRUE.equals(
                target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4()));calls++)
            NetherRoofHoleTerrainProbeAccess.gv2$processPending(level);
        if(!Boolean.TRUE.equals(target.getAttached(NetherRoofHoleTerrainProbeAccess.gv2$getProcessedV4())))
            throw new AssertionError("queued Nether roof terrain did not finish within 2048 drain calls for "+chunk.getPos());
    }

    private void setupCombat() {
        checkPiglinCombatAndLoot();
        checkDarkstAndGhastCollision();
        var inverman = own(EntityTypes.ENDERMAN.create(nether, EntitySpawnReason.COMMAND));
        inverman.setPos(1510.5, 130, 1510.5); Inverman.markNatural(inverman); nether.addFreshEntity(inverman);
        // C2ME may defer tracking while the freshly loaded roof chunk completes.
        // This synchronous combat probe needs the same native tracking preparation now.
        Inverman.prepareTracking(inverman);
        checkInvermanCombat(inverman);
        RoofProjectileChecks.run(nether, actor, inverman, checks);
        inverman.discard();
        actor.setDeltaMovement(Vec3.ZERO);actor.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        waitUntil = nether.getGameTime() + 21;
    }

    private void checkInvermanCombat(net.minecraft.world.entity.monster.Enderman mob) {
        checkName(mob,"inverman",()->Inverman.prepareTracking(mob));
        require(mob.getMaxHealth()==80,"Inverman initializes exactly 80 health");
        // Keep this combat fixture above the newly generated low roof terrain.
        for(int x=1496;x<=1516;x++)for(int z=1500;z<=1520;z++) {
            BlockPos floor=new BlockPos(x,149,z);oldBlocks.putIfAbsent(floor,nether.getBlockState(floor));
            nether.setBlock(floor,Blocks.BEDROCK.defaultBlockState(),2);
        }
        mob.setPos(1510.5,150,1510.5);mob.setOnGround(true);
        actor.setPos(1560.5,150,1510.5);actor.setHealth(100);actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
        mob.yHeadRot=-90;mob.yBodyRot=-90;mob.setYRot(-90);
        checkInvermanSounds(mob);
        mob.setTarget(actor);
        int soundStart=((LoadedPackets)actor.connection).sent.size();
        float hp=actor.getHealth();Inverman.tick(mob);
        require(actor.getHealth()<hp,"Inverman damages a visible player fifty blocks away while facing it");
        var attackSounds=((LoadedPackets)actor.connection).sent.subList(soundStart,((LoadedPackets)actor.connection).sent.size());
        require(attackSounds.stream().anyMatch(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                        && sound.getSound().value().equals(Content.INVERMAN_TELEPORT))
                        && attackSounds.stream().noneMatch(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                        && sound.getSound().value().equals(net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT)),
                "actual ranged attacks use reversed teleport effects without a vanilla teleport overlay");
        mob.getNavigation().moveTo(1515.5,150,1510.5,1.0);
        double[] closeDistances={20,5,2,.25,0};
        for(double distance:closeDistances) {
            actor.setPos(1510.5+distance,150,1510.5);actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
            mob.yHeadRot=-90;mob.yBodyRot=-90;mob.setYRot(-90);
            hp=actor.getHealth();
            for(int i=0;i<20;i++)Inverman.tick(mob);
            require(actor.getHealth()<hp,"Inverman attacks a visible target at "+distance+" blocks");
            require(mob.getNavigation().isDone(),"Inverman stops pursuit at "+distance+" blocks");
        }
        actor.setPos(1560.5,150,1510.5);mob.yHeadRot=90;mob.yBodyRot=90;
        require(!Inverman.canAttackTarget(mob,actor),"Inverman cannot strike with its back towards the target");
        mob.setTarget(null);
        require(mob.getTarget()==actor,"Inverman retains aggro through a native target reset");
        actor.setPos(1530.5,150,1510.5);Vec3 previous=actor.position();
        for(int y=150;y<=155;y++)for(int z=1508;z<=1513;z++){
            BlockPos wall=new BlockPos(1520,y,z);oldBlocks.putIfAbsent(wall,nether.getBlockState(wall));
            nether.setBlock(wall,Blocks.OBSIDIAN.defaultBlockState(),2);
        }
        mob.getSensing().tick();
        for(int i=0;i<120&&actor.position().equals(previous);i++)Inverman.tick(mob);
        require(!actor.position().equals(previous),"blocked line of sight teleports the target after sixty combat ticks");
        actor.setPos(1510,127,1510);Inverman.tick(mob);
        require(mob.getTarget()==null,"leaving the roof releases Inverman aggro");
        for(var entry:oldBlocks.entrySet())if(entry.getKey().getY()>=128)nether.setBlock(entry.getKey(),entry.getValue(),2);
        mob.setTarget(null);
    }

    private void checkPiglinCombatAndLoot() {
        ZombifiedPiglin marked = own(EntityTypes.ZOMBIFIED_PIGLIN.create(nether, EntitySpawnReason.COMMAND));
        BedrockZombifiedPiglin.markNatural(marked);
        BedrockZombifiedPiglin.prepareTracking(marked);
        checkName(marked,"bedrock_zombified_piglin",()->BedrockZombifiedPiglin.prepareTracking(marked));
        require(marked.isInvisible() && marked.isSilent(),"bedrock piglin has an invisible Silent native body");
        var oldPosition=marked.position();marked.setPos(actor.position());
        var sounds=((LoadedPackets)actor.connection).sent;
        int beforeSound=sounds.size();
        marked.playSound(net.minecraft.sounds.SoundEvents.ZOMBIFIED_PIGLIN_AMBIENT,1,1);
        require(sounds.size()==beforeSound,"Silent piglin suppresses its vanilla sound packets");
        marked.playAmbientSound();
        require(sounds.stream().skip(beforeSound).anyMatch(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                        && sound.getSound().value().equals(Content.BEDROCK_PIGLIN_IDLE) && sound.getPitch()==1f),
                "native ambient callback sends the custom bedrock idle despite Silent");
        marked.setPos(oldPosition);
        marked.setHealth(marked.getMaxHealth());
        nether.addFreshEntity(marked);
        require(BedrockZombifiedPiglin.isBedrock(marked) && marked.getMaxHealth() == 20.0,
                "marked zombified piglin remains at vanilla 20 health");
        for (var slot : new net.minecraft.world.entity.EquipmentSlot[]{
                net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
                net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET}) {
            var armor = marked.getItemBySlot(slot);
            var equip = armor.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
            require(!armor.isEmpty() && equip != null && equip.assetId().isPresent()
                            && equip.assetId().orElseThrow().equals(
                            net.minecraft.resources.ResourceKey.create(net.minecraft.world.item.equipment.EquipmentAssets.ROOT_ID,
                                    Govnoshevanie2.id("bedrock_zombified_piglin")))
                            && marked.getDropChances().byEquipment(slot) == 0.0f,
                    "marked piglin wears nondropping bedrock armor in " + slot);
        }

        float before = marked.getHealth();
        require(marked.hurtServer(nether, nether.damageSources().generic(), 100.0f),
                "native generic damage is accepted by marked piglin");
        require(Math.abs((before - marked.getHealth()) - .001f) < .0002f,
                "post-armor actual damage is capped at 0.001 health");

        ZombifiedPiglin plain = own(EntityTypes.ZOMBIFIED_PIGLIN.create(nether, EntitySpawnReason.COMMAND));
        BedrockZombifiedPiglin.prepareTracking(plain);
        plain.setHealth(plain.getMaxHealth());
        float ordinaryBefore = plain.getHealth();
        plain.hurtServer(nether, nether.damageSources().generic(), 2.0f);
        require(!BedrockZombifiedPiglin.isBedrock(plain) && ordinaryBefore - plain.getHealth() > .001f,
                "ordinary zombified piglin keeps native damage behavior");

        marked.setPos(1500.5, 130, 1500.5);
        marked.setYRot(0);
        Zombie victim = own(EntityTypes.ZOMBIE.create(nether, EntitySpawnReason.COMMAND));
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        victim.setHealth(100);
        victim.getAttribute(Attributes.ARMOR).setBaseValue(0);
        victim.setPos(1500.5, 130, 1502.0);
        float victimBefore = victim.getHealth();
        require(marked.doHurtTarget(nether, victim), "native zombified-piglin melee hit is accepted");
        require(Math.abs((victimBefore - victim.getHealth()) - 30.0f) < .01f,
                "marked piglin melee attack applies 30 native damage");
        Vec3 look = marked.getLookAngle().normalize();
        Vec3 velocity = victim.getDeltaMovement();
        require(velocity.length() >= 39.9 && velocity.normalize().dot(look) > .999,
                "accepted melee hit adds 40 knockback along the piglin look vector");

        ZombifiedPiglin playerAttacker = own(EntityTypes.ZOMBIFIED_PIGLIN.create(nether, EntitySpawnReason.COMMAND));
        BedrockZombifiedPiglin.markNatural(playerAttacker);
        BedrockZombifiedPiglin.prepareTracking(playerAttacker);
        actor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        actor.setHealth(100);
        playerAttacker.setPos(1506.5, 130, 1506.5);
        actor.setPos(1506.5, 130, 1508.0);
        playerAttacker.setYRot(0);
        float playerBefore = actor.getHealth();
        require(playerAttacker.doHurtTarget(nether, actor), "native marked-piglin hit is accepted against a real player actor");
        require(Math.abs(playerBefore - actor.getHealth() - (nether.getDifficulty()==net.minecraft.world.Difficulty.EASY?16:nether.getDifficulty()==net.minecraft.world.Difficulty.HARD?45:30)) < .01f
                        && actor.getDeltaMovement().length() >= 39.9
                        && actor.getDeltaMovement().normalize().dot(playerAttacker.getLookAngle().normalize()) > .999,
                "accepted player hit receives 30 damage and 40 look-vector knockback");
        actor.setPos(1506.5, 0, 1508.0);

        var table = server.reloadableRegistries().getLootTable(BedrockZombifiedPiglin.LOOT);
        var baseTool = ItemStack.EMPTY;
        var baseParams = lootParams(marked, baseTool);
        int[] base = new int[64];
        for (int i = 0; i < base.length; i++) {
            base[i] = countBedrock(table.getRandomItems(baseParams, (long)i + 1));
            require(base[i] >= 1 && base[i] <= 2, "native bedrock scale loot stays 1–2 before Looting");
        }
        ItemStack lootingTool = new ItemStack(Items.DIAMOND_SWORD);
        lootingTool.enchant(nether.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.LOOTING), 3);
        var lootingParams = lootParams(marked, lootingTool);
        boolean increased = false;
        for (int i = 0; i < base.length; i++) {
            int amount = countBedrock(table.getRandomItems(lootingParams, (long)i + 1));
            require(amount >= base[i] && amount <= base[i] + 3,
                    "native Looting III applies bounded bedrock scale bonus");
            increased |= amount > base[i];
        }
        require(increased, "native Looting increases bedrock scale drops for at least one loot seed");
        actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        marked.setPos(1500.5,200,1500.5);marked.setInvulnerableTime(0);marked.damageCooldownTime=0; marked.setHealth(.0005f);
        lootPosition=marked.position();
        previousBedrockDrops=nether.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        lootBox()).stream()
                .filter(e->e.getItem().is(Items.BEDROCK)).mapToInt(e->e.getItem().getCount()).sum();
        require(marked.hurtServer(nether, nether.damageSources().playerAttack(actor), 1000), "native killing blow is accepted");
    }

    private LootParams lootParams(ZombifiedPiglin piglin, ItemStack tool) {
        actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, tool);
        return new LootParams.Builder(nether)
                .withParameter(LootContextParams.THIS_ENTITY, piglin)
                .withParameter(LootContextParams.ORIGIN, piglin.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, nether.damageSources().playerAttack(actor))
                .withParameter(LootContextParams.ATTACKING_ENTITY, actor)
                .withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, actor)
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, actor)
                .create(LootContextParamSets.ENTITY);
    }

    private void checkDarkstAndGhastCollision() {
        int centerX = 1510, centerZ = 1510;
        LevelChunk chunk = nether.getChunk(centerX >> 4, centerZ >> 4);
        for (int dx = -10; dx <= 10; dx++) for (int dz = -10; dz <= 10; dz++) {
            BlockPos pos = new BlockPos(centerX + dx, 127, centerZ + dz);
            oldBlocks.putIfAbsent(pos, nether.getBlockState(pos));
            nether.setBlock(pos, Blocks.BEDROCK.defaultBlockState(), 3);
        }

        Ghast ordinary = own(EntityTypes.GHAST.create(nether, EntitySpawnReason.COMMAND));
        Darkst.prepareTracking(ordinary);
        require(!Darkst.isDarkst(ordinary) && ordinary.getMaxHealth() < 800,
                "ordinary ghast remains native and is not randomly selected as Darkst");

        Ghast marked = own(EntityTypes.GHAST.create(nether, EntitySpawnReason.COMMAND));
        Darkst.markNatural(marked);
        Darkst.prepareTracking(marked);
        checkName(marked,"darkst",()->Darkst.prepareTracking(marked));
        marked.setHealth(marked.getMaxHealth());
        require(Darkst.isDarkst(marked) && marked.getMaxHealth() == 800.0,
                "marked Darkst keeps native Ghast type with 800 health");
        require(marked.getCustomName() == null && PolymerEntity.get(marked) instanceof DarkstPresentation,
                "marked Darkst has no automatic nametag and keeps its custom Polymer presentation");

        BlockPos bedrock = new BlockPos(centerX, 127, centerZ);
        var before = nether.getBlockState(bedrock);
        var testHole = new DarkstBlackHoles.Hole(marked, new Vec3(centerX + .5, 127.5, centerZ + .5),
                new Vec3(0, 0, 1));
        require(testHole.tick(), "Darkst hole reaches bedrock and begins its collapse");
        for (int i = 0; i < 9; i++) require(testHole.tick(), "Darkst bedrock hole persists through collapse tick " + (i + 1));
        require(!testHole.tick(), "Darkst bedrock hole ends after ten collapse ticks");
        require(nether.getBlockState(bedrock) == before || nether.getBlockState(bedrock).equals(before),
                "Darkst black-hole bedrock collision never changes the roof block");
        require(chunk.getBlockState(bedrock).is(Blocks.BEDROCK),
                "bounded 21×21 roof fixture retains its native bedrock after collapse");
    }

    private void checkNativeSpeed() {
        Ghast caster=own(EntityTypes.GHAST.create(nether,EntitySpawnReason.COMMAND));caster.setPos(1491.5,220,1491.5);
        var nativeShot=new net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball(nether,caster,new Vec3(1,0,0),0);nativeShot.setPos(caster.position());
        var hole=new DarkstBlackHoles.Hole(caster,caster.position(),new Vec3(1,0,0));
        for(int i=0;i<8;i++){
            Vec3 from=nativeShot.position(),fromHole=hole.point;nativeShot.tick();
            require(hole.tick(),"speed comparison hole stays in the loaded air fixture at tick "+i);
            require(Math.abs(hole.point.distanceTo(fromHole)-3*nativeShot.position().distanceTo(from))<1e-5,
                    "Darkst displacement equals three native fireball displacements at tick "+i+" (hole="+hole.point.distanceTo(fromHole)+", native="+nativeShot.position().distanceTo(from)+", nextVelocity="+nativeShot.getDeltaMovement()+", removed="+nativeShot.isRemoved()+")");
        }
        nativeShot.discard();
    }
    private void checkDarkstShoot() {
        Ghast caster=own(EntityTypes.GHAST.create(nether,EntitySpawnReason.COMMAND));
        Darkst.markNatural(caster);caster.setPos(1500.5,145,1500.5);nether.addFreshEntity(caster);
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.setPos(1520.5,145,1500.5);caster.setTarget(actor);
        var packets=((LoadedPackets)actor.connection).sent;int soundStart=packets.size();
        for(var sound:java.util.List.of(net.minecraft.sounds.SoundEvents.GHAST_AMBIENT,net.minecraft.sounds.SoundEvents.GHAST_HURT,
                net.minecraft.sounds.SoundEvents.GHAST_DEATH,net.minecraft.sounds.SoundEvents.GHAST_SCREAM,
                net.minecraft.sounds.SoundEvents.GHAST_SHOOT,net.minecraft.sounds.SoundEvents.GHAST_WARN))caster.playSound(sound,2,1);
        int before=DarkstBlackHoles.activeCount(nether);
        for(int i=0;i<24;i++)caster.getGoalSelector().tick();
        require(DarkstBlackHoles.activeCount(nether)>before,"native Ghast charge goal fires a Darkst black hole instead of a vanilla fireball");
        var sounds=packets.subList(soundStart,packets.size());
        require(sounds.stream().filter(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                        &&sound.getSound().value().location().getNamespace().equals("govnoshevanie2")
                        &&sound.getSound().value().location().getPath().startsWith("entity.darkst.")).count()>=8,
                "all six Darkst voices and both native fireball-goal events play processed recordings: "
                        +sounds.stream().filter(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket)
                        .map(p->((net.minecraft.network.protocol.game.ClientboundSoundPacket)p).getSound().value().location().toString()).toList());
        require(sounds.stream().noneMatch(p->p instanceof net.minecraft.network.protocol.game.ClientboundLevelEventPacket event
                        &&(event.getType()==1015||event.getType()==1016)),
                "Darkst charge and launch suppress native Ghast level-event sounds");
    }

    private void checkLongRangeSight() {
        int firstOwned=owned.size();
        Vec3 oldPosition=actor.position(),oldVelocity=actor.getDeltaMovement();
        var oldGameMode=actor.gameMode();
        float oldHealth=actor.getHealth();int oldTickCount=actor.tickCount;
        int oldInvulnerableTime=actor.getInvulnerableTime(),oldDamageCooldown=actor.damageCooldownTime;
        long worldTime=nether.getGameTime();
        try {
            actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            actor.setHealth(100);actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
            for(int x=1499;x<=1582;x++)for(int y=169;y<=177;y++)for(int z=1498;z<=1502;z++) {
                BlockPos pos=new BlockPos(x,y,z);oldBlocks.putIfAbsent(pos,nether.getBlockState(pos));
                if(!nether.getBlockState(pos).isAir())nether.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
            }

            actor.setPos(1580.5,170,1500.5);
            Ghast darkst=own(EntityTypes.GHAST.create(nether,EntitySpawnReason.COMMAND));
            Darkst.markNatural(darkst);darkst.setPos(1500.5,170,1500.5);Darkst.prepareTracking(darkst);
            nether.addFreshEntity(darkst);Darkst.prepareTracking(darkst);
            require(darkst.getAttributeValue(Attributes.FOLLOW_RANGE)==512.0,
                    "Darkst uses native 512-block follow range");
            require(darkst.hasLineOfSight(actor),"Darkst sees a clear player at 80 blocks");
            var targetGoals=((dev.govnoshevanie2.mixin.MobTargetGoalsAccess)darkst).gv2$targetGoals();
            for(int i=0;i<40&&darkst.getTarget()!=actor;i++)targetGoals.tick();
            require(darkst.getTarget()==actor,"native Ghast target goal acquires a visible player beyond 64 blocks");
            int holesBefore=DarkstBlackHoles.activeCount(nether);
            for(int i=0;i<24;i++)darkst.getGoalSelector().tick();
            require(DarkstBlackHoles.activeCount(nether)>holesBefore,
                    "native Darkst fireball goal emits a black hole at 80 visible blocks");

            for(int y=168;y<=178;y++)for(int z=1497;z<=1503;z++) {
                BlockPos pos=new BlockPos(1540,y,z);oldBlocks.putIfAbsent(pos,nether.getBlockState(pos));
                nether.setBlock(pos,Blocks.OBSIDIAN.defaultBlockState(),2);
            }
            Ghast blocked=own(EntityTypes.GHAST.create(nether,EntitySpawnReason.COMMAND));
            Darkst.markNatural(blocked);blocked.setPos(1500.5,170,1500.5);Darkst.prepareTracking(blocked);
            nether.addFreshEntity(blocked);Darkst.prepareTracking(blocked);blocked.setTarget(actor);
            blocked.getSensing().tick();
            require(!blocked.hasLineOfSight(actor),"Darkst sight rejects a solid wall after clearing its sensing cache");
            holesBefore=DarkstBlackHoles.activeCount(nether);
            for(int i=0;i<24;i++)blocked.getGoalSelector().tick();
            require(DarkstBlackHoles.activeCount(nether)==holesBefore,
                    "native Darkst fireball goal does not emit through a solid wall");

            for(int y=168;y<=178;y++)for(int z=1497;z<=1503;z++)
                nether.setBlock(new BlockPos(1540,y,z),Blocks.AIR.defaultBlockState(),2);
            Ghast ordinary=own(EntityTypes.GHAST.create(nether,EntitySpawnReason.COMMAND));
            ordinary.setPos(1500.5,170,1500.5);Darkst.prepareTracking(ordinary);nether.addFreshEntity(ordinary);
            ordinary.setTarget(actor);ordinary.getSensing().tick();
            holesBefore=DarkstBlackHoles.activeCount(nether);
            for(int i=0;i<24;i++)ordinary.getGoalSelector().tick();
            require(DarkstBlackHoles.activeCount(nether)==holesBefore && !ordinary.isCharging(),
                    "ordinary Ghast retains its native 64-block firing cap");

            var tower=own(EntityTypes.BLAZE.create(nether,EntitySpawnReason.COMMAND));
            HellTower.markNatural((net.minecraft.world.entity.monster.Blaze)tower);
            tower.setPos(1500.5,170,1500.5);
            actor.setPos(1580.5,170,1500.5);
            require(RoofMobSight.canSee((net.minecraft.world.entity.LivingEntity)tower,actor),
                    "shared roof sight accepts a visible HellTower target at 80 blocks");
            var distant=own(EntityTypes.COW.create(nether,EntitySpawnReason.COMMAND));
            distant.setPos(2013.5,170,1500.5);
            require(!RoofMobSight.canSee((net.minecraft.world.entity.LivingEntity)tower,distant),
                    "shared roof sight rejects a target 513 blocks away");

            var unloadedTower=own(EntityTypes.BLAZE.create(nether,EntitySpawnReason.COMMAND));
            HellTower.markNatural((net.minecraft.world.entity.monster.Blaze)unloadedTower);
            unloadedTower.setPos(2000.5,170,1500.5);
            var unloadedTarget=own(EntityTypes.COW.create(nether,EntitySpawnReason.COMMAND));
            unloadedTarget.setPos(2080.5,170,1500.5);
            boolean corridorWasMissing=nether.getChunkSource().getChunkNow(128,1500>>4)==null;
            require(!RoofMobSight.canSee((net.minecraft.world.entity.LivingEntity)unloadedTower,unloadedTarget),
                    "shared roof sight treats an unloaded corridor as blocked");
            if(corridorWasMissing)require(nether.getChunkSource().getChunkNow(128,1500>>4)==null,
                    "sight check does not load a missing corridor chunk");
        } finally {
            for(int i=firstOwned;i<owned.size();i++)owned.get(i).discard();
            actor.setPos(oldPosition);actor.setDeltaMovement(oldVelocity);actor.setGameMode(oldGameMode);
            actor.setHealth(oldHealth);actor.tickCount=oldTickCount;
            actor.setInvulnerableTime(oldInvulnerableTime);actor.damageCooldownTime=oldDamageCooldown;
        }
        require(nether.getGameTime()==worldTime,"long-range sight probe preserves world time");
    }

    private void checkHoleDamage() {
        double x=1500.5,y=160,z=1500.5;
        Ghast caster=own(EntityTypes.GHAST.create(nether,EntitySpawnReason.COMMAND));Darkst.markNatural(caster);caster.setPos(x,y,z);
        var target=own(EntityTypes.COW.create(nether,EntitySpawnReason.COMMAND));target.setPos(x+2,y,z);target.setNoAi(true);target.setNoGravity(true);nether.addFreshEntity(target);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);target.getAttribute(Attributes.ARMOR).setBaseValue(30);target.setHealth(100);
        Ghast immune=own(EntityTypes.GHAST.create(nether,EntitySpawnReason.COMMAND));immune.setPos(x-3,y,z);immune.setNoAi(true);immune.setNoGravity(true);nether.addFreshEntity(immune);float ghastHp=immune.getHealth();
        var item=own(new net.minecraft.world.entity.item.ItemEntity(nether,x,y,z,new ItemStack(Items.DIAMOND,8)));nether.addFreshEntity(item);Vec3 itemVelocity=item.getDeltaMovement();
        BlockPos solid=BlockPos.containing(x,y,z);oldBlocks.putIfAbsent(solid,nether.getBlockState(solid));nether.setBlock(solid,Blocks.OBSIDIAN.defaultBlockState(),2);
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.setPos(x+1,y,z);actor.setHealth(100);actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
        var physical=nether.damageSources().mobAttack(caster);
        actor.hurtServer(nether,physical,10);float playerDamage=100-actor.getHealth();
        target.hurtServer(nether,physical,10);float armoredDamage=100-target.getHealth();
        require(playerDamage>0&&armoredDamage>0&&armoredDamage<10,"native melee baseline is reduced by the mob's armor");
        actor.setHealth(100);actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
        target.setHealth(100);target.setInvulnerableTime(0);target.damageCooldownTime=0;
        var observed=new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.damagesource.DamageSource>();
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim,source,amount)->{
            if(victim==target)observed.set(source);return true;
        });
        var hole=new DarkstBlackHoles.Hole(caster,new Vec3(x,y,z),Vec3.ZERO);
        require(hole.tick()&&hole.tick(),"Darkst hole crosses ordinary solid terrain without exploding");
        require(actor.getHealth()==100-playerDamage,"black-hole player damage equals an ordinary mob attack and respects native hurt cooldown");
        require(target.getHealth()==100-armoredDamage,"black-hole mob damage respects armor and native hurt cooldown");
        var hit=observed.get();
        require(hit!=null&&hit.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)
                        &&hit.getEntity()==caster&&hit.getDirectEntity()==caster
                        &&!hit.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)
                        &&!hit.is(net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR),
                "actual black-hole hits use the vanilla melee damage type with Darkst attribution");
        require(hole.tick() && actor.getHealth()==100-playerDamage && target.getHealth()==100-armoredDamage,
                "continued overlap cannot deal repeated damage during the same hurt window");
        actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
        target.setInvulnerableTime(0);target.damageCooldownTime=0;
        require(hole.tick() && actor.getHealth()==100-2*playerDamage && target.getHealth()==100-2*armoredDamage,
                "black-hole damage resumes once the native hurt cooldown expires");
        require(immune.getHealth()==ghastHp&&immune.getDeltaMovement().lengthSqr()==0,"black holes neither hurt nor pull ordinary Ghasts");
        require(!immune.hurtServer(nether,physical,10)&&immune.getHealth()==ghastHp,
                "Darkst melee attribution still cannot redirect black-hole damage onto another Ghast");
        require(item.isAlive()&&item.getItem().getCount()==8&&item.getDeltaMovement().equals(itemVelocity),"black holes preserve dropped item counts and movement");
        require(nether.getBlockState(solid).is(Blocks.OBSIDIAN),"black-hole physics never removes terrain blocks");
    }
    private void checkSpawnSurfaceAndLight() {
        BlockPos feet = new BlockPos(1509,180,1509);
        var field = ElectricLamps.state(nether);
        var oldLight = field.visible; var oldSky = field.skyVisible; var oldDark = field.darknessVisible;
        try {
            for (int y=179;y<nether.getMaxY();y++) {
                var pos = new BlockPos(feet.getX(), y, feet.getZ());
                oldBlocks.putIfAbsent(pos, nether.getBlockState(pos));
                nether.setBlock(pos, y==179 ? Blocks.BEDROCK.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
            }
            require(feet.equals(NetherRoofMobs.surface(nether,feet.getX(),feet.getZ())),
                    "roof spawns follow the actual bedrock surface above the former fixed height");
            long section = net.minecraft.core.SectionPos.asLong(feet);
            int index = ((feet.getY()&15)<<8)|((feet.getZ()&15)<<4)|(feet.getX()&15);
            byte[] three = new byte[4096]; three[index]=3;
            field.publish(Map.of(section,three),Map.of(),Map.of());
            require(NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.PIGLIN,feet),
                    "bedrock permits natural roof spawning at light three");
            byte[] four = three.clone(); four[index]=4;
            field.publish(Map.of(section,four),Map.of(),Map.of());
            require(!NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.PIGLIN,feet)
                            && !NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.DARKST,feet),
                    "light four suppresses both ground and flying roof variants");
            field.publish(Map.of(section,three),Map.of(),Map.of());
            nether.setBlock(feet.below(),Blocks.STONE.defaultBlockState(),2);
            require(!NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.PIGLIN,feet),
                    "ordinary solid player floors cannot spawn roof mobs");
            nether.setBlock(feet.below(),Blocks.OBSIDIAN.defaultBlockState(),2);
            require(!NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.DARKST,feet),
                    "Darksts reject flat terrain regardless of its support block");
            nether.setBlock(feet.below(),Blocks.BEDROCK.defaultBlockState(),2);
            var raised=feet.above(10);
            nether.setBlock(raised.below(),Blocks.BEDROCK.defaultBlockState(),2);
            require(raised.equals(NetherRoofMobs.surface(nether,feet.getX(),feet.getZ()))
                            && NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.PIGLIN,raised),
                    "raised hills and spike tops supply the current spawn height");
        } finally { field.publish(oldLight,oldSky,oldDark); }
    }
    private void checkLiveSpawner() {
        var rules=nether.getGameRules();boolean old=rules.get(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS);
        long clock=nether.getGameTime();
        try {
            rules.set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,true,server);
            actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.setPos(1506.5,128,1506.5);actor.setDeltaMovement(Vec3.ZERO);
            for(int i=0;i<200;i++)NetherRoofMobs.tick(nether);
            int pigs=0,invermen=0,darksts=0;
            for(Entity entity:nether.getEntities(null,actor.getBoundingBox().inflate(100))){
                if(!entity.isAlive())continue;
                if(BedrockZombifiedPiglin.isBedrock(entity)){pigs++;owned.add(entity);}
                else if(Inverman.isInverman(entity)){invermen++;owned.add(entity);}
                else if(Darkst.isDarkst(entity)){darksts++;owned.add(entity);}
            }
            require(pigs+invermen+darksts>0,"natural roof controller spawns variants near a live eligible roof player");
            require(pigs<=8&&invermen<=3&&darksts<=2,"roof controller respects local caps ("+pigs+","+invermen+","+darksts+")");
            for (Entity entity : nether.getEntities(null,actor.getBoundingBox().inflate(100)))
                if (NetherRoofMobs.isRoofMob(entity)) entity.discard();
            actor.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            for(int i=0;i<100;i++)NetherRoofMobs.tick(nether);
            int creativeSpawns=0;
            for(Entity entity:nether.getEntities(null,actor.getBoundingBox().inflate(100)))
                if(entity.isAlive() && NetherRoofMobs.isRoofMob(entity)){creativeSpawns++;owned.add(entity);}
            require(creativeSpawns>0,"creative roof viewers also activate natural spawns without becoming hostile targets");
        } finally {rules.set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,old,server);}
    }
    private void checkActualDrop() {
        var drops=nether.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,lootBox());
        int actual=drops.stream().filter(e->e.getItem().is(Items.BEDROCK)).mapToInt(e->e.getItem().getCount()).sum()-previousBedrockDrops;
        require(actual>=1&&actual<=2,"native marked-piglin death routes to bedrock loot table (actual="+actual+")");
        drops.forEach(Entity::discard);
    }
    private net.minecraft.world.phys.AABB lootBox() {
        return new net.minecraft.world.phys.AABB(lootPosition.x-40,nether.getMinY(),lootPosition.z-40,
                lootPosition.x+40,nether.getMaxY(),lootPosition.z+40);
    }
    private void checkNoPlayerSpawner() {
        boolean eligible = nether.players().stream().anyMatch(NetherRoofMobsProbe::roofPlayer);
        if (eligible) {
            checks.add("no-player spawner assertion skipped because a real roof player is present");
            return;
        }
        int variants = 0;
        for (Entity entity : nether.getAllEntities())
            if (entity.isAlive() && (BedrockZombifiedPiglin.isBedrock(entity) || Inverman.isInverman(entity) || Darkst.isDarkst(entity)))
                variants++;
        require(variants == 0, "roof spawner creates no variants without an eligible roof player");
    }

    private static boolean roofPlayer(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && player.getY() >= 128.0;
    }

    private static int countBedrock(List<ItemStack> drops) {
        return drops.stream().filter(stack -> stack.is(Items.BEDROCK)).mapToInt(ItemStack::getCount).sum();
    }

    private <T extends Entity> T own(T entity) {
        if (entity == null) throw new AssertionError("native entity factory returned null");
        owned.add(entity);
        return entity;
    }

    private static final class LoadedPackets extends net.minecraft.server.network.ServerGamePacketListenerImpl implements net.fabricmc.fabric.impl.networking.UntrackedPacketListener {
        final List<net.minecraft.network.protocol.Packet<?>> sent=new ArrayList<>();
        LoadedPackets(ServerPlayer player) {
            super(player.level().getServer(),new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),player,
                    net.minecraft.server.network.CommonListenerCookie.createInitial(player.getGameProfile(),false));player.connection=this;
        }
        @Override public boolean hasClientLoaded(){return true;}
        @Override public void send(net.minecraft.network.protocol.Packet<?> packet){sent.add(packet);}
        @Override public boolean isAcceptingMessages(){return true;}
    }
    private void require(boolean valid, String text) {
        if (!valid) throw new AssertionError(text);
        checks.add(text);
    }

    private void checkName(Entity entity,String kind,Runnable prepare) {
        String key="entity.govnoshevanie2."+kind;
        entity.setCustomName(net.minecraft.network.chat.Component.translatable(key));
        entity.setCustomNameVisible(true);prepare.run();
        require(entity.getCustomName()==null && !entity.isCustomNameVisible(),
                kind+" removes automatic nametags retained in older saves");
        require(entity.getName().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                        && text.getKey().equals(key),kind+" retains its translated entity name without a nametag");
        entity.setCustomName(net.minecraft.network.chat.Component.literal("Probe name"));prepare.run();
        require(entity.getCustomName()!=null && entity.getName().getString().equals("Probe name"),
                kind+" preserves genuine names applied by players");
        entity.setCustomName(null);
    }

    private void checkInvermanSounds(net.minecraft.world.entity.monster.Enderman mob) {
        Vec3 oldPosition=actor.position();boolean silent=mob.isSilent();int age=mob.tickCount;
        float health=mob.getHealth();
        actor.setPos(mob.getX()+1,mob.getY(),mob.getZ());mob.setSilent(false);
        var packets=((LoadedPackets)actor.connection).sent;
        var original=new net.minecraft.sounds.SoundEvent[]{net.minecraft.sounds.SoundEvents.ENDERMAN_AMBIENT,
                net.minecraft.sounds.SoundEvents.ENDERMAN_DEATH,net.minecraft.sounds.SoundEvents.ENDERMAN_HURT,
                net.minecraft.sounds.SoundEvents.ENDERMAN_SCREAM,net.minecraft.sounds.SoundEvents.ENDERMAN_STARE,
                net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT};
        var reversed=new net.minecraft.sounds.SoundEvent[]{Content.INVERMAN_AMBIENT,Content.INVERMAN_DEATH,
                Content.INVERMAN_HURT,Content.INVERMAN_SCREAM,Content.INVERMAN_STARE,Content.INVERMAN_TELEPORT};
        var ordinary=own(EntityTypes.ENDERMAN.create(nether,EntitySpawnReason.COMMAND));ordinary.setPos(mob.position());
        for(int i=0;i<original.length;i++) {
            int start=packets.size();mob.playSound(original[i],.7f,1.125f);
            var emitted=packets.subList(start,packets.size()).stream()
                    .filter(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket)
                    .map(p->(net.minecraft.network.protocol.game.ClientboundSoundPacket)p).toList();
            require(emitted.size()==1 && emitted.getFirst().getSound().value().equals(reversed[i])
                            && emitted.getFirst().getVolume()==.7f && emitted.getFirst().getPitch()==1.125f,
                    "Inverman replaces only its native sound event, retaining volume and pitch: "+original[i].location());
            start=packets.size();ordinary.playSound(original[i],.7f,1.125f);
            var plain=packets.subList(start,packets.size()).stream()
                    .filter(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket)
                    .map(p->(net.minecraft.network.protocol.game.ClientboundSoundPacket)p).toList();
            require(plain.size()==1 && plain.getFirst().getSound().value().equals(original[i]),
                    "ordinary Enderman retains its vanilla sound: "+original[i].location());
        }
        int start=packets.size();mob.playAmbientSound();
        require(soundSince(packets,start,Content.INVERMAN_AMBIENT),"native idle callback uses reversed ambient audio");
        mob.tickCount=500;mob.setBeingStaredAt();start=packets.size();mob.setTarget(actor);
        require(soundSince(packets,start,Content.INVERMAN_STARE),"entering the stared-at state sends the reversed stare sound server-side");
        start=packets.size();mob.playStareSound();
        require(packets.size()==start,"reversed stare preserves the native 400-tick cooldown");
        mob.playAmbientSound();
        require(soundSince(packets,start,Content.INVERMAN_SCREAM),"native angry ambient callback uses reversed scream audio");
        mob.setTarget(null);mob.setInvulnerableTime(0);mob.damageCooldownTime=0;start=packets.size();
        mob.hurtServer(nether,nether.damageSources().generic(),1);
        require(soundSince(packets,start,Content.INVERMAN_HURT),"actual native damage plays the reversed hurt sound");
        mob.setSilent(true);mob.tickCount+=400;start=packets.size();
        for(var sound:original)mob.playSound(sound,1,1);
        mob.playStareSound();mob.playAmbientSound();
        require(packets.size()==start,"Silent still suppresses reversed native and stare audio");
        mob.setSilent(silent);mob.setHealth(health);mob.tickCount=age;
        mob.setInvulnerableTime(0);mob.damageCooldownTime=0;actor.setPos(oldPosition);
    }

    private boolean soundSince(List<net.minecraft.network.protocol.Packet<?>> packets,int start,net.minecraft.sounds.SoundEvent expected) {
        return packets.subList(start,packets.size()).stream().anyMatch(p->p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                && sound.getSound().value().equals(expected));
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (failure != null) failure.printStackTrace();
        if(nether!=null&&forced)nether.setChunkForced(1500>>4,1500>>4,false);
        if(nether!=null&&oldMobDrops!=null)nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.MOB_DROPS,oldMobDrops,server);
        if (nether != null) for (var entry : oldBlocks.entrySet())
            nether.setBlock(entry.getKey(), entry.getValue(), 3);
        for (Entity entity : owned) entity.discard();
        if (actor != null) {
            server.getPlayerList().getPlayers().remove(actor);
            actor.discard();
        }
        try {
            var result = new LinkedHashMap<String,Object>();
            result.put("mode", "nether-roof-mobs");
            result.put("status", failure == null ? "PASS" : "FAIL");
            result.put("checks", checks);
            if (failure != null) result.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
        } catch (Exception error) { throw new RuntimeException(error); }
    }
}
