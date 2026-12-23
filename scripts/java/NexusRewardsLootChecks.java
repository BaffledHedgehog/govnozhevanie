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

/** Native loot checks share a real level context with production acquisition filtering. */
final class NexusRewardsLootChecks {
    static void run(net.minecraft.server.MinecraftServer server, List<String> checks) {
        var profile = NexusProfile.create(9128, 0x4e58524557415245L, 9128, 0);
        var compiled = NexusCompiler.compile(server, profile, null);
        checkLoot(server.overworld(), profile, compiled.access(), false, checks);
    }

    static void runLevel(ServerLevel level, List<String> checks) {
        var profile = NexusWorlds.profile(level);
        require(profile != null, "positive loot fixture requires a real Nexus level");
        checkLoot(level, profile, level.registryAccess(), true, checks);
    }

    private static void checkLoot(ServerLevel level, NexusProfile profile,
            net.minecraft.core.RegistryAccess access, boolean origin, List<String> checks) {
        var server = level.getServer();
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
        var table = access.lookupOrThrow(Registries.LOOT_TABLE).getOrThrow(specialTable.orElseThrow()).value();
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
                if(drop.is(Items.BOOK)){
                    books++;checkOrdinaryBook(level,drop);continue;
                }
                if (drop.is(Items.ENCHANTED_BOOK)) {
                    books++;
                    if (!origin) {
                        var stored = net.minecraft.world.item.enchantment.EnchantmentHelper.getEnchantmentsForCrafting(drop);
                        require(stored.keySet().stream().noneMatch(holder -> holder.unwrapKey().orElseThrow()
                                .identifier().getPath().startsWith(profile.key("enchantment/").getPath())),
                                "foreign generated table acquired its origin enchantment in the Overworld");
                        continue;
                    }
                    if(!NexusArtifacts.isArtifact(drop)){
                        checkOrdinaryBook(level,drop);continue;
                    }
                    require(drop.getCount() == 1 && drop.getMaxStackSize() == 64,
                            "artifact book must have count/max-stack sixty-four");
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
                    double expectedQuality = NexusArtifacts.appraisedQuality(drop,server);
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
        if (origin) {
            require(artifactStackLifecycleChecked, "no artifact book was available for stack lifecycle checks");
            checks.add("actual Nexus: 128 vanilla zombie controls and 5000 own special-table rolls preserve original drops and stack64 relic books with one item per roll across copy, split, template and save codec");
        } else {
            checks.add("actual Overworld: 128 native zombie controls and 5000 foreign Nexus special-table rolls retain resources but cannot acquire origin enchantments");
        }
    }

    private static void checkOrdinaryBook(ServerLevel level,ItemStack drop){
        require(drop.getCount()==1&&drop.getMaxStackSize()==64&&!NexusArtifacts.isArtifact(drop)&&!drop.has(Content.NEXUS_ABILITY),"exhausted rare book must retain one real ordinary book without generated ability/marker");
        var expected=drop.getItem().getDefaultInstance();
        if(drop.is(Items.ENCHANTED_BOOK)){
            var stored=drop.getOrDefault(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
            require(!stored.isEmpty()&&stored.keySet().stream().noneMatch(holder->NexusArtifacts.generated(holder.unwrapKey().orElseThrow().identifier())),"ordinary enchanted book must retain authored enchantments; generated-only exhaustion must become plain BOOK instead of a false empty enchanted book");
            expected.set(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,stored);
        }else require(drop.is(Items.BOOK),"ordinary book fallback changed carrier unexpectedly");
        require(ItemStack.isSameItemSameComponents(drop,ItemStackTemplate.fromStack(expected).create()),"ordinary book fallback retains unexpected generated components");
        var ops=level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var restored=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,drop).getOrThrow()).getOrThrow();
        require(ItemStack.matches(drop,restored),"ordinary book fallback count/components must survive exact native NBT codec");
    }

    private static void checkStackLifecycle(ServerLevel level, ItemStack artifact) {
        require(artifact.getMaxStackSize() == 64 && artifact.getCount() == 1,
                "generated relic must contain one item with max-stack sixty-four");
        ItemStack copy = artifact.copy();
        require(copy.getMaxStackSize() == 64 && copy.getCount() == 1, "artifact copy lost max-stack sixty-four");
        ItemStack split = copy.split(1);
        require(split.getMaxStackSize() == 64 && split.getCount() == 1,
                "artifact split lost max-stack sixty-four or its single count");
        ItemStack fromTemplate = ItemStackTemplate.fromNonEmptyStack(artifact).create();
        require(fromTemplate.getMaxStackSize() == 64 && fromTemplate.getCount() == 1,
                "artifact ItemStackTemplate roundtrip lost max-stack sixty-four");
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ItemStack restored = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, artifact).getOrThrow()).getOrThrow();
        require(restored.getMaxStackSize() == 64 && restored.getCount() == 1 && NexusArtifacts.isArtifact(restored),
                "relic save codec roundtrip lost stack64 metadata");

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

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
