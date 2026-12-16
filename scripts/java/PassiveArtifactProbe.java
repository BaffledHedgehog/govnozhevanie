package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.functions.ApplyBonusCount;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Console-only native menu/crafting fixture. Run twice with phase=write, then verify. */
public final class PassiveArtifactProbe implements ModInitializer {
    static final UUID OWNER = UUID.fromString("0c2e0c65-1737-41dc-8d81-d5ab58aae301");
    static final UUID OTHER = UUID.fromString("0c2e0c65-1737-41dc-8d81-d5ab58aae302");
    final List<String> checks = new ArrayList<>();
    final Map<String,Object> metrics = new LinkedHashMap<>();
    final List<Map<String,String>> failures = new ArrayList<>();
    final Map<String,String> groups = new LinkedHashMap<>();
    MinecraftServer server;
    ServerLevel world;
    ServerPlayer player, other;
    final List<ItemEntity> drops = new ArrayList<>();
    final List<ItemEntity> veinDrops = new ArrayList<>();
    final net.minecraft.world.phys.AABB veinDropArea = new net.minecraft.world.phys.AABB(7, 68, 7, 16, 73, 11);
    boolean veinFixtureCompleted;
    boolean veinFixtureStarted;
    int ticksUntilReport = -1;
    String pendingError = "";
    boolean fixtureChunkWasForced;
    boolean fixtureChunkForcedByProbe;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.server = server; world = server.overworld(); String error = "";
            try {
                fixtureChunkWasForced = world.getForceLoadedChunks().contains(new net.minecraft.world.level.ChunkPos(0, 0).pack());
                if (!fixtureChunkWasForced) {
                    fixtureChunkForcedByProbe = true;
                    world.setChunkForced(0, 0, true);
                }
                world.getChunk(0, 0);
                player = actor(OWNER, "GV2ArtifactA"); other = actor(OTHER, "GV2ArtifactB");
                if ("verify".equals(System.getProperty("gv2.passiveArtifactPhase", "write")))
                    runGroup("persistence_read", () -> require(ArtifactItems.isArtifact(ArtifactBags.storage(player).inventory.getItem(11))
                            && ArtifactItems.value(ArtifactBags.storage(player).inventory.getItem(11)) == 17,
                            "bag contents survive clean world save and process restart"));
                runGroup("quality", this::qualityMetrics);
                runGroup("crafting", this::crafting);
                runGroup("upgrading", this::upgrading);
                runGroup("upgrade_milestones", this::upgradeMilestones);
                runGroup("bags", this::bags);
                runGroup("passives", this::passives);
                runGroup("native_effects", this::nativeEffects);
                runGroup("post_hit_immunity", this::immunity);
                runGroup("catalogue", this::catalogue);
                runGroup("mobility", () -> ArtifactMobilityChecks.check(player, this::require));
                runGroup("enchantment_strength", () -> ArtifactEnchantingChecks.check(player, this::require));
                runGroup("utility_arithmetic", () -> ArtifactUtilityChecks.main(new String[0]));
                runGroup("typed_damage", () -> ArtifactCombatChecks.check(player,other,this::require));
                runGroup("expanded_paths", () -> ArtifactExpandedChecks.check(player,other,this::require));
                runGroup("potions", () -> ArtifactSurvivalChecks.check(player,other,this::require));
                runGroup("native_chest_loot", () -> ArtifactExpandedChecks.chests(player,this::require));
                runGroup("native_shields", () -> ArtifactExpandedChecks.shields(player,other,this::require));
                runGroup("persistence_write", () -> {
                    ArtifactBags.storage(player).inventory.setItem(11, ArtifactItems.create(17, 888));
                    require(ArtifactBags.storage(player).isDirty(), "persistent storage dirty after edit");
                });
                runGroup("vein_mining", this::veinMining);
            } catch (Throwable failure) { failure.printStackTrace(); error = failure.toString(); }
            pendingError = error; ticksUntilReport = 5;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ticksUntilReport < 0 || --ticksUntilReport > 0) return;
            ticksUntilReport = -1;
            if (!drops.isEmpty()) runGroup("native_drop_tracking", () -> {
                for (var drop : drops) {
                    require(world.hasChunkAt(drop.blockPosition()), "native dropped artifact remains in loaded fixture chunk");
                    require(world.getEntity(drop.getUUID()) == drop && !drop.isRemoved(), "native thrown artifact is tracked in world after five ticks");
                    require(ArtifactItems.isArtifact(drop.getItem()) && drop.getItem().getCount() == 1, "tracked native drop remains exactly one valid artifact");
                }
            });
            if (veinFixtureStarted) runGroup("native_vein_drops", () -> {
                veinDrops.addAll(world.getEntitiesOfClass(ItemEntity.class, veinDropArea,
                        entity -> entity.getItem().is(Items.RAW_IRON)));
                int rawIron = veinDrops.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
                if (veinFixtureCompleted) require(rawIron == 4, "native vein mining produces exactly four raw iron drops including original block (actual=" + rawIron + ")");
            });
            finishReport(pendingError);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> releaseFixtureChunk());
    }
    void finishReport(String error) {
        try {
            for (var drop : drops) drop.discard();
            for (var drop : veinDrops) drop.discard();
            if (player != null) { ArtifactPassives.refresh(player, List.of(), false); player.discard(); }
            if (other != null) { ArtifactPassives.refresh(other, List.of(), false); other.discard(); }
        } finally {
            releaseFixtureChunk();
        }
            require(world.getForceLoadedChunks().contains(new net.minecraft.world.level.ChunkPos(0, 0).pack()) == fixtureChunkWasForced,
                    "fixture chunk force-load state restored before report");
            if (error.isEmpty() && !failures.isEmpty()) error = failures.stream()
                    .map(failure -> failure.get("group") + ": " + failure.get("error"))
                    .collect(java.util.stream.Collectors.joining("; "));
            var report = new LinkedHashMap<String,Object>();
            report.put("status", error.isEmpty() && failures.isEmpty() ? "PASS" : "FAIL"); report.put("checks", checks);
            report.put("groups", groups); report.put("failures", failures);
            report.put("metrics", metrics); report.put("error", error);
            report.put("phase", System.getProperty("gv2.passiveArtifactPhase", "write"));
            try { Files.writeString(Path.of(System.getProperty("gv2.passiveArtifactReport")), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
            catch (Exception failure) { throw new RuntimeException(failure); }
    }
    void releaseFixtureChunk() {
        if (fixtureChunkForcedByProbe && world != null) {
            world.setChunkForced(0, 0, false);
            fixtureChunkForcedByProbe = false;
        }
    }
    @FunctionalInterface interface ProbeGroup { void run() throws Exception; }
    void runGroup(String name, ProbeGroup test) {
        try {
            resetActor(player); resetActor(other);
            test.run(); groups.put(name, "PASS");
        } catch (Throwable failure) {
            failure.printStackTrace(); groups.put(name, "FAIL");
            failures.add(Map.of("group", name, "error", failure.toString()));
        }
    }
    void resetActor(ServerPlayer actor) {
        ArtifactPassives.refresh(actor, List.of(), false);
        actor.containerMenu.setCarried(ItemStack.EMPTY);
        actor.containerMenu = actor.inventoryMenu;
        actor.inventoryMenu.setCarried(ItemStack.EMPTY);
        actor.getInventory().clearContent();
        actor.removeAllEffects(); actor.clearFire(); actor.setAbsorptionAmount(0);
        actor.setHealth(actor.getMaxHealth()); actor.setInvulnerableTime(0);
        actor.damageCooldownTime = 0;
        actor.experienceLevel = 0; actor.experienceProgress = 0; actor.totalExperience = 0;
        actor.giveExperiencePoints(1000);
    }
    ServerPlayer actor(UUID uuid, String name) {
        var profile = new GameProfile(uuid, name); ProbeActors.create(world, profile);
        var actor = new TestPlayer(server, world, profile, drops);
        new ProbePackets(actor); actor.initInventoryMenu(); actor.setGameMode(GameType.SURVIVAL);
        actor.setPos(8.5, 70, 8.5);
        actor.experienceLevel = 0; actor.experienceProgress = 0; actor.totalExperience = 0;
        actor.giveExperiencePoints(1000); return actor;
    }
    static final class TestPlayer extends ServerPlayer {
        final List<ItemEntity> capturedDrops;
        TestPlayer(MinecraftServer server, ServerLevel world, GameProfile profile, List<ItemEntity> drops) {
            super(server, world, profile, ClientInformation.createDefault()); capturedDrops = drops;
        }
        // Console actors never send the client-loaded packet. All native damage code remains active.
        @Override public boolean isInvulnerableTo(ServerLevel level, net.minecraft.world.damagesource.DamageSource source) { return false; }
        @Override public ItemEntity drop(ItemStack stack, boolean random, net.minecraft.util.Prediction prediction) {
            ItemEntity drop = super.drop(stack, random, prediction);
            if (drop != null) capturedDrops.add(drop);
            return drop;
        }
    }
    void require(boolean condition, String label) { if (!condition) throw new AssertionError(label); checks.add(label); }
    void close(double actual, double expected, String label) { require(Math.abs(actual - expected) < 1e-8 * Math.max(1, Math.abs(expected)), label + " (actual=" + actual + ", expected=" + expected + ")"); }
    ItemStack relic(Item carrier, double quality) {
        var stack = new ItemStack(carrier);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> { var marker = new CompoundTag(); marker.putInt("version", 2); marker.putDouble("quality", quality); tag.put("gv2_nexus_artifact", marker); });
        stack.set(DataComponents.MAX_STACK_SIZE, 1); return stack;
    }
    void crafting() {
        Item[] carriers = {Items.DIAMOND_SWORD, Items.ENCHANTED_BOOK, Items.POTION, Items.AMETHYST_SHARD, Items.BOW, Items.IRON_CHESTPLATE};
        var ingredients = new ArrayList<ItemStack>(); double expected = 0;
        for (int i = 0; i < 9; i++) { double q = .123456 + i * .2; ingredients.add(relic(carriers[i % carriers.length], q)); expected += ArtifactProgression.displayedQuality(q); }
        var input = CraftingInput.of(3, 3, ingredients);
        var holder = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, world).orElseThrow();
        require(holder.value() instanceof ArtifactRecipe, "native recipe manager matches nine mixed marked relics");
        require(holder.value().placementInfo().ingredients().stream().allMatch(ingredient -> ingredient.test(ingredients.get(0)) && !ingredient.test(new ItemStack(Items.DIAMOND_SWORD))), "recipe book ingredients enforce relic marker");
        var output = holder.value().assemble(input);
        long seed = output.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_passive_artifact").getLongOr("seed", 0);
        close(ArtifactItems.value(output), ArtifactProgression.initialValue(expected, seed), "initial value uses deterministic plus or minus fifty percent of summed displayed qualities");
        require(ArtifactItems.value(output) >= expected * .5 && ArtifactItems.value(output) <= expected * 1.5, "initial value stays within requested random range");
        require(output.getCount() == 1 && output.getMaxStackSize() == 1 && ArtifactItems.level(output) == 0, "fresh artifact is singleton level zero");
        require(ArtifactItems.bonuses(output).size() >= 3 && ArtifactItems.bonuses(output).size() <= 5, "one main plus two to four distinct substats");
        var reversed = new ArrayList<>(ingredients); Collections.reverse(reversed);
        require(ItemStack.isSameItemSameComponents(output, holder.value().assemble(CraftingInput.of(3, 3, reversed))), "preview and slot permutations cannot reroll artifact");
        reversed.set(0, new ItemStack(Items.STONE));
        require(!holder.value().matches(CraftingInput.of(3, 3, reversed), world), "unmarked ingredient rejected");
        require(!holder.value().matches(CraftingInput.of(2, 4, ingredients.subList(0, 8)), world), "eight relics rejected");
        var zero = holder.value().assemble(CraftingInput.of(3, 3, Collections.nCopies(9, relic(Items.AMETHYST_SHARD, 0))));
        require(ArtifactItems.isArtifact(zero) && ArtifactItems.value(zero) == 0 && ArtifactItems.bonuses(zero).values().stream().allMatch(n -> n == 0), "nine zero-quality relics make valid zero-value artifact");
        var invalid = output.copy();
        CustomData.update(DataComponents.CUSTOM_DATA, invalid, tag -> { var marker = tag.getCompoundOrEmpty("gv2_passive_artifact").copy(); marker.putDouble("value", Double.NaN); tag.put("gv2_passive_artifact", marker); });
        require(!ArtifactItems.isArtifact(invalid) && ArtifactItems.bonuses(invalid).isEmpty(), "NaN stored value never enters passive bonuses");
        var displays = new ArrayList<>(); server.getRecipeManager().listDisplaysForRecipe(holder.id(), displays::add);
        require(!displays.isEmpty() && server.getRecipeManager().getLearnableRecipes().contains(holder), "native recipe book has learnable display");
        player.getInventory().clearContent();
        player.getInventory().setItem(0, new ItemStack(Items.DIAMOND_SWORD));
        for (int i = 0; i < 9; i++) player.getInventory().setItem(i + 1, ingredients.get(i).copy());
        player.awardRecipes(List.of(holder));
        var book = new CraftingMenu(97, player.getInventory());
        book.handlePlacement(false, true, holder, world, player.getInventory());
        require(book.getInputGridSlots().stream().allMatch(slot -> NexusArtifacts.isArtifact(slot.getItem())), "native book autofill selects nine marked relics including enchanted carriers");
        require(!player.getInventory().getItem(0).isEmpty(), "native book autofill leaves unmarked matching carrier untouched");
        require(ArtifactItems.isArtifact(book.getResultSlot().getItem()), "native autofill calculates dynamic output");
        book.clicked(0, 0, ContainerInput.PICKUP, player);
        require(ArtifactItems.isArtifact(book.getCarried()) && book.getCarried().getCount() == 1
                && book.getInputGridSlots().stream().allMatch(slot -> slot.getItem().isEmpty()), "native crafting pickup consumes nine relics and creates one artifact");
        book.setCarried(ItemStack.EMPTY); player.getInventory().clearContent();
    }
    AnvilMenu anvil(ItemStack target, ItemStack donor) {
        var menu = new AnvilMenu(92, player.getInventory(), ContainerLevelAccess.NULL);
        menu.getSlot(0).set(target); menu.getSlot(1).set(donor); return menu;
    }
    void upgrading() {
        var base = ArtifactItems.create(10, 123); var donor = ArtifactItems.create(15, 456);
        var defaultName = anvil(base.copy(), donor.copy());
        defaultName.setItemName(base.getHoverName().getString());
        require(!defaultName.getSlot(2).getItem().has(DataComponents.CUSTOM_NAME), "native default display-name packet preserves localized artifact name");
        var styled = base.copy();
        var styledName = net.minecraft.network.chat.Component.literal("Именной артефакт")
                .withStyle(style -> style.withItalic(false).withColor(net.minecraft.ChatFormatting.GOLD));
        styled.set(DataComponents.CUSTOM_NAME, styledName);
        var styledMenu = anvil(styled, donor.copy());
        styledMenu.setItemName(styledName.getString());
        require(styledName.equals(styledMenu.getSlot(2).getItem().get(DataComponents.CUSTOM_NAME)), "unchanged name packet preserves existing non-English name and style");
        var menu = anvil(base.copy(), donor.copy());
        var preview = menu.getSlot(2).getItem().copy();
        require(ArtifactItems.isArtifact(preview), "native anvil produces artifact upgrade");
        close(ArtifactItems.value(preview), 25, "donor value added once");
        close(ArtifactItems.original(preview), 10, "recipient original value preserved");
        menu.createResult(); menu.createResult();
        require(ItemStack.isSameItemSameComponents(preview, menu.getSlot(2).getItem()), "repeated anvil preview does not compound stats");
        menu.setItemName("Kept artifact");
        double before = AnvilExperience.available(player); long price = ((AnvilExperience.Menu)menu).experiencePrice();
        double beforeQuantum = Math.ulp(player.experienceProgress) * player.getXpNeededForNextLevel();
        menu.clicked(2, 0, ContainerInput.PICKUP, player);
        var taken = menu.getCarried().copy();
        require(ArtifactItems.value(taken) == 25 && taken.getHoverName().getString().equals("Kept artifact"), "native result pickup preserves merge and rename");
        require(menu.getSlot(0).getItem().isEmpty() && menu.getSlot(1).getItem().isEmpty(), "native onTake consumes recipient and exactly one donor");
        double after = AnvilExperience.available(player);
        double afterQuantum = Math.ulp(player.experienceProgress) * player.getXpNeededForNextLevel();
        double xpTolerance = Math.max(.0001, 2 * (beforeQuantum + afterQuantum));
        metrics.put("native_anvil_xp", Map.of("before", before, "after", after, "actual_charge", before - after,
                "expected_charge", price, "float_tolerance", xpTolerance));
        require(Math.abs(before - after - price) <= xpTolerance,
                "native pickup charges existing anvil XP once (actual=" + (before - after) + ", expected=" + price + ", float tolerance=" + xpTolerance + ")");
        menu.clicked(2, 0, ContainerInput.PICKUP, player);
        require(ArtifactItems.value(menu.getCarried()) == 25 && menu.getCarried().getCount() == 1, "repeated result pickup cannot duplicate output");
        menu.setCarried(ItemStack.EMPTY);
        var rename = anvil(taken.copy(), ItemStack.EMPTY); rename.setItemName("Renamed again");
        close(ArtifactItems.value(rename.getSlot(2).getItem()), 25, "rename without donor never adds value");
        require(ArtifactItems.bonuses(rename.getSlot(2).getItem()).equals(ArtifactItems.bonuses(taken)), "rename preserves stats");
        require(anvil(base.copy(), new ItemStack(Items.PRISMARINE_SHARD)).getSlot(2).getItem().isEmpty(), "ordinary items cannot repair artifact progress bar");
        var capped = ArtifactItems.merge(base, ArtifactItems.create(1000, 789));
        close(ArtifactItems.value(capped), 200, "upgrade capped at twenty times original value");
        require(ArtifactItems.level(capped) == 20 && ArtifactItems.merge(capped, donor).isEmpty(), "level twenty rejects further donor consumption");
        var grouped = ArtifactItems.merge(ArtifactItems.merge(base, ArtifactItems.create(5, 1)), ArtifactItems.create(10, 2));
        require(ArtifactItems.bonuses(grouped).equals(ArtifactItems.bonuses(preview)), "same final value and recipient seed yield same stats independent of donors");
        var ops = world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var restored = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, taken).getOrThrow()).getOrThrow();
        require(ItemStack.isSameItemSameComponents(restored, taken), "native item codec preserves artifact state");
    }
    void upgradeMilestones() {
        for (int initial = 2; initial <= 4; initial++) {
            ItemStack base = ItemStack.EMPTY;
            for (long seed = 0; seed < 1000; seed++) {
                var candidate = ArtifactItems.create(10, seed);
                if (ArtifactItems.substatCount(candidate) == initial) { base = candidate; break; }
            }
            require(!base.isEmpty(), "fixture includes initial substat count " + initial);
            String main = base.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()
                    .getCompoundOrEmpty("gv2_passive_artifact").getStringOr("stat_0", "");
            var sequential = base.copy();
            for (int level = 1; level <= 20; level++) {
                var before = ArtifactItems.bonuses(sequential);
                var next = ArtifactItems.merge(sequential, ArtifactItems.create(9.5, 8000 + level));
                var after = ArtifactItems.bonuses(next);
                int expected = ArtifactProgression.substatCount(initial, level);
                require(ArtifactItems.level(next) == level && after.size() == expected + 1,
                        "native artifact exposes correct count at level " + level + " from " + initial);
                double mainGrowth = after.get(main) / before.get(main) - 1;
                require(mainGrowth >= .03 - 1e-10 && mainGrowth <= .07 + 1e-10, "native main stat grows three to seven percent each level");
                int changed = 0;
                for (String id : before.keySet()) if (!id.equals(main) && !Objects.equals(before.get(id), after.get(id))) changed++;
                if (level % 4 != 0) require(changed == 0 && before.keySet().equals(after.keySet()), "substats unchanged between four-level milestones");
                else if (before.size() < 5) {
                    require(changed == 0 && after.size() == before.size() + 1 && after.keySet().containsAll(before.keySet()),
                            "milestone adds one distinct substat instead of improving an existing one");
                } else require(changed == 1 && after.size() == 5, "full artifact improves exactly one substat on milestone");
                var direct = ArtifactItems.merge(base, ArtifactItems.create(ArtifactProgression.threshold(10, level) - 10, 9900));
                close(ArtifactItems.value(next), ArtifactItems.value(direct), "direct and sequential feeds have the same value within floating-point precision");
                require(ArtifactItems.bonuses(next).equals(ArtifactItems.bonuses(direct)), "jumping several levels produces exactly the same named bonuses as sequential upgrades");
                sequential = next;
            }
            var ops = world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var restored = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, sequential).getOrThrow()).getOrThrow();
            require(ItemStack.isSameItemSameComponents(sequential, restored) && ArtifactItems.bonuses(sequential).equals(ArtifactItems.bonuses(restored)),
                    "new substat names and bonuses survive native item serialization");
            if (initial == 2) {
                var legacy = base.copy();
                CustomData.update(DataComponents.CUSTOM_DATA, legacy, root -> {
                    var tag = root.getCompoundOrEmpty("gv2_passive_artifact").copy();
                    for (int i = 3; i <= 4; i++) { tag.remove("stat_" + i); tag.remove("base_" + i); }
                    root.put("gv2_passive_artifact", tag);
                });
                require(ArtifactItems.isArtifact(legacy), "old artifacts without sealed future stats remain valid");
                var upgraded = ArtifactItems.merge(legacy, ArtifactItems.create(190, 9999));
                require(ArtifactItems.substatCount(upgraded) == 4 && ArtifactItems.bonuses(upgraded).size() == 5,
                        "legacy artifact acquires four unique substats on upgrade");
                var duplicatePreview = ArtifactItems.merge(legacy, ArtifactItems.create(190, 9999));
                require(ItemStack.isSameItemSameComponents(upgraded, duplicatePreview), "legacy missing substats cannot be rerolled by preview");
            }
        }
    }
    int total(ArtifactBagMenu menu, ArtifactBags.Storage storage) {
        int total = ArtifactItems.isArtifact(menu.getCarried()) ? menu.getCarried().getCount() : 0;
        for (var item : storage.items()) if (ArtifactItems.isArtifact(item)) total += item.getCount();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) { var item = player.getInventory().getItem(i); if (ArtifactItems.isArtifact(item)) total += item.getCount(); }
        return total;
    }
    void bags() {
        var storage = ArtifactBags.storage(player); storage.inventory.clearContent(); player.getInventory().clearContent();
        player.getInventory().setItem(0, new ItemStack(Content.ARTIFACT_BAG));
        player.getInventory().setItem(1, new ItemStack(Content.ARTIFACT_BAG));
        var menu = new ArtifactBagMenu(93, player, storage);
        require(ArtifactBags.SIZE == 12 && menu.slots.stream().filter(slot -> slot.container == storage.inventory).count() == 12, "bag has exactly twelve storage slots");
        var slot = menu.getSlot(1);
        require(slot.mayPlace(ArtifactItems.create(1, 1)) && !slot.mayPlace(relic(Items.AMETHYST_SHARD, 1)) && !slot.mayPlace(new ItemStack(Content.ARTIFACT_BAG)) && !slot.mayPlace(new ItemStack(Items.STONE)), "bag accepts passive artifacts only, never relics or bags");
        player.getInventory().setItem(9, ArtifactItems.create(3, 3));
        menu.quickMoveStack(player, 18);
        require(ArtifactItems.isArtifact(storage.inventory.getItem(0)) && player.getInventory().getItem(9).isEmpty(), "native shift move inserts artifact");
        menu.clicked(1, 0, ContainerInput.PICKUP, player);
        require(total(menu, storage) == 1, "pickup conserves artifact count");
        menu.clicked(-999, 0, ContainerInput.QUICK_CRAFT, player);
        menu.clicked(2, 1, ContainerInput.QUICK_CRAFT, player);
        menu.clicked(3, 1, ContainerInput.QUICK_CRAFT, player);
        menu.clicked(-999, 2, ContainerInput.QUICK_CRAFT, player);
        require(total(menu, storage) == 1, "native drag cannot duplicate singleton artifact");
        if (!menu.getCarried().isEmpty()) menu.clicked(2, 0, ContainerInput.PICKUP, player);
        menu.clicked(2, 2, ContainerInput.SWAP, player);
        require(total(menu, storage) == 1, "hotbar swap conserves artifact count");
        var second = new ArtifactBagMenu(94, player, ArtifactBags.storage(player));
        require(ArtifactBags.storage(player) == storage, "two bags from same owner share storage");
        require(ArtifactBags.storage(other) != storage, "different players have isolated storage");
        storage.inventory.setItem(10, ArtifactItems.create(9, 9));
        require(ArtifactItems.value(second.getSlot(14).getItem()) == 9, "second open bag immediately sees owner storage edits");
        int before = total(menu, storage);
        int droppedBefore = drops.size();
        menu.clicked(14, 0, ContainerInput.THROW, player);
        require(drops.size() == droppedBefore + 1, "native throw returns exactly one real dropped ItemEntity");
        require(total(menu, storage) + drops.subList(droppedBefore, drops.size()).stream().mapToInt(drop -> ArtifactItems.isArtifact(drop.getItem()) ? drop.getItem().getCount() : 0).sum() == before, "native throw moves one artifact to world without duplication");
        player.getInventory().clearContent();
        var carriedBefore = menu.getCarried().copy(); menu.clicked(1, 0, ContainerInput.PICKUP, player);
        require(ItemStack.isSameItemSameComponents(carriedBefore, menu.getCarried()), "removing all bags invalidates open bag actions");
        storage.inventory.clearContent();
    }
    ItemStack controlled() {
        return controlled(new String[]{"max_health", "protection", "regeneration"}, new double[]{4, .5, 1});
    }
    ItemStack controlled(String[] ids, double[] values) {
        var stack = ArtifactItems.create(4, 1);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            var tag = root.getCompoundOrEmpty("gv2_passive_artifact").copy(); tag.putInt("substats", 2);
            for (int i = 0; i < 3; i++) { tag.putString("stat_" + i, ids[i]); tag.putDouble("base_" + i, values[i]); tag.putBoolean("relative_"+i,false); }
            root.put("gv2_passive_artifact", tag);
        }); ArtifactItems.refresh(stack); return stack;
    }
    void passives() {
        var artifact = controlled(); double initial = player.getAttributeValue(Attributes.MAX_HEALTH);
        ArtifactPassives.refresh(player, List.of(artifact, artifact.copy()), true);
        close(player.getAttributeValue(Attributes.MAX_HEALTH), initial + 8, "bag bonuses add across two identical artifacts");
        close(ArtifactPassives.value(player, "protection"), 1, "passive protection aggregates bag contents");
        close(ArtifactPassives.damage(player, player.damageSources().generic(), 10), 5, "passive protection changes native damage input");
        player.setHealth(10); player.tickCount = 20; ArtifactPassives.tick(player);
        close(player.getHealth(), 12, "passive regeneration heals on scheduled player tick");
        ArtifactPassives.refresh(player, List.of(artifact), false);
        close(player.getAttributeValue(Attributes.MAX_HEALTH), initial, "removing bag clears native attribute modifier");
        close(ArtifactPassives.value(player, "protection"), 0, "removing bag clears event bonuses");
        close(ArtifactPassives.value(other, "protection"), 0, "passive cache isolated by player");
    }
    static final class TestArrow extends Arrow {
        TestArrow(ServerLevel world, ServerPlayer owner) { super(world, owner, new ItemStack(Items.ARROW), new ItemStack(Items.BOW)); }
        void hit(ServerPlayer victim) { super.onHitEntity(new net.minecraft.world.phys.EntityHitResult(victim)); }
    }
    void nativeEffects() throws Exception {
        player.getInventory().clearContent(); other.getInventory().clearContent();
        player.setPermanentlyInvulnerable(false); player.setInvulnerableTime(0); player.getAbilities().invulnerable = false;
        other.setPermanentlyInvulnerable(false); other.setInvulnerableTime(0); other.getAbilities().invulnerable = false;
        for (var slot : EquipmentSlot.values()) if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
            player.setItemSlot(slot, ItemStack.EMPTY); other.setItemSlot(slot, ItemStack.EMPTY);
        }
        ArtifactPassives.refresh(player, List.of(controlled(new String[]{"protection", "regeneration", "max_health"}, new double[]{1, 0, 0})), true);
        require(player.getArmorValue() == 0, "native damage fixture has no armor");
        player.setHealth(20); player.setAbsorptionAmount(0);
        require(player.hurtServer(world, player.damageSources().generic(), 10), "native hurtServer accepts generic damage");
        close(player.getHealth(), 15, "native player damage receives protection exactly once");
        require(player.getArmorValue() == 0 && player.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "passive protection leaves worn equipment unchanged");
        ArtifactPassives.refresh(player, List.of(), false);

        var ranged = controlled(new String[]{"thrown_speed", "bow_power", "flame_duration"}, new double[]{.5, .5, 2});
        ArtifactPassives.refresh(player, List.of(ranged), true);
        var arrow = new TestArrow(world, player);
        arrow.shoot(1, 0, 0, 1, 0);
        close(arrow.getDeltaMovement().length(), 1.5, "native arrow shoot applies thrown-speed bonus once");
        other.setHealth(20); other.setAbsorptionAmount(0); other.setInvulnerableTime(0);
        arrow.hit(other);
        close(other.getHealth(), 15, "native arrow hit combines speed and bow-power damage");
        require(other.getRemainingFireTicks() >= 40, "native arrow hit applies artifact flame duration");
        other.clearFire(); arrow.discard(); ArtifactPassives.refresh(player, List.of(), false);

        var support = controlled(new String[]{"mending", "fortune", "looting"}, new double[]{2, .5, .5});
        ArtifactPassives.refresh(player, List.of(support), true);
        var progress = ArtifactItems.create(5, 731);
        progress.enchant(world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING), 1);
        player.getInventory().setItem(0, progress);
        var tool = new ItemStack(Items.DIAMOND_PICKAXE); tool.setDamageValue(50); player.getInventory().setItem(1, tool);
        int bar = progress.getDamageValue();
        MendingExperience.repair(player, 10);
        require(progress.getDamageValue() == bar && tool.getDamageValue() == 30, "native XP repair skips artifact bar while passive mending repairs normal tool");
        ArtifactPassives.mend(player, 10);
        require(progress.getDamageValue() == bar && tool.getDamageValue() == 10, "direct passive mending also skips artifact progress bar");

        var fortune = world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FORTUNE);
        var function = ApplyBonusCount.addBonusBinomialDistributionCount(fortune, 1, 0).build();
        var parameters = ContextMap.builder().set(LootContextParams.THIS_ENTITY, player).set(LootContextParams.TOOL, new ItemStack(Items.DIAMOND_PICKAXE)).build();
        var context = new LootContext.Builder(new LootParams(world, parameters, Map.of(), 0)).withOptionalRandomSeed(73421).create(Optional.empty());
        player.getRandom().setSeed(73421); int count = 0, extras = 0;
        for (int i = 0; i < 1024; i++) {
            int amount = function.apply(new ItemStack(Items.DIAMOND), context).getCount();
            if (amount < 1 || amount > 2) throw new AssertionError("fractional Fortune produced invalid native count " + amount);
            count += amount; if (amount == 2) extras++;
        }
        require(extras > 400 && extras < 624, "native loot ApplyBonusCount uses fractional Fortune probabilistically");
        metrics.put("native_fractional_fortune_mean", count / 1024d);
        ArtifactPassives.refresh(player, List.of(), false);
        require(function.apply(new ItemStack(Items.DIAMOND), context).getCount() == 1, "native Fortune bonus disappears when bag effects clear");
        player.getInventory().clearContent(); player.setInvulnerableTime(0); other.setInvulnerableTime(0);
    }
    void immunity() {
        ArtifactPassives.refresh(player, List.of(controlled(new String[]{"post_hit_immunity", "max_health", "protection"}, new double[]{.5, 0, 0})), true);
        player.setHealth(20); other.setHealth(20); player.damageCooldownTime = 0; other.damageCooldownTime = 0;
        require(player.hurtServer(world, player.damageSources().generic(), 2), "immunity fixture first native hit succeeds");
        require(player.damageCooldownTime == 30, "half-second artifact immunity adds exactly ten ticks to native twenty");
        require(other.hurtServer(world, other.damageSources().generic(), 2) && other.damageCooldownTime == 20, "comparison player retains native twenty-tick cooldown");
        float health = player.getHealth();
        require(!player.hurtServer(world, player.damageSources().generic(), 2) && player.damageCooldownTime == 30 && player.getHealth() == health, "failed equal hit never extends artifact immunity");
        require(player.hurtServer(world, player.damageSources().generic(), 3) && player.damageCooldownTime == 30, "stronger partial hit inside native window does not extend immunity again");
        close(player.getHealth(), health - 1, "stronger hit applies only native excess damage");
        for (int i = 0; i < 11; i++) { player.tick(); other.tick(); }
        require(player.damageCooldownTime == 19 && other.damageCooldownTime == 9, "eleven native player ticks advance both cooldown counters");
        health = player.getHealth();
        require(!player.hurtServer(world, player.damageSources().generic(), 3) && player.getHealth() == health && player.damageCooldownTime == 19, "artifact player still rejects equal damage after eleven ticks without extending timer");
        require(other.hurtServer(world, other.damageSources().generic(), 2), "comparison player accepts another equal hit after eleven ticks");
        player.damageCooldownTime = 0; player.setHealth(20);
        var arrow = new TestArrow(world, other); arrow.addTag(Machinegun.ARROW_TAG);
        arrow.shoot(1, 0, 0, 1, 0); arrow.hit(player);
        require(player.getHealth() < 20 && player.damageCooldownTime == 24, "tagged native Machinegun arrow keeps fourteen-tick base plus ten artifact ticks");
        arrow.discard(); ArtifactPassives.refresh(player, List.of(), false);
    }
    void veinMining() {
        var artifact = controlled(new String[]{"vein_blocks", "max_health", "protection"}, new double[]{3, 0, 0});
        ArtifactPassives.refresh(player, List.of(artifact), true);
        var pickaxe = new ItemStack(Items.DIAMOND_PICKAXE); player.getInventory().setItem(0, pickaxe);
        player.getInventory().setSelectedSlot(0);
        player.setPos(8.5, 70, 8.5);
        var center = new net.minecraft.core.BlockPos(8, 70, 8);
        var otherBlock = center.offset(0, 0, 1);
        var original = new LinkedHashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (int i = 0; i <= 6; i++) original.put(center.offset(i, 0, 0), world.getBlockState(center.offset(i, 0, 0)));
        original.put(otherBlock, world.getBlockState(otherBlock));
        require(world.getEntitiesOfClass(ItemEntity.class, veinDropArea, entity -> entity.getItem().is(Items.RAW_IRON)).isEmpty(), "vein fixture starts without unrelated raw iron drops");
        for (var pos : original.keySet()) require(world.getBlockEntity(pos) == null, "vein fixture preserves blocks without block entities: " + pos.toShortString());
        int chunksBefore = world.getChunkSource().getLoadedChunksCount();
        veinFixtureStarted = true;
        try {
            for (int i = 0; i <= 6; i++) world.setBlock(center.offset(i, 0, 0), net.minecraft.world.level.block.Blocks.IRON_ORE.defaultBlockState(), 2);
            world.setBlock(otherBlock, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
            require(player.hasCorrectToolForDrops(world.getBlockState(center)), "native diamond pickaxe can harvest fixture iron ore");
            require(player.gameMode.destroyBlock(center) && world.getBlockState(center).isAir(), "native original ore break succeeds and queues vein mechanic");
            for (int i = 0; i < 8; i++) ArtifactPassives.tick(player);
            int broken = 0, remaining = 0;
            for (int i = 1; i <= 6; i++) {
                var state = world.getBlockState(center.offset(i, 0, 0));
                if (state.isAir()) broken++;
                else if (state.is(net.minecraft.world.level.block.Blocks.IRON_ORE)) remaining++;
                else throw new AssertionError("vein fixture ore replaced by unrelated block " + state);
            }
            require(broken == 3 && remaining == 3, "vein count three breaks exactly three extra matching ores and leaves three (actual=" + broken + "/" + remaining + ")");
            require(world.getBlockState(otherBlock).is(net.minecraft.world.level.block.Blocks.STONE), "vein mining preserves nearby different block");
            require(player.getMainHandItem().is(Items.DIAMOND_PICKAXE) && player.getMainHandItem().getDamageValue() == 4,
                    "four native ore breaks consume exactly four pickaxe durability (actual=" + player.getMainHandItem().getDamageValue() + ")");
            require(world.getChunkSource().getLoadedChunksCount() == chunksBefore, "native vein work loads no additional chunks");
            veinFixtureCompleted = true;
        } finally {
            for (var entry : original.entrySet()) world.setBlock(entry.getKey(), entry.getValue(), 2);
            ArtifactPassives.refresh(player, List.of(), false);
        }
    }
    void catalogue() throws Exception {
        int attributes = 0;
        for (var stat : ArtifactStats.catalog()) {
            String first = stat.id(), second = first.equals("max_health") ? "armor" : "max_health";
            String third = first.equals("protection") ? "regeneration" : "protection";
            var artifact = controlled(new String[]{first, second, third}, new double[]{stat.baseAtValue(4), 0, 0});
            require(ArtifactItems.isArtifact(artifact) && ArtifactItems.bonuses(artifact).get(first) > 0, "catalog stat rolls positive: " + first);
            ArtifactPassives.refresh(player, List.of(artifact), true);
            require(ArtifactPassives.value(player, first) > 0, "catalog stat reaches active effect API: " + first);
            String nativeName = switch (first) {
                case "fall_damage_reduction" -> "fall_damage_multiplier";
                case "burning_time_reduction" -> "burning_time";
                case "gravity_reduction" -> "gravity";
                default -> first;
            };
            var nativeId = net.minecraft.resources.Identifier.withDefaultNamespace(nativeName);
            var attribute = BuiltInRegistries.ATTRIBUTE.get(nativeId).orElseGet(() -> BuiltInRegistries.ATTRIBUTE.get(Govnoshevanie2.id("artifact_" + first)).orElseThrow());
            require(player.getAttribute(attribute) != null && player.getAttribute(attribute).hasModifier(Govnoshevanie2.id("artifact/passive/" + first)), "catalog stat has native attribute modifier: " + first);
            if (ArtifactPassives.isBagAttribute(attribute)) require(eu.pb4.polymer.core.api.entity.PolymerEntityUtils.isPolymerAttribute(attribute),
                    "server-only attribute is hidden from vanilla registry sync: " + first);
            String id = attribute.key().identifier().toString();
            var source = player.createCommandSourceStack().withPermission(net.minecraft.server.permissions.PermissionSet.ALL_PERMISSIONS).withSuppressedOutput();
            server.getCommands().getDispatcher().execute("attribute @s " + id + " get", source);
            attributes++;
            ArtifactPassives.refresh(player, List.of(), false);
            require(!player.getAttribute(attribute).hasModifier(Govnoshevanie2.id("artifact/passive/" + first)), "catalog modifier removed: " + first);
        }
        metrics.put("catalogue_attributes_queried_via_native_command", attributes);
    }
    void qualityMetrics() {
        // Build native registry definitions without creating or loading a Nexus world.
        var profile = NexusProfile.create(9140, 0x4152544946414354L, 9140, 0);
        var compiled = NexusCompiler.compile(server, profile, null);
        var registry = compiled.access().lookupOrThrow(Registries.ENCHANTMENT);
        var generated = registry.listElements().filter(holder -> holder.key().identifier().getPath().startsWith("nexus/")).toList();
        require(!generated.isEmpty(), "runtime sample includes generated enchantment pool");
        Item[] carriers = {Items.DIAMOND_SWORD, Items.IRON_CHESTPLATE, Items.BOW, Items.ENCHANTED_BOOK, Items.AMETHYST_SHARD, Items.POTION};
        metrics.put("sampling_scope", "Deterministic heterogeneous six-carrier fixture, alternating generated enchantments; not actual server loot-type or chest/mob weights. Native recipe assembles groups of nine actual relics with deterministic plus or minus fifty percent value.");
        metrics.put("generated_enchantment_pool", generated.size());
        metrics.put("native_fixture_profile", profile.json());
        for (int depth : new int[]{1, 10}) {
            var random = new SplittableRandom(0xB145EEDL); var values = new ArrayList<Double>();
            var summedQualities = new ArrayList<Double>(); var group = new ArrayList<ItemStack>(); var recipe = new ArtifactRecipe();
            int rolls = 2304; double pending = 0, sampledTotal = 0;
            for (int i = 0; i < rolls; i++) {
                var stack = new ItemStack(carriers[i % carriers.length]);
                if (!generated.isEmpty() && i % 2 == 0) {
                    var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
                    enchantments.set(generated.get(i % generated.size()), 1); EnchantmentHelper.setEnchantments(stack, enchantments.toImmutable());
                }
                // Paired RNG keeps carriers, topology and quality percentiles comparable across depths.
                var rollRandom = random.split();
                double topology = rollRandom.nextDouble();
                double desired = NexusArtifactQuality.sample(rollRandom, depth);
                sampledTotal += desired;
                var rolled = NexusArtifacts.rollLoot(stack, server, depth, topology, 1, desired);
                var modifiers=rolled.get(DataComponents.ATTRIBUTE_MODIFIERS);
                if(modifiers!=null)for(var entry:modifiers.modifiers())
                    if(ArtifactPassives.isBagAttribute(entry.attribute()))throw new AssertionError("bag-only attribute generated on a standalone relic");
                var ability=rolled.get(Content.NEXUS_ABILITY);
                if(ability!=null)for(var effect:ability.effects()){
                    var id=effect.action().registryId();
                    if(id!=null&&id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("artifact_"))
                        throw new AssertionError("bag-only attribute generated in a standalone relic ability");
                }
                double quality = NexusArtifacts.storedQuality(rolled);
                if (!Double.isFinite(quality) || quality < 0) throw new AssertionError("invalid rolled quality");
                pending += ArtifactProgression.displayedQuality(quality);
                group.add(rolled);
                if (i % 9 == 8) {
                    summedQualities.add(pending);
                    values.add(ArtifactItems.value(recipe.assemble(CraftingInput.of(3, 3, group))));
                    group.clear(); pending = 0;
                }
            }
            Collections.sort(values); Collections.sort(summedQualities); var summary = new LinkedHashMap<String,Object>();
            summary.put("sampled_quality_mean", sampledTotal / rolls);
            summary.put("relic_rolls", rolls); summary.put("complete_artifacts", values.size());
            summary.put("average_initial_value", values.stream().mapToDouble(Double::doubleValue).average().orElseThrow());
            summary.put("average_summed_displayed_quality", summedQualities.stream().mapToDouble(Double::doubleValue).average().orElseThrow());
            summary.put("summed_quality_median", percentile(summedQualities, .5));
            summary.put("summed_quality_p90", percentile(summedQualities, .9)); summary.put("summed_quality_p99", percentile(summedQualities, .99));
            summary.put("median", percentile(values, .5)); summary.put("p90", percentile(values, .9)); summary.put("p99", percentile(values, .99));
            metrics.put("depth_" + depth, summary);
        }
        double first=((Number)((Map<?,?>)metrics.get("depth_1")).get("sampled_quality_mean")).doubleValue();
        double tenth=((Number)((Map<?,?>)metrics.get("depth_10")).get("sampled_quality_mean")).doubleValue();
        close(tenth, 2 * first, "tenth-Nexus sampled quality is twice first-Nexus quality with paired draws");
        require(true, "2304 actual production relic quality rolls at each depth exported as 256 artifact-value samples");
    }
    static double percentile(List<Double> values, double fraction) { return values.get(Math.min(values.size() - 1, (int)Math.ceil(values.size() * fraction) - 1)); }
}
