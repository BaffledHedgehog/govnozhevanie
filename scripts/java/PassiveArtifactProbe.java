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
    final List<ItemEntity> veinBlockDrops = new ArrayList<>();
    final Map<Item,Integer> veinBlockExpected = new LinkedHashMap<>();
    net.minecraft.world.phys.AABB veinBlockArea;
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
                if("quality".equals(System.getProperty("gv2.passiveArtifactPhase"))){
                    runGroup("quality",this::qualityMetrics);pendingError="";ticksUntilReport=5;return;
                }
                if ("verify".equals(System.getProperty("gv2.passiveArtifactPhase", "write")))
                    runGroup("persistence_read", () -> require(ArtifactItems.isArtifact(ArtifactBags.storage(player).inventory.getItem(11))
                            && ArtifactItems.value(ArtifactBags.storage(player).inventory.getItem(11)) == 17,
                            "bag contents survive clean world save and process restart"));
                runGroup("quality", this::qualityMetrics);
                runGroup("crafting", this::crafting);
                runGroup("upgrading", this::upgrading);
                runGroup("high_value_progression", () -> ArtifactHighValueChecks.check(player,this::require));
                runGroup("upgrade_milestones", this::upgradeMilestones);
                runGroup("upgrade_balance", this::upgradeBalance);
                runGroup("upgrade_display_and_passives", this::upgradeDisplayAndPassives);
                runGroup("bags", this::bags);
                runGroup("passives", this::passives);
                runGroup("native_effects", this::nativeEffects);
                runGroup("post_hit_immunity", this::immunity);
                runGroup("balance_migration", this::balanceMigration);
                runGroup("bag_migration_dirty", this::bagMigrationDirty);
                runGroup("retired_stats", this::retiredStats);
                runGroup("catalogue", this::catalogue);
                runGroup("mobility", () -> ArtifactMobilityChecks.check(player, this::require));
                runGroup("enchantment_strength", () -> ArtifactEnchantingChecks.check(player, this::require));
                runGroup("utility_arithmetic", () -> ArtifactUtilityChecks.main(new String[0]));
                runGroup("typed_damage", () -> ArtifactCombatChecks.check(player,other,this::require));
                runGroup("expanded_paths", () -> ArtifactExpandedChecks.check(player,other,this::require));
                runGroup("potions", () -> ArtifactSurvivalChecks.check(player,other,this::require));
                runGroup("harmful_duration_display", this::harmfulDurationDisplay);
                runGroup("practical_stat_colors", () -> ArtifactRarityChecks.run(this::require));
                runGroup("native_chest_loot", () -> ArtifactExpandedChecks.chests(player,this::require));
                runGroup("native_shields", () -> ArtifactExpandedChecks.shields(player,other,this::require));
                runGroup("persistence_write", () -> {
                    ArtifactBags.storage(player).inventory.setItem(11, ArtifactItems.create(17, 888));
                    require(ArtifactBags.storage(player).isDirty(), "persistent storage dirty after edit");
                });
                runGroup("vein_any_blocks", this::veinAnyBlocks);
                runGroup("vein_mining", this::veinMining);
                runGroup("vein_60000", () -> ArtifactUtilityChecks.chainMining(player,controlled(new String[]{"vein_blocks","max_health","protection"},new double[]{60000,0,0}),this::require,metrics));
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
            if(veinBlockArea!=null)runGroup("native_general_mining_drops",()->{
                veinBlockDrops.addAll(world.getEntitiesOfClass(ItemEntity.class,veinBlockArea,entity->true));
                var actual=new LinkedHashMap<Item,Integer>();
                for(var drop:veinBlockDrops)actual.merge(drop.getItem().getItem(),drop.getItem().getCount(),Integer::sum);
                require(actual.equals(veinBlockExpected),"general mining keeps exactly the native block and chest-content drops: "+actual);
            });
            finishReport(pendingError);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> releaseFixtureChunk());
    }
    void finishReport(String error) {
        try {
            for (var drop : drops) drop.discard();
            for (var drop : veinDrops) drop.discard();
            for (var drop : veinBlockDrops) drop.discard();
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
        for (int i = 0; i < 9; i++) {
            double q = .123456 + i * .2;
            var ingredient=NexusArtifacts.rollLoot(new ItemStack(carriers[i % carriers.length]),server,1,(i+.5)/9,1,q);
            // Deliberately stale saved quality must not replace the real bonuses'
            // appraisal in either the shown value or the native recipe output.
            CustomData.update(DataComponents.CUSTOM_DATA,ingredient,root->{var marker=root.getCompoundOrEmpty("gv2_nexus_artifact").copy();marker.putDouble("quality",.001);root.put("gv2_nexus_artifact",marker);});
            ingredients.add(ingredient);
            expected += ArtifactProgression.displayedQuality(NexusArtifacts.effectiveQuality(ingredient));
        }
        require(expected>0.009,"actual rolled ingredients have positive appraised value despite stale saved quality");
        var input = CraftingInput.of(3, 3, ingredients);
        var holder = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, world).orElseThrow();
        require(holder.value() instanceof ArtifactRecipe, "native recipe manager matches nine mixed marked relics");
        require(holder.value().placementInfo().ingredients().stream().allMatch(ingredient -> ingredient.test(ingredients.get(0)) && !ingredient.test(new ItemStack(Items.DIAMOND_SWORD))), "recipe book ingredients enforce relic marker");
        var output = holder.value().assemble(input);
        artifactPreview(output,"assembled crafting preview");
        long seed = output.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_passive_artifact").getLongOr("seed", 0);
        close(ArtifactItems.value(output), ArtifactProgression.initialValue(expected, seed), "initial value adds deterministic zero to fifty percent to summed displayed qualities");
        require(ArtifactItems.value(output) >= expected && ArtifactItems.value(output) <= expected * 1.5, "initial value never falls below its ingredients' summed qualities");
        require(output.getCount() == 1 && output.getMaxStackSize() == 12 && ArtifactItems.level(output) == 0, "fresh artifact stacks to twelve at level zero");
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
        artifactPreview(book.getResultSlot().getItem(),"recipe book result");
        book.clicked(0, 0, ContainerInput.PICKUP, player);
        require(ArtifactItems.isArtifact(book.getCarried()) && book.getCarried().getCount() == 1
                && book.getInputGridSlots().stream().allMatch(slot -> slot.getItem().isEmpty()), "native crafting pickup consumes nine relics and creates one artifact");
        artifactRevealed(book.getCarried(),output,"native pickup");
        book.setCarried(ItemStack.EMPTY); player.getInventory().clearContent();
        var shift=new CraftingMenu(98,player.getInventory());
        for(int i=0;i<9;i++)shift.getInputGridSlots().get(i).set(ingredients.get(i).copy());
        shift.finishPlacingRecipe(world,holder);
        for(int i=0;i<36;i++)player.getInventory().setItem(i,new ItemStack(Items.STONE,64));
        shift.clicked(0,0,ContainerInput.QUICK_MOVE,player);
        artifactPreview(shift.getResultSlot().getItem(),"blocked shift craft result");
        require(shift.getInputGridSlots().stream().allMatch(slot->NexusArtifacts.isArtifact(slot.getItem())),
                "full inventory shift craft consumes no ingredients");
        player.getInventory().setItem(35,ItemStack.EMPTY);
        shift.clicked(0,0,ContainerInput.QUICK_MOVE,player);
        artifactRevealed(player.getInventory().getItem(35),output,"native shift craft");
        require(shift.getInputGridSlots().stream().allMatch(slot->slot.getItem().isEmpty())&&shift.getResultSlot().getItem().isEmpty(),
                "shift craft consumes exactly nine relics without duplicate result");
        shift.clicked(0,0,ContainerInput.QUICK_MOVE,player);
        require(player.getInventory().getItem(35).getCount()==1,"repeated empty shift craft duplicates no artifact");
        player.getInventory().clearContent();
        crafterArtifact(ingredients,output);
    }
    void artifactPreview(ItemStack stack,String context) {
        var lore=stack.getOrDefault(DataComponents.LORE,net.minecraft.world.item.component.ItemLore.EMPTY).lines();
        require(ArtifactItems.isCraftingPreview(stack)&&lore.size()==1
                        &&lore.getFirst().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                        &&tr.getKey().equals("artifact.value")&&!stack.has(DataComponents.MAX_DAMAGE)&&!stack.has(DataComponents.DAMAGE),
                context+" exposes only value/max without level, bonuses or progress bar");
    }
    void artifactRevealed(ItemStack stack,ItemStack preview,String context) {
        require(ArtifactItems.isArtifact(stack)&&!ArtifactItems.isCraftingPreview(stack),context+" reveals valid artifact");
        close(ArtifactItems.value(stack),ArtifactItems.value(preview),context+" preserves preview value");
        close(ArtifactItems.original(stack),ArtifactItems.original(preview),context+" preserves original/max");
        require(stack.getOrDefault(DataComponents.LORE,net.minecraft.world.item.component.ItemLore.EMPTY).lines().size()>=5
                        &&stack.getMaxStackSize()==12&&!stack.has(DataComponents.MAX_DAMAGE)&&!stack.has(DataComponents.DAMAGE)
                        &&ArtifactItems.bonuses(stack).equals(ArtifactItems.bonuses(preview)),
                context+" reveals same sealed main/substats, level and progress");
    }
    void crafterArtifact(List<ItemStack> ingredients,ItemStack preview) {
        var pos=new net.minecraft.core.BlockPos(12,world.getMaxY()-16,12);
        var outputPos=pos.north();
        var oldCrafter=world.getBlockState(pos);var oldOutput=world.getBlockState(outputPos);
        require(oldCrafter.isAir()&&oldOutput.isAir(),"crafter artifact fixture positions are empty");
        try {
            world.setBlock(pos,net.minecraft.world.level.block.Blocks.CRAFTER.defaultBlockState(),2);
            world.setBlock(outputPos,net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(),2);
            var crafter=(net.minecraft.world.level.block.entity.CrafterBlockEntity)world.getBlockEntity(pos);
            var chest=(net.minecraft.world.Container)world.getBlockEntity(outputPos);
            for(int i=0;i<9;i++)crafter.setItem(i,ingredients.get(i).copy());
            ((dev.govnoshevanie2.mixin.CrafterBlockInvoker)net.minecraft.world.level.block.Blocks.CRAFTER)
                    .govnoshevanie2$dispenseFrom(world.getBlockState(pos),world,pos);
            var outputs=new ArrayList<ItemStack>();
            for(int i=0;i<chest.getContainerSize();i++)if(!chest.getItem(i).isEmpty())outputs.add(chest.getItem(i));
            require(outputs.size()==1&&outputs.getFirst().getCount()==1&&crafter.isEmpty(),
                    "native Crafter consumes nine relics and inserts one artifact");
            artifactRevealed(outputs.getFirst(),preview,"native Crafter output");
        } finally {
            for(var fixturePos:List.of(pos,outputPos))if(world.getBlockEntity(fixturePos) instanceof net.minecraft.world.Container container)container.clearContent();
            world.setBlock(pos,oldCrafter,2);world.setBlock(outputPos,oldOutput,2);
        }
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
        var counted=anvil(base.copyWithCount(4),donor.copyWithCount(5));
        require(counted.getSlot(2).getItem().getCount()==1,"counted artifact anvil produces one upgrade");
        counted.clicked(2,0,ContainerInput.PICKUP,player);
        require(counted.getCarried().getCount()==1&&ArtifactItems.value(counted.getCarried())==25,"counted artifact anvil extracts one upgraded artifact");
        require(counted.getSlot(0).getItem().getCount()==3&&counted.getSlot(1).getItem().getCount()==4,"counted artifact anvil preserves all unused target/donor items");
        require(ArtifactItems.value(counted.getSlot(0).getItem())==10&&ArtifactItems.value(counted.getSlot(1).getItem())==15,"counted artifact anvil leaves unused values unchanged");
        counted.setCarried(ItemStack.EMPTY);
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
            var initialBonuses=ArtifactItems.bonuses(base);
            var sequential = base.copy();
            for (int level = 1; level <= 20; level++) {
                var before = ArtifactItems.bonuses(sequential);
                var next = ArtifactItems.merge(sequential, ArtifactItems.create(9.5, 8000 + level));
                var after = ArtifactItems.bonuses(next);
                int expected = ArtifactProgression.substatCount(initial, level);
                require(ArtifactItems.level(next) == level && after.size() == expected + 1,
                        "native artifact exposes correct count at level " + level + " from " + initial);
                double mainGrowth = (after.get(main)-before.get(main))/initialBonuses.get(main);
                require(mainGrowth >= .16 - 1e-10 && mainGrowth <= .24 + 1e-10, "native main stat gains sixteen to twenty-four percent of its original value each level");
                int changed = 0;
                for (String id : before.keySet()) if (!id.equals(main) && !Objects.equals(before.get(id), after.get(id))) changed++;
                if (level % 4 != 0) require(changed == 0 && before.keySet().equals(after.keySet()), "substats unchanged between four-level milestones");
                else if (before.size() < 5) {
                    require(changed == 0 && after.size() == before.size() + 1 && after.keySet().containsAll(before.keySet()),
                            "milestone adds one distinct substat instead of improving an existing one");
                } else {
                    require(changed == 1 && after.size() == 5, "full artifact improves exactly one substat on milestone");
                    var tag=base.get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
                    for(int i=1;i<=4;i++){
                        String id=tag.getStringOr("stat_"+i,"")+(tag.getBooleanOr("relative_"+i,false)?"%":"");
                        if(Objects.equals(before.get(id),after.get(id)))continue;
                        double gain=(after.get(id)-before.get(id))/tag.getDoubleOr("base_"+i,0);
                        require(gain>=.8-1e-10&&gain<=1.2+1e-10,"native substat milestone adds eighty to one hundred twenty percent of its original value");
                    }
                }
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
    int total(net.minecraft.world.inventory.AbstractContainerMenu menu, ArtifactBags.Storage storage) {
        int total = ArtifactItems.isArtifact(menu.getCarried()) ? menu.getCarried().getCount() : 0;
        for (var item : storage.items()) if (ArtifactItems.isArtifact(item)) total += item.getCount();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) { var item = player.getInventory().getItem(i); if (ArtifactItems.isArtifact(item)) total += item.getCount(); }
        return total;
    }
    void bags() {
        var colors=new java.util.HashSet<Integer>();
        for(int i=0;i<64;i++){
            var item=ArtifactItems.craftingPreview(1,80000+i);var color=item.get(DataComponents.CUSTOM_MODEL_DATA).colors().getFirst();
            ArtifactItems.revealCrafted(item);ArtifactItems.refresh(item);
            require(item.get(DataComponents.CUSTOM_MODEL_DATA).colors().getFirst().equals(color),"seeded artifact tint survives reveal/refresh "+i);
            var merged=ArtifactItems.merge(item,ArtifactItems.create(1,90000+i));
            require(merged.get(DataComponents.CUSTOM_MODEL_DATA).colors().getFirst().equals(color),"artifact tint survives merge "+i);
            require(ArtifactItems.create(1,80000+i).get(DataComponents.CUSTOM_MODEL_DATA).colors().getFirst().equals(color),"same seed recreates same artifact tint "+i);colors.add(color);
        }
        require(colors.size()>32,"artifact tints use broad RGB variation beyond dye palette");
        var storage=ArtifactBags.storage(player);storage.inventory.clearContent();player.getInventory().clearContent();
        player.closeContainer();var menu=player.inventoryMenu;player.containerMenu=menu;menu.setCarried(ItemStack.EMPTY);
        player.getInventory().setItem(0,new ItemStack(Content.ARTIFACT_BAG));
        player.getInventory().setItem(1,new ItemStack(Content.ARTIFACT_BAG));
        require(Content.ARTIFACT_BAG instanceof net.minecraft.world.item.BundleItem,"artifact bag uses native bundle item");
        menu.clicked(36,0,ContainerInput.PICKUP,player);
        require(menu.getCarried().is(Content.ARTIFACT_BAG),"native pickup places bag on cursor");
        for(int i=0;i<13;i++){
            player.getInventory().setItem(9,ArtifactItems.create(1+i,500+i));
            menu.clicked(9,0,ContainerInput.PICKUP,player);
            require(total(menu,storage)==i+1,"native bundle insert conserves artifact count "+i);
            if(i<12)require(player.getInventory().getItem(9).isEmpty(),"native primary click inserts artifact "+i);
        }
        require(ArtifactBags.contents(player).weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.ONE),"twelve native 1/12 weights exactly fill bundle");
        require(ArtifactItems.isArtifact(player.getInventory().getItem(9)),"thirteenth artifact remains outside full bundle");
        menu.clicked(24,1,ContainerInput.PICKUP,player);
        require(ArtifactItems.isArtifact(player.getInventory().getItem(24))&&total(menu,storage)==13,"cursor bundle secondary click extracts into empty slot without loss");
        menu.clicked(36,0,ContainerInput.PICKUP,player);
        require(menu.getCarried().isEmpty(),"native primary click puts bag in empty slot");
        player.getInventory().setItem(22,new ItemStack(Items.DIRT));
        menu.clicked(22,0,ContainerInput.PICKUP,player);menu.clicked(36,0,ContainerInput.PICKUP,player);
        require(menu.getCarried().is(Items.DIRT)&&ArtifactBags.contents(player).itemCopies().mapToInt(ItemStack::getCount).sum()==11,"bag in slot rejects ordinary cursor item");
        menu.clicked(22,0,ContainerInput.PICKUP,player);
        menu.clicked(24,0,ContainerInput.PICKUP,player);menu.clicked(37,0,ContainerInput.PICKUP,player);
        require(menu.getCarried().isEmpty()&&ArtifactBags.contents(player).itemCopies().mapToInt(ItemStack::getCount).sum()==12,"artifact on cursor inserts through second bag into shared storage");
        storage.setDirty(false);long scrollRevision=storage.revision;
        var scrollPackets=(ProbePackets)player.connection;scrollPackets.sent.clear();
        ArtifactBags.select(player,37,5);
        require(ArtifactBags.contents(player).getSelectedItemIndex()==5,"native scroll selection targets shared owner contents");
        require(!storage.isDirty()&&storage.revision==scrollRevision,"scroll selection never dirties artifact contents or passive-generation revision");
        require(scrollPackets.sent.stream().noneMatch(packet->packet instanceof net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket),"native scroll selection never echoes full inventory whose bundle codec drops selected index");
        var wireConnection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var context=new net.fabricmc.fabric.api.networking.v1.context.PacketContext(){
            @Override @SuppressWarnings("unchecked") public <T> T get(ReadKey<T> key){
                if(key==GAME_PROFILE)return (T)player.getGameProfile();
                if(key==REGISTRY_ACCESS)return (T)world.registryAccess();
                if(key==SERVER_INSTANCE)return (T)server;
                if(key==CONNECTION)return (T)wireConnection;
                return null;
            }
            @Override public <T> void set(Key<T> key,T value){}
        };
        for(int refresh=0;refresh<8;refresh++){
            storage.projection=null;ArtifactBags.contents(player);
            var wire=new ItemStack(Items.BUNDLE);
            ((ArtifactBagItem)Content.ARTIFACT_BAG).modifyBasePolymerItemStack(wire,player.getInventory().getItem(refresh%2),context,world.registryAccess());
            require(wire.get(DataComponents.BUNDLE_CONTENTS).getSelectedItemIndex()==5&&ArtifactBags.contents(player).getSelectedItemIndex()==5,"immutable owner projection retains scroll selection across repeated bag/context reads "+refresh);
        }
        require(!storage.isDirty()&&storage.revision==scrollRevision,"repeated selection projection rebuilds leave saved inventory and passive generation unchanged");
        ArtifactBags.select(player,37,5);
        require(ArtifactBags.contents(player).getSelectedItemIndex()==-1,"selecting same native row again clears shared scroll selection");
        ArtifactBags.select(player,37,5);
        require(ArtifactBags.contents(player).getSelectedItemIndex()==5,"native scroll can select row again after toggle clear");
        ArtifactBags.select(player,37,11);var removed=storage.inventory.removeItemNoUpdate(11);storage.inventory.setChanged();
        require(ArtifactBags.contents(player).getSelectedItemIndex()==-1&&storage.selected==-1,"removing selected last row clamps cached and owner selection without stale indices");
        storage.inventory.setItem(11,removed);ArtifactBags.select(player,37,5);
        menu.clicked(36,1,ContainerInput.PICKUP,player);
        require(ArtifactItems.isArtifact(menu.getCarried())&&total(menu,storage)==13,"secondary click with empty cursor extracts from fixed bag");
        menu.clicked(24,0,ContainerInput.PICKUP,player);
        require(ArtifactBags.storage(player)==storage&&ArtifactBags.storage(other)!=storage,"physical bags share owner ledger while players stay isolated");
        for(int i=0;i<2;i++)require(player.getInventory().getItem(i).getOrDefault(DataComponents.BUNDLE_CONTENTS,net.minecraft.world.item.component.BundleContents.EMPTY).isEmpty(),"physical bag never stores duplicate contents "+i);
        storage.inventory.clearContent();menu.setCarried(ItemStack.EMPTY);
        player.getInventory().setItem(40,new ItemStack(Content.ARTIFACT_BAG));
        var identical=ArtifactItems.create(1,1234567);menu.setCarried(identical.copyWithCount(12));
        menu.clicked(45,0,ContainerInput.PICKUP,player);
        require(menu.getCarried().isEmpty()&&ArtifactBags.contents(player).itemCopies().mapToInt(ItemStack::getCount).sum()==12,"offhand alias accepts exactly twelve identical artifacts as native weight one");
        menu.setCarried(identical.copy());menu.clicked(37,0,ContainerInput.PICKUP,player);
        require(menu.getCarried().getCount()==1&&ArtifactBags.contents(player).itemCopies().mapToInt(ItemStack::getCount).sum()==12,"other bag cannot bypass count capacity when identical artifacts share one native row");
        menu.setCarried(ItemStack.EMPTY);menu.clicked(45,1,ContainerInput.PICKUP,player);
        require(menu.getCarried().getCount()==12&&ArtifactBags.contents(player).isEmpty(),"native extraction of merged row returns all twelve exactly once");
        storage.inventory.clearContent();menu.setCarried(ItemStack.EMPTY);
    }
    ItemStack controlled() {
        return controlled(new String[]{"max_health", "protection", "regeneration"}, new double[]{4, .5, 1});
    }
    ItemStack controlled(String[] ids, double[] values) {
        var stack = ArtifactItems.create(4, 1);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            var tag = root.getCompoundOrEmpty("gv2_passive_artifact").copy(); tag.putInt("substats", 2); tag.putInt("balance_version",2);
            for (int i = 0; i < 3; i++) { tag.putString("stat_" + i, ids[i]); tag.putDouble("base_" + i, values[i]); tag.putBoolean("relative_"+i,false); }
            root.put("gv2_passive_artifact", tag);
        }); ArtifactItems.refresh(stack); return stack;
    }
    void upgradeBalance(){
        var curve=new java.util.ArrayList<Object>();
        for(int level:new int[]{0,4,8,12,16,20}){
            double sum=0,min=Double.POSITIVE_INFINITY,max=0;
            for(long seed=0;seed<4096;seed++){
                double factor=ArtifactProgression.multipliers(seed,level,4)[0];sum+=factor;min=Math.min(min,factor);max=Math.max(max,factor);
            }
            double mean=sum/4096;
            require(Math.abs(mean-(1+level*.2))<.05,"main-stat growth follows the intended linear fivefold curve");
            curve.add(Map.of("level",level,"mean_multiplier",mean,"min_multiplier",min,"max_multiplier",max));
        }
        metrics.put("upgrade_curve",curve);
        metrics.put("main_growth_per_level","16..24% of original bonus; mean20%");
        metrics.put("substat_growth_per_milestone","80..120% of original bonus; one roll every4 levels after opening all4 substats");
    }
    private static String statName(net.minecraft.network.chat.Component text){
        if(text.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr){
            if(tr.getKey().startsWith("artifact.stat."))return tr.getKey();
            for(var arg:tr.getArgs())if(arg instanceof net.minecraft.network.chat.Component child){String key=statName(child);if(!key.isEmpty())return key;}
        }
        for(var child:text.getSiblings()){String key=statName(child);if(!key.isEmpty())return key;}
        return "";
    }
    String displayedMain(ItemStack artifact) {
        String id=artifact.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_passive_artifact").getStringOr("stat_0","");
        return artifact.get(DataComponents.LORE).lines().stream()
                .filter(row->row.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals("artifact.stat_line")&&statName(row).equals("artifact.stat."+id))
                .map(row->((net.minecraft.network.chat.Component)((net.minecraft.network.chat.contents.TranslatableContents)row.getContents()).getArgs()[1]).getString()).findFirst().orElseThrow();
    }
    void upgradeDisplayAndPassives() {
        var storage=ArtifactBags.storage(player);
        var saved=storage.items().stream().map(ItemStack::copy).toList();
        ArtifactPassives.refresh(player,List.of(),false);
        try {
            storage.inventory.clearContent();
            var base=controlled(new String[]{"movement_speed","protection","regeneration"},new double[]{.0012,.5,1});
            double nativeBase=player.getAttributeValue(Attributes.MOVEMENT_SPEED);
            storage.inventory.setItem(0,base.copy());
            var beforeView=ArtifactBags.contents(player);
            ArtifactPassives.refresh(player,storage.items(),true);
            double before=player.getAttributeValue(Attributes.MOVEMENT_SPEED);
            close(before,nativeBase+.0012,"small level-zero movement bonus really applies from bag storage");
            var menu=anvil(base.copy(),ArtifactItems.create(ArtifactProgression.threshold(4,1)-4,8881));
            require(ArtifactItems.level(menu.getSlot(2).getItem())==1,"native anvil reaches first level for small-stat fixture");
            menu.clicked(2,0,ContainerInput.PICKUP,player);
            var upgraded=menu.getCarried().copy();
            require(ArtifactItems.level(upgraded)==1&&menu.getSlot(0).getItem().isEmpty()&&menu.getSlot(1).getItem().isEmpty(),"native anvil pickup preserves level and consumes inputs once");
            double rawBefore=ArtifactItems.bonuses(base).get("movement_speed"),rawAfter=ArtifactItems.bonuses(upgraded).get("movement_speed");
            String textBefore=displayedMain(base),textAfter=displayedMain(upgraded);
            require(!textBefore.equals(textAfter),"small main-stat growth remains visible instead of rounding both levels to 0.001");
            close(Double.parseDouble(textBefore),rawBefore,"level-zero tooltip reports small movement bonus");
            require(Math.abs(Double.parseDouble(textAfter)-rawAfter)/rawAfter<.001,"level-one tooltip retains meaningful growth precision");
            long revision=storage.revision;
            storage.inventory.setItem(0,upgraded.copy());
            var afterView=ArtifactBags.contents(player);
            require(storage.revision>revision&&!beforeView.equals(afterView),"reinserting upgraded artifact invalidates the cached bag projection");
            ArtifactPassives.refresh(player,storage.items(),true);
            double after=player.getAttributeValue(Attributes.MOVEMENT_SPEED);
            close(after,nativeBase+rawAfter,"level-one movement bonus really applies after bag update");
            require(after>before,"level-up changes the actual native attribute, not just lore");
            var rows=new java.util.LinkedHashMap<String,Object>();rows.put("level_before",0);rows.put("level_after",1);rows.put("raw_before",rawBefore);rows.put("raw_after",rawAfter);
            rows.put("display_before",textBefore);rows.put("display_after",textAfter);rows.put("native_before",before);rows.put("native_after",after);metrics.put("small_stat_upgrade",rows);
            int visibleSteps=0;
            for(double value:new double[]{.01,.1,1,6.2,100})for(long seed=0;seed<64;seed++){
                var previous=ArtifactItems.create(value,seed);
                for(int level=1;level<=20;level++){
                    var next=ArtifactItems.merge(previous,ArtifactItems.create(ArtifactProgression.rawNeeded(value,ArtifactItems.value(previous),level),8123));
                    if(ArtifactItems.level(next)!=level||displayedMain(previous).equals(displayedMain(next)))
                        throw new AssertionError("Hidden main-stat growth: value="+value+", seed="+seed+", level="+level);
                    visibleSteps++;
                    previous=next;
                }
            }
            require(visibleSteps==6400,"6400 positive main-stat upgrades remain visible across twenty levels");
            metrics.put("visible_upgrade_steps",visibleSteps);
            menu.setCarried(ItemStack.EMPTY);
        } finally {
            storage.inventory.clearContent();for(int i=0;i<saved.size();i++)storage.inventory.setItem(i,saved.get(i));
            ArtifactPassives.refresh(player,List.of(),false);
        }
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
    void harmfulDurationDisplay() throws Exception {
        var flat=controlled(new String[]{"harmful_duration_reduction","max_health","protection"},new double[]{1,0,0});
        require(displayedMain(flat).equals("-1"),"harmful-duration main bonus displays a single negative sign");
        var sub=controlled(new String[]{"max_health","harmful_duration_reduction","protection"},new double[]{1,.25,0});
        require(displayedMain(sub).equals("+1"),"other positive bonuses retain their plus sign");
        var subRow=sub.get(DataComponents.LORE).lines().stream().filter(row->row.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals("artifact.stat_line")&&statName(row).equals("artifact.stat.harmful_duration_reduction")).findFirst().orElseThrow();
        require(((net.minecraft.network.chat.Component)((net.minecraft.network.chat.contents.TranslatableContents)subRow.getContents()).getArgs()[1]).getString().equals("-0.25"),"harmful-duration substat displays a negative number");
        var relative=controlled(new String[]{"harmful_duration_reduction","max_health","protection"},new double[]{.25,0,0});
        CustomData.update(DataComponents.CUSTOM_DATA,relative,root->root.getCompoundOrEmpty("gv2_passive_artifact").putBoolean("relative_0",true));
        ArtifactItems.refresh(relative);
        require(displayedMain(relative).equals("-25%"),"relative harmful-duration bonus also displays a negative sign");
        for(var language:List.of("en_us","ru_ru"))try(var input=PassiveArtifactProbe.class.getClassLoader().getResourceAsStream("assets/govnoshevanie2/lang/"+language+".json");
                var reader=new java.io.InputStreamReader(Objects.requireNonNull(input),java.nio.charset.StandardCharsets.UTF_8)) {
            var translations=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
            String row=String.format(Locale.ROOT,translations.get("artifact.stat_line").getAsString(),translations.get("artifact.stat.harmful_duration_reduction").getAsString(),displayedMain(flat));
            require(row.endsWith("-1")&&!row.contains("+-"),"translated harmful-duration row has one negative sign: "+language);
        }
        try {
            ArtifactPassives.refresh(player,List.of(flat),true);
            close(ArtifactPassives.value(player,"harmful_duration_reduction"),1,"negative display preserves positive gameplay rating");
            require(ArtifactSurvival.harmfulDuration(player,200)==100,"negative-display bonus still halves harmful effect duration");
            ArtifactPassives.refresh(player,List.of(flat,relative),true);
            close(ArtifactPassives.value(player,"harmful_duration_reduction"),1.25,"negative relative display keeps positive modifier arithmetic");
        }finally{ArtifactPassives.refresh(player,List.of(),false);}
    }
    private record VeinBlockCase(String label,net.minecraft.world.level.block.Block block,ItemStack held,int broken,boolean switchHand,Item drop) {}
    void veinAnyBlocks() {
        var center=new net.minecraft.core.BlockPos(4,world.getMaxY()-12,8);
        var positions=List.of(center,center.offset(2,0,0),center.offset(4,0,0),center.offset(6,0,0));
        var marker=center.offset(0,0,1);
        var original=new LinkedHashMap<net.minecraft.core.BlockPos,net.minecraft.world.level.block.state.BlockState>();
        for(var pos:positions)original.put(pos,world.getBlockState(pos));original.put(marker,world.getBlockState(marker));
        for(var pos:original.keySet())require(world.getBlockEntity(pos)==null,"general mining fixture preserves existing block entities");
        veinBlockArea=new net.minecraft.world.phys.AABB(center.getX()-3,center.getY()-4,center.getZ()-3,center.getX()+10,center.getY()+4,center.getZ()+4);
        require(world.getEntitiesOfClass(ItemEntity.class,veinBlockArea,e->true).isEmpty(),"general mining drop area starts empty");
        var oldPosition=player.position();var oldHand=player.getMainHandItem();
        var shortPick=new ItemStack(Items.WOODEN_PICKAXE);shortPick.setDamageValue(shortPick.getMaxDamage()-1);
        var shortAxe=new ItemStack(Items.WOODEN_AXE);shortAxe.setDamageValue(shortAxe.getMaxDamage()-2);
        var cases=List.of(
            new VeinBlockCase("dirt by hand",net.minecraft.world.level.block.Blocks.DIRT,ItemStack.EMPTY,4,false,Items.DIRT),
            new VeinBlockCase("rotated logs",net.minecraft.world.level.block.Blocks.OAK_LOG,new ItemStack(Items.IRON_AXE),4,false,Items.OAK_LOG),
            new VeinBlockCase("planks by hand",net.minecraft.world.level.block.Blocks.OAK_PLANKS,ItemStack.EMPTY,4,false,Items.OAK_PLANKS),
            new VeinBlockCase("glass without Silk Touch",net.minecraft.world.level.block.Blocks.GLASS,ItemStack.EMPTY,4,false,null),
            new VeinBlockCase("stone without a pickaxe",net.minecraft.world.level.block.Blocks.STONE,ItemStack.EMPTY,4,false,null),
            new VeinBlockCase("chests with contents",net.minecraft.world.level.block.Blocks.CHEST,ItemStack.EMPTY,4,false,Items.CHEST),
            new VeinBlockCase("tool breaks on original",net.minecraft.world.level.block.Blocks.STONE,shortPick,1,false,Items.COBBLESTONE),
            new VeinBlockCase("tool breaks during batch",net.minecraft.world.level.block.Blocks.OAK_LOG,shortAxe,2,false,Items.OAK_LOG),
            new VeinBlockCase("held tool changes",net.minecraft.world.level.block.Blocks.OAK_LOG,new ItemStack(Items.IRON_AXE),1,true,Items.OAK_LOG),
            new VeinBlockCase("bare hand changes",net.minecraft.world.level.block.Blocks.DIRT,ItemStack.EMPTY,1,true,Items.DIRT),
            // Direct native API call intentionally bypasses initial mining time here.
            new VeinBlockCase("unbreakable neighbors",net.minecraft.world.level.block.Blocks.BEDROCK,ItemStack.EMPTY,1,false,null));
        var chunkCounts=new LinkedHashMap<String,Object>();
        try {
            player.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
            for(var test:cases) {
                ArtifactPassives.refresh(player,List.of(),false);
                ArtifactPassives.refresh(player,List.of(controlled(new String[]{"vein_blocks","max_health","protection"},new double[]{3,0,0})),true);
                player.getInventory().setItem(player.getInventory().getSelectedSlot(),test.held());
                for(int i=0;i<positions.size();i++) {
                    var state=test.block().defaultBlockState();
                    if(test.block()==net.minecraft.world.level.block.Blocks.OAK_LOG)state=state.setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,net.minecraft.core.Direction.Axis.values()[i%3]);
                    world.setBlock(positions.get(i),state,2);
                    if(test.block()==net.minecraft.world.level.block.Blocks.CHEST)((net.minecraft.world.level.block.entity.ChestBlockEntity)world.getBlockEntity(positions.get(i))).setItem(0,new ItemStack(Items.EMERALD,7));
                }
                world.setBlock(marker,net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState(),2);
                require(player.gameMode.destroyBlock(center),"native original break: "+test.label());
                if(test.switchHand())player.getInventory().setItem(player.getInventory().getSelectedSlot(),new ItemStack(Items.STICK));
                // Diagnostic only: C2ME's global count can catch up during startup,
                // independently of this batch. The existing ore fixture separately
                // checks stable loaded-chunk counts; the scan guards hasChunkAt.
                int chunksBeforeWork=world.getChunkSource().getLoadedChunksCount();
                for(int tick=0;tick<16;tick++)ArtifactPassives.tick(player);
                int chunksAfterWork=world.getChunkSource().getLoadedChunksCount();
                chunkCounts.put(test.label(),List.of(chunksBeforeWork,chunksAfterWork));
                long broken=positions.stream().filter(pos->world.getBlockState(pos).isAir()).count();
                require(broken==test.broken(),"same-type extra block count: "+test.label()+" actual="+broken);
                require(world.getBlockState(marker).is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK),"different block type remains: "+test.label());
                if(test.drop()!=null)veinBlockExpected.merge(test.drop(),test.broken(),Integer::sum);
                if(test.block()==net.minecraft.world.level.block.Blocks.CHEST)veinBlockExpected.merge(Items.EMERALD,28,Integer::sum);
                if(test.label().startsWith("tool breaks"))require(player.getMainHandItem().isEmpty(),"broken tool stops mining: "+test.label());
            }
            metrics.put("general_mining_chunk_counts",chunkCounts);
        }finally{
            for(var entry:original.entrySet())world.setBlock(entry.getKey(),entry.getValue(),2);
            player.getInventory().setItem(player.getInventory().getSelectedSlot(),oldHand);player.setPos(oldPosition);
            ArtifactPassives.refresh(player,List.of(),false);
        }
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
    void balanceMigration() {
        var ops=world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        for(var stat:ArtifactStats.catalog())for(boolean relative:List.of(false,true)){
            var current=ArtifactItems.create(6.2,0x42414C414E4345L+stat.id().hashCode());
            var others=ArtifactStats.catalog().stream().filter(other->!other.id().equals(stat.id())).limit(2).toList();
            CustomData.update(DataComponents.CUSTOM_DATA,current,root->{
                var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putInt("substats",2);tag.putDouble("value",31);
                tag.putString("stat_0",stat.id());tag.putBoolean("relative_0",relative);tag.putDouble("base_0",stat.rolledBase(6.2,relative)*1.8);
                for(int i=1;i<=2;i++){var other=others.get(i-1);tag.putString("stat_"+i,other.id());tag.putBoolean("relative_"+i,false);tag.putDouble("base_"+i,other.rolledBase(6.2,false)*.6);}
                root.put("gv2_passive_artifact",tag);
            });
            ArtifactItems.refresh(current);
            var expected=current.get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
            var legacy=current.copy();
            CustomData.update(DataComponents.CUSTOM_DATA,legacy,root->{
                var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.remove("balance_version");
                for(int i=0;i<=4;i++){
                    double scale=tag.getBooleanOr("relative_"+i,false)?5:ArtifactStats.flatScale(tag.getStringOr("stat_"+i,""));
                    tag.putDouble("base_"+i,tag.getDoubleOr("base_"+i,0)/scale);
                }
                root.put("gv2_passive_artifact",tag);
            });
            var decoded=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,legacy).getOrThrow()).getOrThrow();
            ArtifactItems.refresh(decoded);
            var actual=decoded.get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
            boolean sealed=actual.getIntOr("balance_version",0)==2;
            for(int i=0;i<=4;i++)sealed&=actual.getStringOr("stat_"+i,"").equals(expected.getStringOr("stat_"+i,""))
                    &&actual.getBooleanOr("relative_"+i,false)==expected.getBooleanOr("relative_"+i,false)
                    &&Math.abs(actual.getDoubleOr("base_"+i,0)-expected.getDoubleOr("base_"+i,0))<1e-10;
            require(sealed,"versioned balance migration preserves every sealed stat/mode and scales once: "+stat.id()+"/"+relative);
            require(actual.getLongOr("seed",0)==expected.getLongOr("seed",0)&&ArtifactItems.original(decoded)==6.2&&ArtifactItems.value(decoded)==31
                    &&ArtifactItems.level(decoded)==ArtifactItems.level(current)&&actual.getIntOr("substats",0)==2,"balance migration preserves seed/original/current value, level and initial substats: "+stat.id()+"/"+relative);
            var once=decoded.copy();ArtifactItems.refresh(decoded);ArtifactItems.bonuses(decoded);
            require(ItemStack.isSameItemSameComponents(once,decoded),"repeated balance refresh is idempotent: "+stat.id()+"/"+relative);
        }
        close(ArtifactStats.find("movement_speed").rolledBase(1,false),.002,"movement flat coefficient accounts for native 0.1 base after fivefold buff");
        close(ArtifactStats.find("gravity_reduction").rolledBase(1,false),.00096,"gravity flat coefficient retains conservative native-unit scale");
        close(ArtifactStats.find("max_health").rolledBase(1,true),.02,"all percent coefficients increase fivefold");
    }
    void bagMigrationDirty() {
        var storage=ArtifactBags.storage(player);
        var saved=storage.items().stream().map(ItemStack::copy).toList();
        int selected=storage.selected;boolean dirty=storage.isDirty();
        var legacy=ArtifactItems.create(9,0x4449525459424147L);
        CustomData.update(DataComponents.CUSTOM_DATA,legacy,root->{
            var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();
            tag.remove("balance_version");tag.putInt("substats",2);
            for(int i=3;i<=4;i++){tag.remove("stat_"+i);tag.remove("base_"+i);tag.remove("relative_"+i);}
            root.put("gv2_passive_artifact",tag);
        });
        try {
            require(ArtifactItems.isArtifact(legacy),"saved legacy bag artifact accepts missing future sealed stats");
            storage.inventory.clearContent();storage.inventory.setItem(0,legacy.copy());storage.projection=null;
            storage.setDirty(false);long revision=storage.revision;
            var contents=ArtifactBags.contents(player);
            require(storage.isDirty()&&storage.revision==revision+1,"actual bag migration marks clean SavedData dirty exactly once");
            var migrated=storage.inventory.getItem(0);
            var tag=migrated.get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
            require(tag.getIntOr("balance_version",0)==2&&ArtifactStats.find(tag.getStringOr("stat_4",""))!=null,
                    "bag migration saves balance version and sealed future substats");
            var ops=world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var encoded=ArtifactBags.Storage.CODEC.encodeStart(ops,storage).getOrThrow();
            var decoded=ArtifactBags.Storage.CODEC.parse(ops,encoded).getOrThrow();
            require(ItemStack.isSameItemSameComponents(migrated,decoded.inventory.getItem(0)),"native SavedData codec roundtrip retains migrated bag components");
            storage.setDirty(false);revision=storage.revision;
            require(ArtifactBags.contents(player)==contents&&!storage.isDirty()&&storage.revision==revision,
                    "cached main-thread projection leaves clean SavedData and revision unchanged");
            require(!storage.refreshArtifacts()&&!storage.isDirty()&&storage.revision==revision,
                    "repeated migration scan is idempotent and never always-dirties storage");
            storage.inventory.clearContent();storage.projection=null;ArtifactBags.contents(player);storage.setDirty(false);
            var bag=new ItemStack(Content.ARTIFACT_BAG);
            ArtifactBags.interact(player,bag,()->{
                bag.set(DataComponents.BUNDLE_CONTENTS,new net.minecraft.world.item.component.BundleContents(
                        List.of(ItemStackTemplate.fromStack(legacy))));return true;
            });
            var inserted=storage.inventory.getItem(0);
            require(storage.isDirty()&&inserted.get(DataComponents.CUSTOM_DATA).copyTag()
                    .getCompoundOrEmpty("gv2_passive_artifact").getIntOr("balance_version",0)==2,
                    "native bag transaction migrates inserted legacy artifact before caching projection");
            var projected=ArtifactBags.contents(player).itemCopies().findFirst().orElseThrow();
            require(ItemStack.isSameItemSameComponents(inserted,projected)&&bag.get(DataComponents.BUNDLE_CONTENTS).isEmpty(),
                    "inserted migration publishes matching immutable snapshot and strips physical bag contents");
            metrics.put("bag_migration_dirty",Map.of("native_codec_roundtrip",true,"changed_only_dirty",true,
                    "cached_reads_unchanged",true,"legacy_insert_snapshot_matches",true));
        } finally {
            storage.inventory.clearContent();for(int i=0;i<saved.size();i++)storage.inventory.setItem(i,saved.get(i));
            storage.selected=selected;storage.projection=null;storage.setDirty(dirty);
        }
    }
    void retiredStats() throws Exception {
        var retired=Set.of("flying_speed","max_absorption","vein_radius","frost_walker","armor_breach","mace_density","quick_charge","fishing_luck","lure","loyalty","riptide_strength","channeling","silk_touch","wind_burst","ranged_fire");
        require(ArtifactStats.catalog().stream().noneMatch(stat->retired.contains(stat.id())),"all fifteen removed stats, including Frost Walker, are absent from roll catalogue");
        for(var id:retired)require(!ArtifactStats.active(id)&&!ArtifactStats.active(id+"%")&&ArtifactStats.find(id)!=null&&ArtifactStats.find(id+"%")!=null,"retired stat stays decodable but inactive in both modes: "+id);
        for(int seed=0;seed<64;seed++){
            var fresh=ArtifactItems.create(4,930000+seed);
            var tag=fresh.get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty("gv2_passive_artifact");
            boolean clean=true;for(int index=0;index<=4;index++)clean&=!retired.contains(tag.getStringOr("stat_"+index,""));
            require(clean,"fresh and sealed future rolls exclude all fifteen removed stats: "+seed);
        }
        var ops=world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        for(var id:retired){
            var legacy=ArtifactItems.create(4,940000+id.hashCode());
            CustomData.update(DataComponents.CUSTOM_DATA,legacy,root->{
                var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putInt("substats",2);
                tag.putString("stat_0",id);tag.putDouble("base_0",1000);tag.putBoolean("relative_0",false);
                tag.putString("stat_1","max_health");tag.putDouble("base_1",0);tag.putBoolean("relative_1",false);
                tag.putString("stat_2","protection");tag.putDouble("base_2",0);tag.putBoolean("relative_2",false);
                root.put("gv2_passive_artifact",tag);
            });
            var decoded=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,legacy).getOrThrow()).getOrThrow();
            require(ArtifactItems.isArtifact(decoded)&&decoded.get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty("gv2_passive_artifact").getStringOr("stat_0","").equals(id),"native item codec accepts legacy removed stat before migration: "+id);
            var duplicate=decoded.copy();
            var bonuses=ArtifactItems.bonuses(decoded);
            require(bonuses.keySet().stream().noneMatch(key->retired.contains(ArtifactStats.canonical(key))),"legacy removed stat cannot survive in effective bonuses: "+id);
            require(ArtifactItems.bonuses(duplicate).equals(bonuses),"legacy removed stat migrates deterministically: "+id);
            ArtifactItems.refresh(decoded);
            int labels=0;
            for(var row:decoded.get(DataComponents.LORE).lines())if(row.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr
                    &&tr.getKey().equals("artifact.stat_line")) {
                labels++;
                require(!statName(row).isEmpty()&&ArtifactStats.active(statName(row).substring("artifact.stat.".length())),
                        "legacy tooltip uses only active translated stat names: "+id);
            }
            require(labels>=3,"legacy artifact still displays its main and substats after removed-name cleanup: "+id);
            try{
                ArtifactPassives.refresh(player,List.of(decoded),true);
                for(var removed:retired)require(ArtifactPassives.value(player,removed)==0&&ArtifactPassives.value(player,removed+"%")==0,"legacy removed stat never reaches applied effect API: "+id+"/"+removed);
            }finally{ArtifactPassives.refresh(player,List.of(),false);}
        }
        for(var language:List.of("en_us","ru_ru")){
            var expected=new TreeSet<String>();for(var stat:ArtifactStats.catalog())expected.add(stat.key());
            var actual=new TreeSet<String>();
            try(var stream=PassiveArtifactProbe.class.getClassLoader().getResourceAsStream("assets/govnoshevanie2/lang/"+language+".json")){
                require(stream!=null,"stat translation resource is packaged: "+language);
                try(var reader=new java.io.BufferedReader(new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8))){
                    for(var key:com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().keySet())if(key.startsWith("artifact.stat."))actual.add(key);
                }
            }
            require(actual.equals(expected),"stat translations contain exactly the active catalogue, without retired names: "+language);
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
        int permanentAttributeRolls=0,temporaryAttributeRolls=0;
        var observedPlayerAttributes=new TreeSet<String>();
        // Build native registry definitions without creating or loading a Nexus world.
        var profile = NexusProfile.create(9140, 0x4152544946414354L, 9140, 0);
        var compiled = NexusCompiler.compile(server, profile, null);
        var registry = compiled.access().lookupOrThrow(Registries.ENCHANTMENT);
        var generated = registry.listElements().filter(holder -> holder.key().identifier().getPath().startsWith("nexus/")).toList();
        require(!generated.isEmpty(), "runtime sample includes generated enchantment pool");
        Item[] carriers = {Items.DIAMOND_SWORD, Items.IRON_CHESTPLATE, Items.BOW, Items.ENCHANTED_BOOK, Items.AMETHYST_SHARD, Items.POTION};
        metrics.put("sampling_scope", "2304 paired creation attempts per depth from deterministic heterogeneous six-carrier fixture, alternating generated enchantments; not server loot-type/chest/mob weights. Ordinary exhaustion is counted separately; native recipe assembles only groups of nine actual marked relics, so crafted samples are conditional on accepted ingredients.");
        metrics.put("generated_enchantment_pool", generated.size());
        metrics.put("native_fixture_profile", profile.json());
        for (int depth : new int[]{1, 10}) {
            var random = new SplittableRandom(0xB145EEDL); var values = new ArrayList<Double>();
            var summedQualities = new ArrayList<Double>(); var group = new ArrayList<ItemStack>(); var recipe = new ArtifactRecipe();
            int rolls = 2304,accepted=0,fallback=0;boolean ordinaryRejected=false;double pending = 0, sampledTotal = 0;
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
                require(!rolled.isEmpty()&&rolled.getCount()==1,"quality sampling retains one native item per creation attempt");
                if(!NexusArtifacts.isArtifact(rolled)){
                    fallback++;
                    require(!rolled.has(Content.NEXUS_ABILITY),"ordinary quality-sample exhaustion retains no generated ability");
                    if(!ordinaryRejected){
                        var ordinaryInput=CraftingInput.of(3,3,java.util.Collections.nCopies(9,rolled));
                        require(!recipe.matches(ordinaryInput,world)&&recipe.assemble(ordinaryInput).isEmpty(),"nine ordinary exhausted carriers never become a fabricated zero-value artifact sample");ordinaryRejected=true;
                    }
                    continue;
                }
                accepted++;
                var modifiers=rolled.get(DataComponents.ATTRIBUTE_MODIFIERS);
                if(modifiers!=null)for(var entry:modifiers.modifiers()) {
                    if(ArtifactPassives.isBagAttribute(entry.attribute()))throw new AssertionError("bag-only attribute generated on a standalone relic");
                    if(entry.attribute().equals(Attributes.FLYING_SPEED)||entry.attribute().equals(Attributes.MAX_ABSORPTION))
                        throw new AssertionError("ineffective survival-player bonus generated on a relic: "+entry.attribute());
                    if(entry.modifier().id().getNamespace().equals(Govnoshevanie2.ID)&&entry.modifier().id().getPath().startsWith("artifact/")) {
                        permanentAttributeRolls++;observedPlayerAttributes.add(entry.attribute().unwrapKey().orElseThrow().identifier().toString());
                    }
                }
                var ability=rolled.get(Content.NEXUS_ABILITY);
                if(ability!=null)for(var effect:ability.effects()){
                    var id=effect.action().registryId();
                    if(Set.of(NexusAbility.Kind.ATTRIBUTE,NexusAbility.Kind.ATTR_ADD,NexusAbility.Kind.ATTR_MULTIPLY_TOTAL).contains(effect.action().kind()))temporaryAttributeRolls++;
                    boolean rangedPower=id!=null&&id.equals(Govnoshevanie2.id("artifact_bow_power"))
                            &&effect.action().kind()==NexusAbility.Kind.ATTR_ADD
                            &&(rolled.getItem() instanceof net.minecraft.world.item.BowItem||rolled.getItem() instanceof net.minecraft.world.item.CrossbowItem);
                    // This explicitly supported temporary rating also works independently
                    // of a bag; other artifact-only ratings remain outside the relic draw.
                    if(id!=null&&id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("artifact_")&&!rangedPower)
                        throw new AssertionError("bag-only attribute generated in a standalone relic ability");
                    if(id!=null&&id.getNamespace().equals("minecraft")&&Set.of("flying_speed","max_absorption").contains(id.getPath()))
                        throw new AssertionError("ineffective survival-player bonus generated in a relic ability: "+id);
                }
                double quality = NexusArtifacts.effectiveQuality(rolled);
                if (!Double.isFinite(quality) || quality < 0) throw new AssertionError("invalid rolled quality");
                pending += ArtifactProgression.displayedQuality(quality);
                group.add(rolled);
                if (group.size()==9) {
                    var input=CraftingInput.of(3,3,List.copyOf(group));
                    require(recipe.matches(input,world),"quality sample native recipe matches exactly nine marked accepted relics");
                    var crafted=recipe.assemble(input);
                    require(!crafted.isEmpty()&&crafted.getCount()==1&&ArtifactItems.isArtifact(crafted),"quality sample native assembly creates one valid nonempty artifact");
                    summedQualities.add(pending);
                    double craftedValue=ArtifactItems.value(crafted);
                    require(Double.isFinite(craftedValue)&&craftedValue>=pending-1e-8,"quality sample artifact value covers actual nine ingredients' displayed qualities");
                    values.add(craftedValue);
                    group.clear(); pending = 0;
                }
            }
            require(accepted>0&&accepted+fallback==rolls&&!values.isEmpty()&&values.size()==accepted/9&&group.size()==accepted%9,"quality sample coverage counts actual accepted relics, ordinary fallbacks and incomplete remainder separately");
            Collections.sort(values); Collections.sort(summedQualities); var summary = new LinkedHashMap<String,Object>();
            summary.put("sampled_quality_mean", sampledTotal / rolls);
            summary.put("creation_attempts",rolls);summary.put("relic_rolls",accepted);summary.put("accepted_relics",accepted);summary.put("ordinary_fallbacks",fallback);summary.put("unassembled_relics",group.size());summary.put("complete_artifacts", values.size());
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
        require(true, "2304 paired production creation attempts per depth; ordinary fallbacks excluded and only complete groups of nine marked relics exported as valid native artifact-value samples");
        metrics.put("ineffective_player_attributes_excluded",List.of("minecraft:flying_speed","minecraft:max_absorption"));
        metrics.put("checked_player_attribute_bonuses",Map.of("permanent",permanentAttributeRolls,"temporary",temporaryAttributeRolls));
        metrics.put("observed_native_player_attribute_pool",observedPlayerAttributes);
        require(permanentAttributeRolls>0&&temporaryAttributeRolls>0,"4608 actual production relics exercise both attribute paths and exclude flight-AI speed and absorption cap");
    }
    static double percentile(List<Double> values, double fraction) { return values.get(Math.min(values.size() - 1, (int)Math.ceil(values.size() * fraction) - 1)); }
}
