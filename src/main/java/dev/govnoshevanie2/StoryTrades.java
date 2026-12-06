package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.crafting.Recipe;

import java.util.Optional;
import java.util.List;

/** Adds durable, per-villager story offers when a player opens their trade screen. */
public final class StoryTrades {
    private static final int MAX_USES = Integer.MAX_VALUE;

    private StoryTrades() {}

    public static void prepare(Villager villager, Player player) {
        if (!(villager.level() instanceof ServerLevel level)) return;
        if (LostEngineer.isEngineer(villager)) {
            LostEngineer.reconcileOffers(villager, level);
            return;
        }
        Holder<VillagerProfession> profession = villager.getVillagerData().profession();
        MerchantOffers offers = villager.getOffers();
        normalizeExistingBookOffers(offers);

        if (profession.is(VillagerProfession.ARMORER)
                || profession.is(VillagerProfession.TOOLSMITH)
                || profession.is(VillagerProfession.WEAPONSMITH)) {
            addKnowledgeBooksUnlessPresent(offers, level);
            if (!hasResult(offers, Content.MAGNETIC_GENERATOR_INSTRUCTION)
                    && !hasResult(offers, Content.STORM_SAFETY_INSTRUCTION)) {
                Item instructionItem = level.getRandom().nextBoolean()
                        ? Content.MAGNETIC_GENERATOR_INSTRUCTION
                        : Content.STORM_SAFETY_INSTRUCTION;
                ItemStack instruction = StoryMaps.instruction(level, instructionItem);
                if (!instruction.isEmpty()) offers.add(offer(new ItemCost(Items.COPPER_INGOT), instruction));
            }
            if (villager.getVillagerData().level() >= 5 && !hasResult(offers, Content.EXPLOSION_GENERATOR_INSTRUCTION)) {
                ItemStack instruction = StoryMaps.instruction(level, Content.EXPLOSION_GENERATOR_INSTRUCTION);
                if (!instruction.isEmpty()) offers.add(offer(new ItemCost(Items.COPPER_INGOT), instruction));
            }
            return;
        }

        if (profession.is(VillagerProfession.LIBRARIAN)) {
            if (hasInventoryItem(player, Content.TRANSFORMING_LENS)
                    || hasInventoryItem(player, Content.REACTING_SPYGLASS)) {
                addUnlessPresent(offers, Content.LIBRARIAN_JOURNAL,
                        offer(new ItemCost(Content.ALCHEMIST_JOURNAL), new ItemStack(Content.LIBRARIAN_JOURNAL)));
            }
            if (hasInventoryItem(player, Content.PLATINUM_DEPOSITS_MAP)) {
                addUnlessPresent(offers, Content.LIBRARIAN_JOURNAL_II,
                        offer(new ItemCost(Content.LIBRARIAN_JOURNAL), new ItemStack(Content.LIBRARIAN_JOURNAL_II)));
            }
            return;
        }

        if (profession.is(VillagerProfession.CARTOGRAPHER) && villager.getVillagerData().level() >= 5) {
            addUnlessPresent(offers, Content.CARTOGRAPHER_BAG,
                    offer(new ItemCost(Items.EMERALD, 16), new ItemStack(Content.CARTOGRAPHER_BAG)));
        }
        if (profession.is(VillagerProfession.CARTOGRAPHER)
                && hasInventoryItem(player, Content.LIBRARIAN_JOURNAL)
                && !hasResult(offers, Content.PLATINUM_DEPOSITS_MAP)) {
            Optional<ItemStack> map = StoryMaps.platinum(level, villager.blockPosition());
            map.ifPresent(stack -> offers.add(offer(new ItemCost(Content.LIBRARIAN_JOURNAL),
                    Optional.of(new ItemCost(Items.EMERALD, 16)), stack)));
        }
    }

    /** Called only from AbstractVillager.notifyTrade, after vanilla accepts the purchase. */
    public static void traded(AbstractVillager villager, MerchantOffer offer) {
        Player player = villager.getTradingPlayer();
        if (!(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) return;
        Item result = offer.getResult().getItem();
        if (result == Content.LIBRARIAN_JOURNAL) {
            serverPlayer.sendSystemMessage(Component.translatable("story.govnoshevanie2.librarian.reply"));
        } else if (result == Content.PLATINUM_DEPOSITS_MAP) {
            serverPlayer.sendSystemMessage(Component.translatable("story.govnoshevanie2.cartographer.reply"));
            ItemStack returnedJournal = new ItemStack(Content.LIBRARIAN_JOURNAL);
            if (!serverPlayer.getInventory().add(returnedJournal)) serverPlayer.drop(returnedJournal, false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
    }

    /** Vanilla applies reputation adjustments to every offer immediately before opening the menu. */
    public static void resetStoryPrices(Villager villager) {
        if (LostEngineer.isEngineer(villager)) {
            for (MerchantOffer offer : villager.getOffers()) {
                offer.setSpecialPriceDiff(0);
                dev.govnoshevanie2.mixin.StoryOfferFactory access = (dev.govnoshevanie2.mixin.StoryOfferFactory) (Object) offer;
                access.gv2$setPriceMultiplier(0);
            }
            return;
        }
        for (MerchantOffer offer : villager.getOffers()) {
            Item result = offer.getResult().getItem();
            if (result == Content.MAGNETIC_GENERATOR_INSTRUCTION
                    || result == Content.STORM_SAFETY_INSTRUCTION
                    || result == Content.EXPLOSION_GENERATOR_INSTRUCTION
                    || isStoryKnowledgeBook(offer.getResult())
                    || result == Content.LIBRARIAN_JOURNAL
                    || result == Content.LIBRARIAN_JOURNAL_II
                    || result == Content.PLATINUM_DEPOSITS_MAP) {
                offer.setSpecialPriceDiff(0);
            }
        }
    }

    private static MerchantOffer offer(ItemCost first, ItemStack result) {
        return offer(first, Optional.empty(), result);
    }

    private static MerchantOffer offer(ItemCost first, Optional<ItemCost> second, ItemStack result) {
        return dev.govnoshevanie2.mixin.StoryOfferFactory.govnoshevanie2$offer(
                first, second, result, 0, MAX_USES, false, 0, 0, 0, 0);
    }

    private static void addKnowledgeBooksUnlessPresent(MerchantOffers offers, ServerLevel level) {
        var remaining = new java.util.ArrayList<>(StoryRecipeMigration.BOOK_RECIPES);
        int existing = 0;
        for (var offer : offers) if (isStoryKnowledgeBook(offer.getResult())) {
            existing++;
            var recipes = offer.getResult().get(DataComponents.RECIPES);
            remaining.removeIf(name -> StoryRecipeMigration.bookRecipes(name).stream().anyMatch(recipes::contains));
        }
        while (existing < 3 && !remaining.isEmpty()) {
            addKnowledgeBook(offers, level, remaining.remove(level.getRandom().nextInt(remaining.size())));
            existing++;
        }
    }

    private static void addKnowledgeBook(MerchantOffers offers, ServerLevel level, String name) {
        ItemStack book = knowledgeBook(name);
        offers.add(offer(new ItemCost(Items.COPPER_INGOT, level.getRandom().nextInt(2, 17)), book));
    }

    static ItemStack knowledgeBook(String name) {
        ItemStack book = new ItemStack(Items.KNOWLEDGE_BOOK);
        book.set(DataComponents.RECIPES, StoryRecipeMigration.bookRecipes(name));
        book.set(DataComponents.CUSTOM_NAME, knowledgeBookName(name));
        book.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(Content.description(
                "item.govnoshevanie2.knowledge_book.description"))));
        return book;
    }

    /** Normalize shipped knowledge-book titles when rendered or when persisted offers are revisited. */
    static void normalizeKnowledgeBookName(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.KNOWLEDGE_BOOK)) return;
        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        if (customName == null || !(customName.getContents() instanceof TranslatableContents translated)
                || !isLegacyKnowledgeBookTitle(translated.getKey())) return;
        List<ResourceKey<Recipe<?>>> recipes = stack.get(DataComponents.RECIPES);
        if (recipes == null) return;
        for (String name : StoryRecipeMigration.BOOK_RECIPES) {
            if (StoryRecipeMigration.bookRecipes(name).stream().anyMatch(recipes::contains)) {
                stack.set(DataComponents.CUSTOM_NAME, knowledgeBookName(name));
                return;
            }
        }
    }

    static void normalizeExistingBookOffers(MerchantOffers offers) {
        for (MerchantOffer offer : offers) normalizeKnowledgeBookName(offer.getResult());
    }

    private static boolean isLegacyKnowledgeBookTitle(String key) {
        return StoryRecipeMigration.BOOK_RECIPES.stream()
                .anyMatch(name -> key.equals("item.govnoshevanie2." + name + "_knowledge_book"));
    }

    private static Component knowledgeBookName(String name) {
        String targetNamePrefix = name.equals("voltmeter") ? "item" : "block";
        return Component.translatable(targetNamePrefix + ".govnoshevanie2." + name)
                .withStyle(style -> style.withColor(ChatFormatting.WHITE).withItalic(false));
    }

    private static boolean isStoryKnowledgeBook(ItemStack stack) {
        if (!stack.is(Items.KNOWLEDGE_BOOK)) return false;
        List<ResourceKey<Recipe<?>>> recipes = stack.get(DataComponents.RECIPES);
        return recipes != null && recipes.stream().anyMatch(StoryRecipeMigration::isBookGated);
    }

    private static void addUnlessPresent(MerchantOffers offers, Item resultItem, MerchantOffer offer) {
        if (!hasResult(offers, resultItem)) offers.add(offer);
    }

    private static boolean hasResult(MerchantOffers offers, Item item) {
        return offers.stream().anyMatch(offer -> offer.getResult().is(item));
    }

    private static boolean hasInventoryItem(Player player, Item item) {
        return player.getInventory().contains(stack -> stack.is(item));
    }
}
