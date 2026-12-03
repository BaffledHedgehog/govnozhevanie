package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.SwellGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Dev-only native checks, invoked inside the existing guarded/loaded machine fixture. */
public final class ResonanceChecks {
    private static final List<String> checks = new ArrayList<>();
    private static void require(boolean value, String name) {
        if (!value) throw new AssertionError(name);
        checks.add(name);
    }
    public static void run(ServerLevel level, FakePlayer player) throws Exception {
        String status = "FAIL";
        try {
            bloodWandSchedule();
            variants(level, player);
            attackLine(level, player);
            creeperTargetIsolation(level);
            blast(level, player);
            suspension(level, player, GameType.SURVIVAL);
            suspension(level, player, GameType.CREATIVE);
            status = "PASS";
        } finally {
            var json = new com.google.gson.JsonObject();
            json.addProperty("status", status);
            json.add("checks", new com.google.gson.Gson().toJsonTree(checks));
            Files.writeString(Path.of("../.tools/resonance-probe-result.json"), json.toString());
            System.out.println("GV2_RESONANCE_CHECKS " + json);
        }
    }

    private static void bloodWandSchedule() {
        int[] expected = {-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,
                0,-1,1,-1,2,-1,0,-1,1,-1,2};
        for (int tick = 0; tick < expected.length; tick++)
            if (BloodWandItem.circleInLine(tick) != expected[tick])
                throw new AssertionError("blood wand circle timeline mismatch at use tick " + tick);
        require(true, "blood wand waits one second then emits one circle every two ticks in three-circle lines");
    }

    private static Creeper variant(ServerLevel level) {
        var data = new CompoundTag(); ResonantCreeper.prepareSummon(data);
        var creeper = new Creeper(EntityTypes.CREEPER, level);
        creeper.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        ResonantCreeper.prepareTracking(creeper);
        return creeper;
    }
    private static CompoundTag save(Entity entity, ServerLevel level) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        entity.saveWithoutId(output); return output.buildResult();
    }
    private static void close(Creeper entity) {
        if (PolymerEntity.get(entity) instanceof ResonantCreeperPresentation model) model.close();
    }
    private static void variants(ServerLevel level, FakePlayer player) {
        var creeper = variant(level);
        creeper.setPos(-600, 108, 480);
        var copy = new Creeper(EntityTypes.CREEPER, level);
        var ordinary = new Creeper(EntityTypes.CREEPER, level);
        try {
            require(ResonantCreeper.isResonant(creeper) && creeper.getHealth() == 75 && creeper.getMaxHealth() == 75,
                    "summon forces the persistent 75 HP creeper variant");
            require(Math.abs(creeper.getAttributeValue(Attributes.MOVEMENT_SPEED) - .75) < 1e-6,
                    "movement speed is three times native creeper speed");
            require(creeper.getExperienceReward(level, player) == 250, "creeper native experience reward is 250");
            var description = Content.DRILLING_SUSPENSION.getDefaultInstance().get(DataComponents.LORE).lines().getFirst();
            require(description.getStyle().getColor().getValue()==0xFFFF55
                    && !description.getStyle().isItalic()
                    && description.getSiblings().getFirst().getStyle().getColor().getValue()==0x55FFFF
                    && !description.getSiblings().getFirst().getStyle().isItalic(),
                    "suspension description has a yellow prefix, aqua body and no italics");
            require(creeper.getGoalSelector().getAvailableGoals().stream().noneMatch(goal ->
                    goal.getGoal() instanceof SwellGoal || goal.getGoal() instanceof MeleeAttackGoal),
                    "native fuse and melee goals are removed");
            creeper.setHealth(31);
            copy.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), save(creeper, level)));
            ResonantCreeper.prepareTracking(copy);
            require(ResonantCreeper.isResonant(copy) && copy.getHealth() == 31
                    && Math.abs(copy.getAttributeValue(Attributes.MOVEMENT_SPEED)-.75)<1e-6,
                    "reloading preserves variant, current health and single speed modifier");
            for (int i=0; i<20; i++) {
                ResonantCreeper.prepareTracking(ordinary);
                if (!ResonantCreeper.isResonant(ordinary)) break;
                close(ordinary); ordinary = new Creeper(EntityTypes.CREEPER, level);
            }
            require(!ResonantCreeper.isResonant(ordinary), "normal creeper fixture selected");
            var negative = save(ordinary, level);
            for (int i=0; i<150; i++) {
                ordinary.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), negative));
                ResonantCreeper.prepareTracking(ordinary);
                if (ResonantCreeper.isResonant(ordinary)) throw new AssertionError("negative reload rerolled at " + i);
            }
            require(true, "150 reloads preserve the negative variant roll");
            creeper.setNoAi(true); creeper.ignite(); creeper.setSwellDir(1);
            for (int i=0; i<80; i++) creeper.tick();
            require(!creeper.isRemoved() && !creeper.isIgnited() && creeper.getSwellDir() == -1,
                    "ignition and forced swelling cannot explode the variant");
            var zombieData = new CompoundTag(); PhaseleonZombie.prepareSummon(zombieData);
            var zombie = new Zombie(level);
            zombie.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), zombieData));
            PhaseleonZombie.prepareTracking(zombie);
            require(zombie.getExperienceReward(level, player) == 100, "phase zombie native experience reward is 100");
            var held = player.getMainHandItem();
            try {
                int maximumSuspension = 0;
                for (int tier : new int[]{0, 3}) {
                    var weapon = new ItemStack(Items.NETHERITE_SWORD);
                    if (tier > 0) weapon.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                            .getOrThrow(Enchantments.LOOTING), tier);
                    player.setItemInHand(InteractionHand.MAIN_HAND, weapon);
                    for (int sample=0; sample<256; sample++) {
                        int[] counts = new int[4];
                        creeper.dropFromLootTable(level, level.damageSources().playerAttack(player), true, ResonantCreeper.LOOT, stack -> {
                            if (stack.is(Items.GUNPOWDER)) counts[0]+=stack.getCount();
                            else if (stack.is(Items.SUGAR)) counts[1]+=stack.getCount();
                            else if (stack.is(Content.DRILLING_SUSPENSION)) counts[2]+=stack.getCount();
                            else if (stack.is(Items.POTION) && stack.get(DataComponents.POTION_CONTENTS).potion()
                                    .orElseThrow().value() == Potions.STRONG_SWIFTNESS.value()) counts[3]+=stack.getCount();
                        });
                        if (!(counts[0]>=16 && counts[0]<=64+tier && counts[1]>=8 && counts[1]<=25+tier
                                && counts[2]>=1 && counts[2]<=2+tier && counts[3]==1))
                            throw new AssertionError("loot range/potion at looting " + tier + ": " + java.util.Arrays.toString(counts));
                        if (tier>0) maximumSuspension=Math.max(maximumSuspension,counts[2]);
                    }
                }
                require(maximumSuspension>2, "512 native loot rolls validate ranges, speed II potion and Looting scaling");
            } finally { player.setItemInHand(InteractionHand.MAIN_HAND, held); }
        } finally { close(creeper); close(copy); close(ordinary); }
    }

    static void blast(ServerLevel level, FakePlayer player) {
        var center = new Vec3(-600.5, 108, 480.5);
        var wall = new BlockPos(-600,108,480);
        var original = level.getBlockState(wall);
        if (!original.isAir()) throw new AssertionError("blast fixture wall must be air");
        var chestPos = new BlockPos(-599,108,480);
        var oldChest = level.getBlockState(chestPos);
        if (!oldChest.isAir() || level.getBlockEntity(chestPos) != null)
            throw new AssertionError("blast fixture chest position must be empty");
        var owner = variant(level); owner.setNoAi(true);
        var victim = new Zombie(level); victim.setNoAi(true);
        var item = new ItemEntity(level, center.x, center.y, center.z, new ItemStack(Items.DIAMOND, 3));
        var stand = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED);
        var mannequin = EntityTypes.MANNEQUIN.create(level, EntitySpawnReason.TRIGGERED);
        owner.setPos(center.add(-.6,-.9,0)); victim.setPos(center.add(2.1,-.9,0));
        item.setNoGravity(true);
        if (stand == null || mannequin == null) throw new AssertionError("blast fixture decorative entities failed to spawn");
        stand.setPos(center); mannequin.setPos(center);
        var oldPlayerPosition = player.position();
        var oldPlayerHealth = player.getHealth();
        var oldPlayerVelocity = player.getDeltaMovement();
        var oldItemVelocity = item.getDeltaMovement();
        var oldStandVelocity = stand.getDeltaMovement();
        var oldMannequinVelocity = mannequin.getDeltaMovement();
        try {
            require(CrimsonCircle.isCombatTarget(victim)
                    && CrimsonCircle.isCombatTarget(player)
                    && !CrimsonCircle.isCombatTarget(item)
                    && !CrimsonCircle.isCombatTarget(stand)
                    && !CrimsonCircle.isCombatTarget(mannequin),
                    "shared combat filter accepts mobs and players while rejecting decorations/items");
            level.addFreshEntity(owner); level.addFreshEntity(victim); level.addFreshEntity(item);
            level.addFreshEntity(stand); level.addFreshEntity(mannequin);
            player.setPos(center);
            level.setBlock(wall, Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            var chest = level.getBlockEntity(chestPos);
            if (!(chest instanceof net.minecraft.world.Container container))
                throw new AssertionError("blast fixture chest has no native container block entity");
            container.setItem(0, new ItemStack(Items.DIAMOND, 3));
            float before = victim.getHealth(), ownerBefore = owner.getHealth();
            ResonantCreeper.blast(level, center, owner);
            require(victim.getHealth()<before, "telegraphed explosion damages entities through a full stone block");
            require(owner.getHealth()<ownerBefore, "telegraphed explosion can damage the creeper itself");
            require(player.getHealth()<oldPlayerHealth, "telegraphed explosion damages players");
            require(item.isAlive() && item.getItem().getCount()==3 && item.getDeltaMovement().equals(oldItemVelocity),
                    "telegraphed explosion leaves item entities untouched");
            require(stand.isAlive() && stand.getDeltaMovement().equals(oldStandVelocity),
                    "telegraphed explosion leaves armor stands untouched");
            require(mannequin.isAlive() && mannequin.getDeltaMovement().equals(oldMannequinVelocity),
                    "telegraphed explosion leaves mannequins untouched");
            require(victim.getDeltaMovement().y>=1, "explosion adds upward knockback of one");
            require(level.getBlockState(wall).is(Blocks.STONE), "explosion preserves blocks");
            require(level.getBlockEntity(chestPos) instanceof net.minecraft.world.Container contents
                    && contents.getItem(0).is(Items.DIAMOND) && contents.getItem(0).getCount()==3,
                    "telegraphed explosion preserves block entities and their inventory");
            require(ResonantCreeper.damage(0)==16 && ResonantCreeper.damage(2)==2, "blast falloff endpoints are 16 and 2");
            require(ResonantCreeper.surfaceCenter(level,center).y==center.y+1, "no nearby surface uses the player height plus one");
        } finally {
            level.setBlock(wall, original, 3); level.setBlock(chestPos, oldChest, 3);
            owner.discard(); victim.discard(); item.discard(); stand.discard(); mannequin.discard(); close(owner);
            player.setHealth(oldPlayerHealth); player.setDeltaMovement(oldPlayerVelocity);
            player.teleportTo(level, oldPlayerPosition.x, oldPlayerPosition.y, oldPlayerPosition.z,
                    Set.of(), player.getYRot(), player.getXRot(), false);
        }
    }

    /** Two native aggro pairs verify independent attack snapshots and non-retaliation to friendly blasts. */
    static void creeperTargetIsolation(ServerLevel level) {
        var anchor = new Vec3(-600.5, 199, 480.5);
        var firstPos = anchor.add(0, -9, 0);
        var secondPos = anchor.add(0, 11, 0);
        var firstPlayer = new VulnerableProbePlayer(level,
                new GameProfile(java.util.UUID.randomUUID(), "GV2ResonantTargetA"));
        var secondPlayer = new VulnerableProbePlayer(level,
                new GameProfile(java.util.UUID.randomUUID(), "GV2ResonantTargetB"));
        Creeper first = null, second = null;
        Zombie attacker = null;
        ResonantCreeper.State firstState = null, secondState = null;
        boolean firstPlayerAdded = false, secondPlayerAdded = false;
        try {
            firstPlayer.setPos(firstPos); secondPlayer.setPos(secondPos);
            level.addNewPlayer(firstPlayer); firstPlayerAdded = true;
            level.addNewPlayer(secondPlayer); secondPlayerAdded = true;
            firstPlayer.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            secondPlayer.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);

            first = variant(level); second = variant(level);
            first.setPos(anchor); second.setPos(anchor.add(0, 2.5, 0));
            require(level.addFreshEntity(first) && level.addFreshEntity(second),
                    "two resonant creeper actors are tracked in one loaded fixture column");
            // Tracking can rebuild runtime state; capture the final per-entity instances afterward.
            ResonantCreeper.prepareTracking(first); ResonantCreeper.prepareTracking(second);
            firstState = ((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget) first)
                    .getAttached(ResonantCreeper.STATE);
            secondState = ((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget) second)
                    .getAttached(ResonantCreeper.STATE);
            require(firstState != secondState, "each resonant creeper owns an independent attack state");
            first.setTarget(firstPlayer); second.setTarget(secondPlayer);

            for (int tick = 0; tick <= 20; tick++) { firstState.tick(); secondState.tick(); }
            require(firstState.victim == firstPlayer && secondState.victim == secondPlayer,
                    "each creeper snapshots its own native aggro player");
            var firstCenter = ResonantCreeper.surfaceCenter(level, firstPlayer.position());
            var secondCenter = ResonantCreeper.surfaceCenter(level, secondPlayer.position());
            require(firstState.warnings.stream().anyMatch(warning -> warning.center().distanceTo(firstCenter) < 1e-6)
                            && secondState.warnings.stream().anyMatch(warning -> warning.center().distanceTo(secondCenter) < 1e-6),
                    "each warning line crosses its own target's position");

            first.tickCount = 20; second.tickCount = 20;
            float secondCreeperHealth = second.getHealth();
            float firstPlayerHealth = firstPlayer.getHealth(), secondPlayerHealth = secondPlayer.getHealth();
            ResonantCreeper.blast(level, anchor.add(0, 1, 0), first);
            require(second.getHealth() < secondCreeperHealth,
                    "resonant blast still damages a nearby creeper despite retaliation suppression");
            require(firstPlayer.getHealth() == firstPlayerHealth && secondPlayer.getHealth() == secondPlayerHealth,
                    "friendly blast fixture keeps both aggro players outside its damage radius");
            require(second.getLastHurtByMob() == first,
                    "friendly blast records its actual creeper attacker for native retaliation evaluation");
            ((dev.govnoshevanie2.mixin.MobTargetGoalsAccess) second).gv2$targetGoals().tick();
            require(second.getTarget() == secondPlayer,
                    "native revenge goal does not retarget a resonant creeper to another creeper");

            // These accelerated State ticks do not advance either player's native hurt cooldown.
            firstPlayer.damageCooldownTime = 0;
            secondPlayer.damageCooldownTime = 0;
            for (int tick = 21; tick <= 60; tick++) { firstState.tick(); secondState.tick(); }
            require(firstPlayer.getHealth() < firstPlayerHealth && secondPlayer.getHealth() < secondPlayerHealth,
                    "each creeper's actual warning blast damages its own aggro player: "
                            + firstPlayer.getHealth() + "/" + firstPlayerHealth + ", "
                            + secondPlayer.getHealth() + "/" + secondPlayerHealth);
            require(firstState.victim == firstPlayer && secondState.victim == secondPlayer,
                    "friendly-fire damage does not mix either creeper's attack target");
            attacker = new Zombie(level);
            attacker.setNoAi(true);
            attacker.setPos(anchor.add(2, 2.5, 0));
            require(level.addFreshEntity(attacker), "ordinary mob retaliation actor is tracked");
            second.damageCooldownTime = 0;
            second.tickCount++;
            require(second.hurtServer(level, level.damageSources().mobAttack(attacker), 1),
                    "ordinary mob can still damage a resonant creeper: health=" + second.getHealth()
                            + ", alive=" + second.isAlive() + ", removed=" + second.isRemoved()
                            + ", damageCooldownTime=" + second.damageCooldownTime);
            ((dev.govnoshevanie2.mixin.MobTargetGoalsAccess) second).gv2$targetGoals().tick();
            require(second.getTarget() == attacker && first.getTarget() == firstPlayer,
                    "ordinary mob retaliation still works without changing the other creeper's target");
            checks.add("two-creeper/two-player target isolation, friendly-blast damage, and native retaliation");
        } finally {
            if (firstState != null) firstState.close();
            if (secondState != null) secondState.close();
            if (first != null) { close(first); first.discard(); }
            if (second != null) { close(second); second.discard(); }
            if (attacker != null) attacker.discard();
            if (secondPlayerAdded) level.removePlayerImmediately(secondPlayer, Entity.RemovalReason.DISCARDED);
            if (firstPlayerAdded) level.removePlayerImmediately(firstPlayer, Entity.RemovalReason.DISCARDED);
        }
    }

    private static void attackLine(ServerLevel level, FakePlayer player) {
        var source = variant(level);
        var position = new Vec3(-600, 200, 480);
        var oldPosition = player.position(); var oldMode = player.gameMode.getGameModeForPlayer();
        var wall = new BlockPos(-600,201,473); var oldWall = level.getBlockState(wall);
        if (!oldWall.isAir() || !level.getEntitiesOfClass(Entity.class,new AABB(position,position).inflate(22,4,22)).isEmpty())
            throw new AssertionError("attack fixture is not empty");
        try {
            source.setPos(position.add(0,0,-14));
            player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL); player.setPos(position);
            source.setTarget(player); source.getRandom().setSeed(0);
            var state = ((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)source).getAttached(ResonantCreeper.STATE);
            var created = new java.util.IdentityHashMap<WarningSphere,Integer>();
            var seen = new java.util.HashSet<WarningSphere>();
            var centers = new ArrayList<Vec3>(); var ticks = new ArrayList<Integer>();
            for (int tick=0;tick<90;tick++) {
                ResonantCreeper.tick(source);
                for(var sphere:state.warnings)if(seen.add(sphere)) {
                    created.put(sphere,tick); centers.add(sphere.center()); ticks.add(tick);
                }
                var iterator = created.entrySet().iterator();
                while(iterator.hasNext()) {
                    var entry=iterator.next();
                    if(!state.warnings.contains(entry.getKey())) {
                        if(tick-entry.getValue()!=40)throw new AssertionError("sphere did not detonate exactly two seconds later");
                        iterator.remove();
                    }
                }
                if (tick == 30 || tick == 39) {
                    var first = created.entrySet().stream().filter(entry -> entry.getValue()==0).findFirst().orElseThrow().getKey();
                    if (Math.abs(first.radius()-2)>1e-6) throw new AssertionError("warning did not reach/hold radius two after 1.5 seconds");
                }
            }
            require(ticks.equals(List.of(0,10,20,30,40)), "five warnings begin exactly half a second apart");
            require(true, "warning reaches radius two in 1.5 seconds, holds, and detonates at two seconds");
            require(centers.size()==5 && centers.get(2).distanceTo(position.add(0,1,0))<1e-6,
                    "the middle explosion crosses the snapshotted player position");
            for(int i=0;i<4;i++)if(Math.abs(centers.get(i).distanceTo(centers.get(i+1))-5)>1e-6)
                throw new AssertionError("blast line spacing is not five blocks");
            require(Math.abs(centers.get(0).subtract(position).horizontalDistance()-10)<1e-6,
                    "blast line starts ten horizontal blocks from the player");
            source.setTarget(null); ResonantCreeper.tick(source);
            require(state.warnings.isEmpty(), "losing aggro immediately removes all pending warning spheres");
            source.setTarget(player); ResonantCreeper.tick(source);
            require(state.warnings.size()==1, "reacquiring a visible target starts a fresh series");
            level.setBlock(wall,Blocks.STONE.defaultBlockState(),3); source.getSensing().tick();
            for(int i=0;i<60;i++)ResonantCreeper.tick(source);
            require(state.warnings.isEmpty(), "a solid sight barrier prevents and cancels the ranged attack");
        } finally {
            source.setTarget(null); ResonantCreeper.tick(source); close(source);
            level.setBlock(wall,oldWall,3); player.setPos(oldPosition); player.gameMode.changeGameModeForPlayer(oldMode);
        }
    }

    private record Saved(BlockState state, boolean natural) {}
    private static void suspension(ServerLevel level, FakePlayer player, GameType gameType) {
        int min = level.getMinY();
        var clicked = new BlockPos(-600,min+8,486);
        var saved = new LinkedHashMap<BlockPos,Saved>();
        for (int y=min; y<=min+9; y++) for (int dx=-3; dx<=3; dx++) for (int dz=-3; dz<=3; dz++) {
            var pos=clicked.offset(dx,y-clicked.getY(),dz);
            if (level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null || level.getBlockEntity(pos)!=null)
                throw new AssertionError("unsafe suspension fixture: " + pos);
            var state=level.getBlockState(pos); saved.put(pos,new Saved(state,OreOrigins.isNatural(level,pos,state)));
        }
        AABB bounds = new AABB(clicked).inflate(10);
        Set<UUID> originalEntities = level.getEntitiesOfClass(Entity.class,bounds).stream().map(Entity::getUUID).collect(Collectors.toSet());
        var originalPosition=player.position(); var originalMode=player.gameMode.getGameModeForPlayer(); var originalHand=player.getMainHandItem();
        try {
            player.gameMode.changeGameModeForPlayer(gameType);
            var diamond=clicked.offset(0,-7,0); var ore=clicked.offset(-2,-3,-2); var copper=clicked.offset(2,-4,2);
            var outside=clicked.east(3); var above=clicked.above();
            level.setBlock(diamond,Blocks.DIAMOND_ORE.defaultBlockState(),3);
            level.setBlock(ore,Content.ORE.defaultBlockState(),3);
            level.setBlock(copper,Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState(),3);
            level.setBlock(clicked,Blocks.IRON_BLOCK.defaultBlockState(),3);
            level.setBlock(outside,Blocks.DIAMOND_ORE.defaultBlockState(),3);
            level.setBlock(above,Blocks.DIAMOND_ORE.defaultBlockState(),3);
            player.setPos(Vec3.atCenterOf(clicked).add(0,2,0));
            var stack=new ItemStack(Content.DRILLING_SUSPENSION,2); player.setItemInHand(InteractionHand.MAIN_HAND,stack);
            Vec3 activation=Vec3.atCenterOf(clicked).add(0,.5,0);
            Content.DRILLING_SUSPENSION.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(activation,Direction.UP,clicked,false)));
            require(level.getBlockState(diamond).isAir() && level.getBlockState(ore).isAir()
                    && level.getBlockState(copper).isAir() && level.getBlockState(clicked).isAir(),
                    gameType + ": suspension mines ores and full resource blocks down to world minimum");
            require(level.getBlockState(outside).is(Blocks.DIAMOND_ORE) && level.getBlockState(above).is(Blocks.DIAMOND_ORE),
                    gameType + ": suspension respects the 5x5 horizontal and clicked-height boundaries");
            require(player.getMainHandItem()==stack && stack.getCount()==(gameType==GameType.CREATIVE?2:1),
                    gameType + ": temporary tool is restored and consumption is correct");
            var generated=level.getEntitiesOfClass(Entity.class,bounds,entity->!originalEntities.contains(entity.getUUID()));
            int items=0, experience=0;
            for (var entity:generated) if (entity instanceof ItemEntity || entity instanceof ExperienceOrb) {
                var delta=entity.position().subtract(activation);
                if (!(Math.abs(delta.x)<=1.50001 && Math.abs(delta.z)<=1.50001 && delta.horizontalDistance()<=2.00001
                        && delta.y>=-1e-5 && delta.y<=4.00001)) throw new AssertionError("drop outside activation scatter: "+entity.position());
                var motion = entity.getDeltaMovement();
                if (!(Math.abs(motion.x)<=1.50001 && Math.abs(motion.z)<=1.50001 && motion.horizontalDistance()<=2.00001
                        && motion.y>=0 && motion.y<=4.00001 && motion.lengthSqr()>0))
                    throw new AssertionError("drop has no requested launch motion: " + motion);
                if(entity instanceof ItemEntity)items++;else experience++;
            }
            require(items>0 && experience>0, gameType + ": both drops and native XP appear at the activation point");
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND,originalHand);
            player.gameMode.changeGameModeForPlayer(originalMode); player.setPos(originalPosition);
            for(var entry:saved.entrySet()) {
                var pos=entry.getKey(); var state=entry.getValue();
                if(!level.getBlockState(pos).equals(state.state))level.setBlock(pos,state.state,3);
                if(state.natural)OreOrigins.markNatural(level,pos);
            }
            for(var entity:level.getEntitiesOfClass(Entity.class,bounds))
                if(!originalEntities.contains(entity.getUUID()) && (entity instanceof ItemEntity || entity instanceof ExperienceOrb))entity.discard();
        }
    }
}

