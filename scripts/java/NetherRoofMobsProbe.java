package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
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
    private boolean forced;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            try { setup(); } catch (Throwable failure) { finish(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (done || server == null || nether == null || nether.getGameTime() < waitUntil || nether.getGameTime()%20!=0) return;
            try { checkActualDrop(); checkNoPlayerSpawner(); checkHoleDamage(); checkNativeSpeed(); checkDarkstShoot(); checkLiveSpawner(); finish(null); } catch (Throwable failure) { finish(failure); }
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
        nether.getChunk(1500>>4,1500>>4);
        checkPiglinCombatAndLoot();
        checkDarkstAndGhastCollision();
        var inverman = own(EntityTypes.ENDERMAN.create(nether, EntitySpawnReason.COMMAND));
        inverman.setPos(1510.5, 130, 1510.5); Inverman.markNatural(inverman); nether.addFreshEntity(inverman);
        checkInvermanCombat(inverman);
        RoofProjectileChecks.run(nether, actor, inverman, checks);
        inverman.discard();
        actor.setDeltaMovement(Vec3.ZERO);actor.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        waitUntil = nether.getGameTime() + 21;
    }

    private void checkInvermanCombat(net.minecraft.world.entity.monster.Enderman mob) {
        require(mob.getMaxHealth()==80,"Inverman initializes exactly 80 health");
        mob.setPos(1510.5,128,1510.5);mob.setOnGround(true);
        actor.setPos(1530.5,128,1510.5);actor.setHealth(100);actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
        mob.setTarget(actor);
        float hp=actor.getHealth();Inverman.tick(mob);
        require(actor.getHealth()<hp,"Inverman damages a visible player twenty blocks away");
        require(!mob.getNavigation().isDone(),"Inverman starts retreat navigation during the same ranged attack");
        mob.setTarget(null);
        require(mob.getTarget()==actor,"Inverman retains aggro through a native target reset");
        actor.setPos(1512.5,128,1510.5);actor.setInvulnerableTime(0);actor.damageCooldownTime=0;hp=actor.getHealth();
        for(int i=0;i<30;i++)Inverman.tick(mob);
        require(actor.getHealth()==hp,"Inverman never attacks inside the five-block minimum distance");
        actor.setPos(1530.5,128,1510.5);Vec3 previous=actor.position();
        for(int y=128;y<=133;y++)for(int z=1508;z<=1513;z++){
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
        require(marked.hurtServer(nether, nether.damageSources().playerAttack(actor), 1000), "native killing blow is accepted");
        var drops=nether.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,marked.getBoundingBox().inflate(2));
        int actual=drops.stream().filter(e->e.getItem().is(Items.BEDROCK)).mapToInt(e->e.getItem().getCount()).sum();
        lootPosition=marked.position();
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
        marked.setHealth(marked.getMaxHealth());
        require(Darkst.isDarkst(marked) && marked.getMaxHealth() == 800.0,
                "marked Darkst keeps native Ghast type with 800 health");
        require(marked.getCustomName() != null && PolymerEntity.get(marked) instanceof DarkstPresentation,
                "marked Darkst receives translated name and custom Polymer presentation");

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
        int before=DarkstBlackHoles.activeCount(nether);
        for(int i=0;i<24;i++)caster.getGoalSelector().tick();
        require(DarkstBlackHoles.activeCount(nether)>before,"native Ghast charge goal fires a Darkst black hole instead of a vanilla fireball");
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
        var hole=new DarkstBlackHoles.Hole(caster,new Vec3(x,y,z),Vec3.ZERO);
        require(hole.tick()&&hole.tick(),"Darkst hole crosses ordinary solid terrain without exploding");
        require(actor.getHealth()==80,"black-hole player damage remains ten per tick independent of world difficulty");
        require(target.getHealth()==80,"black-hole damage bypasses armor and native hurt cooldown: ten health per tick");
        require(immune.getHealth()==ghastHp&&immune.getDeltaMovement().lengthSqr()==0,"black holes neither hurt nor pull ordinary Ghasts");
        require(item.isAlive()&&item.getItem().getCount()==8&&item.getDeltaMovement().equals(itemVelocity),"black holes preserve dropped item counts and movement");
        require(nether.getBlockState(solid).is(Blocks.OBSIDIAN),"black-hole physics never removes terrain blocks");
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
        } finally {rules.set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,old,server);}
    }
    private void checkActualDrop() {
        var drops=nether.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(lootPosition,lootPosition).inflate(40));
        int actual=drops.stream().filter(e->e.getItem().is(Items.BEDROCK)).mapToInt(e->e.getItem().getCount()).sum();
        require(actual>=1&&actual<=2,"native marked-piglin death routes to bedrock loot table (actual="+actual+")");
        drops.forEach(Entity::discard);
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
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isCreative()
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
        LoadedPackets(ServerPlayer player) {
            super(player.level().getServer(),new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),player,
                    net.minecraft.server.network.CommonListenerCookie.createInitial(player.getGameProfile(),false));player.connection=this;
        }
        @Override public boolean hasClientLoaded(){return true;}
        @Override public void send(net.minecraft.network.protocol.Packet<?> packet){}
        @Override public boolean isAcceptingMessages(){return true;}
    }
    private void require(boolean valid, String text) {
        if (!valid) throw new AssertionError(text);
        checks.add(text);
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
