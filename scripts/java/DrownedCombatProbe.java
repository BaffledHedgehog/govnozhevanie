package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.world.entity.ai.goal.SpearUseGoal;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native drowned targeting and actual melee/ranged goals, including far-coordinate gear. */
public final class DrownedCombatProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<Entity> owned = new ArrayList<>();
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private final Set<Long> forced = new HashSet<>();
    private ServerLevel level;
    private long clock;
    private boolean done;
    private int ticks;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld(); clock = level.getOverworldClockTime();
            for (int x : new int[]{8,200_008,-200_008}) {
                long chunk = net.minecraft.world.level.ChunkPos.pack(x >> 4,0);
                if (level.setChunkForced(x >> 4,0,true)) forced.add(chunk);
                level.getChunk(x >> 4,0);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || ++ticks < 40) return;
            done = true; String error = null;
            try { run(); } catch (Throwable failure) { error = failure.toString(); failure.printStackTrace(); }
            finally {
                owned.forEach(Entity::discard);
                blocks.forEach((pos,state) -> level.setBlock(pos,state,2));
                for (long chunk : forced) level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(chunk),net.minecraft.world.level.ChunkPos.getZ(chunk),false);
                time(clock);
                try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error == null ? "PASS" : "FAIL","checks",checks,"error",error == null ? "" : error)) + "\n"); }
                catch (Exception failure) { failure.printStackTrace(); }
            }
        });
    }
    private void run() {
        for (int x : new int[]{200_008,-200_008,8}) {
            long chunk = net.minecraft.world.level.ChunkPos.pack(x >> 4,0);
            if (level.setChunkForced(x >> 4,0,true)) forced.add(chunk);
            level.getChunk(x >> 4,0);
            for (int dx=-5;dx<=5;dx++) for(int z=3;z<=13;z++) set(new BlockPos(x+dx,299,z),Blocks.STONE.defaultBlockState());
            var profile = new GameProfile(UUID.randomUUID(),"GV2Drowned");
            ProbeActors.create(level,profile).discard();
            var player = new WetPlayer(level,profile); new ProbePackets(player); owned.add(player);
            player.setGameMode(GameType.SURVIVAL); player.setPos(x+.5,300,8.5);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000); player.setHealth(1000);
            level.addNewPlayer(player);
            for (var item : new net.minecraft.world.item.Item[]{Items.AIR,Items.NETHERITE_SWORD,Items.FISHING_ROD,Items.TRIDENT,Items.NETHERITE_SPEAR}) {
                var drowned = new ExposedDrowned(level); owned.add(drowned);
                drowned.setPos(x+1.5,300,8.5); drowned.setOnGround(true);
                drowned.getRandom().setSeed(1234); drowned.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(item));
                MobEquipmentScaling.captureSpawnDistance(drowned); MobEquipmentScaling.initializeAtTracking(drowned);
                time(18000); require(!level.isBrightOutside(),"native night at " + x);
                require(drowned.okTarget(player),"dry survival target allowed at night, " + item + " x=" + x);
                if(item==Items.AIR) {
                    for(int i=0;i<100 && drowned.getTarget()!=player;i++)drowned.targets().tick();
                    require(drowned.getTarget()==player,"native target selector acquires survival player x="+x);
                }
                drowned.setTarget(player); player.setHealth(1000); player.setInvulnerableTime(0); player.damageCooldownTime=0;
                if (drowned.getMainHandItem().is(Items.TRIDENT)) {
                    var goal = drowned.goals().getAvailableGoals().stream().map(g -> g.getGoal()).filter(RangedAttackGoal.class::isInstance).findFirst().orElseThrow();
                    require(goal.canUse(),"native trident goal starts x="+x); goal.start();
                    for(int i=0;i<100;i++) goal.tick(); goal.stop();
                    var arrows=level.getEntitiesOfClass(ThrownTrident.class,new AABB(x-4,298,4,x+5,305,13));
                    require(!arrows.isEmpty(),"native ranged goal actually spawns tridents x="+x);
                    arrows.forEach(Entity::discard);
                } else if (drowned.getMainHandItem().has(net.minecraft.core.component.DataComponents.KINETIC_WEAPON)) {
                    var wrapped = drowned.goals().getAvailableGoals().stream().filter(g -> g.getGoal() instanceof SpearUseGoal<?>).findFirst().orElseThrow(() -> new AssertionError("missing spear combat goal x="+x));
                    var goal=wrapped.getGoal(); require(wrapped.getPriority()==1 && goal.canUse(),"native spear combat can replace close melee x="+x);
                    goal.start(); goal.tick(); require(drowned.isUsingItem(),"spear goal readies kinetic weapon x="+x);
                    // Exercise the real kinetic hit path with controlled charge motion, not doHurtTarget.
                    level.addFreshEntity(drowned);
                    drowned.setNoAi(true); // The goal already readied the item; isolate native kinetic contact.
                    drowned.setPos(x-4.5,300,8.5); drowned.setYRot(-90); drowned.setXRot(0);
                    drowned.yHeadRot=-90; drowned.yBodyRot=-90;
                    var kinetic=drowned.getMainHandItem().get(net.minecraft.core.component.DataComponents.KINETIC_WEAPON);
                    // Charge outside reach first. A failed stationary contact still enters the native
                    // per-world-time contact cooldown, and synchronous probe ticks do not advance it.
                    for(int i=0;i<kinetic.delayTicks()+2;i++) {
                        drowned.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);level.tickNonPassenger(drowned);
                    }
                    require(drowned.isUsingItem(),"native kinetic weapon remains readied before charge x="+x);
                    // Do not teleport back between ticks: kinetic speed is actual position difference,
                    // sampled in Entity.commonTick, rather than the requested deltaMovement vector.
                    var trace=new ArrayList<String>();
                    for(int i=0;i<25 && player.getHealth()==1000;i++) {
                        // NoAI also disables LivingEntity.travel; move through the native collision
                        // method here so the weapon sees real motion, without waking unrelated goals.
                        drowned.move(net.minecraft.world.entity.MoverType.SELF,new net.minecraft.world.phys.Vec3(.45,0,0));
                        level.tickNonPassenger(drowned);
                        if(i<12) {
                            var ray=net.minecraft.world.entity.projectile.ProjectileUtil.getHitEntitiesAlong(drowned,
                                    drowned.getAttackRangeWith(drowned.getMainHandItem()),e->e==player,
                                    net.minecraft.world.level.ClipContext.Block.COLLIDER);
                            trace.add("tick="+i+" age="+drowned.tickCount+" used="+drowned.getTicksUsingItem()+" using="+drowned.isUsingItem()
                                    +" pos="+drowned.position()+" known="+drowned.getKnownSpeed()+" delta="+drowned.getDeltaMovement()
                                    +" look="+drowned.getLookAngle()+" ray="+ray+" pickable="+player.isPickable()+" health="+player.getHealth());
                        }
                    }
                    goal.stop(); require(player.getHealth()<1000,"native spear charge actually damages player x="+x
                            +(player.getHealth()==1000?" trace="+trace:""));
                } else {
                    var goal = drowned.goals().getAvailableGoals().stream().map(g -> g.getGoal()).filter(MeleeAttackGoal.class::isInstance).findFirst().orElseThrow();
                    require(goal.canUse(),"native melee goal starts, " + drowned.getMainHandItem().getItem()+" x="+x);
                    goal.start(); for(int i=0;i<25;i++) goal.tick(); goal.stop();
                    require(player.getHealth()<1000,"native melee goal damages player, " + drowned.getMainHandItem().getItem()+" x="+x);
                }
                time(6000); require(level.isBrightOutside(),"native daylight x="+x);
                require(!drowned.okTarget(player),"vanilla daylight rejects dry target x="+x);
                set(player.blockPosition(),Blocks.WATER.defaultBlockState()); player.refreshWater();
                require(player.isInWater() && drowned.okTarget(player),"daylight accepts player in water x="+x);
                set(player.blockPosition(),Blocks.AIR.defaultBlockState()); player.refreshWater(); drowned.discard();
                if(item==Items.NETHERITE_SPEAR || item==Items.TRIDENT) {
                    var saved=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());
                    drowned.saveWithoutId(saved);
                    var restored=new ExposedDrowned(level);owned.add(restored);
                    restored.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),saved.buildResult()));
                    require(restored.goals().getAvailableGoals().stream().filter(g -> g.getGoal() instanceof SpearUseGoal<?>).count()==1,"reload retains exactly one spear goal x="+x);
                    require(restored.getMainHandItem().getItem()==drowned.getMainHandItem().getItem(),"reload preserves actual weapon x="+x);
                    restored.discard();
                }
            }
            player.discard();
        }
    }
    private void time(long tick) { level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(),"time set "+tick); level.updateSkyBrightness(); }
    private void set(BlockPos pos,BlockState state) { blocks.putIfAbsent(pos.immutable(),level.getBlockState(pos)); level.setBlock(pos,state,2); }
    private void require(boolean value,String detail) { if(!value)throw new AssertionError(detail);checks.add(detail); }
    private static final class ExposedDrowned extends Drowned {
        ExposedDrowned(ServerLevel level) { super(EntityTypes.DROWNED,level); }
        GoalSelector goals() { return goalSelector; }
        GoalSelector targets() { return targetSelector; }
    }
    private static final class WetPlayer extends net.minecraft.server.level.ServerPlayer {
        WetPlayer(ServerLevel level,GameProfile profile) { super(level.getServer(),level,profile,net.minecraft.server.level.ClientInformation.createDefault()); getAbilities().invulnerable=false; }
        @Override public boolean isInvulnerableTo(ServerLevel level,net.minecraft.world.damagesource.DamageSource source) { return false; }
        void refreshWater() { updateFluidInteraction(); }
    }
}
