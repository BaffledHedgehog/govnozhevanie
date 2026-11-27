package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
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

import java.util.Optional;

/** Adds durable, per-villager story offers when a player opens their trade screen. */
public final class StoryTrades {
    private static final int MAX_USES = Integer.MAX_VALUE;

    private StoryTrades() {}

    public static void prepare(Villager villager, Player player) {
        if (!(villager.level() instanceof ServerLevel level)) return;
        Holder<VillagerProfession> profession = villager.getVillagerData().profession();
        MerchantOffers offers = villager.getOffers();

        if (profession.is(VillagerProfession.ARMORER)
                || profession.is(VillagerProfession.TOOLSMITH)
                || profession.is(VillagerProfession.WEAPONSMITH)) {
            if (!hasResult(offers, Content.MAGNETIC_GENERATOR_INSTRUCTION)
                    && !hasResult(offers, Content.STORM_SAFETY_INSTRUCTION)) {
                Item instructionItem = level.getRandom().nextBoolean()
                        ? Content.MAGNETIC_GENERATOR_INSTRUCTION
                        : Content.STORM_SAFETY_INSTRUCTION;
                ItemStack instruction = StoryMaps.instruction(level, instructionItem);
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
        for (MerchantOffer offer : villager.getOffers()) {
            Item result = offer.getResult().getItem();
            if (result == Content.MAGNETIC_GENERATOR_INSTRUCTION
                    || result == Content.STORM_SAFETY_INSTRUCTION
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
