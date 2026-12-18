package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only native recipe, loot, chocolate, and Nether roof attack probe. */
public final class NetherRoofExpansionProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<Entity> owned = new ArrayList<>();
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> oldBlocks = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel nether;
    private ServerPlayer actor;
    private boolean done, forced;
    private Boolean oldMobDrops, oldSpawnMobs;
    private Blaze tower;
    private HellTower.State towerState;
    private HellTower.Flight flight;
    private long flightStarts, startedAt;
    private boolean flightStartedCheck, ownerDeathCheck;
    private int reincarnationStage;
    private long reincarnationCheckTick;
    private Throwable deferredFailure;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            try { setup(); } catch (Throwable failure) { finish(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (done || server == null || nether == null) return;
            try { advanceLifecycle(); }
            catch (Throwable failure) {
                if (flight != null && WorldAttacks.active(nether).contains(flight)) {
                    deferredFailure = failure;
                    flightStartedCheck = true;
                    if (actor != null) {
                        actor.setPos(1506.5, 200, 1508.5);
                        actor.setHealth(100);
                        actor.clearFire();
                    }
                    if (towerState != null) towerState.close();
                    if (tower != null) tower.discard();
                    ownerDeathCheck = true;
                } else finish(failure);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!done) finish(new AssertionError("Nether roof expansion probe stopped before completion"));
        });
    }

    private void setup() {
        nether = server.getLevel(Level.NETHER);
        if (nether == null) throw new AssertionError("Nether level is unavailable");
        oldMobDrops = nether.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.MOB_DROPS);
        oldSpawnMobs = nether.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS);
        nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.MOB_DROPS, true, server);
        nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, false, server);

        var profile = new GameProfile(java.util.UUID.randomUUID(), "GV2RoofExpansion");
        ProbeActors.create(nether, profile);
        actor = new VulnerableProbePlayer(nether, profile);
        new LoadedPackets(actor);
        if (Boolean.getBoolean("gv2.roofLootOnly")) {
            checkLootTables();
            finish(null);
            return;
        }
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        actor.setNoGravity(true);
        actor.setInvulnerableTime(0);
        actor.damageCooldownTime = 0;
        actor.setPos(1508.5, 200, 1508.5);
        server.getPlayerList().getPlayers().add(actor);
        actor.updateOptions(new net.minecraft.server.level.ClientInformation("en_us", 2,
                net.minecraft.world.entity.player.ChatVisiblity.FULL, true, 0,
                net.minecraft.world.entity.HumanoidArm.RIGHT, false, true,
                net.minecraft.server.level.ParticleStatus.ALL));
        nether.addNewPlayer(actor);

        long fixtureChunk = net.minecraft.world.level.ChunkPos.pack(1500 >> 4, 1500 >> 4);
        forced = !nether.getForceLoadedChunks().contains(fixtureChunk);
        if (forced) nether.setChunkForced(1500 >> 4, 1500 >> 4, true);
        nether.getChunk(1500 >> 4, 1500 >> 4);
        var saved = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,nether.registryAccess());
        actor.saveWithoutId(saved);var tag=saved.buildResult();
        var attachments=tag.getCompoundOrEmpty(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY);
        attachments.putInt("govnoshevanie2:nether_roof_trip",1);tag.put(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY,attachments);
        actor.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,nether.registryAccess(),tag));
        require(NetherRoofAccess.allow(actor),"private combat actor retains saved roof access for the fixture");
        startedAt = nether.getGameTime();

        checkChainRecipes();
        checkLootTables();
        checkChocolateUse();
        checkSpawnBiomePredicate();
        checkTowerAndFireball();
        prepareReincarnationExplosion();
        prepareFlightLifecycle();
    }

    private void checkChainRecipes() {
        checkChainRecipe("iron_chain", Items.IRON_CHAIN);
        checkChainRecipe("copper_chain", Items.COPPER_CHAIN.weathering().unaffected());
    }

    private void checkChainRecipe(String id, Item output) {
        var key = ResourceKey.create(Registries.RECIPE, Identifier.withDefaultNamespace(id));
        var holder = server.getRecipeManager().byKey(key).orElseThrow(
                () -> new AssertionError("native chain recipe is missing: minecraft:" + id));
        if (!(holder.value() instanceof ShapedRecipe recipe))
            throw new AssertionError("native chain recipe is not shaped: minecraft:" + id);
        var grid = new ArrayList<ItemStack>(java.util.Collections.nCopies(9, ItemStack.EMPTY));
        for (int y = 0; y < recipe.getHeight(); y++) for (int x = 0; x < recipe.getWidth(); x++) {
            int index = y * recipe.getWidth() + x;
            Item ingredient = recipe.getIngredients().get(index)
                    .flatMap(value -> value.items().findFirst())
                    .map(Holder::value).orElse(Items.AIR);
            grid.set(y * 3 + x, new ItemStack(ingredient));
        }
        var input = CraftingInput.of(3, 3, grid);
        ItemStack result = recipe.assemble(input);
        require(recipe.matches(input, nether) && result.is(output) && result.getCount() == 9,
                "native minecraft:" + id + " recipe crafts nine " + output);
    }

    private void checkLootTables() {
        ZombifiedPiglin piglin = own(EntityTypes.ZOMBIFIED_PIGLIN.create(nether, EntitySpawnReason.COMMAND));
        BedrockZombifiedPiglin.markNatural(piglin);
        BedrockZombifiedPiglin.prepareTracking(piglin);
        Ghast darkst = own(EntityTypes.GHAST.create(nether, EntitySpawnReason.COMMAND));
        Darkst.markNatural(darkst);
        Blaze blaze = own(EntityTypes.BLAZE.create(nether, EntitySpawnReason.COMMAND));
        HellTower.markNatural(blaze);

        Item chocolate = modItem("bedrock_chocolate");
        Item eternal = modItem("eternal_source");
        Item rods = Items.BLAZE_ROD;
        require(new ItemStack(chocolate).getMaxStackSize() == 64
                        && new ItemStack(eternal).getMaxStackSize() == 64
                        && new ItemStack(rods).getMaxStackSize() == 64,
                "all new loot items use stack size 64");

        var piglinTable = table(BedrockZombifiedPiglin.LOOT);
        var darkstTable = table(Darkst.LOOT);
        var towerTable = table(HellTower.LOOT);
        var empty = ItemStack.EMPTY;
        int chocolateMin = Integer.MAX_VALUE, chocolateMax = 0;
        for (int seed = 0; seed < 256; seed++) {
            var drops = roll(piglinTable, piglin, empty, seed + 1L);
            int amount = count(drops, chocolate);
            chocolateMin = Math.min(chocolateMin, amount); chocolateMax = Math.max(chocolateMax, amount);
            requireLootStacks(drops, "bedrock piglin");
        }
        require(chocolateMin == 1 && chocolateMax == 1,
                "bedrock piglin native loot always drops one chocolate (" + chocolateMin + "–" + chocolateMax + ")");

        ItemStack looting = lootingSword();
        int obsMin = Integer.MAX_VALUE, obsMax = 0, tearMin = Integer.MAX_VALUE, tearMax = 0;
        boolean obsLooting = false, tearLooting = false, darkstLootingBounds = true;
        for (int seed = 0; seed < 256; seed++) {
            var base = roll(darkstTable, darkst, empty, seed + 1L);
            int obs = count(base, Items.OBSIDIAN), tears = count(base, Items.GHAST_TEAR);
            obsMin = Math.min(obsMin, obs); obsMax = Math.max(obsMax, obs);
            tearMin = Math.min(tearMin, tears); tearMax = Math.max(tearMax, tears);
            requireLootStacks(base, "Darkst");
            var bonus = roll(darkstTable, darkst, looting, seed + 1L);
            int obsBonus = count(bonus, Items.OBSIDIAN), tearBonus = count(bonus, Items.GHAST_TEAR);
            darkstLootingBounds &= obsBonus >= 16 && obsBonus <= 35 && tearBonus >= 8 && tearBonus <= 19;
            obsLooting |= obsBonus > obs; tearLooting |= tearBonus > tears;
            requireLootStacks(bonus, "Darkst Looting III");
        }
        require(obsMin == 16 && obsMax == 32 && tearMin == 8 && tearMax == 16,
                "Darkst base loot reaches obsidian 16–32 and ghast tears 8–16 (observed "
                        + obsMin + "–" + obsMax + ", " + tearMin + "–" + tearMax + ")");
        require(darkstLootingBounds, "Darkst Looting III stays within bounded obsidian/tear counts");
        require(obsLooting && tearLooting, "Darkst Looting III increases both obsidian and ghast tears");
        require(true, "all sampled bedrock and Darkst loot stacks remain at or below 64");

        int rodMin = Integer.MAX_VALUE, rodMax = 0;
        boolean rodLooting = false, sourceLooting = false, towerLootingBounds = true;
        int sourceLootingMin = Integer.MAX_VALUE, sourceLootingMax = 0;
        int eternalMin = Integer.MAX_VALUE, eternalMax = 0;
        for (int seed = 0; seed < 256; seed++) {
            var base = roll(towerTable, blaze, empty, seed + 1L);
            int amount = count(base, rods), sources = count(base, eternal);
            rodMin = Math.min(rodMin, amount); rodMax = Math.max(rodMax, amount);
            eternalMin = Math.min(eternalMin, sources); eternalMax = Math.max(eternalMax, sources);
            requireLootStacks(base, "Hell Tower");
            var bonus = roll(towerTable, blaze, looting, seed + 1L);
            int looted = count(bonus, rods);
            int lootedSources = count(bonus, eternal);
            sourceLootingMin = Math.min(sourceLootingMin, lootedSources);
            sourceLootingMax = Math.max(sourceLootingMax, lootedSources);
            towerLootingBounds &= looted >= 40 && looted <= 63 && lootedSources >= 1 && lootedSources <= 4;
            rodLooting |= looted > amount;
            sourceLooting |= lootedSources > sources;
            requireLootStacks(bonus, "Hell Tower Looting III");
        }
        require(rodMin == 40 && rodMax == 60 && eternalMin == 1 && eternalMax == 1,
                "Hell Tower native loot reaches 40–60 Blaze Rods and one eternal source (observed "
                        + rodMin + "–" + rodMax + ", source " + eternalMin + "–" + eternalMax + ")");
        require(towerLootingBounds, "Hell Tower Looting III stays within Blaze Rod and source bounds");
        require(rodLooting, "Hell Tower Looting III increases Blaze Rod drops");
        require(sourceLooting && sourceLootingMin == 1 && sourceLootingMax == 4,
                "Hell Tower Looting III reaches 1-4 eternal sources across 256 native loot rolls");
        require(true, "all sampled Hell Tower loot stacks remain at or below 64");
    }

    private void checkChocolateUse() {
        var chocolate = (BedrockChocolateItem)modItem("bedrock_chocolate");
        var stack = new ItemStack(chocolate, 5);
        actor.getFoodData().setFoodLevel(0);
        actor.getFoodData().setSaturation(0);
        int duration = chocolate.getUseDuration(stack, actor);
        chocolate.onUseTick(nether, actor, stack, duration - 79);
        require(actor.getFoodData().getFoodLevel() == 0
                        && actor.getFoodData().getSaturationLevel() == 0,
                "bedrock chocolate restores no hunger before 80 use ticks");
        chocolate.onUseTick(nether, actor, stack, duration - 80);
        require(actor.getFoodData().getFoodLevel() == 1
                        && actor.getFoodData().getSaturationLevel() == 1,
                "bedrock chocolate restores one hunger point at 80 ticks");
        chocolate.onUseTick(nether, actor, stack, duration - 160);
        require(actor.getFoodData().getFoodLevel() == 2
                        && actor.getFoodData().getSaturationLevel() == 2,
                "bedrock chocolate restores one hunger point at 160 ticks with native saturation");
        ItemStack result = chocolate.finishUsingItem(stack, nether, actor);
        require(result == stack && stack.getCount() == 5,
                "finishing bedrock chocolate use preserves the original stack and count");
    }

    private void checkSpawnBiomePredicate() {
        BlockPos pos=new BlockPos(1508,130,1508);
        for (var point : List.of(pos.below(),pos)) oldBlocks.putIfAbsent(point,nether.getBlockState(point));
        nether.setBlock(pos.below(),Blocks.BEDROCK.defaultBlockState(),2);
        nether.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        var chunk=nether.getChunk(pos.getX()>>4,pos.getZ()>>4);
        var section=chunk.getSection(chunk.getSectionIndex(120));var old=section.copy();
        int qx=chunk.getPos().getMinBlockX()>>2,qz=chunk.getPos().getMinBlockZ()>>2,qy=112>>2;
        var biomes=nether.registryAccess().lookupOrThrow(Registries.BIOME);
        try{
            section.fillBiomesFromNoise((x,y,z)->biomes.getOrThrow(Biomes.WARPED_FOREST),qx,qy,qz);
            require(NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.INVERMAN,pos),"Inverman spawns over a real warped biome palette");
            section.fillBiomesFromNoise((x,y,z)->biomes.getOrThrow(Biomes.NETHER_WASTES),qx,qy,qz);
            require(!NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.INVERMAN,pos),"Inverman rejects a real Nether Wastes biome palette");
            require(NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.PIGLIN,pos),"piglin allows non-warped roof biomes");
            require(!NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.DARKST,pos),"Darkst rejects a flat roof without a nearby spike");
        }finally{section.fillBiomesFromNoise((x,y,z)->old.getNoiseBiome(x&3,y&3,z&3),qx,qy,qz);}
        var fortress=nether.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.FORTRESS).value();
        var starts=new java.util.HashMap<>(chunk.getAllStarts());
        var piece=new net.minecraft.world.level.levelgen.structure.structures.NetherFortressPieces.StartPiece(net.minecraft.util.RandomSource.create(19),pos.getX(),pos.getZ());
        var synthetic=new net.minecraft.world.level.levelgen.structure.StructureStart(fortress,chunk.getPos(),0,new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(List.of(piece)));
        try{
            chunk.setStartForStructure(fortress,synthetic);
            var box=piece.getBoundingBox();var above=new BlockPos(box.minX()+1,130,box.minZ()+1);
            for (var point : List.of(above.below(),above)) oldBlocks.putIfAbsent(point,nether.getBlockState(point));
            nether.setBlock(above.below(),Blocks.BEDROCK.defaultBlockState(),2);
            nether.setBlock(above,Blocks.AIR.defaultBlockState(),2);
            require((above.getX()>>4)==chunk.getPos().x()&&(above.getZ()>>4)==chunk.getPos().z(),"fortress control piece stays in the already loaded fixture chunk");
            require(NetherRoofMobs.maySpawnAt(nether,NetherRoofMobs.SpawnKind.TOWER,above),"tower spawns above the horizontal footprint of a native fortress piece");
            require(!NetherRoofMobs.overFortress(nether,above.offset(500,0,500)),"tower rejects columns outside the fortress without loading their chunk");
        }finally{chunk.setAllStarts(starts);}
    }

    private void checkTowerAndFireball() {
        Blaze ordinary = own(EntityTypes.BLAZE.create(nether, EntitySpawnReason.COMMAND));
        ordinary.setPos(1508.5, 200, 1508.5);ordinary.setNoAi(true);ordinary.setNoGravity(true);
        nether.addFreshEntity(ordinary);
        HellTower.prepareTracking(ordinary);
        require(!HellTower.isTower(ordinary)
                        && Math.abs(ordinary.getAttribute(Attributes.SCALE).getBaseValue() - 1.0) < 1e-6,
                "ordinary Blaze remains unmarked at native scale");

        tower = own(EntityTypes.BLAZE.create(nether, EntitySpawnReason.COMMAND));
        tower.setPos(1499.5, 200, 1499.5);tower.setNoAi(true);tower.setNoGravity(true);
        HellTower.markNatural(tower);
        nether.addFreshEntity(tower);HellTower.prepareTracking(tower);
        tower.setCustomName(net.minecraft.network.chat.Component.translatable("entity.govnoshevanie2.hell_tower"));
        tower.setCustomNameVisible(true);HellTower.prepareTracking(tower);
        require(tower.getCustomName()==null && !tower.isCustomNameVisible()
                        && tower.getName().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents name
                        && name.getKey().equals("entity.govnoshevanie2.hell_tower"),
                "Hell Tower migrates old nametags while retaining its translated entity name");
        towerState = HellTower.state(tower);
        require(HellTower.isTower(tower)
                        && Math.abs(tower.getAttribute(Attributes.SCALE).getBaseValue() - 1.5) < 1e-6,
                "Hell Tower receives scale 1.5 (marked="+HellTower.isTower(tower)+", scale="+tower.getAttribute(Attributes.SCALE).getBaseValue()+")");
        require(towerState != null && towerState.rings.length == 7,
                "Hell Tower creates exactly seven rod rings");
        int rods = 0;
        for (var ring : towerState.rings) {
            require(((Object[])ring.rods).length >= 2 && ((Object[])ring.rods).length <= 8,
                    "each Hell Tower ring contains two to eight rods");
            rods += ((Object[])ring.rods).length;
        }
        require(rods >= 14 && rods <= 56 && towerState.rodCount() == rods,
                "Hell Tower contains 14–56 orbiting rods (" + rods + ")");

        require(HellTowerFireball.DAMAGE.shouldDamageEntity(null, actor)
                        && HellTowerFireball.DAMAGE.getKnockbackMultiplier(actor) == 1,
                "Hell Tower fireball allows player damage and native knockback");
        require(!HellTowerFireball.DAMAGE.shouldDamageEntity(null, tower)
                        && HellTowerFireball.DAMAGE.getKnockbackMultiplier(tower) == 0,
                "Hell Tower fireball excludes roof mobs from damage and knockback");

        Vec3 start = new Vec3(1508.5, 200, 1508.5);
        Vec3 destination = new Vec3(1510.5, 200, 1510.5);
        int ticks = HellTowerPaths.flightTicks(start, destination);
        var path = HellTowerFireball.predict(nether, ordinary, start, destination);
        require(path.size() == ticks + 1 && path.getFirst().equals(start)
                        && path.getLast().distanceTo(destination) < 1e-6,
                "native fireball path clips the fixed parabolic trajectory in loaded chunks");
        boolean rises = false;
        for (int i = 0; i < path.size(); i++) {
            require(HellTowerFireball.loaded(nether, new AABB(path.get(i), path.get(i))),
                    "parabolic path point " + i + " remains in a loaded chunk");
            Vec3 expected = HellTowerPaths.parabola(start, destination, i / (double)ticks);
            require(path.get(i).distanceTo(expected) < 1e-6,
                    "fireball path point " + i + " uses the shared parabola and collider clip");
            rises |= path.get(i).y > start.y;
        }
        require(rises, "Hell Tower fireball trajectory rises above its endpoints");

        checkTowerVolleyCadence();
        checkTowerRingPaths();
        checkFireballFlightDurations();

        int farX = 1000000 >> 4, farZ = 1000000 >> 4;
        boolean farWasLoaded = nether.getChunkSource().getChunkNow(farX, farZ) != null;
        var failed = HellTowerFireball.predict(nether, ordinary, start, new Vec3(1000000, 200, 1000000));
        require(failed.isEmpty(), "fireball prediction fails closed when the path leaves loaded chunks");
        require(farWasLoaded == (nether.getChunkSource().getChunkNow(farX, farZ) != null),
                "failed fireball prediction does not load its distant destination chunk");
        HellTowerObstacleProbe.check(nether, towerState, checks::add);
    }

    private void checkTowerVolleyCadence() {
        Vec3 oldPosition=actor.position();
        // Keep the cadence target beyond orbit-contact range while manually
        // advancing the tower clock without advancing native hurt timers.
        actor.setPos(tower.getX()+30,tower.getY(),tower.getZ());
        BlockPos targetFloor = BlockPos.containing(actor.getX(), actor.getY() - 1, actor.getZ());
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
            var floor=targetFloor.offset(dx,0,dz);
            oldBlocks.putIfAbsent(floor,nether.getBlockState(floor));
            nether.setBlock(floor,Blocks.BEDROCK.defaultBlockState(),3);
        }

        int oldAge = towerState.age;
        int oldNextVolley = towerState.nextVolley, oldShotWait = towerState.shotWait;
        int oldVolleyShots = towerState.volleyShots;
        int[] oldRingWaits = new int[towerState.rings.length];
        for (int i = 0; i < oldRingWaits.length; i++) oldRingWaits[i] = towerState.rings[i].attackWait;
        boolean oldNoAi = tower.isNoAi();
        var oldTarget = tower.getTarget();
        var existingEffects = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<WorldAttacks.Effect, Boolean>());
        existingEffects.addAll(WorldAttacks.active(nether));
        var ownedAttacks = new ArrayList<WorldAttacks.Effect>();
        try {
            tower.setNoAi(false);
            tower.setTarget(actor);
            require(MobVariant.attackTarget(tower)==actor,"cadence target accepted: ownerAlive="+tower.isAlive()
                    +", noAI="+tower.isNoAi()+", target="+tower.getTarget()+", actorAlive="+actor.isAlive()
                    +", creative="+actor.isCreative()+", spectator="+actor.isSpectator()+", hp="+actor.getHealth());
            towerState.age = 0;
            for (int i = 0; i < towerState.rings.length; i++) towerState.rings[i].attackWait = 100 + i * 20;
            towerState.nextVolley = 120;
            towerState.volleyShots = 0;
            towerState.shotWait = 0;

            var shotTicks = new ArrayList<Integer>();
            boolean fireballDuringFirstRingFlight = false;
            for (int tick = 1; tick <= 450; tick++) {
                int shotsBefore = towerState.volleyShots;
                towerState.tick();
                int activeShots = 0;
                for (var effect : WorldAttacks.active(nether)) {
                    if (!existingEffects.contains(effect) && !ownedAttacks.contains(effect)) ownedAttacks.add(effect);
                    if (!existingEffects.contains(effect) && effect instanceof HellTowerFireball fireball && !fireball.closed) {
                        activeShots++;
                        fireball.close();
                    }
                }
                if (towerState.volleyShots < shotsBefore || (shotsBefore == 0 && towerState.volleyShots == 2)) {
                    require(activeShots == 1,
                            "each Hell Tower volley transition emits exactly one fireball: age="+towerState.age+", active="+activeShots);
                    shotTicks.add(towerState.age);
                    if (towerState.age == 120)
                        fireballDuringFirstRingFlight = towerState.rings[0].flight != null
                                && !towerState.rings[0].flight.closed;
                } else if (activeShots != 0)
                    throw new AssertionError("Hell Tower emitted an extra fireball between volley transitions");
            }
            require(shotTicks.equals(List.of(120, 141, 162, 320, 341, 362)),
                    "Hell Tower fires three shots 21 ticks apart and starts volleys 200 ticks apart ("
                            + shotTicks + ")");
            require(fireballDuringFirstRingFlight,
                    "Hell Tower fires its age-120 fireball while the first rod flight remains active");
            var launchAges = new ArrayList<Integer>();
            for (var effect : ownedAttacks) if (effect instanceof HellTower.Flight rodFlight)
                launchAges.add(rodFlight.launch);
            require(launchAges.size() == 7,
                    "Hell Tower independently launches all seven ring flights at their staggered waits (" + launchAges + ")");
            var sortedLaunchAges = launchAges.stream().sorted().toList();
            require(sortedLaunchAges.size() == 7 && sortedLaunchAges.getFirst() == 140
                            && sortedLaunchAges.getLast() == 260,
                    "independent ring waits produce distinct launch instants from age 140 to 260 (" + sortedLaunchAges + ")");
        } finally {
            for (var effect : ownedAttacks) effect.close();
            towerState.age = oldAge;
            for (int i = 0; i < oldRingWaits.length; i++) towerState.rings[i].attackWait = oldRingWaits[i];
            towerState.nextVolley = oldNextVolley;
            towerState.shotWait = oldShotWait;
            towerState.volleyShots = oldVolleyShots;
            tower.setTarget(oldTarget);
            tower.setNoAi(oldNoAi);
            actor.setPos(oldPosition);
            for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
                var floor=targetFloor.offset(dx,0,dz);nether.setBlock(floor,oldBlocks.get(floor),3);
            }
        }
    }

    private void checkTowerRingPaths() {
        var ring = towerState.rings[0];
        boolean oldNoAi = tower.isNoAi();
        int oldWait = ring.attackWait;
        int oldAge = towerState.age;
        int oldNextVolley = towerState.nextVolley, oldShotWait = towerState.shotWait;
        int oldVolleyShots = towerState.volleyShots;
        var oldTarget = tower.getTarget();
        var existingEffects = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<WorldAttacks.Effect, Boolean>());
        existingEffects.addAll(WorldAttacks.active(nether));
        var created = new ArrayList<HellTower.Flight>();
        var createdEffects = new ArrayList<WorldAttacks.Effect>();
        try {
            tower.setNoAi(false);
            tower.setTarget(actor);
            towerState.age = 300;
            towerState.nextVolley = Integer.MAX_VALUE;
            towerState.volleyShots = 0;
            towerState.shotWait = 0;
            ring.attackWait = 1;
            towerState.tick();
            require(ring.attackWait >= 100 && ring.attackWait <= 500,
                    "Hell Tower ring rearms its independent attack wait within 100 to 500 ticks (" + ring.attackWait + ")");
            for (var effect : WorldAttacks.active(nether)) if (!existingEffects.contains(effect)) {
                createdEffects.add(effect);
                if (effect instanceof HellTower.Flight rodFlight) created.add(rodFlight);
            }
            require(created.size() == 1, "a ready Hell Tower ring plans exactly one rod flight");
            if (created.isEmpty()) return;
            var flight = created.getFirst();
            require(flight.paths.length >= 2 && flight.paths.length <= 8 && flight.paths[0].length == HellTowerPaths.RIBBON_TICKS + 1,
                    "planned Hell Tower rod flight has one shared-length path per ring rod");
            boolean finitePaths = true;
            for (Vec3[] rodPath : flight.paths) for (Vec3 point : rodPath)
                finitePaths &= point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
            require(finitePaths, "all planned Hell Tower rod path points are finite");
            require(flight.paths[0][0].distanceTo(ring.orbit(0, flight.launch)) < 1e-6
                            && flight.paths[0][HellTowerPaths.RIBBON_TICKS].distanceTo(ring.orbit(0, flight.launch + HellTowerPaths.RIBBON_TICKS)) < 1e-6,
                    "Hell Tower rod path begins and rejoins its orbit");
            boolean sharedArc = true;
            for (int i = 1; i < flight.paths.length; i++) for (int tick = 2 * i; tick <= 2 * i + flight.sharedTicks; tick++)
                sharedArc &= flight.paths[i][tick] == flight.paths[0][tick - 2 * i];
            require(sharedArc, "staggered rods share identical common-arc Vec3 samples");
            require(flight.windupScale >= 1.1 && flight.windupScale <= 1.6,
                    "Hell Tower windup expansion stays between 1.1 and 1.6 (" + flight.windupScale + ")");
            require(flight.warnings.length == HellTowerPaths.RIBBON_TICKS
                            && getClass().getResource("/assets/govnoshevanie2/models/item/hell_tower_warning_line.json") != null
                            && getClass().getResource("/assets/govnoshevanie2/items/hell_tower_warning_line.json") != null,
                    "Hell Tower warning uses the registered line model and item definition");
        } finally {
            for (var effect : createdEffects) effect.close();
            ring.attackWait = oldWait;
            towerState.age = oldAge;
            towerState.nextVolley = oldNextVolley;
            towerState.shotWait = oldShotWait;
            towerState.volleyShots = oldVolleyShots;
            tower.setTarget(oldTarget);
            tower.setNoAi(oldNoAi);
        }
    }

    private void checkFireballFlightDurations() {
        double[] distances = {0, 1, 15.3, 136, 500};
        for (double distance : distances) {
            Vec3 start = Vec3.ZERO, end = new Vec3(distance, 0, 0);
            int oldDuration = Math.max(18, Math.min(160, (int)Math.ceil(distance / .85)));
            require(HellTowerPaths.flightTicks(start, end) == 2 * oldDuration,
                    "Hell Tower fireball flight duration doubles the old duration at distance " + distance);
        }
        require(HellTowerPaths.flightTicks(Vec3.ZERO, new Vec3(10000, 0, 0)) == 320,
                "Hell Tower fireball flight duration caps at 320 ticks");
    }

    private void prepareFlightLifecycle() {
        Vec3 point = new Vec3(1508.5, 201, 1508.5);
        Vec3[][] path = new Vec3[1][HellTowerPaths.RIBBON_TICKS + 1];
        java.util.Arrays.fill(path[0], point);
        var ring = towerState.rings[0];
        flight = new HellTower.Flight(ring, towerState.age + HellTowerPaths.TELEGRAPH_TICKS, path);
        ring.flight = flight;
        WorldAttacks.add(nether, flight);
        flightStarts = flight.starts;
        require(flightStarts - nether.getGameTime() == 40,
                "Hell Tower rod flight registers an exact 40 tick telegraph");
        require(!flight.tick() && flight.tick == 0,
                "emitted rod flight remains stationary during its telegraph");
        actor.setPos(point.x, point.y-1, point.z);
        actor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        actor.setHealth(100);
        actor.clearFire();
        actor.setInvulnerableTime(0);
        actor.damageCooldownTime = 0;
    }

    private void advanceLifecycle() {
        long now = nether.getGameTime();
        if (reincarnationStage == 0) {
            runReincarnationExplosion(true);
            return;
        }
        if (reincarnationStage == 1 && now >= reincarnationCheckTick) {
            require(actor.level() != nether && actor.isAlive(),
                    "last-charge reincarnation changes dimension after explosion returns");
            checkReincarnationInventory();
            var boots = actor.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET);
            require(AdvancedArmor.charges(AdvancedArmor.settings(boots), server.overworld().getGameTime()) == 0,
                    "last reincarnation charge is consumed exactly once");
            actor.teleport(new net.minecraft.world.level.portal.TeleportTransition(nether,new Vec3(1506.5,200,1508.5),Vec3.ZERO,0,0,
                    net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            restoreFixtureRoofAccess();
            runReincarnationExplosion(false);
            return;
        }
        if (reincarnationStage == 2 && now >= reincarnationCheckTick) {
            require(actor.level() == nether && actor.isAlive(),
                    "two-charge reincarnation does not change dimension");
            checkReincarnationInventory();
            require(AdvancedArmor.charges(AdvancedArmor.settings(actor.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET)), server.overworld().getGameTime()) == 1,
                    "two-charge reincarnation consumes exactly one charge");
            actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET,ItemStack.EMPTY);
            restoreFixtureRoofAccess();
            actor.setNoGravity(true);
            actor.hasChangedDimension();actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            actor.getAbilities().invulnerable=false;
            actor.removeAllEffects();actor.setAbsorptionAmount(0);
            actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
            actor.setPos(1508.5, 200, 1508.5);actor.setHealth(100);actor.clearFire();
            reincarnationStage = 3;
        }
        if (reincarnationStage < 3) return;
        if (!flightStartedCheck && now >= flightStarts) {
            require(flight != null && flight.tick == 1,
                    "rod flight begins on the tick after its 40 tick warning");
            if(actor.getHealth()==100){
                var box=new AABB(new Vec3(1508.5,200,1508.5),new Vec3(1508.5,200,1508.5)).inflate(1);
                var found=nether.getEntities(tower,box,e->CrimsonCircle.isCombatTarget(e)&&e.isAlive()&&!e.isSpectator()&&!NetherRoofMobs.isRoofMob(e));
                boolean direct=actor.hurtServer(nether,nether.damageSources().mobProjectile(flight.source,tower),12);
                throw new AssertionError("rod miss diagnostics targets="+found+" bbox="+actor.getBoundingBox()+" alive="+actor.isAlive()+" spectator="+actor.isSpectator()+" direct="+direct+" health="+actor.getHealth()+" tick="+flight.tick+" point="+flight.previousPoints[0]+" owner="+tower.position()+" planned="+flight.plannedOrigin);
            }
            float expected= switch(nether.getDifficulty()){case EASY->7;case HARD->18;default->12;};
            require(Math.abs(actor.getHealth() - (100-expected)) < .01f && actor.getRemainingFireTicks() >= 399,
                    "Hell Tower rod projectile deals 12 damage and ignites for 20 seconds (health="
                            + actor.getHealth() + ", position="+actor.position()+", fire=" + actor.getRemainingFireTicks() + ")");
            flightStartedCheck = true;
            actor.setPos(1506.5, 200, 1508.5);
            actor.setHealth(100);
            actor.clearFire();
            towerState.close();
            tower.discard();
            require(WorldAttacks.active(nether).contains(flight),
                    "emitted rod flight survives its owner closing and death");
            ownerDeathCheck = true;
        }
        if (ownerDeathCheck && !WorldAttacks.active(nether).contains(flight)) {
            require(flight.tick >= HellTowerPaths.RIBBON_TICKS,
                    "emitted rod flight completes its full 60 tick path before cleanup");
            finish(deferredFailure);
            return;
        }
        if (now - startedAt > 180) finish(deferredFailure == null
                ? new AssertionError("Hell Tower telegraph/flight lifecycle timed out at tick " + flight.tick)
                : deferredFailure);
    }

    private void prepareReincarnationExplosion() {
        var boots = new ItemStack(modItem("advanced_boots"));
        boots.set(Content.ADVANCED_ARMOR_SETTINGS,new AdvancedArmor.Settings(16,0,0));
        actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET,boots);
        actor.getInventory().setItem(30,new ItemStack(Items.DIAMOND,17));
        actor.totalExperience=1234;actor.experienceLevel=30;actor.experienceProgress=.25f;
        require(AdvancedArmor.equipped(actor,net.minecraft.world.entity.EquipmentSlot.FEET,AdvancedArmor.Ability.REINCARNATION),
                "probe player can equip reincarnation boots");
    }

    private void runReincarnationExplosion(boolean lastCharge) {
        long now = server.overworld().getGameTime();
        var boots = new ItemStack(modItem("advanced_boots"));
        boots.set(Content.ADVANCED_ARMOR_SETTINGS,new AdvancedArmor.Settings(16,now+(lastCharge?AdvancedArmor.RECHARGE:0),now));
        actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET,boots);
        actor.setPos(1508.5,200,1508.5);actor.setHealth(1);actor.clearFire();
        actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
        nether.explode(tower,nether.damageSources().explosion(tower,tower),HellTowerFireball.DAMAGE,
                actor.position(),4.0F,true,Level.ExplosionInteraction.MOB);
        require(actor.isAlive() && actor.level()==nether,
                "reincarnation explosion returns without synchronous dimension transfer (lastCharge="+lastCharge+")");
        if(lastCharge) {
            actor.setInvulnerableTime(0);actor.damageCooldownTime=0;
            actor.hurtServer(nether,nether.damageSources().mobAttack(tower),10000);
            require(actor.isAlive()&&AdvancedArmor.charges(AdvancedArmor.settings(boots),now)==0,
                    "another lethal hit before the pending transfer cannot kill or consume another charge");
        }
        reincarnationCheckTick=nether.getGameTime()+1;
        reincarnationStage=lastCharge?1:2;
    }

    private void checkReincarnationInventory() {
        require(actor.getInventory().getItem(30).is(Items.DIAMOND)&&actor.getInventory().getItem(30).getCount()==17
                        &&actor.totalExperience==1234&&actor.experienceLevel==30&&actor.experienceProgress==.25f,
                "explosion reincarnation preserves the exact inventory stack and XP state");
    }

    private void restoreFixtureRoofAccess() {
        var saved=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,nether.registryAccess());
        actor.saveWithoutId(saved);var tag=saved.buildResult();
        var attachments=tag.getCompoundOrEmpty(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY);
        attachments.putInt("govnoshevanie2:nether_roof_trip",1);
        tag.put(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY,attachments);
        actor.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,nether.registryAccess(),tag));
        require(NetherRoofAccess.allow(actor),"fixture roof access restored after deliberate cross-dimension reincarnation");
    }

    private ItemStack lootingSword() {
        ItemStack tool = new ItemStack(Items.DIAMOND_SWORD);
        tool.enchant(nether.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.LOOTING), 3);
        return tool;
    }

    private LootTable table(ResourceKey<LootTable> key) {
        return server.reloadableRegistries().getLootTable(key);
    }

    private List<ItemStack> roll(LootTable table, Entity subject, ItemStack tool, long seed) {
        var builder = new LootParams.Builder(nether)
                .withParameter(LootContextParams.THIS_ENTITY, subject)
                .withParameter(LootContextParams.ORIGIN, subject.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, nether.damageSources().playerAttack(actor))
                .withParameter(LootContextParams.ATTACKING_ENTITY, actor)
                .withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, actor)
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, actor);
        var previous=actor.getMainHandItem();actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,tool);
        try{return table.getRandomItems(builder.create(LootContextParamSets.ENTITY), seed);}
        finally{actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,previous);}
    }

    private Item modItem(String id) {
        Item item = BuiltInRegistries.ITEM.get(Govnoshevanie2.id(id)).orElseThrow().value();
        if (item == Items.AIR) throw new AssertionError("missing registered item: govnoshevanie2:" + id);
        return item;
    }

    private static int count(List<ItemStack> drops, Item item) {
        return drops.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private void requireLootStacks(List<ItemStack> drops, String name) {
        for (ItemStack stack : drops)
            if (stack.getMaxStackSize() != 64 || stack.getCount() > 64)
                throw new AssertionError(name + " loot stack exceeds max size 64: " + stack);
    }

    private <T extends Entity> T own(T entity) {
        if (entity == null) throw new AssertionError("native entity factory returned null");
        owned.add(entity);
        return entity;
    }

    private void require(boolean valid, String text) {
        if (!valid) throw new AssertionError(text);
        checks.add(text);
    }

    private static final class LoadedPackets extends net.minecraft.server.network.ServerGamePacketListenerImpl
            implements net.fabricmc.fabric.impl.networking.UntrackedPacketListener {
        LoadedPackets(ServerPlayer player) {
            super(player.level().getServer(), new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),
                    player, net.minecraft.server.network.CommonListenerCookie.createInitial(player.getGameProfile(), false));
            player.connection = this;
        }
        @Override public boolean hasClientLoaded() { return true; }
        @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
        @Override public boolean isAcceptingMessages() { return true; }
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (failure != null) failure.printStackTrace();
        if (towerState != null) towerState.close();
        if (nether != null && forced)
            nether.setChunkForced(1500 >> 4, 1500 >> 4, false);
        if (nether != null && oldMobDrops != null)
            nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.MOB_DROPS, oldMobDrops, server);
        if (nether != null && oldSpawnMobs != null)
            nether.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, oldSpawnMobs, server);
        if (nether != null) for (var entry : oldBlocks.entrySet())
            nether.setBlock(entry.getKey(), entry.getValue(), 3);
        for (Entity entity : owned) entity.discard();
        if (actor != null) {
            server.getPlayerList().getPlayers().remove(actor);
            actor.discard();
        }
        try {
            var result = new LinkedHashMap<String, Object>();
            result.put("mode", Boolean.getBoolean("gv2.roofLootOnly") ? "nether-roof-loot" : "nether-roof-expansion");
            result.put("status", failure == null ? "PASS" : "FAIL");
            result.put("checks", checks);
            if (failure != null) result.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
        } catch (Exception error) { throw new RuntimeException(error); }
    }
}
