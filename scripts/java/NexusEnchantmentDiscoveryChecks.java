package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.item.enchantment.providers.*;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.functions.*;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import java.util.*;
import java.util.stream.Stream;

/** Native selection/provider/loot/menu checks. No chunk generation or world edits. */
final class NexusEnchantmentDiscoveryChecks {
    static void runLevel(net.minecraft.server.level.ServerLevel level, List<String> checks) {
        var profile = NexusWorlds.profile(level);
        require(profile != null, "actual-level discovery fixture needs a Nexus world");
        var access = level.registryAccess();
        var registry = access.lookupOrThrow(Registries.ENCHANTMENT);
        var own = NexusEnchantmentDiscovery.in(level, () -> NexusEnchantmentDiscovery.filter(
                registry.listElements().map(holder -> (Holder<Enchantment>) holder))
                .filter(holder -> holder.unwrapKey().orElseThrow().identifier().getPath()
                        .startsWith(profile.key("enchantment/").getPath())).findFirst().orElseThrow());
        var vanilla = registry.getOrThrow(Enchantments.UNBREAKING);
        var pool = List.<Holder<Enchantment>>of(own, vanilla);
        int found = NexusEnchantmentDiscovery.in(level, () -> {
            int count = 0;
            for (int power = 1; power <= 160; power++)
                count += (int) EnchantmentHelper.getAvailableEnchantmentResults(power,
                        Items.BOOK.getDefaultInstance(), pool.stream()).stream()
                        .filter(result -> result.enchantment().equals(own)).count();
            return count;
        });
        require(found > 0, "actual Nexus level cannot acquire its own native enchantment");
        var options = new JsonArray(); options.add(own.unwrapKey().orElseThrow().identifier().toString());
        var random = NexusJson.decode(EnchantRandomlyFunction.MAP_CODEC.codec(),
                NexusJson.object("options", options), access);
        var fixed = NexusJson.decode(SetEnchantmentsFunction.MAP_CODEC.codec(),
                NexusJson.object("enchantments", NexusJson.object(
                        own.unwrapKey().orElseThrow().identifier().toString(), 1)), access);
        for (var testLevel : List.of(level, level.getServer().overworld())) {
            var context = new LootContext.Builder(new LootParams.Builder(testLevel)
                    .create(LootContextParamSets.EMPTY)).withOptionalRandomSeed(42).create(Optional.empty());
            for (var function : List.of(random, fixed)) {
                var result = function.apply(Items.BOOK.getDefaultInstance(), context);
                require(EnchantmentHelper.getEnchantmentsForCrafting(result).getLevel(own) > 0 == (testLevel == level),
                        "actual native random/fixed loot disagrees with source level " + testLevel.dimension());
            }
        }
        checks.add("actual Nexus level permits own native acquisition; identical native random/fixed loot rejects it in actual Overworld");
        checkMenus(level, checks);
    }

    private static void checkMenus(net.minecraft.server.level.ServerLevel nexus, List<String> checks) {
        var profile = NexusWorlds.profile(nexus);
        String ownPrefix = profile.key("enchantment/").getPath();
        for (var level : List.of(nexus, nexus.getServer().overworld())) {
            // This actor is never registered with the world or player list and opens no menu.
            var actor = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
                    new com.mojang.authlib.GameProfile(new UUID(0x4e584d454e55L, 1), "GV2MenuProbe"),
                    net.minecraft.server.level.ClientInformation.createDefault());
            try {
                var menu = new net.minecraft.world.inventory.EnchantmentMenu(117, actor.getInventory(),
                        net.minecraft.world.inventory.ContainerLevelAccess.create(level, profile.arrival()));
                var access = (dev.govnoshevanie2.probe.NexusEnchantmentMenuProbeAccess) menu;
                int ownOffers = 0, vanillaOffers = 0;
                for (int seed = 0; seed < 16; seed++) {
                    access.nexus$seed().set(seed);
                    for (int power = 1; power <= 160; power++) {
                        // Call the native menu method: its production wrapper must derive the level.
                        for (var offer : access.nexus$offers(level.registryAccess(), Items.BOOK.getDefaultInstance(), 0, power)) {
                            var id = offer.enchantment().unwrapKey().orElseThrow().identifier();
                            if (id.getNamespace().equals("minecraft")) vanillaOffers++;
                            if (!id.getNamespace().equals(Govnoshevanie2.ID) || !id.getPath().startsWith("nexus/")) continue;
                            require(level == nexus && id.getPath().startsWith(ownPrefix),
                                    "native enchanting menu offered a foreign Nexus enchantment in " + level.dimension());
                            ownOffers++;
                        }
                    }
                }
                require(vanillaOffers > 0, "native enchanting menu lost normal vanilla offers");
                require((ownOffers > 0) == (level == nexus), "native enchanting menu lost own origin offers");
            } finally {
                actor.discard();
            }
        }
        checks.add("real native EnchantmentMenu.getEnchantmentList: 16 seeds x powers 1..160 offer own Nexus enchants only in origin; vanilla offers retained in both levels");
    }

    static void run(MinecraftServer server, List<String> checks) {
        var a = NexusProfile.create(9141, 0x4e58444953434f41L, 9141, 0);
        var b = NexusProfile.create(9142, 0x4e58444953434f42L, 9142, 0);
        var first = NexusCompiler.compile(server, a, null);
        var compiled = NexusCompiler.compile(server, b, null);
        var registry = compiled.access().lookupOrThrow(Registries.ENCHANTMENT);
        var own = registry.getOrThrow(ResourceKey.create(Registries.ENCHANTMENT, a.key("enchantment/0")));
        var foreign = registry.getOrThrow(ResourceKey.create(Registries.ENCHANTMENT, b.key("enchantment/0")));
        var vanilla = registry.getOrThrow(Enchantments.UNBREAKING);
        var pool = List.<Holder<Enchantment>>of(own, foreign, vanilla);
        for (var dimension : List.of(Identifier.withDefaultNamespace("overworld"),
                Identifier.withDefaultNamespace("the_nether"), Identifier.withDefaultNamespace("the_end"),
                a.dimension().identifier(), b.dimension().identifier())) {
            int seen = NexusEnchantmentDiscovery.inDimension(dimension, compiled.access(), () -> {
                int generated = 0;
                for (int power = 1; power <= 160; power++) {
                    var results = EnchantmentHelper.getAvailableEnchantmentResults(power,
                            Items.BOOK.getDefaultInstance(), pool.stream());
                    for (var result : results) {
                        if (result.enchantment().equals(vanilla)) continue;
                        require((dimension.equals(a.dimension().identifier()) && result.enchantment().equals(own))
                                || (dimension.equals(b.dimension().identifier()) && result.enchantment().equals(foreign)),
                                "native pool leaked a foreign enchantment into " + dimension);
                        generated++;
                    }
                }
                return generated;
            });
            require(seen > 0 == (dimension.equals(a.dimension().identifier())
                    || dimension.equals(b.dimension().identifier())), "own native acquisition missing: " + dimension);
        }
        require(!NexusEnchantmentDiscovery.allowed(own), "context leaked after normal return");
        NexusEnchantmentDiscovery.inDimension(a.dimension().identifier(), () -> {
            require(NexusEnchantmentDiscovery.allowed(own), "own holder rejected");
            try {
                NexusEnchantmentDiscovery.inDimension(b.dimension().identifier(), () -> {
                    require(!NexusEnchantmentDiscovery.allowed(own), "nested context ignored");
                    throw new IllegalStateException("expected probe unwind");
                });
            } catch (IllegalStateException expected) { }
            require(NexusEnchantmentDiscovery.allowed(own), "exception did not restore outer scope");
            return null;
        });
        require(!NexusEnchantmentDiscovery.allowed(own), "context leaked after exception");
        checks.add("native candidate pools: own Nexus only; Overworld/Nether/End/other Nexus excluded; nested scopes unwind");

        var difficulty = new net.minecraft.world.DifficultyInstance(net.minecraft.world.Difficulty.HARD, 0, 0, 0);
        for (var provider : List.<EnchantmentProvider>of(new SingleEnchantment(own, ConstantInt.of(1)),
                new EnchantmentsByCost(HolderSet.direct(own), ConstantInt.of(10)),
                new EnchantmentsByCostWithDifficulty(HolderSet.direct(own), 1, 30))) {
            var values = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            provider.enchant(Items.BOOK.getDefaultInstance(), values, RandomSource.create(12), difficulty);
            require(values.toImmutable().isEmpty(), "provider acquired an origin enchant without its level");
            NexusEnchantmentDiscovery.inDimension(a.dimension().identifier(), () -> {
                provider.enchant(Items.BOOK.getDefaultInstance(), values, RandomSource.create(12), difficulty);
                return null;
            });
            if (provider instanceof SingleEnchantment) require(values.getLevel(own) == 1, "own single provider rejected");
        }
        var level = server.overworld();
        var params = new LootParams.Builder(level).create(LootContextParamSets.EMPTY);
        var context = new LootContext.Builder(params).withOptionalRandomSeed(42).create(Optional.empty());
        var options = new JsonArray(); options.add(a.key("enchantment/0").toString());
        var random = NexusJson.decode(EnchantRandomlyFunction.MAP_CODEC.codec(),
                NexusJson.object("options", options), compiled.access());
        var fixed = NexusJson.decode(SetEnchantmentsFunction.MAP_CODEC.codec(),
                NexusJson.object("enchantments", NexusJson.object(a.key("enchantment/0").toString(), 1)), compiled.access());
        for (var function : List.of(random, fixed)) {
            var result = function.apply(Items.BOOK.getDefaultInstance(), context);
            require(EnchantmentHelper.getEnchantmentsForCrafting(result).isEmpty(), "native loot leaked a Nexus book outside origin");
        }
        var saved = Items.DIAMOND_SWORD.getDefaultInstance(); saved.enchant(own, 1);
        require(EnchantmentHelper.getItemEnchantmentLevel(own, saved) == 1, "saved enchantment unreadable outside origin");
        checks.add("three native providers plus random/fixed loot reject foreign acquisition; saved native item enchantments remain readable");

        // A compiler batch publishes its IDs; restore under an unused namespace,
        // as a real saved origin would be restored before its first publication.
        var restoredOrigin = NexusProfile.create(9143, a.seed(), 9143, a.depth());
        var legacy = com.google.gson.JsonParser.parseString(first.definitions().toString()
                .replace(a.key("").toString(), restoredOrigin.key("").toString())).getAsJsonArray();
        for (var element : legacy) {
            var definition = element.getAsJsonObject();
            if (definition.has("artifact_generator")) definition.addProperty("artifact_generator", 2);
        }
        var migrated = NexusCompiler.compile(server, restoredOrigin, legacy);
        var restoredRegistry = migrated.access().lookupOrThrow(Registries.ENCHANTMENT);
        var obsolete = restoredRegistry.getOrThrow(ResourceKey.create(Registries.ENCHANTMENT,
                restoredOrigin.key("enchantment/0")));
        var fresh = restoredRegistry.getOrThrow(ResourceKey.create(Registries.ENCHANTMENT,
                restoredOrigin.key("enchantment/v4/0")));
        var restoredItem = Items.DIAMOND_SWORD.getDefaultInstance(); restoredItem.enchant(obsolete, 1);
        NexusEnchantmentDiscovery.inDimension(restoredOrigin.dimension().identifier(), migrated.access(), () -> {
            require(!NexusEnchantmentDiscovery.allowed(obsolete) && NexusEnchantmentDiscovery.allowed(fresh),
                    "upgraded origin still discovers the obsolete catalogue");
            require(EnchantmentHelper.getItemEnchantmentLevel(obsolete, restoredItem) == 1,
                    "migration disabled existing item");
            return null;
        });
        checks.add("restored origin discovers v4 only while old saved holders/items remain usable");
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
