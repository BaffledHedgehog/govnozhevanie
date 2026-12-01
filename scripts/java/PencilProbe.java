package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapPostProcessing;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.saveddata.maps.MapBanner;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native recipe, interaction, map packet and two-process persistence checks. */
public final class PencilProbe implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.pencilWork"));
    private final List<String> checks = new ArrayList<>();
    private boolean done;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> ServerTickEvents.END_SERVER_TICK.register(ticking -> {
            if (ticking != server || done || ++ticks < 40) return;
            done = true;
            String error = null;
            try {
                Files.createDirectories(WORK);
                if (Boolean.getBoolean("gv2.pencilRestart")) restart(server); else first(server);
            } catch (Throwable failure) {
                error = failure.toString();
                failure.printStackTrace();
            } finally {
                try {
                    var report = new java.util.LinkedHashMap<String, Object>();
                    report.put("status", error == null ? "PASS" : "FAIL");
                    report.put("checks", checks);
                    report.put("error", error);
                    String file = Boolean.getBoolean("gv2.pencilRestart") ? "phase2.json" : "phase1.json";
                    Files.writeString(WORK.resolve(file), new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
                } catch (Exception outputError) { outputError.printStackTrace(); }
                server.halt(false);
            }
        }));
    }

    private void first(MinecraftServer server) throws Exception {
        ServerLevel level = server.overworld();
        var profile = new GameProfile(UUID.randomUUID(), "GV2Pencils");
        ServerPlayer actor = ProbeActors.create(level, profile);
        actor.setGameMode(GameType.SURVIVAL);
        ServerPlayer tracker = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        tracker.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(tracker);
        tracker.initInventoryMenu();
        tracker.setGameMode(GameType.SURVIVAL);
        for (DyeColor color : DyeColor.values()) {
            var id = ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(color.getName() + "_pencil"));
            var recipeHolder = level.recipeAccess().byKey(id).orElseThrow();
            var recipe = (CraftingRecipe) recipeHolder.value();
            var dye = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(color.getName() + "_dye"));
            var input = CraftingInput.of(2, 1, List.of(new ItemStack(dye), new ItemStack(Items.CALCITE)));
            require(recipe.matches(input, level) && recipe.assemble(input).is(Content.PENCILS.get(color)), "recipe " + color);
            var advancement = server.getAdvancements().get(Govnoshevanie2.id("recipes/" + color.getName() + "_pencil"));
            for (var material : List.of(dye, Items.CALCITE)) {
                tracker.getInventory().clearContent();
                for (String criterion : advancement.value().criteria().keySet()) tracker.getAdvancements().revoke(advancement, criterion);
                tracker.getRecipeBook().removeRecipes(List.of(recipeHolder), tracker);
                tracker.getInventory().setItem(0, new ItemStack(material));
                CriteriaTriggers.INVENTORY_CHANGED.trigger(tracker, tracker.getInventory(), tracker.getInventory().getItem(0));
                require(tracker.getRecipeBook().contains(id), "native inventory recipe unlock " + color + " / " + material);
            }
            ItemStack pencil = new ItemStack(Content.PENCILS.get(color), 3);
            var dyeId = ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(color.getName() + "_pencil_dyed"));
            var dyeHolder = level.recipeAccess().byKey(dyeId).orElseThrow();
            var dyeRecipe = (CraftingRecipe) dyeHolder.value();
            ItemStack namedPencil = pencil.copy();
            namedPencil.set(DataComponents.CUSTOM_NAME, Component.literal("My pencil"));
            var dyeInput = CraftingInput.of(3, 1, List.of(namedPencil,
                    new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("blue_dye"))),
                    new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("yellow_dye")))));
            require(dyeRecipe.matches(dyeInput, level), "native dye recipe matches multiple dyes for " + color);
            var mixed = dyeRecipe.assemble(dyeInput);
            var expectedColor = DyedItemColor.applyDyes(namedPencil.get(DataComponents.DYED_COLOR), List.of(DyeColor.BLUE, DyeColor.YELLOW));
            require(mixed.is(pencil.getItem()) && mixed.getCount() == 1 && namedPencil.getCount() == 3
                            && expectedColor.equals(mixed.get(DataComponents.DYED_COLOR))
                            && mixed.getHoverName().getString().equals("My pencil"),
                    "native dye mixing preserves identity and custom name without mutating input " + color);
            tracker.getInventory().clearContent();
            tracker.getInventory().setItem(0, pencil.copy());
            CriteriaTriggers.INVENTORY_CHANGED.trigger(tracker, tracker.getInventory(), tracker.getInventory().getItem(0));
            require(tracker.getRecipeBook().contains(dyeId), "recolor recipe unlocks from pencil " + color);
            ItemStack target = new ItemStack(Items.DIAMOND, 12);
            actor.setItemInHand(InteractionHand.MAIN_HAND, pencil);
            actor.setItemInHand(InteractionHand.OFF_HAND, target);
            require(UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND).consumesAction(), "pencil handles air use");
            Component name = target.get(DataComponents.CUSTOM_NAME);
            require(name != null && name.getContents() instanceof TranslatableContents
                    && name.getStyle().getColor().getValue() == (color.getTextColor() & 0xFFFFFF)
                    && !name.getStyle().isItalic() && target.getCount() == 12 && pencil.getCount() == 3,
                    "translation, tint, non-italic and stack conservation " + color + ": name=" + name
                            + ", target=" + target.getCount() + ", pencil=" + pencil.getCount()
                            + ", hands=" + actor.getMainHandItem() + "/" + actor.getOffhandItem());
        }
        checks.clear();
        checks.add("All 16 base and native dye recipes, ingredient unlocks, multi-dye mixing, renamed pencil preservation, localized names, colors and stack conservation passed.");
        ItemStack rgbPencil = new ItemStack(Content.PENCILS.get(DyeColor.WHITE));
        rgbPencil.set(DataComponents.DYED_COLOR, new DyedItemColor(0x12ABCD));
        var wire = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(rgbPencil,
                net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), level.registryAccess());
        require(wire.get(DataComponents.DYED_COLOR).rgb() == 0x12ABCD, "Polymer sends exact custom RGB component to vanilla item model");
        ItemStack otherPencil = new ItemStack(Content.PENCILS.get(DyeColor.RED), 2);
        actor.setItemInHand(InteractionHand.MAIN_HAND, rgbPencil);
        actor.setItemInHand(InteractionHand.OFF_HAND, otherPencil);
        PencilItem.useHeldPair(actor, InteractionHand.MAIN_HAND);
        require(otherPencil.get(DataComponents.DYED_COLOR).rgb() == 0x12ABCD && otherPencil.getCount() == 2
                && otherPencil.getHoverName().getStyle().getColor().getValue() == 0x12ABCD,
                "using a custom RGB pencil recolors another pencil and its name without consuming either");
        ItemStack pencil = new ItemStack(Content.PENCILS.get(DyeColor.RED));
        ItemStack named = new ItemStack(Items.DIAMOND);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Kept name").append(Component.literal("!").withColor(0x0000FF)));
        actor.setItemInHand(InteractionHand.MAIN_HAND, named);
        actor.setItemInHand(InteractionHand.OFF_HAND, pencil);
        var hit = new BlockHitResult(Vec3.ZERO, Direction.UP, net.minecraft.core.BlockPos.ZERO, false);
        require(UseBlockCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND, hit).consumesAction(), "pencil in offhand handles block use");
        require(named.getHoverName().getString().equals("Kept name!")
                && named.getHoverName().getSiblings().getFirst().getStyle().getColor().getValue() == (DyeColor.RED.getTextColor() & 0xFFFFFF), "custom name and sibling tint preserved");
        require(UseEntityCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND, actor, null).consumesAction(), "entity click handled");

        ItemStack map = MapItem.create(level, 0, 0, (byte) 0, true, false);
        MapId mapId = map.get(DataComponents.MAP_ID);
        MapItemSavedData data = MapItem.getSavedData(map, level);
        for (DyeColor color : DyeColor.values()) {
            pencil = new ItemStack(Content.PENCILS.get(color));
            pencil.set(DataComponents.CUSTOM_NAME, Component.literal("Marker " + color.getName()));
            actor.setPos(data.centerX - 30 + color.getId() * 4, 90, data.centerZ);
            actor.setItemInHand(InteractionHand.MAIN_HAND, pencil);
            actor.setItemInHand(InteractionHand.OFF_HAND, map);
            require(PencilItem.useHeldPair(actor, InteractionHand.MAIN_HAND).consumesAction(), "map marking " + color);
            PencilItem.useHeldPair(actor, InteractionHand.OFF_HAND);
        }
        require(markers(data).size() == 16, "repeated packets and both hands create exactly 16 unique map marks");
        for (DyeColor color : DyeColor.values()) {
            MapDecoration mark = markers(data).stream().filter(m -> m.name().orElse(Component.empty()).getString().equals("Marker " + color.getName())).findFirst().orElseThrow();
            require(mark.type().equals(new MapBanner(net.minecraft.core.BlockPos.ZERO, color, java.util.Optional.empty()).getDecoration()), "native banner icon " + color);
        }
        data.checkBanners(level, actor.getBlockX(), actor.getBlockZ());
        require(markers(data).size() == 16, "native banner revalidation does not erase pencil marks");
        data.tickCarriedBy(actor, map, null);
        var packet = (ClientboundMapItemDataPacket) data.getUpdatePacket(mapId, actor);
        require(packet != null && packet.decorations().orElseThrow().size() >= 16, "native map packet contains all named colored markers");
        MapItemSavedData client = MapItemSavedData.createForClient(data.scale, data.locked, data.dimension);
        packet.applyToMap(client);
        require(markers(client).equals(markers(data)), "vanilla client map data applies marker packet without custom client code");
        require(MapItem.getSavedData(map.copy(), level) == data, "duplicated map items share marked map data");

        ItemStack scaled = map.copy();
        scaled.set(DataComponents.MAP_POST_PROCESSING, MapPostProcessing.SCALE);
        Items.FILLED_MAP.onCraftedPostProcess(scaled, level);
        require(MapItem.getSavedData(scaled, level).scale == 1 && markers(MapItem.getSavedData(scaled, level)).size() == 16, "native map scaling carries all pencil marks");
        ItemStack locked = map.copy();
        locked.set(DataComponents.MAP_POST_PROCESSING, MapPostProcessing.LOCK);
        Items.FILLED_MAP.onCraftedPostProcess(locked, level);
        var lockedData = MapItem.getSavedData(locked, level);
        require(lockedData.locked && markers(lockedData).size() == 16, "native locked map copy carries all marks");
        actor.setItemInHand(InteractionHand.OFF_HAND, locked);
        require(PencilItem.useHeldPair(actor, InteractionHand.MAIN_HAND) == net.minecraft.world.InteractionResult.FAIL, "locked map cannot be modified");
        actor.setItemInHand(InteractionHand.OFF_HAND, map);
        actor.setPos(data.centerX + 200, 90, data.centerZ);
        require(PencilItem.useHeldPair(actor, InteractionHand.MAIN_HAND) == net.minecraft.world.InteractionResult.FAIL
                && markers(data).size() == 16, "position outside map does not add a marker");
        ItemStack rgbMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
        MapItemSavedData rgbData = MapItem.getSavedData(rgbMap, level);
        actor.setPos(rgbData.centerX, 90, rgbData.centerZ);
        actor.setItemInHand(InteractionHand.MAIN_HAND, rgbPencil);
        actor.setItemInHand(InteractionHand.OFF_HAND, rgbMap);
        PencilItem.useHeldPair(actor, InteractionHand.MAIN_HAND);
        require(markers(rgbData).size() == 1 && markers(rgbData).getFirst().name().orElseThrow()
                .getStyle().getColor().getValue() == 0x12ABCD, "map label retains exact arbitrary pencil RGB");
        Files.writeString(WORK.resolve("maps.json"), new GsonBuilder().create().toJson(Map.of(
                "original", mapId.id(), "scaled", scaled.get(DataComponents.MAP_ID).id(), "locked", locked.get(DataComponents.MAP_ID).id())));
        actor.getInventory().clearContent();
        tracker.getInventory().clearContent();
    }

    private void restart(MinecraftServer server) throws Exception {
        var maps = JsonParser.parseString(Files.readString(WORK.resolve("maps.json"))).getAsJsonObject();
        for (String variant : List.of("original", "scaled", "locked")) {
            MapId id = new MapId(maps.get(variant).getAsInt());
            MapItemSavedData data = MapItem.getSavedData(id, server.overworld());
            require(data != null && markers(data).size() == 16, "all 16 marks restored after full restart: " + variant);
            for (MapDecoration marker : markers(data)) require(marker.name().isPresent()
                    && marker.name().get().getString().startsWith("Marker "), "persisted marker retains name");
        }
        checks.clear();
        checks.add("All 16 named/color markers survived a clean stop and separate-process restart on original, scaled and locked maps.");
    }

    private static List<MapDecoration> markers(MapItemSavedData data) {
        List<MapDecoration> result = new ArrayList<>();
        data.getDecorations().forEach(marker -> { if (marker.name().isPresent()) result.add(marker); });
        return result;
    }

    private void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        checks.add(message);
    }
}
