package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.loot.LootTable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Dev-only server integration probe for story books, maps, trades, loot, and native registry diagnostics. */
public final class StoryServerProbe implements ModInitializer {
    private static final BlockPos SEARCH_ORIGIN = new BlockPos(-600, 250, 480);

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            String result;
            try {
                ServerLevel level = server.overworld();
                GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes(
                        "Govnoshevanie2StoryProbe".getBytes(StandardCharsets.UTF_8)), "GV2StoryProbe");
                var player = FakePlayer.get(level, profile);

                // Native server identity diagnostic used alongside a vanilla-client lodestone check.
                var lodestone = Blocks.LODESTONE.defaultBlockState();
                require(!eu.pb4.polymer.rsm.api.RegistrySyncUtils.isServerEntry(BuiltInRegistries.ITEM, Items.ENDER_PEARL),
                        "vanilla pearl must keep its vanilla registry entry");
                for (var entry : BuiltInRegistries.BLOCK.entrySet()) {
                    if (entry.getKey().identifier().getNamespace().equals("minecraft")
                            && eu.pb4.polymer.rsm.api.RegistrySyncUtils.isServerEntry(BuiltInRegistries.BLOCK, entry.getValue())) {
                        System.out.println("GV2_HIDDEN_VANILLA_BLOCK " + entry.getKey().identifier());
                    }
                }
                System.out.println("GV2_LODESTONE_DIAG native_state_id=" + Block.getId(lodestone)
                        + " block_key=" + BuiltInRegistries.BLOCK.getKey(Blocks.LODESTONE)
                        + " state=" + lodestone);

                checkBooks();
                ItemStack magnetic = StoryMaps.instruction(level, Content.MAGNETIC_GENERATOR_INSTRUCTION);
                ItemStack magneticAgain = StoryMaps.instruction(level, Content.MAGNETIC_GENERATOR_INSTRUCTION);
                checkInstruction(level, player, magnetic, magneticAgain, Content.MAGNETIC_GENERATOR_INSTRUCTION);
                ItemStack storm = StoryMaps.instruction(level, Content.STORM_SAFETY_INSTRUCTION);
                checkInstruction(level, player, storm, storm, Content.STORM_SAFETY_INSTRUCTION);

                var toolsmith = villager(level, VillagerProfession.TOOLSMITH);
                StoryTrades.prepare(toolsmith, player);
                StoryTrades.prepare(toolsmith, player);
                long instructionOffers = toolsmith.getOffers().stream()
                        .filter(offer -> offer.getResult().is(Content.MAGNETIC_GENERATOR_INSTRUCTION)
                                || offer.getResult().is(Content.STORM_SAFETY_INSTRUCTION)).count();
                require(instructionOffers == 1, "toolsmith instruction offer was not stable across repeat prepare");
                var instructionOffer = toolsmith.getOffers().stream()
                        .filter(offer -> offer.getResult().is(Content.MAGNETIC_GENERATOR_INSTRUCTION)
                                || offer.getResult().is(Content.STORM_SAFETY_INSTRUCTION)).findFirst().orElseThrow();
                require(instructionOffer.getCostA().is(Items.COPPER_INGOT)
                                && instructionOffer.getResult().get(DataComponents.MAP_ID) != null,
                        "toolsmith offer did not use copper and a mapped instruction");

                ItemStack platinum = StoryMaps.platinum(level, SEARCH_ORIGIN)
                        .orElseThrow(() -> new AssertionError("bounded platinum biome search found no target"));
                checkPlatinumMap(level, player, platinum);

                var librarian = villager(level, VillagerProfession.LIBRARIAN);
                player.getInventory().add(new ItemStack(Content.TRANSFORMING_LENS));
                StoryTrades.prepare(librarian, player);
                require(hasResult(librarian, Content.LIBRARIAN_JOURNAL), "lens did not unlock librarian journal");
                player.getInventory().add(new ItemStack(Content.LIBRARIAN_JOURNAL));
                StoryTrades.prepare(librarian, player);
                require(!hasResult(librarian, Content.LIBRARIAN_JOURNAL_II), "journal II unlocked without platinum map");
                player.getInventory().add(platinum.copy());
                StoryTrades.prepare(librarian, player);
                require(hasResult(librarian, Content.LIBRARIAN_JOURNAL_II), "platinum map did not unlock librarian II");

                var cartographer = villager(level, VillagerProfession.CARTOGRAPHER);
                StoryTrades.prepare(cartographer, player);
                var mapOffer = cartographer.getOffers().stream()
                        .filter(offer -> offer.getResult().is(Content.PLATINUM_DEPOSITS_MAP)).findFirst()
                        .orElseThrow(() -> new AssertionError("cartographer did not offer platinum map"));
                player.getInventory().removeItem(player.getInventory().findSlotMatchingItem(
                        new ItemStack(Content.LIBRARIAN_JOURNAL)), 1);
                cartographer.setTradingPlayer(player);
                StoryTrades.traded(cartographer, mapOffer);
                require(player.getInventory().contains(stack -> stack.is(Content.LIBRARIAN_JOURNAL)),
                        "successful platinum map trade did not return the journal");

                checkLoot(level, profile);
                result = "{\"status\":\"PASS\",\"books\":true,\"instruction_maps\":2,"
                        + "\"toolsmith_offer\":true,\"platinum_map\":true,\"librarian_progression\":true,"
                        + "\"map_trade_journal_return\":true,\"loot_history\":true}";
            } catch (Throwable failure) {
                failure.printStackTrace();
                result = "{\"status\":\"FAIL\",\"error\":\"" + json(failure.toString()) + "\"}";
            }
            System.out.println("GV2_STORY_SERVER_PROBE " + result);
            try {
                Files.writeString(Path.of("../.tools/story-server-result.json"), result);
            } catch (Exception failure) {
                failure.printStackTrace();
            }
        }));
    }

    private static void checkBooks() {
        for (Item item : new Item[]{Content.ALCHEMIST_JOURNAL, Content.LIBRARIAN_JOURNAL,
                Content.LIBRARIAN_JOURNAL_II}) {
            WrittenBookContent content = item.getDefaultInstance().get(DataComponents.WRITTEN_BOOK_CONTENT);
            require(content != null && content.resolved() && !content.pages().isEmpty(),
                    "written book is unresolved or empty: " + item);
            require(content.pages().get(0).raw().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents,
                    "book page is not a translatable component: " + item);
        }
        WrittenBookContent alchemist = Content.ALCHEMIST_JOURNAL.getDefaultInstance()
                .get(DataComponents.WRITTEN_BOOK_CONTENT);
        require(alchemist.pages().size() >= 5 && alchemist.pages().get(4).raw().getStyle().getColor() != null,
                "alchemist clue page or colored hint missing");
    }

    private static void checkInstruction(ServerLevel level, net.minecraft.server.level.ServerPlayer player,
                                         ItemStack first, ItemStack second, Item item) {
        require(first.is(item) && second.is(item), "story instruction item missing");
        MapId firstId = first.get(DataComponents.MAP_ID);
        MapId secondId = second.get(DataComponents.MAP_ID);
        require(firstId != null && firstId.equals(secondId), "instruction map ID was not reused");
        MapItemSavedData data = level.getMapData(firstId);
        require(data != null && data.locked && data.colors.length == 128 * 128,
                "instruction map data is missing, unlocked, or not 128x128");
        require(java.util.Arrays.stream(toInts(data.colors)).anyMatch(color -> color != 0),
                "instruction map image is blank");
        require(item instanceof MapItem, "story map item does not inherit vanilla MapItem behavior");
        ((MapItem) item).inventoryTick(first, level, player, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        StoryMapItem mapItem = (StoryMapItem) item;
        var context = ((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider) player.connection)
                .getPacketContext();
        ItemStack clientStack = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(
                first, context, level.registryAccess());
        require(mapItem.getPolymerItem(first, context) == Items.FILLED_MAP
                        && clientStack.is(Items.FILLED_MAP) && firstId.equals(clientStack.get(DataComponents.MAP_ID))
                        && mapItem.getPolymerItemModel(first, context, level.registryAccess())
                        .equals(net.minecraft.resources.Identifier.withDefaultNamespace("filled_map")),
                "story map Polymer fallback/model or MAP_ID preservation is incorrect");
    }

    private static void checkPlatinumMap(ServerLevel level, net.minecraft.server.level.ServerPlayer player,
                                         ItemStack stack) {
        require(stack.is(Content.PLATINUM_DEPOSITS_MAP), "platinum map did not return its custom item");
        MapId id = stack.get(DataComponents.MAP_ID);
        require(id != null && stack.get(DataComponents.MAP_DECORATIONS) != null,
                "platinum map lost its native ID or target marker component");
        MapDecorations decorations = stack.get(DataComponents.MAP_DECORATIONS);
        require(!decorations.decorations().isEmpty(), "platinum map has no target marker");
        var context = ((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider) player.connection)
                .getPacketContext();
        ItemStack clientStack = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(
                stack, context, level.registryAccess());
        require(clientStack.is(Items.FILLED_MAP) && id.equals(clientStack.get(DataComponents.MAP_ID))
                        && clientStack.get(DataComponents.MAP_DECORATIONS) != null
                        && !clientStack.get(DataComponents.MAP_DECORATIONS).decorations().isEmpty(),
                "Polymer conversion lost the native map ID or target decorations");
        MapItemSavedData data = level.getMapData(id);
        require(data != null && data.colors.length == 128 * 128, "platinum preview map data missing");
        var found = level.findClosestBiome3d(holder -> holder.is(net.minecraft.tags.TagKey.create(Registries.BIOME,
                        Govnoshevanie2.id("has_serenotenous_ore"))), SEARCH_ORIGIN, 6_400, 32, 64);
        require(found != null && Math.abs(data.centerX - found.getFirst().getX()) <= 256
                        && Math.abs(data.centerZ - found.getFirst().getZ()) <= 256,
                "platinum map was not centered on the nearest tagged biome");
    }

    private static void checkLoot(ServerLevel level, GameProfile profile) {
        var player = FakePlayer.get(level, new GameProfile(UUID.nameUUIDFromBytes(
                (profile.name() + "Loot").getBytes(StandardCharsets.UTF_8)), "GV2StoryLootProbe"));
        require(!StoryLoot.hasFound(player), "loot probe player unexpectedly starts with found history");
        var lootKey = ResourceKey.create(Registries.LOOT_TABLE,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", "chests/village/village_plains_house"));
        var first = new ChestBlockEntity(new BlockPos(-600, 250, 480), Blocks.CHEST.defaultBlockState());
        first.setLevel(level);
        first.setLootTable(lootKey, 7L);
        first.unpackLootTable(player);
        require(hasItem(first, Content.ALCHEMIST_JOURNAL), "first village chest did not guarantee the journal");
        StoryLoot.inventoryItem(player, new ItemStack(Content.ALCHEMIST_JOURNAL));
        require(StoryLoot.hasFound(player), "journal pickup did not persist found history");
        player.getInventory().add(new ItemStack(Content.ALCHEMIST_JOURNAL));
        var second = new ChestBlockEntity(new BlockPos(-599, 250, 480), Blocks.CHEST.defaultBlockState());
        second.setLevel(level);
        second.setLootTable(lootKey, 9L);
        second.unpackLootTable(player);
        require(!hasItem(second, Content.ALCHEMIST_JOURNAL), "journal was duplicated while already owned");
    }

    private static Villager villager(ServerLevel level, ResourceKey<VillagerProfession> profession) {
        Villager villager = new Villager(EntityTypes.VILLAGER, level);
        villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(), profession));
        villager.setPos(SEARCH_ORIGIN.getX(), SEARCH_ORIGIN.getY(), SEARCH_ORIGIN.getZ());
        return villager;
    }

    private static boolean hasResult(Villager villager, Item item) {
        return villager.getOffers().stream().anyMatch(offer -> offer.getResult().is(item));
    }

    private static boolean hasItem(ChestBlockEntity chest, Item item) {
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            if (chest.getItem(slot).is(item)) return true;
        }
        return false;
    }

    private static int[] toInts(byte[] bytes) {
        int[] result = new int[bytes.length];
        for (int i = 0; i < bytes.length; i++) result[i] = bytes[i] & 0xff;
        return result;
    }

    private static String json(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
