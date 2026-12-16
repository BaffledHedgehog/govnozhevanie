package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Native 26.3 probe for saved Nexus loot migration, special rewards and summon catalogue. */
public final class NexusRewardsProbe implements ModInitializer {
    private int age;private boolean finished,wasForced;private net.minecraft.world.level.ChunkPos forced;
    private java.util.concurrent.CompletableFuture<?> loaded;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if(finished||++age<100)return;
            if(loaded==null){
                var at=server.overworld().getRespawnData().pos();
                forced=new net.minecraft.world.level.ChunkPos(at.getX()>>4,at.getZ()>>4);
                wasForced=server.overworld().getForceLoadedChunks().contains(forced.pack());
                server.overworld().getChunkSource().updateChunkForced(forced,true);
                loaded=server.overworld().getChunkSource().getChunkFuture(forced.x(),forced.z(),net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
                return;
            }
            if(!loaded.isDone())return;
            finished=true;
            var checks = new ArrayList<String>();
            String error = "";
            try {
                loaded.join();
                checkDefinitions(server, checks);
                checkLoot(server, checks);
                checkSummons(server.overworld(), checks);
                NexusActionChecks.run(server, checks);
                NexusArtifactChecks.run(server, checks);
            } catch (Throwable failure) {
                error = failure.toString();
                failure.printStackTrace();
            } finally {
                if(!wasForced)server.overworld().getChunkSource().updateChunkForced(forced,false);
            }
            try {
                Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(Map.of(
                        "status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error)));
            } catch (Exception failure) { throw new RuntimeException(failure); }
        });
    }

    private static void checkDefinitions(net.minecraft.server.MinecraftServer server, List<String> checks) {
        NexusProfile profile = NexusProfile.create(9127, 0x4e58524557415244L, 9127, 0);
        NexusCompiler.Result result = NexusCompiler.compile(server, profile, null);
        JsonArray definitions = result.definitions().deepCopy();
        var old = new HashMap<String, JsonObject>();
        for (var element : definitions) {
            var definition = element.getAsJsonObject();
            old.put(definition.get("id").getAsString(), definition.deepCopy());
            if (!Registries.LOOT_TABLE.identifier().toString().equals(definition.get("registry").getAsString())) continue;
            String id = definition.get("id").getAsString();
            for (int index = 0; index < 8; index++) {
                if (!id.equals(profile.key("loot/entity/" + index).toString())) continue;
                JsonArray entries = new JsonArray();
                entries.add(NexusJson.object("type", "minecraft:item", "name", "minecraft:diamond"));
                JsonArray pools = new JsonArray(); pools.add(NexusJson.object("rolls", 1, "entries", entries));
                definition.add("value", NexusJson.object("pools", pools));
            }
        }
        int changed = NexusSpecialMobs.rewriteEntityLootDefinitions(profile, definitions);
        require(changed == 8, "legacy repair must replace exactly eight saved entity tables; changed=" + changed);
        var repaired = new HashMap<String, JsonObject>();
        for (var element : definitions) {
            var definition = element.getAsJsonObject();
            String id = definition.get("id").getAsString();
            repaired.put(id, definition);
            if (!id.startsWith(profile.key("loot/entity/").toString()))
                require(definition.equals(old.get(id)), "migration changed non-entity saved definition " + id);
        }
        for (int i = 0; i < 8; i++) {
            String id = profile.key("loot/entity/" + i).toString();
            JsonObject definition = repaired.get(id);
            require(definition != null && id.equals(definition.get("id").getAsString()), "migration removed a registry key");
            NexusJson.decode(LootTable.DIRECT_CODEC, definition.get("value"), result.access());
        }
        require(NexusSpecialMobs.rewriteEntityLootDefinitions(profile, definitions) == 0,
                "legacy repair must be idempotent");
        checks.add("old compiled definitions repair only loot/entity/0..7, retain keys and native codec validity");
    }

    private static void checkLoot(net.minecraft.server.MinecraftServer server, List<String> checks) {
        ServerLevel level = server.overworld();
        NexusProfile profile = NexusProfile.create(9128, 0x4e58524557415245L, 9128, 0);
        NexusCompiler.Result compiled = NexusCompiler.compile(server, profile, null);
        BlockPos pos = level.getRespawnData().pos().above(3);
        var ordinary = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        var special = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        require(ordinary != null && special != null, "zombie test entities failed to create");
        special.addTag("gv2_nexus_special_1");
        var vanillaKey = ResourceKey.create(Registries.LOOT_TABLE, Identifier.withDefaultNamespace("entities/zombie"));
        var ordinaryTable = NexusLoot.entityTable(profile, pos, ordinary, Optional.of(vanillaKey));
        var specialTable = NexusLoot.entityTable(profile, pos, special, Optional.of(vanillaKey));
        require(ordinaryTable.equals(Optional.of(vanillaKey)), "ordinary Nexus mob lost original vanilla loot table");
        require(specialTable.isPresent() && specialTable.get().equals(NexusLoot.table(profile, pos, true)),
                "marked special did not select its generated Nexus table");
        require(NexusLoot.entityTable(profile, pos, special, Optional.empty()).isEmpty(),
                "special table must not replace an originally empty table");
        var table = compiled.access().lookupOrThrow(Registries.LOOT_TABLE).getOrThrow(specialTable.orElseThrow()).value();
        var vanillaTable = level.getServer().reloadableRegistries().getLootTable(vanillaKey);
        require(vanillaTable != LootTable.EMPTY, "vanilla zombie control table is not loaded");

        var ordinaryParams = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, ordinary)
                .withParameter(LootContextParams.ORIGIN, ordinary.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().generic())
                .create(LootContextParamSets.ENTITY);
        Set<net.minecraft.world.item.Item> zombieDrops = Set.of(Items.ROTTEN_FLESH, Items.IRON_INGOT, Items.CARROT, Items.POTATO);
        for (long seed = 0; seed < 128; seed++) for (ItemStack drop : vanillaTable.getRandomItems(ordinaryParams, seed)) {
            if(drop.isEmpty())continue;
            require(zombieDrops.contains(drop.getItem()) && !NexusArtifacts.isArtifact(drop),
                    "ordinary mob did not retain its vanilla zombie loot: " + drop);
        }

        var params = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, special)
                .withParameter(LootContextParams.ORIGIN, special.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().generic())
                .create(LootContextParamSets.ENTITY);
        var allowed = Set.copyOf(NexusSpecialMobs.lootItems());
        int books = 0, resources = 0;
        boolean artifactStackLifecycleChecked = false;
        for (long seed = 0; seed < 5000; seed++) {
            for (ItemStack drop : table.getRandomItems(params, seed)) {
                if(drop.isEmpty())continue;
                if (drop.is(Items.ENCHANTED_BOOK)) {
                    books++;
                    require(NexusArtifacts.isArtifact(drop), "generated enchanted book lacks artifact marker");
                    require(drop.getCount() == 1 && drop.getMaxStackSize() == 1,
                            "artifact book must have count/max-stack one");
                    if (!artifactStackLifecycleChecked) {
                        checkStackLifecycle(level, drop);
                        artifactStackLifecycleChecked = true;
                    }
                    require(drop.getOrDefault(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,
                                    net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).size() > 0,
                            "set_enchantments did not put enchantment on stored_enchantments");
                    var marker = drop.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                            .copyTag().getCompoundOrEmpty("gv2_nexus_artifact");
                    double quality = marker.getDoubleOr("quality", -1);
                    var stored = drop.getOrDefault(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,
                            net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
                    var enchantment = stored.keySet().iterator().next();
                    int levelForQuality = stored.getLevel(enchantment);
                    String enchantmentId = enchantment.unwrapKey().orElseThrow().identifier().toString();
                    double expectedQuality = NexusArtifactQuality.qualityFromUtility(NexusArtifacts.utility(drop,server,0));
                    require(Math.abs(quality - expectedQuality)<1e-8, "artifact quality does not reflect generated enchantment benefits");
                    var lore = drop.getOrDefault(net.minecraft.core.component.DataComponents.LORE, ItemLore.EMPTY).lines();
                    require(lore.size() >= 4 && drop.has(Content.NEXUS_ABILITY), "artifact must include its trigger/effect, Artifact and quality lore");
                } else {
                    resources++;
                    require(allowed.contains(drop.getItem()), "special table dropped outside resource whitelist: " + drop);
                    require(drop.getCount() >= 1 && drop.getCount() <= 3 && !NexusArtifacts.isArtifact(drop),
                            "ordinary special-mob resources must stay stackable and unmarked");
                }
            }
        }
        require(books >= 8 && resources >= 5000, "native rare/resource loot rolls were not observed: books=" + books);
        require(artifactStackLifecycleChecked, "no artifact book was available for stack lifecycle checks");
        checks.add("128 vanilla zombie controls and 5000 special-table rolls preserve original drops and unstackable artifact books across copy, split, template and save codec");
    }

    private static void checkStackLifecycle(ServerLevel level, ItemStack artifact) {
        require(artifact.getMaxStackSize() == 1 && artifact.getCount() == 1,
                "generated artifact was normalized to a stackable size");
        ItemStack copy = artifact.copy();
        require(copy.getMaxStackSize() == 1 && copy.getCount() == 1, "artifact copy lost max-stack one");
        ItemStack split = copy.split(1);
        require(split.getMaxStackSize() == 1 && split.getCount() == 1,
                "artifact split lost max-stack one or its single count");
        ItemStack fromTemplate = ItemStackTemplate.fromNonEmptyStack(artifact).create();
        require(fromTemplate.getMaxStackSize() == 1 && fromTemplate.getCount() == 1,
                "artifact ItemStackTemplate roundtrip lost max-stack one");
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ItemStack restored = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, artifact).getOrThrow()).getOrThrow();
        require(restored.getMaxStackSize() == 1 && restored.getCount() == 1 && NexusArtifacts.isArtifact(restored),
                "artifact save codec roundtrip lost single-stack metadata");

        ItemStack ordinaryBook = new ItemStack(Items.ENCHANTED_BOOK, 2);
        require(ordinaryBook.getMaxStackSize() == 64, "ordinary enchanted books lost vanilla stack size");
        ItemStack ordinaryCopy = ordinaryBook.copy();
        require(ordinaryCopy.getMaxStackSize() == 64 && ordinaryCopy.getCount() == 2,
                "ordinary enchanted book copy changed vanilla stack size");
        ItemStack ordinarySplit = ordinaryCopy.split(1);
        require(ordinarySplit.getMaxStackSize() == 64 && ordinarySplit.getCount() == 1,
                "ordinary enchanted book split changed vanilla stack size");
        ItemStack ordinaryTemplate = ItemStackTemplate.fromNonEmptyStack(ordinaryBook).create();
        require(ordinaryTemplate.getMaxStackSize() == 64 && ordinaryTemplate.getCount() == 2,
                "ordinary enchanted book template roundtrip changed vanilla stack size");
        ItemStack ordinaryRestored = ItemStack.CODEC.parse(ops,
                ItemStack.CODEC.encodeStart(ops, ordinaryBook).getOrThrow()).getOrThrow();
        require(ordinaryRestored.getMaxStackSize() == 64 && ordinaryRestored.getCount() == 2,
                "ordinary enchanted book save codec roundtrip changed vanilla stack size");
    }

    private static void checkSummons(ServerLevel level, List<String> checks) throws Exception {
        var catalog = MobSummons.catalog();
        require(catalog.size() == 16, "summon catalogue should keep 14 existing IDs plus two special slots: " + catalog.size());
        var baseIds = catalog.stream().map(definition -> definition.id().toString())
                .filter(id -> !id.equals("gv2:player_corpse") && !id.startsWith("gv2:nexus_special_"))
                .toList();
        Set<String> seen = new HashSet<>();
        for (long seed = 0; seed < 2048; seed++) {
            var selected = NexusEcologyRules.selectIds(seed, baseIds);
            require(!selected.isEmpty() && selected.size() <= baseIds.size(), "native catalog subset outside 1..N");
            seen.addAll(selected);
            boolean slotTwo = NexusEcologyRules.slotAvailable(seed, 2);
            require(NexusSpecialMobRules.summonSpeciesIndex(seed, 2) >= 0,
                    "manual slot-2 summon must resolve in one-slot worlds");
            require(NexusEcologyRules.withinCaps(0, 0, 0, "gv2:phaseleon_zombie"), "spawn should fit empty caps");
            require(!NexusEcologyRules.withinCaps(NexusEcologyRules.MAX_WORLD_MOBS, 0, 0, "gv2:phaseleon_zombie"),
                    "world cap ignored");
            require(!NexusEcologyRules.withinCaps(0, 0, 1, slotTwo ? "gv2:nexus_special_2" : "gv2:nexus_special_1"),
                    "special cap ignored");
        }
        require(seen.size() == 13, "native registered mob catalogue contains unreachable variants: " + seen);

        BlockPos spawn = level.getRespawnData().pos();
        require(level.getChunkSource().getChunkNow(spawn.getX() >> 4, spawn.getZ() >> 4) != null,
                "native summon fixture spawn chunk is not already loaded");
        int index = 0;
        for (var definition : catalog) {
            if (definition.id().getPath().equals("player_corpse")) continue;
            var position = new net.minecraft.world.phys.Vec3(spawn.getX() + .5, spawn.getY() + 8 + index % 20,
                    spawn.getZ() + .5);
            Entity entity = MobSummons.summon(level, definition.id(), position, new CompoundTag());
            try {
                require(entity instanceof Mob, "catalog entry is not a Mob: " + definition.id());
                require(entity.getType() == definition.type(level), "summon helper chose wrong type for " + definition.id());
                switch (definition.id().getPath()) {
                    case "lost_engineer" -> require(LostEngineer.isEngineer(entity), "engineer marker missing");
                    case "rotten_villager" -> require(RottenVillagers.isRotten(entity), "rotten villager marker missing");
                    case "phaseleon_zombie" -> require(PhaseleonZombie.isPhase(entity), "phase zombie marker missing");
                    case "resonant_creeper" -> require(ResonantCreeper.isResonant(entity), "resonant creeper marker missing");
                    case "crimson_wither_skeleton" -> require(CrimsonWitherSkeleton.isCrimson(entity), "crimson marker missing");
                    case "ronin" -> require(Ronin.isRonin(entity), "ronin marker missing");
                    case "ronin_clone" -> require(Ronin.isRonin(entity) && Ronin.isClone(entity), "clone markers missing");
                    case "bedrock_zombified_piglin" -> require(BedrockZombifiedPiglin.isBedrock(entity), "piglin marker missing");
                    case "darkst" -> require(Darkst.isDarkst(entity), "Darkst marker missing");
                    case "inverman" -> require(Inverman.isInverman(entity), "Inverman marker missing");
                    case "hell_tower" -> require(HellTower.isTower(entity), "tower marker missing");
                    case "phantom_dragon" -> require(EndDragonMechanics.isPhantom((net.minecraft.world.entity.boss.enderdragon.EnderDragon)entity), "phantom dragon marker missing");
                    case "dragon_endermite" -> require(EndDragonMechanics.isDragonMite(entity), "dragon mite marker missing");
                    case "nexus_special_1", "nexus_special_2" -> require(NexusSpecialMobs.isSpecial(entity), "special alias lacks marker tag");
                }
            } finally { entity.discard(); }
            index++;
        }
        checks.add("native summon path creates every Mob catalog variant except mannequin corpse; all 13 regular variants are reachable");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
