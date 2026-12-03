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
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapPostProcessing;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.saveddata.maps.MapBanner;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only native recipe, interaction, map packet and two-process persistence checks. */
public final class PencilProbe implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.pencilWork"));
    private record PreviewTile(int cellX, int cellZ, ItemStack stack, byte[] colors) {}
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
                if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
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
        MapId erased = verifyPencilRemoval(actor, level);
        ItemStack cursorMap = verifyFrameCursor(actor, level);
        MapId cursorScaled = cursorScaledCopy(actor, level, cursorMap);
        verifyPublicPreviewCursor(level);
        verifyLargeSparsePreview(level);
        Files.writeString(WORK.resolve("maps.json"), new GsonBuilder().create().toJson(Map.of(
                "original", mapId.id(), "scaled", scaled.get(DataComponents.MAP_ID).id(),
                "locked", locked.get(DataComponents.MAP_ID).id(), "erased", erased.id(),
                "cursor", cursorMap.get(DataComponents.MAP_ID).id(), "cursorScaled", cursorScaled.id())));
        actor.getInventory().clearContent();
        tracker.getInventory().clearContent();
    }

    private MapId verifyPencilRemoval(ServerPlayer actor, ServerLevel level) {
        ItemStack map = MapItem.create(level, 0, 0, (byte) 0, true, false);
        MapItemSavedData data = MapItem.getSavedData(map, level);
        ItemStack pencil = new ItemStack(Content.PENCILS.get(DyeColor.RED));
        int centerX = data.centerX, centerZ = data.centerZ;
        actor.setShiftKeyDown(false);
        actor.setPos(centerX - 4, 90, centerZ);
        PencilMarks.mark(actor, map, DyeColor.RED, Component.literal("tie-left"));
        actor.setPos(centerX + 4, 90, centerZ);
        PencilMarks.mark(actor, map, DyeColor.BLUE, Component.literal("tie-right"));
        actor.setPos(centerX + 20, 90, centerZ);
        PencilMarks.mark(actor, map, DyeColor.GREEN, Component.literal("far"));
        MapId otherId = MapItem.create(level, 0, 0, (byte) 0, true, false).get(DataComponents.MAP_ID);
        ItemStack otherMap = new ItemStack(Items.FILLED_MAP);
        otherMap.set(DataComponents.MAP_ID, otherId);
        MapItemSavedData otherData = MapItem.getSavedData(otherId, level);
        PencilMarks.mark(actor, otherMap, DyeColor.YELLOW, Component.literal("other-map"));
        ((PencilMarks.MapAccess) data).gv2$addPencilDecoration(
                net.minecraft.world.level.saveddata.maps.MapDecorationTypes.TARGET_X, level,
                "vanilla-removal-probe", centerX, centerZ, 180, null);
        long nativeMarkersBefore = java.util.stream.StreamSupport.stream(data.getDecorations().spliterator(), false)
                .filter(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.TARGET_X)).count();

        actor.setPos(centerX + 48, 90, centerZ + 12);
        actor.setItemInHand(InteractionHand.MAIN_HAND, pencil);
        actor.setItemInHand(InteractionHand.OFF_HAND, map);
        require(UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND).consumesAction()
                        && markers(data).size() == 4,
                "ordinary pencil use with map adds a mark instead of deleting one");

        actor.setShiftKeyDown(true);
        actor.setItemInHand(InteractionHand.MAIN_HAND, map);
        actor.setItemInHand(InteractionHand.OFF_HAND, pencil);
        UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND);
        require(markers(data).size() == 4 && markers(otherData).size() == 1,
                "shift use with reversed hands does not delete map marks");

        actor.setPos(centerX, 90, centerZ);
        actor.setItemInHand(InteractionHand.MAIN_HAND, pencil);
        actor.setItemInHand(InteractionHand.OFF_HAND, map);
        require(UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND).consumesAction(),
                "shift pencil use handles map removal");
        require(markers(data).stream().noneMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("tie-left"))
                        && markers(data).stream().anyMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("tie-right"))
                        && markers(data).stream().anyMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("far")),
                "nearest tie removes deterministic lower-X pencil mark only");
        actor.setPos(centerX - 4, 90, centerZ);
        PencilMarks.mark(actor, map, DyeColor.RED, Component.literal("fraction-left"));
        actor.setPos(centerX + .75, 90, centerZ);
        UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND);
        require(markers(data).stream().noneMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("tie-right"))
                        && markers(data).stream().anyMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("fraction-left")),
                "nearest mark uses the player's fractional coordinates rather than its floored block");
        require(markers(otherData).size() == 1 && markers(otherData).getFirst().name().orElseThrow()
                        .getString().equals("other-map"),
                "pencil removal leaves marks on other maps untouched");
        long nativeMarkersAfter = java.util.stream.StreamSupport.stream(data.getDecorations().spliterator(), false)
                .filter(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.TARGET_X)).count();
        require(nativeMarkersAfter == nativeMarkersBefore,
                "pencil removal leaves a native non-pencil map decoration untouched");

        ItemStack emptyMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
        actor.setItemInHand(InteractionHand.MAIN_HAND, pencil);
        actor.setItemInHand(InteractionHand.OFF_HAND, emptyMap);
        int pencilCount = pencil.getCount();
        actor.setPos(centerX, 90, centerZ);
        require(UseItemCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND).consumesAction()
                        && markers(MapItem.getSavedData(emptyMap, level)).isEmpty()
                        && pencil.getCount() == pencilCount && emptyMap.get(DataComponents.CUSTOM_NAME) == null,
                "shift use on an unmarked map is consumed without adding, recoloring or consuming items");
        actor.setShiftKeyDown(false);
        checks.add("Shift removal is scoped to the nearest pencil mark on the offhand map and preserves native map icons.");
        return map.get(DataComponents.MAP_ID);
    }

    private ItemStack verifyFrameCursor(ServerPlayer actor, ServerLevel level) {
        ItemStack cursorMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
        MapItemSavedData cursorData = MapItem.getSavedData(cursorMap, level);
        ItemStack heldMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
        MapItemSavedData heldData = MapItem.getSavedData(heldMap, level);
        ((PencilMarks.MapAccess) cursorData).gv2$addPencilDecoration(
                net.minecraft.world.level.saveddata.maps.MapDecorationTypes.TARGET_X, level,
                "pencil-frame-native-control", cursorData.centerX, cursorData.centerZ, 180, null);
        ItemFrame frame = new ItemFrame(level, new BlockPos(300, 90, 300), Direction.NORTH);
        frame.setItem(cursorMap, false);
        frame.setRotation(1);
        actor.setShiftKeyDown(false);
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.PENCILS.get(DyeColor.BLUE)));
        actor.setItemInHand(InteractionHand.OFF_HAND, heldMap);
        Vec3 hit = frameHit(frame, 24, 96);
        int[] pixel = PencilItem.mapPixel(frame.getDirection(), frame.getRotation(), frame.position(), hit);
        require(pixel != null && pixel[0] == 24 && pixel[1] == 96,
                "frame ray cursor maps back to the selected pixel after frame rotation");
        int[] rotatedRight = PencilItem.mapPixel(frame.getDirection(), frame.getRotation(), frame.position(),
                frameHit(frame, 64, 32));
        require(rotatedRight != null && rotatedRight[0] == 64 && rotatedRight[1] == 32,
                "rotation 1 maps a screen-right hit to map-up, matching the native +Z frame transform");
        require(UseEntityCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND, frame,
                        new EntityHitResult(frame, hit)).consumesAction(),
                "pencil click on a native map frame is consumed");
        List<MapDecoration> cursorMarkers = markers(cursorData);
        require(cursorMarkers.size() == 1 && cursorMarkers.getFirst().x() == -79
                        && cursorMarkers.getFirst().y() == 65,
                "cursor mark lands at its expected map pixel without changing map scale");
        require(markers(heldData).isEmpty(),
                "frame cursor takes priority over an offhand held map");
        long nativeCount = java.util.stream.StreamSupport.stream(cursorData.getDecorations().spliterator(), false)
                .filter(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.TARGET_X)).count();
        require(nativeCount == 1, "native target icon remains alongside pencil marks");

        ItemStack scaledMap = MapItem.create(level, 0, 0, (byte) 3, true, false);
        MapItemSavedData scaledData = MapItem.getSavedData(scaledMap, level);
        ItemFrame scaledFrame = new ItemFrame(level, new BlockPos(304, 90, 300), Direction.UP);
        scaledFrame.setItem(scaledMap, false);
        scaledFrame.setRotation(3);
        Vec3 scaledHit = frameHit(scaledFrame, 118, 7);
        require(UseEntityCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND, scaledFrame,
                        new EntityHitResult(scaledFrame, scaledHit)).consumesAction()
                        && markers(scaledData).size() == 1,
                "cursor marks a rotated ceiling frame on a scale-3 map");

        ItemStack eraseMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
        MapItemSavedData eraseData = MapItem.getSavedData(eraseMap, level);
        PencilMarks.markPixel(actor, eraseMap, DyeColor.RED, Component.literal("near-left"), 23, 96);
        PencilMarks.markPixel(actor, eraseMap, DyeColor.GREEN, Component.literal("near-right"), 25, 96);
        PencilMarks.markPixel(actor, eraseMap, DyeColor.YELLOW, Component.literal("far"), 90, 10);
        ItemFrame eraseFrame = new ItemFrame(level, new BlockPos(308, 90, 300), Direction.EAST);
        eraseFrame.setItem(eraseMap, false);
        actor.setShiftKeyDown(true);
        Vec3 eraseHit = frameHit(eraseFrame, 24, 96);
        require(UseEntityCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND, eraseFrame,
                        new EntityHitResult(eraseFrame, eraseHit)).consumesAction()
                        && markers(eraseData).size() == 2
                        && markers(eraseData).stream().anyMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("far")),
                "frame shift click removes at most one nearby pencil mark and leaves distant marks");

        ItemStack emptyMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
        ItemFrame emptyFrame = new ItemFrame(level, new BlockPos(312, 90, 300), Direction.SOUTH);
        emptyFrame.setItem(emptyMap, false);
        require(UseEntityCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND, emptyFrame,
                        new EntityHitResult(emptyFrame, frameHit(emptyFrame, 60, 60))).consumesAction()
                        && markers(MapItem.getSavedData(emptyMap, level)).isEmpty(),
                "shift frame click with no nearby pencil mark consumes use without drawing");

        ItemFrame lockedFrame = new ItemFrame(level, new BlockPos(316, 90, 300), Direction.SOUTH);
        ItemStack lockedFrameMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
        lockedFrameMap.set(DataComponents.MAP_POST_PROCESSING, MapPostProcessing.LOCK);
        Items.FILLED_MAP.onCraftedPostProcess(lockedFrameMap, level);
        lockedFrame.setItem(lockedFrameMap, false);
        lockedFrame.setRotation(2);
        require(UseEntityCallback.EVENT.invoker().interact(actor, level, InteractionHand.MAIN_HAND, lockedFrame,
                        new EntityHitResult(lockedFrame, frameHit(lockedFrame, 62, 62))) == net.minecraft.world.InteractionResult.FAIL
                        && lockedFrame.getRotation() == 2,
                "locked map frame reports the existing error and does not rotate the frame");

        actor.setShiftKeyDown(false);
        checks.add("Native frame cursor routing, scale-aware pixels, one-mark cursor erasure, empty and locked frames passed.");
        return cursorMap;
    }

    private MapId cursorScaledCopy(ServerPlayer actor, ServerLevel level, ItemStack original) {
        ItemStack scaled = original.copy();
        scaled.set(DataComponents.MAP_POST_PROCESSING, MapPostProcessing.SCALE);
        Items.FILLED_MAP.onCraftedPostProcess(scaled, level);
        MapItemSavedData data = MapItem.getSavedData(scaled, level);
        PencilMarks.markPixel(actor, scaled, DyeColor.RED, Component.literal("after-scale"), 24, 96);
        require(data.scale == 1 && markers(data).size() == 2,
                "precise cursor identifiers remain distinct when a scaled copy is marked at the old pixel");
        return scaled.get(DataComponents.MAP_ID);
    }

    private void verifyPublicPreviewCursor(ServerLevel level) {
        ServerPlayer observer = null;
        ServerPlayer lateViewer = null;
        try {
        observer = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2PreviewView"));
        ProbePackets observerPackets = new ProbePackets(observer);
        lateViewer = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2PreviewLate"));
        ProbePackets latePackets = new ProbePackets(lateViewer);
        int[] pitches = {0, 90, -90, 1};
        Direction[] faces = {Direction.NORTH, Direction.UP, Direction.DOWN, Direction.NORTH};
        for (int surface = 0; surface < pitches.length; surface++) {
            ServerPlayer owner = ProbeActors.create(level,
                    new GameProfile(UUID.randomUUID(), "GV2PreviewOwner" + surface));
            ProbePackets ownerPackets = new ProbePackets(owner);
            boolean airFallback = pitches[surface] == 1;
            BlockPos surfaceBlock = switch (pitches[surface]) {
                case 90 -> new BlockPos(0, 100, 0);
                case -90 -> new BlockPos(0, 102, 0);
                case 1 -> new BlockPos(0, 200, 3);
                default -> new BlockPos(0, 101, 3);
            };
            BlockState originalSurface = null;
            CartographerBagPreview preview = null;
            CartographerBags.Storage storage = null;
            ItemStack sourceMap = null;
            try {
            owner.setPos(.5, pitches[surface] == 1 ? 200 : 100, .5);
            owner.setXRot(pitches[surface]);
            owner.setYRot(0);
            level.getChunk(owner.chunkPosition().x(), owner.chunkPosition().z());
            originalSurface = level.getBlockState(surfaceBlock);
            BlockState fixtureSurface = pitches[surface] == 0 ? Blocks.STONE.defaultBlockState()
                    : Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE,
                    pitches[surface] > 0 ? SlabType.BOTTOM : SlabType.TOP);
            if (!airFallback) level.setBlock(surfaceBlock, fixtureSurface, 3);

            ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
            UUID bagId = CartographerBags.ensureId(bag);
            owner.getInventory().setItem(0, bag);
            owner.getInventory().setSelectedSlot(0);
            owner.setItemInHand(InteractionHand.MAIN_HAND, bag);
            storage = CartographerBags.storage(level, bagId);
            sourceMap = MapItem.create(level, 0, 0, (byte) 0, true, false);
            MapItemSavedData sourceData = MapItem.getSavedData(sourceMap, level);
            MapItemSavedData.addTargetDecoration(sourceMap, new BlockPos(sourceData.centerX + 30, 80,
                            sourceData.centerZ + 30), "preview-native-control",
                    net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER);
            sourceData.tickCarriedBy(owner, sourceMap, null);
            storage.set(0, sourceMap);

            owner.setShiftKeyDown(true);
            Map<Long, Boolean> loadedBeforeRay = rayLoadedChunks(level, owner.getEyePosition(), owner.getLookAngle());
            require(CartographerBags.swing(owner, InteractionHand.MAIN_HAND),
                    "owner opens public preview for " + faces[surface]);
            owner.setShiftKeyDown(false);
            preview = CartographerBags.previewFor(owner);
            require(preview != null, "active preview session is available for cursor use on " + faces[surface]);
            require(loadedBeforeRay.equals(rayLoadedChunks(level, owner.getEyePosition(), owner.getLookAngle())),
                    "surface raycast loads no chunks on " + faces[surface]);
            for (int tick = 0; tick < 4; tick++) require(preview.tick(), "preview remains live on " + faces[surface]);
            observerPackets.sent.clear();
            preview.watch(observer);
            require(hasFrameFacing(ownerPackets.sent, faces[surface]),
                    "virtual map frame uses the expected " + faces[surface] + " surface");
            BlockPos expectedAnchor = surfaceBlock.relative(faces[surface]);
            if (airFallback) {
                Vec3 fallback = owner.getEyePosition().add(owner.getLookAngle().scale(5));
                expectedAnchor = BlockPos.containing(fallback.x,
                        Math.max(fallback.y, owner.getY() + .5), fallback.z);
            }
            Vec3 expectedFrame = new ItemFrame(level, expectedAnchor, faces[surface]).position();
            require(hasFrameAt(level, ownerPackets.sent, faces[surface], expectedFrame),
                    "projection spawn anchor reconstructs the native " + faces[surface] + " frame position");
            require(hasProjectionPacket(observerPackets.sent, null),
                    "public observer receives initial projected map image on " + faces[surface]);

            ItemStack pencil = new ItemStack(Content.PENCILS.get(DyeColor.BLUE));
            pencil.set(DataComponents.CUSTOM_NAME, Component.literal("Preview cursor " + surface));
            owner.setItemInHand(InteractionHand.MAIN_HAND, pencil);
            ownerPackets.sent.clear();
            observerPackets.sent.clear();
            require(preview.interactAtPixel(owner, 0, 64, 64, InteractionHand.MAIN_HAND, false)
                            == net.minecraft.world.InteractionResult.SUCCESS,
                    "owner marks the preview cursor on " + faces[surface]);
            String markerName = "Preview cursor " + surface;
            require(hasProjectionPacket(ownerPackets.sent, markerName)
                            && hasProjectionPacket(observerPackets.sent, markerName),
                    "owner and public observer receive the changed cached projection immediately on " + faces[surface]);
            require(countMapType(sourceData, net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER) == 1
                            && markers(sourceData).stream().anyMatch(marker -> marker.name().orElse(Component.empty())
                            .getString().equals(markerName)),
                    "cursor mark is saved to its source map while native decorations remain present");

            observer.setItemInHand(InteractionHand.MAIN_HAND, pencil.copy());
            observer.setShiftKeyDown(true);
            ownerPackets.sent.clear();
            observerPackets.sent.clear();
            require(preview.interactAtPixel(observer, 0, 64, 64, InteractionHand.MAIN_HAND, true)
                            == net.minecraft.world.InteractionResult.SUCCESS,
                    "public observer erases one nearby preview mark on " + faces[surface]);
            observer.setShiftKeyDown(false);
            require(hasProjectionUpdatePacket(ownerPackets.sent)
                            && hasProjectionUpdatePacket(observerPackets.sent)
                            && !hasProjectionPacket(ownerPackets.sent, markerName)
                            && !hasProjectionPacket(observerPackets.sent, markerName),
                    "erase refreshes cached projection packets for all current viewers on " + faces[surface]);
            require(markers(sourceData).stream().noneMatch(marker -> marker.name().orElse(Component.empty())
                            .getString().equals(markerName))
                            && countMapType(sourceData, net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER) == 1,
                    "erase removes only the pencil mark and preserves the source map's native icon");

            latePackets.sent.clear();
            preview.watch(lateViewer);
            require(hasProjectionPacket(latePackets.sent, null)
                            && !hasProjectionPacket(latePackets.sent, markerName)
                            && hasProjectionType(latePackets.sent,
                            net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER),
                    "late public viewer receives the current cached image after erase on " + faces[surface]);
            preview.close();
            preview = null;
            storage.take(0);
            storage = null;
            } finally {
                if (preview != null) preview.close();
                if (sourceMap != null) PencilMarks.removeNearPixel(owner, sourceMap, 64, 64);
                if (storage != null) storage.take(0);
                if (!airFallback && originalSurface != null) level.setBlock(surfaceBlock, originalSurface, 3);
                owner.getInventory().clearContent();
                owner.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
        }
        } finally {
        if (observer != null) observer.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        if (lateViewer != null) lateViewer.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        }
        checks.add("Public preview cursor updates passed for wall, floor, ceiling, and the air fallback.");
    }

    private void verifyLargeSparsePreview(ServerLevel level) {
        ServerPlayer owner = null;
        CartographerBagPreview preview = null;
        CartographerBags.Storage storage = null;
        CartographerBagPreview concurrent = null;
        CartographerBags.Storage concurrentStorage = null;
        CartographerBagPreview reopened = null;
        CartographerBags.Storage reopenedStorage = null;
        ServerPlayer concurrentOwner = null;
        ServerPlayer reopenedOwner = null;
        List<PreviewTile> expectedTiles = new ArrayList<>();
        try {
            owner = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2SparsePreview"));
            ProbePackets ownerPackets = new ProbePackets(owner);
            owner.setPos(.5, 200, .5);
            owner.setYRot(0);
            level.getChunk(owner.chunkPosition().x(), owner.chunkPosition().z());
            ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
            UUID bagId = CartographerBags.ensureId(bag);
            owner.getInventory().setItem(0, bag);
            owner.getInventory().setSelectedSlot(0);
            owner.setItemInHand(InteractionHand.MAIN_HAND, bag);
            storage = CartographerBags.storage(level, bagId);

            int slot = 0;
            for (int z = 0; z < 5; z++) for (int x = 0; x < 5; x++) {
                if (x == 1 && z == 1 || x == 3 && z == 2 || x == 4 && z == 0) continue;
                ItemStack source = MapItem.create(level, x * 128, z * 128, (byte) 0, true, false);
                MapItemSavedData data = MapItem.getSavedData(source, level);
                byte[] colors = new byte[128 * 128];
                byte base = (byte) (24 + z * 5 + x);
                for (int pixel = 0; pixel < colors.length; pixel++) colors[pixel] = (byte) (base + pixel % 7);
                System.arraycopy(colors, 0, data.colors, 0, colors.length);
                data.setDirty();
                if (x == 0 && z == 0) {
                    PencilMarks.markPixel(owner, source, DyeColor.BLUE, Component.literal("sparse-origin"), 11, 29);
                } else if (x == 4 && z == 4) {
                    PencilMarks.markPixel(owner, source, DyeColor.GREEN, Component.literal("sparse-far"), 107, 100);
                }
                var cell = new CartographerBags.StoredMap(source, data.centerX, data.centerZ, 0, level.dimension()).cell();
                expectedTiles.add(new PreviewTile(cell.x(), cell.z(), source, colors));
                storage.set(slot++, source);
            }
            expectedTiles.sort(java.util.Comparator.comparingInt(PreviewTile::cellZ).thenComparingInt(PreviewTile::cellX));
            require(expectedTiles.size() == 22, "sparse full-size fixture has 22 maps across a 5x5 grid");
            owner.setShiftKeyDown(true);
            require(CartographerBags.swing(owner, InteractionHand.MAIN_HAND), "opens full-resolution sparse preview");
            owner.setShiftKeyDown(false);
            preview = CartographerBags.previewFor(owner);
            require(preview != null, "full-resolution sparse preview session exists");
            for (int tick = 0; tick < 8; tick++) require(preview.tick(), "large sparse preview remains active");

            List<ClientboundMapItemDataPacket> images = projectionImages(ownerPackets.sent);
            require(images.size() == expectedTiles.size(),
                    "preview creates one synthetic full-size map for every stored cell and none for sparse holes");
            Set<Integer> firstIds = projectionMapIds(images);
            require(firstIds.size() == expectedTiles.size() && expectedTiles.size() > 16,
                    "sparse grid beyond the former 4x4 projection cap has unique map identities");
            for (int i = 0; i < images.size(); i++) {
                var patch = images.get(i).colorPatch().orElseThrow();
                require(patch.width() == 128 && patch.height() == 128,
                        "each source map remains full resolution at tile " + i);
                byte[] actual = patch.mapColors();
                byte[] expected = expectedTiles.get(i).colors();
                for (int sample : new int[]{0, 123, 4097, 9000, 16383}) {
                    require(actual[sample] == expected[sample], "full-resolution source pixel identity at tile " + i + "/" + sample);
                }
            }
            MapDecoration expectedOrigin = namedMarker(MapItem.getSavedData(expectedTiles.stream()
                    .filter(tile -> tile.cellX() == 0 && tile.cellZ() == 0).findFirst().orElseThrow().stack(), level), "sparse-origin");
            MapDecoration projectedOrigin = projectedMarker(images, "sparse-origin");
            MapDecoration expectedFar = namedMarker(MapItem.getSavedData(expectedTiles.stream()
                    .filter(tile -> tile.cellX() == 4 && tile.cellZ() == 4).findFirst().orElseThrow().stack(), level), "sparse-far");
            MapDecoration projectedFar = projectedMarker(images, "sparse-far");
            require(projectedOrigin != null && projectedOrigin.x() == expectedOrigin.x()
                            && projectedOrigin.y() == expectedOrigin.y()
                            && projectedFar != null && projectedFar.x() == expectedFar.x()
                            && projectedFar.y() == expectedFar.y(),
                    "each sparse tile preserves its source pixel marker coordinates without scaling");
            Set<String> framePositions = projectionFramePositions(level, ownerPackets.sent);
            BlockPos center = new BlockPos(0, 202, 5);
            Direction right = Direction.NORTH.getCounterClockWise(), down = Direction.DOWN;
            Set<String> expectedFramePositions = new java.util.HashSet<>();
            for (PreviewTile expected : expectedTiles) {
                BlockPos anchor = center.relative(right, expected.cellX() - 2).relative(down, expected.cellZ() - 2);
                expectedFramePositions.add(framePositionKey(new ItemFrame(level, anchor, Direction.NORTH).position()));
            }
            require(framePositions.equals(expectedFramePositions),
                    "virtual frames preserve sparse 5x5 cell positions without creating frames for holes");

            concurrentOwner = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2ConcurrentPreview"));
            ProbePackets concurrentPackets = new ProbePackets(concurrentOwner);
            concurrentOwner.setPos(.5, 200, .5);
            level.getChunk(concurrentOwner.chunkPosition().x(), concurrentOwner.chunkPosition().z());
            ItemStack concurrentBag = new ItemStack(Content.CARTOGRAPHER_BAG);
            UUID concurrentBagId = CartographerBags.ensureId(concurrentBag);
            concurrentOwner.getInventory().setItem(0, concurrentBag);
            concurrentOwner.getInventory().setSelectedSlot(0);
            concurrentOwner.setItemInHand(InteractionHand.MAIN_HAND, concurrentBag);
            concurrentStorage = CartographerBags.storage(level, concurrentBagId);
            concurrentStorage.set(0, MapItem.create(level, 0, 0, (byte) 0, true, false));
            concurrentOwner.setShiftKeyDown(true);
            require(CartographerBags.swing(concurrentOwner, InteractionHand.MAIN_HAND), "opens concurrent sparse fixture preview");
            concurrentOwner.setShiftKeyDown(false);
            concurrent = CartographerBags.previewFor(concurrentOwner);
            require(concurrent != null && concurrent.tick(), "concurrent preview builds while first is active");
            Set<Integer> concurrentIds = projectionMapIds(projectionImages(concurrentPackets.sent));
            require(java.util.Collections.disjoint(firstIds, concurrentIds),
                    "simultaneous previews allocate non-overlapping disposable map IDs");

            preview.close();
            preview = null;
            owner.getInventory().setItem(0, ItemStack.EMPTY);
            reopenedOwner = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2ReopenPreview"));
            ProbePackets reopenedPackets = new ProbePackets(reopenedOwner);
            reopenedOwner.setPos(.5, 200, .5);
            level.getChunk(reopenedOwner.chunkPosition().x(), reopenedOwner.chunkPosition().z());
            ItemStack reopenedBag = new ItemStack(Content.CARTOGRAPHER_BAG);
            UUID reopenedBagId = CartographerBags.ensureId(reopenedBag);
            reopenedOwner.getInventory().setItem(0, reopenedBag);
            reopenedOwner.getInventory().setSelectedSlot(0);
            reopenedOwner.setItemInHand(InteractionHand.MAIN_HAND, reopenedBag);
            reopenedStorage = CartographerBags.storage(level, reopenedBagId);
            reopenedStorage.set(0, MapItem.create(level, 0, 0, (byte) 0, true, false));
            reopenedOwner.setShiftKeyDown(true);
            require(CartographerBags.swing(reopenedOwner, InteractionHand.MAIN_HAND), "opens preview after recycling map IDs");
            reopenedOwner.setShiftKeyDown(false);
            reopened = CartographerBags.previewFor(reopenedOwner);
            require(reopened != null && reopened.tick(), "reopened preview builds after close");
            Set<Integer> reopenedIds = projectionMapIds(projectionImages(reopenedPackets.sent));
            require(!java.util.Collections.disjoint(firstIds, reopenedIds)
                            && java.util.Collections.disjoint(concurrentIds, reopenedIds),
                    "closed preview IDs are reusable without colliding with another active preview");
            checks.add("Full-resolution sparse 5x5 map grid, tile pixels, marker coordinates, concurrent IDs, and ID reuse passed.");
        } finally {
            if (preview != null) preview.close();
            if (concurrent != null) concurrent.close();
            if (reopened != null) reopened.close();
            for (PreviewTile expected : expectedTiles) {
                if (expected.cellX() == 0 && expected.cellZ() == 0)
                    PencilMarks.removeNearPixel(owner, expected.stack(), 11, 29);
                if (expected.cellX() == 4 && expected.cellZ() == 4)
                    PencilMarks.removeNearPixel(owner, expected.stack(), 107, 100);
            }
            if (storage != null) for (int index = 0; index < 32; index++) storage.take(index);
            if (concurrentStorage != null) concurrentStorage.take(0);
            if (reopenedStorage != null) reopenedStorage.take(0);
            if (owner != null) {
                owner.getInventory().clearContent();
                owner.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
            if (concurrentOwner != null) {
                concurrentOwner.getInventory().clearContent();
                concurrentOwner.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
            if (reopenedOwner != null) {
                reopenedOwner.getInventory().clearContent();
                reopenedOwner.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
        }
    }

    private static boolean hasProjectionPacket(Iterable<? extends Packet<?>> packets, String markerName) {
        for (Packet<?> packet : packets) {
            if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
                if (hasProjectionPacket(bundle.subPackets(), markerName)) return true;
                continue;
            }
            if (!(packet instanceof ClientboundMapItemDataPacket map) || map.mapId().id() < 1_000_000_000) continue;
            if (markerName == null) return true;
            if (map.decorations().stream().flatMap(List::stream)
                    .anyMatch(marker -> marker.name().orElse(Component.empty()).getString().equals(markerName))) return true;
        }
        return false;
    }

    private static List<ClientboundMapItemDataPacket> projectionImages(Iterable<? extends Packet<?>> packets) {
        List<ClientboundMapItemDataPacket> result = new ArrayList<>();
        for (Packet<?> packet : packets) {
            if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
                result.addAll(projectionImages(bundle.subPackets()));
            } else if (packet instanceof ClientboundMapItemDataPacket map
                    && map.mapId().id() >= 1_000_000_000 && map.colorPatch().isPresent()) {
                result.add(map);
            }
        }
        return result;
    }

    private static Set<Integer> projectionMapIds(List<ClientboundMapItemDataPacket> images) {
        Set<Integer> result = new java.util.HashSet<>();
        for (ClientboundMapItemDataPacket image : images) result.add(image.mapId().id());
        return result;
    }

    private static MapDecoration namedMarker(MapItemSavedData data, String name) {
        return markers(data).stream().filter(marker -> marker.name().orElse(Component.empty()).getString().equals(name))
                .findFirst().orElseThrow();
    }

    private static MapDecoration projectedMarker(List<ClientboundMapItemDataPacket> images, String name) {
        for (ClientboundMapItemDataPacket image : images) {
            MapDecoration found = image.decorations().stream().flatMap(List::stream)
                    .filter(marker -> marker.name().orElse(Component.empty()).getString().equals(name))
                    .findFirst().orElse(null);
            if (found != null) return found;
        }
        return null;
    }

    private static Set<String> projectionFramePositions(ServerLevel level, Iterable<? extends Packet<?>> packets) {
        Set<String> result = new java.util.HashSet<>();
        for (Packet<?> packet : packets) {
            if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
                result.addAll(projectionFramePositions(level, bundle.subPackets()));
            } else if (packet instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket entity
                    && entity.getType() == net.minecraft.world.entity.EntityTypes.ITEM_FRAME) {
                Direction facing = Direction.from3DDataValue(entity.getData());
                BlockPos anchor = BlockPos.containing(entity.getX(), entity.getY(), entity.getZ());
                result.add(framePositionKey(new ItemFrame(level, anchor, facing).position()));
            }
        }
        return result;
    }

    private static String framePositionKey(Vec3 position) {
        return position.x + "," + position.y + "," + position.z;
    }

    private static boolean hasProjectionUpdatePacket(Iterable<? extends Packet<?>> packets) {
        for (Packet<?> packet : packets) {
            if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
                if (hasProjectionUpdatePacket(bundle.subPackets())) return true;
                continue;
            }
            if (packet instanceof ClientboundMapItemDataPacket map && map.mapId().id() >= 1_000_000_000
                    && map.colorPatch().isEmpty() && map.decorations().isPresent()) return true;
        }
        return false;
    }

    private static boolean hasProjectionType(Iterable<? extends Packet<?>> packets,
                                             net.minecraft.core.Holder<net.minecraft.world.level.saveddata.maps.MapDecorationType> type) {
        for (Packet<?> packet : packets) {
            if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
                if (hasProjectionType(bundle.subPackets(), type)) return true;
                continue;
            }
            if (packet instanceof ClientboundMapItemDataPacket map && map.mapId().id() >= 1_000_000_000
                    && map.decorations().stream().flatMap(List::stream)
                    .anyMatch(marker -> marker.type().equals(type))) return true;
        }
        return false;
    }

    private static long countMapType(MapItemSavedData data,
                                     net.minecraft.core.Holder<net.minecraft.world.level.saveddata.maps.MapDecorationType> type) {
        return java.util.stream.StreamSupport.stream(data.getDecorations().spliterator(), false)
                .filter(marker -> marker.type().equals(type)).count();
    }

    private static boolean hasFrameFacing(Iterable<? extends Packet<?>> packets, Direction facing) {
        for (Packet<?> packet : packets) {
            if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
                if (hasFrameFacing(bundle.subPackets(), facing)) return true;
                continue;
            }
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket entity
                    && entity.getType() == net.minecraft.world.entity.EntityTypes.ITEM_FRAME
                    && entity.getData() == facing.get3DDataValue()) return true;
        }
        return false;
    }

    private static boolean hasFrameAt(ServerLevel level, Iterable<? extends Packet<?>> packets,
                                      Direction facing, Vec3 expected) {
        for (Packet<?> packet : packets) {
            if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
                if (hasFrameAt(level, bundle.subPackets(), facing, expected)) return true;
                continue;
            }
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket entity
                    && entity.getType() == net.minecraft.world.entity.EntityTypes.ITEM_FRAME
                    && entity.getData() == facing.get3DDataValue()
                    && framePositionKey(new ItemFrame(level, BlockPos.containing(entity.getX(), entity.getY(), entity.getZ()), facing)
                    .position()).equals(framePositionKey(expected))) return true;
        }
        return false;
    }

    private static Map<Long, Boolean> rayLoadedChunks(ServerLevel level, Vec3 start, Vec3 direction) {
        Map<Long, Boolean> loaded = new java.util.HashMap<>();
        for (double distance = 0; distance <= 5; distance += .25) {
            BlockPos position = BlockPos.containing(start.add(direction.scale(distance)));
            int x = position.getX() >> 4, z = position.getZ() >> 4;
            long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
            loaded.put(key, level.getChunkSource().getChunkNow(x, z) != null);
        }
        return Map.copyOf(loaded);
    }

    private static Vec3 frameHit(ItemFrame frame, int pixelX, int pixelY) {
        double dx = pixelX + .5 - 64, dy = pixelY + .5 - 64;
        double angle = (frame.getRotation() & 3) * Math.PI / 2;
        double screenX = 64 + Math.cos(angle) * dx - Math.sin(angle) * dy;
        double screenY = 64 + Math.sin(angle) * dx + Math.cos(angle) * dy;
        Direction right = frame.getDirection().getAxis().isVertical()
                ? Direction.EAST : frame.getDirection().getCounterClockWise();
        Direction down = frame.getDirection() == Direction.UP ? Direction.SOUTH
                : frame.getDirection() == Direction.DOWN ? Direction.NORTH : Direction.DOWN;
        double alongRight = screenX / 128 - .5, alongDown = screenY / 128 - .5;
        return frame.position().add(right.getStepX() * alongRight + down.getStepX() * alongDown,
                right.getStepY() * alongRight + down.getStepY() * alongDown,
                right.getStepZ() * alongRight + down.getStepZ() * alongDown);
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
        MapItemSavedData erased = MapItem.getSavedData(new MapId(maps.get("erased").getAsInt()), server.overworld());
        require(erased != null && markers(erased).size() == 3
                        && markers(erased).stream().noneMatch(marker -> marker.name().orElse(Component.empty()).getString().startsWith("tie-"))
                        && markers(erased).stream().anyMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("fraction-left")),
                "removed pencil marks remain removed after a clean separate-process restart");
        if (maps.has("cursor")) {
            MapItemSavedData cursor = MapItem.getSavedData(new MapId(maps.get("cursor").getAsInt()), server.overworld());
            MapItemSavedData cursorScaled = MapItem.getSavedData(new MapId(maps.get("cursorScaled").getAsInt()), server.overworld());
        require(cursor != null && markers(cursor).size() == 1 && markers(cursor).getFirst().x() == -79
                            && markers(cursor).getFirst().y() == 65,
                    "precise frame cursor marker survives full restart at its original pixel");
            require(cursorScaled != null && markers(cursorScaled).size() == 2
                            && markers(cursorScaled).stream().anyMatch(marker -> marker.name().orElse(Component.empty()).getString().equals("after-scale")),
                    "scaled copy retains both original and newly placed precise markers after restart");
        }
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
