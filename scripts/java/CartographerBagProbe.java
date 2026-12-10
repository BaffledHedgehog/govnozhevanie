package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapPostProcessing;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Internal native, two-process verification for cartographer bag storage and menus. */
public final class CartographerBagProbe implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.bagWork"));
    private static final String CARRIER_FILE = "carrier.json";
    private final List<String> checks = new ArrayList<>();
    private boolean done;
    private int ticks;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> ServerTickEvents.END_SERVER_TICK.register(ticking -> {
            if (ticking != server || done || ++ticks < Integer.getInteger("gv2.bagStartTick", 40)) return;
            done = true;
            Throwable failure = null;
            try {
                Files.createDirectories(WORK);
                if (Boolean.getBoolean("gv2.bagRestart")) restart(server); else first(server);
            } catch (Throwable error) {
                failure = error;
                error.printStackTrace();
            } finally {
                try {
                    JsonObject result = new JsonObject();
                    result.addProperty("status", failure == null ? "PASS" : "FAIL");
                    result.add("checks", new GsonBuilder().create().toJsonTree(checks));
                    result.add("error", failure == null ? com.google.gson.JsonNull.INSTANCE
                            : new com.google.gson.JsonPrimitive(failure.toString()));
                    String serialized = new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n";
                    Files.writeString(WORK.resolve(Boolean.getBoolean("gv2.bagRestart")
                            ? "phase2.json" : "phase1.json"), serialized);
                    String edgeReport = System.getProperty("gv2.edgeReport");
                    if (edgeReport != null) Files.writeString(Path.of(edgeReport), serialized);
                } catch (Exception outputFailure) {
                    outputFailure.printStackTrace();
                }
                if (!Boolean.getBoolean("gv2.bagNoHalt")) server.halt(false);
            }
        }));
    }

    private void first(MinecraftServer server) throws Exception {
        ServerLevel level = server.overworld();
        ServerPlayer owner = actor(level, "GV2BagOwner");
        ProbePackets ownerPackets = new ProbePackets(owner);
        ServerPlayer other = actor(level, "GV2BagOther");
        ProbePackets otherPackets = new ProbePackets(other);
        owner.setGameMode(GameType.SURVIVAL);
        other.setGameMode(GameType.SURVIVAL);

        ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
        require(Content.CARTOGRAPHER_BAG.canFitInsideContainerItems(),
                "cartographer bag is eligible for native container item slots");
        require(((eu.pb4.polymer.core.api.item.PolymerItem) Content.CARTOGRAPHER_BAG)
                        .getPolymerItem(bag, null).canFitInsideContainerItems(),
                "empty bag Polymer carrier is also eligible for native container item slots");
        ItemStack bagWithMap = bag.copy();
        bagWithMap.set(DataComponents.MAP_ID, map(level, 0, 0, 0, (byte) 0).get(DataComponents.MAP_ID));
        var filledBagCarrier = ((eu.pb4.polymer.core.api.item.PolymerItem) Content.CARTOGRAPHER_BAG)
                .getPolymerItem(bagWithMap, null);
        require(filledBagCarrier == Items.FILLED_MAP && filledBagCarrier.canFitInsideContainerItems(),
                "filled bag Polymer carrier remains an eligible filled map");
        UUID id = CartographerBags.ensureId(bag);
        owner.getInventory().setItem(0, bag);
        owner.getInventory().setSelectedSlot(0);
        owner.setItemInHand(InteractionHand.MAIN_HAND, bag);
        ItemStack duplicate = bag.copy();
        owner.setItemInHand(InteractionHand.OFF_HAND, duplicate);
        CartographerBags.Storage storage = CartographerBags.storage(level, id);

        ItemStack mapA = map(level, 0, 0, 0, (byte) 23);
        ItemStack mapB = map(level, 128, 0, 0, (byte) 42);
        ItemStack mapScaleOne = map(level, 256, 0, 1, (byte) 77);
        MapItemSavedData.addTargetDecoration(mapA, new BlockPos(data(mapA, level).centerX + 30, 80,
                        data(mapA, level).centerZ + 30), "bag-marker",
                net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER);
        data(mapA, level).tickCarriedBy(owner, mapA, null);
        int mapAId = mapA.get(DataComponents.MAP_ID).id();
        int mapBId = mapB.get(DataComponents.MAP_ID).id();
        int mapScaleOneId = mapScaleOne.get(DataComponents.MAP_ID).id();
        storage.set(0, mapA);
        storage.set(45, mapB);
        storage.set(Long.MAX_VALUE, mapScaleOne);
        trackingArrows(level, owner, other, ownerPackets, otherPackets, storage, mapAId, mapBId);
        var cellA = new CartographerBags.StoredMap(mapA, data(mapA, level).centerX, data(mapA, level).centerZ,
                0, level.dimension()).cell();
        var cellB = new CartographerBags.StoredMap(mapB, data(mapB, level).centerX, data(mapB, level).centerZ,
                0, level.dimension()).cell();
        require(cellB.x() == cellA.x() + 1 && cellA.z() == cellB.z(), "seeded maps occupy adjacent cells");
        checks.add("sparse initial stores: page boundary, adjacent scale-0 maps, scale-1 map at Long.MAX_VALUE");

        open(owner, InteractionHand.MAIN_HAND);
        CartographerBagMenu menu = (CartographerBagMenu) owner.containerMenu;
        require(menu.getSlot(0).getItem().get(DataComponents.MAP_ID).id() == mapAId,
                "page zero renders its stored map");
        require(CartographerBags.use(owner, InteractionHand.OFF_HAND).consumesAction() == false
                        && owner.containerMenu == menu,
                "a duplicate UUID cannot open a second menu while locked");

        ItemStack cursor = new ItemStack(Items.DIAMOND, 5);
        menu.setCarried(cursor);
        menu.clicked(53, 0, ContainerInput.PICKUP, owner);
        require(menu.getCarried().is(Items.DIAMOND) && menu.getCarried().getCount() == 5
                        && menu.getSlot(0).getItem().get(DataComponents.MAP_ID).id() == mapBId,
                "next page preserves cursor and shows slot 45");
        menu.clicked(45, 0, ContainerInput.PICKUP, owner);
        require(menu.getCarried().is(Items.DIAMOND) && menu.getCarried().getCount() == 5,
                "previous page preserves cursor");

        owner.setGameMode(GameType.CREATIVE);
        menu.clicked(53, 0, ContainerInput.CLONE, owner);
        menu.clicked(81, 0, ContainerInput.CLONE, owner);
        menu.clicked(0, 0, ContainerInput.SWAP, owner);
        menu.clicked(81, 0, ContainerInput.PICKUP, owner);
        require(menu.getCarried().is(Items.DIAMOND) && menu.getCarried().getCount() == 5
                        && CartographerBags.id(owner.getInventory().getItem(0)).filter(id::equals).isPresent(),
                "creative clone, hotbar SWAP, and direct bag-slot pickup cannot steal the bag or nav items");
        owner.setGameMode(GameType.SURVIVAL);
        require(CartographerBags.canStore(level, new ItemStack(Items.DIAMOND)) == false,
                "non-map items are rejected by bag storage");
        require(!CartographerBags.canStore(level, new ItemStack(Content.PACKAGER))
                        && !CartographerBags.canStore(level, new ItemStack(Items.SHULKER_BOX)),
                "container eligibility does not let bags store packagers or shulkers");
        menu.setCarried(new ItemStack(Items.DIAMOND));
        menu.clicked(1, 0, ContainerInput.PICKUP, owner);
        require(storage.get(1).isEmpty() && menu.getCarried().is(Items.DIAMOND), "GUI rejects a non-map item");
        menu.setCarried(ItemStack.EMPTY);

        ItemStack locked = map(level, 384, 0, 0, (byte) 12);
        locked.set(DataComponents.MAP_POST_PROCESSING, MapPostProcessing.LOCK);
        Items.FILLED_MAP.onCraftedPostProcess(locked, level);
        require(!CartographerBags.canStore(level, locked), "locked filled maps are rejected");
        menu.setCarried(locked);
        menu.clicked(1, 0, ContainerInput.PICKUP, owner);
        require(storage.get(1).isEmpty() && !menu.getCarried().isEmpty(), "GUI rejects a locked map without consuming it");
        menu.setCarried(ItemStack.EMPTY);

        ItemStack mapClick = map(level, 512, 0, 0, (byte) 91);
        int mapClickId = mapClick.get(DataComponents.MAP_ID).id();
        menu.setCarried(mapClick.copy());
        menu.clicked(1, 0, ContainerInput.PICKUP, owner);
        require(storage.get(1).get(DataComponents.MAP_ID).id() == mapClickId && menu.getCarried().isEmpty(),
                "native pickup inserts one valid filled map");
        ItemStack shiftMap = map(level, 640, 0, 0, (byte) 103);
        int shiftMapId = shiftMap.get(DataComponents.MAP_ID).id();
        owner.getInventory().setItem(2, shiftMap);
        require(menu.getSlot(2).mayPlace(shiftMap), "map target slot accepts the shift-click source");
        require(menu.getSlot(83).hasItem() && menu.getSlot(83).mayPickup(owner)
                        && CartographerBags.canStore(level, menu.getSlot(83).getItem()),
                "shift-click source available: has=" + menu.getSlot(83).hasItem()
                        + ", pickup=" + menu.getSlot(83).mayPickup(owner)
                        + ", class=" + menu.getSlot(83).getClass().getName());
        menu.clicked(83, 0, ContainerInput.QUICK_MOVE, owner);
        require(storage.get(2).has(DataComponents.MAP_ID)
                        && storage.get(2).get(DataComponents.MAP_ID).id() == shiftMapId && owner.getInventory().getItem(2).isEmpty(),
                "native shift-click moves a valid map into sparse storage: player2=" + owner.getInventory().getItem(2)
                        + ", slot83=" + menu.getSlot(83).getItem() + ", containerIndex=" + menu.getSlot(83).getContainerSlot()
                        + ", stored=" + java.util.stream.LongStream.range(0, 5).mapToObj(s -> s + "=" + storage.get(s)).toList());
        menu.clicked(2, 0, ContainerInput.QUICK_MOVE, owner);
        require(storage.get(2).isEmpty() && inventoryContains(owner, shiftMapId),
                "native shift-click returns a stored map to the player inventory");
        storage.take(1);

        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(0, 0, ContainerInput.PICKUP, owner);
        require(storage.get(0).isEmpty() && menu.getCarried().get(DataComponents.MAP_ID).id() == mapAId,
                "native pickup removes the stored map onto the cursor");
        menu.clicked(53, 0, ContainerInput.PICKUP, owner);
        require(menu.getCarried().get(DataComponents.MAP_ID).id() == mapAId,
                "page navigation does not lose a map held on the cursor");
        menu.clicked(45, 0, ContainerInput.PICKUP, owner);
        menu.clicked(0, 0, ContainerInput.PICKUP, owner);
        require(storage.get(0).get(DataComponents.MAP_ID).id() == mapAId && menu.getCarried().isEmpty(),
                "cursor map can be placed back after paging");
        menu.setCarried(ItemStack.EMPTY);
        owner.closeContainer();

        open(owner, InteractionHand.OFF_HAND);
        CartographerBagMenu offhandMenu = (CartographerBagMenu) owner.containerMenu;
        offhandMenu.clicked(0, Inventory.SLOT_OFFHAND, ContainerInput.SWAP, owner);
        require(CartographerBags.id(owner.getOffhandItem()).filter(id::equals).isPresent()
                        && offhandMenu.stillValid(owner),
                "offhand SWAP cannot move the bag from its locked original slot");
        owner.closeContainer();
        owner.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        checks.add("native pickup/quick-move, invalid item rejection, page controls, cursor conservation, duplicate lock and hotbar/offhand protection");

        owner.setItemInHand(InteractionHand.MAIN_HAND, bag);
        setInCell(owner, cellB, 0);
        var beforeFrames = nearbyFrames(level, owner);
        ownerPackets.sent.clear();
        otherPackets.sent.clear();
        level.getChunk(owner.chunkPosition().x(), owner.chunkPosition().z());
        CartographerBagPreview preview = CartographerBagPreview.create(owner, id, 0, storage);
        require(preview != null, "preview exists for stored maps");
        for (int tick = 0; tick < 32; tick++) require(preview.tick(), "preview remains valid while held");
        owner.getInventory().setItem(9, bag);
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE));
        require(preview.tick(), "projection stays active with another item held and its bag in inventory");
        owner.getInventory().setItem(9, ItemStack.EMPTY);
        owner.containerMenu.setCarried(bag);
        require(preview.tick(), "projection survives moving its bag on the inventory cursor");
        owner.containerMenu.setCarried(ItemStack.EMPTY);
        owner.setItemInHand(InteractionHand.OFF_HAND, bag);
        require(preview.tick(), "projection stays active when its bag moves to the offhand");
        owner.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        var differentBag = new ItemStack(Content.CARTOGRAPHER_BAG);
        CartographerBags.ensureId(differentBag);
        owner.getInventory().setItem(9, differentBag);
        require(!preview.tick(), "a different bag cannot retain a dropped bag's projection");
        owner.getInventory().setItem(9, bag);
        var projectionOrigin = owner.position();
        owner.setPos(projectionOrigin.add(40, 0, 0));
        require(preview.tick(), "projection remains at the forty-block boundary");
        owner.setPos(projectionOrigin.add(40.01, 0, 0));
        require(!preview.tick(), "projection expires beyond the forty-block boundary");
        owner.setPos(projectionOrigin);
        owner.getInventory().setItem(9, ItemStack.EMPTY);
        owner.setItemInHand(InteractionHand.MAIN_HAND, bag);
        Set<Integer> previewColors = new HashSet<>();
        int previewPackets = collectPreviewColors(ownerPackets.sent, previewColors);
        require(previewPackets > 0 && previewColors.contains(23) && previewColors.contains(42),
                "owner-only preview map packets preserve both adjacent map colors");
        require(ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                        .map(ClientboundMapItemDataPacket.class::cast)
                        .anyMatch(packet -> packet.decorations().stream().flatMap(List::stream)
                                .anyMatch(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER))),
                "private map mosaic preserves native colored map decorations");
        require(ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                        .map(ClientboundMapItemDataPacket.class::cast)
                        .anyMatch(packet -> packet.decorations().stream().flatMap(List::stream)
                                .anyMatch(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME))),
                "projection includes a native rotating green player pointer");
        ownerPackets.sent.clear();
        owner.setYRot(90);
        require(preview.tick(), "projection stays active during camera rotation");
        require(ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                        .map(ClientboundMapItemDataPacket.class::cast)
                        .anyMatch(packet -> packet.colorPatch().isEmpty() && packet.decorations().stream().flatMap(List::stream)
                                .anyMatch(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME)
                                        && marker.rot() == 4)),
                "camera rotation updates only temporary decorations, without resending the raster");
        require(java.util.stream.StreamSupport.stream(MapItem.getSavedData(new net.minecraft.world.level.saveddata.maps.MapId(mapAId), level).getDecorations().spliterator(), false).noneMatch(marker -> marker.type().equals(
                        net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME))
                        && java.util.stream.StreamSupport.stream(MapItem.getSavedData(new net.minecraft.world.level.saveddata.maps.MapId(mapBId), level).getDecorations().spliterator(), false).noneMatch(marker -> marker.type().equals(
                        net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME)),
                "projection pointer never enters persistent source maps");
        preview.watch(other);
        Set<Integer> observerColors = new HashSet<>();
        require(collectPreviewColors(otherPackets.sent, observerColors) > 0
                        && observerColors.contains(23) && observerColors.contains(42),
                "late observer receives the complete shared preview raster");
        preview.close();
        require(nearbyFrames(level, owner) == beforeFrames
                        && ownerPackets.sent.stream().anyMatch(packet -> packet.getClass().getSimpleName().equals("ClientboundRemoveEntitiesPacket")),
                "preview uses no world ItemFrames and removes its client-only frames on close");
        checks.add("two adjacent map preview colors, late-observer replay, native frame removal and no world entities");
        storage.set(3, map(level, 0, 128, 0, (byte) 58));
        storage.set(4, map(level, 128, 128, 0, (byte) 74));
        for (int pitch : new int[]{90, -90}) {
            owner.setXRot(pitch);
            ownerPackets.sent.clear();
            CartographerBagPreview horizontal = CartographerBagPreview.create(owner, id, 0, storage);
            require(horizontal != null, "horizontal projection exists");
            for (int tick = 0; tick < 32; tick++) require(horizontal.tick(), "horizontal projection stays active");
            var spawned = ownerPackets.sent.stream().flatMap(CartographerBagProbe::unbundle)
                    .filter(net.minecraft.network.protocol.game.ClientboundAddEntityPacket.class::isInstance)
                    .map(net.minecraft.network.protocol.game.ClientboundAddEntityPacket.class::cast)
                    .filter(packet -> packet.getType() == EntityTypes.ITEM_FRAME).toList();
            int face = (pitch > 0 ? net.minecraft.core.Direction.UP : net.minecraft.core.Direction.DOWN).get3DDataValue();
            require(spawned.size() == 4 && spawned.stream().allMatch(packet -> packet.getData() == face)
                            && spawned.stream().map(packet -> packet.getY()).distinct().count() == 1
                            && spawned.stream().map(packet -> packet.getX()).distinct().count() == 2
                            && spawned.stream().map(packet -> packet.getZ()).distinct().count() == 2,
                    "pitch " + pitch + " creates a coplanar 2x2 floor/ceiling frame grid: "
                            + spawned.stream().map(packet -> packet.getData() + "@" + packet.getX() + ","
                            + packet.getY() + "," + packet.getZ()).toList());
            horizontal.close();
        }
        owner.setXRot(0);
        storage.take(3); storage.take(4);

        CartographerBagItem bagItem = (CartographerBagItem) Content.CARTOGRAPHER_BAG;
        bagItem.inventoryTick(bag, level, owner, EquipmentSlot.MAINHAND);
        require(bag.get(DataComponents.MAP_ID).id() == mapBId
                        && polymerItem(bag, level).is(Items.FILLED_MAP),
                "native inventory tick selects the matching map and Polymer sends a filled map");
        owner.setShiftKeyDown(true);
        CartographerBags.use(owner, InteractionHand.MAIN_HAND);
        owner.setShiftKeyDown(false);
        require(CartographerBags.scale(bag) == 1 && !bag.has(DataComponents.MAP_ID),
                "shift-use cycles the native map scale and clears stale map selection");
        var cellScaleOne = new CartographerBags.StoredMap(mapScaleOne, data(mapScaleOne, level).centerX,
                data(mapScaleOne, level).centerZ, 1, level.dimension()).cell();
        setInCell(owner, cellScaleOne, 1);
        bagItem.inventoryTick(bag, level, owner, EquipmentSlot.MAINHAND);
        require(bag.get(DataComponents.MAP_ID).id() == mapScaleOneId
                        && polymerItem(bag, level).is(Items.FILLED_MAP),
                "native map selection respects the bag's selected scale");
        ItemStack fallback = bag.copy();
        owner.setPos(100_000, 80, 100_000);
        bagItem.inventoryTick(fallback, level, owner, EquipmentSlot.MAINHAND);
        require(fallback.get(DataComponents.MAP_ID).id() == mapScaleOneId && polymerItem(fallback, level).is(Items.FILLED_MAP),
                "missing current region selects the nearest stored region at the selected scale");
        setInCell(owner, cellScaleOne, 1);
        bagItem.inventoryTick(bag, level, owner, EquipmentSlot.MAINHAND);
        checks.add("native map selection, scale switch, FILLED_MAP Polymer wire and empty PAPER fallback");

        checkCartographerTrade(level, owner);
        writeCarrier(level, bag);
        owner.closeContainer();
    }

    private void restart(MinecraftServer server) throws Exception {
        ServerLevel level = server.overworld();
        JsonObject saved = JsonParser.parseString(Files.readString(WORK.resolve(CARRIER_FILE))).getAsJsonObject();
        var ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        ItemStack bag = ItemStack.CODEC.parse(ops, saved.get("carrier")).getOrThrow();
        UUID id = UUID.fromString(saved.get("id").getAsString());
        int mapAId = saved.get("mapA").getAsInt();
        int mapBId = saved.get("mapB").getAsInt();
        int mapScaleOneId = saved.get("mapScaleOne").getAsInt();
        require(CartographerBags.id(bag).filter(id::equals).isPresent()
                        && CartographerBags.scale(bag) == 1
                        && bag.get(DataComponents.MAP_ID).id() == mapScaleOneId,
                "serialized carrier retains UUID, selected scale and native map ID after restart");
        CartographerBags.Storage storage = CartographerBags.storage(level, id);
        require(storage.get(0).get(DataComponents.MAP_ID).id() == mapAId
                        && storage.get(45).get(DataComponents.MAP_ID).id() == mapBId
                        && storage.get(Long.MAX_VALUE).get(DataComponents.MAP_ID).id() == mapScaleOneId,
                "sparse contents at page boundary and Long.MAX_VALUE survive the cold restart");
        require(MapItem.getSavedData(storage.get(0), level) != null
                        && MapItem.getSavedData(storage.get(45), level) != null
                        && MapItem.getSavedData(bag, level) != null,
                "native map IDs still resolve through the world map data after restart");

        ServerPlayer owner = actor(level, "GV2BagRestart");
        owner.setGameMode(GameType.SURVIVAL);
        ProbePackets packets = new ProbePackets(owner);
        owner.getInventory().setItem(0, bag);
        owner.getInventory().setSelectedSlot(0);
        owner.setItemInHand(InteractionHand.MAIN_HAND, bag);
        open(owner, InteractionHand.MAIN_HAND);
        CartographerBagMenu menu = (CartographerBagMenu) owner.containerMenu;
        require(menu.getSlot(0).getItem().get(DataComponents.MAP_ID).id() == mapAId,
                "reopened page zero maps persisted slot zero");
        menu.clicked(53, 0, ContainerInput.PICKUP, owner);
        require(menu.getSlot(0).getItem().get(DataComponents.MAP_ID).id() == mapBId,
                "reopened page one maps persisted slot 45");
        owner.closeContainer();
        require(CartographerBags.use(owner, InteractionHand.OFF_HAND).consumesAction() == false,
                "a duplicate bag UUID without an offhand item cannot open a second menu");
        checks.add("two-process storage and native map-ID persistence; paged slots 0 and 45 reopen after restart");
        owner.closeContainer();
    }

    private static java.util.stream.Stream<Packet<?>> unbundle(Packet<?> packet) {
        if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle)
            return java.util.stream.StreamSupport.stream(bundle.subPackets().spliterator(), false)
                    .flatMap(CartographerBagProbe::unbundle);
        return java.util.stream.Stream.of(packet);
    }

    private static ServerPlayer actor(ServerLevel level, String name) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        ProbeActors.create(level, profile); // Ledger identity, as for a real connection.
        ServerPlayer actor = new ServerPlayer(level.getServer(), level, profile,
                net.minecraft.server.level.ClientInformation.createDefault());
        actor.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(actor);
        ((xyz.nikitacartes.easyauth.interfaces.PlayerAuth) actor).easyAuth$setAuthenticated(true);
        actor.initInventoryMenu();
        actor.setGameMode(GameType.SURVIVAL);
        actor.setPos(.5, 80, .5);
        return actor;
    }

    private void open(ServerPlayer owner, InteractionHand hand) {
        require(CartographerBags.use(owner, hand).consumesAction()
                        && owner.containerMenu instanceof CartographerBagMenu,
                "bag use opens the native paged menu");
    }

    private static ItemStack map(ServerLevel level, int x, int z, int scale, byte color) {
        ItemStack stack = MapItem.create(level, x, z, (byte) scale, true, false);
        MapItemSavedData saved = MapItem.getSavedData(stack, level);
        Arrays.fill(saved.colors, color);
        saved.setDirty();
        return stack;
    }

    private static MapItemSavedData data(ItemStack map, ServerLevel level) {
        return MapItem.getSavedData(map, level);
    }

    private static void setInCell(ServerPlayer player, CartographerBags.Cell cell, int scale) {
        int width = 128 << scale;
        int chunkX = chunkForCell(cell.x(), width);
        int chunkZ = chunkForCell(cell.z(), width);
        player.setPos((chunkX << 4) + 8.5, 80, (chunkZ << 4) + 8.5);
    }

    private static int chunkForCell(int cell, int width) {
        int guess = Math.floorDiv(cell * width - 72, 16);
        for (int chunk = guess - 2; chunk <= guess + 2; chunk++) {
            if (Math.floorDiv((chunk << 4) + 72, width) == cell) return chunk;
        }
        throw new AssertionError("no player chunk resolves map cell " + cell + " at scale width " + width);
    }

    private static ItemStack polymerItem(ItemStack stack, ServerLevel level) {
        return eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(stack,
                PacketContext.get(), level.registryAccess());
    }

    private static boolean inventoryContains(ServerPlayer player, int mapId) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.has(DataComponents.MAP_ID) && stack.get(DataComponents.MAP_ID).id() == mapId) return true;
        }
        return false;
    }

    private static int nearbyFrames(ServerLevel level, ServerPlayer player) {
        return level.getEntitiesOfClass(ItemFrame.class,
                new AABB(player.getX() - 24, player.getY() - 16, player.getZ() - 24,
                        player.getX() + 24, player.getY() + 24, player.getZ() + 24)).size();
    }

    private static int collectPreviewColors(List<Packet<?>> packets, Set<Integer> colors) {
        int count = 0;
        for (Packet<?> packet : packets) count += collectPreviewPacket(packet, colors);
        return count;
    }
    private static int collectPreviewPacket(Packet<?> packet, Set<Integer> colors) {
        if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
            int count = 0;
            for (Packet<?> child : bundle.subPackets()) count += collectPreviewPacket(child, colors);
            return count;
        }
        if (!(packet instanceof ClientboundMapItemDataPacket map) || map.mapId().id() < 1_000_000_000) return 0;
        map.colorPatch().ifPresent(patch -> { for (byte color : patch.mapColors()) colors.add(Byte.toUnsignedInt(color)); });
        return 1;
    }

    private void checkCartographerTrade(ServerLevel level, ServerPlayer actor) {
        Villager villager = new Villager(EntityTypes.VILLAGER, level);
        villager.setVillagerData(villager.getVillagerData()
                .withProfession(level.registryAccess(), VillagerProfession.CARTOGRAPHER).withLevel(4));
        StoryTrades.prepare(villager, actor);
        var offers = villager.getOffers();
        if (offers.isEmpty()) offers.add(new MerchantOffer(new ItemCost(Items.PAPER, 24), new ItemStack(Items.EMERALD), 16, 5, .05F));
        require(offers.stream().noneMatch(offer -> offer.getResult().is(Content.CARTOGRAPHER_BAG)),
                "level-4 cartographer has no master bag trade");
        List<ItemStack> levelFourResults = offers.stream().map(offer -> offer.getResult().copy()).toList();
        villager.setVillagerData(villager.getVillagerData().withLevel(5));
        StoryTrades.prepare(villager, actor);
        StoryTrades.prepare(villager, actor);
        long bagOffers = offers.stream().filter(offer -> offer.getResult().is(Content.CARTOGRAPHER_BAG)).count();
        MerchantOffer bagOffer = offers.stream().filter(offer -> offer.getResult().is(Content.CARTOGRAPHER_BAG))
                .findFirst().orElseThrow(() -> new AssertionError("master cartographer bag offer missing"));
        require(bagOffers == 1 && bagOffer.getCostA().is(Items.EMERALD) && bagOffer.getCostA().getCount() == 16,
                "master cartographer adds exactly one 16-emerald bag offer");
        require(levelFourResults.size() <= offers.size()
                        && java.util.stream.IntStream.range(0, levelFourResults.size()).allMatch(index ->
                        ItemStack.isSameItemSameComponents(levelFourResults.get(index), offers.get(index).getResult())),
                "master trade addition preserves existing level-4 cartographer offers");
        checks.add("master cartographer offer price, idempotence, and level-4 offer preservation");
    }

    private static void writeCarrier(ServerLevel level, ItemStack bag) throws Exception {
        JsonObject saved = new JsonObject();
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        saved.add("carrier", ItemStack.CODEC.encodeStart(ops, bag).getOrThrow());
        saved.addProperty("id", CartographerBags.id(bag).orElseThrow().toString());
        saved.addProperty("mapA", CartographerBags.storage(level, CartographerBags.id(bag).orElseThrow())
                .get(0).get(DataComponents.MAP_ID).id());
        saved.addProperty("mapB", CartographerBags.storage(level, CartographerBags.id(bag).orElseThrow())
                .get(45).get(DataComponents.MAP_ID).id());
        saved.addProperty("mapScaleOne", bag.get(DataComponents.MAP_ID).id());
        Files.writeString(WORK.resolve(CARRIER_FILE), saved.toString());
    }

    private void trackingArrows(ServerLevel level, ServerPlayer owner, ServerPlayer other,
                               ProbePackets ownerPackets, ProbePackets otherPackets, CartographerBags.Storage storage,
                               int mapAId, int mapBId) {
        var mapA = MapItem.getSavedData(new net.minecraft.world.level.saveddata.maps.MapId(mapAId), level);
        var mapB = MapItem.getSavedData(new net.minecraft.world.level.saveddata.maps.MapId(mapBId), level);
        var position = net.minecraft.core.GlobalPos.of(level.dimension(),
                new BlockPos(mapA.centerX + 24, 64, mapA.centerZ + 24));
        var target = new SurveillanceCameras.Link(UUID.randomUUID().toString(), UUID.randomUUID(),
                net.minecraft.network.chat.Component.literal("Probe"), position, 1L, 45.0f);
        var cameraData = SurveillanceCameras.data(level.getServer());
        cameraData.links.put(target.id(), target);
        cameraData.setDirty();
        owner.getInventory().setItem(30, SurveillanceCameras.card(target));
        var ownerTargets = SurveillanceCameras.visibleLinks(owner);
        var otherTargets = SurveillanceCameras.visibleLinks(other);
        var authorized = TrackingMapArrows.arrows(mapA, ownerTargets);
        var unauthorized = TrackingMapArrows.arrows(mapA, otherTargets);
        require(authorized.size() == 1 && authorized.getFirst().type().equals(
                        net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME)
                        && authorized.getFirst().rot() == 2 && unauthorized.isEmpty(),
                "recipient with an active target gets its yaw pointer; a viewer without cards gets none");
        byte before = mapA.colors[0];
        var oldMapSlot=owner.getInventory().getItem(29).copy();
        var oldMarkerPosition=owner.position();float oldMarkerYaw=owner.getYRot();
        try {
            mapA.getHoldingPlayer(owner);mapA.getHoldingPlayer(other);
            mapA.setColor(0,0,(byte)(before == 1 ? 2 : 1));
            var nativeOwnerPacket = mapA.getUpdatePacket(new net.minecraft.world.level.saveddata.maps.MapId(mapAId), owner);
            var nativeOtherPacket = mapA.getUpdatePacket(new net.minecraft.world.level.saveddata.maps.MapId(mapAId), other);
            require(nativeOwnerPacket instanceof ClientboundMapItemDataPacket packet
                            && packet.colorPatch().isPresent()
                            && packet.decorations().orElse(List.of()).stream().anyMatch(marker -> marker.type().equals(
                                net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME)),
                    "native MapItemSavedData update packet combines colored pixels with the authorized pointer");
            require(nativeOtherPacket instanceof ClientboundMapItemDataPacket packet
                            && packet.decorations().orElse(List.of()).stream().noneMatch(marker -> marker.type().equals(
                                net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME)),
                    "native map packet never exposes that pointer to a viewer without a card");
        ItemFrame frame = new ItemFrame(level, new BlockPos(0, 80, 0), net.minecraft.core.Direction.NORTH);
        ItemStack framedMap = new ItemStack(Items.FILLED_MAP);
        framedMap.set(DataComponents.MAP_ID, new net.minecraft.world.level.saveddata.maps.MapId(mapAId));
        frame.setItem(framedMap, false);
        ownerPackets.sent.clear(); otherPackets.sent.clear();
        TrackingMapArrows.updateFrame(frame, List.of(owner, other));
        var framePointer = ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                .map(ClientboundMapItemDataPacket.class::cast)
                .filter(packet -> packet.mapId().id() == mapAId).findFirst().orElse(null);
        var otherFramePacket = otherPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                .map(ClientboundMapItemDataPacket.class::cast)
                .filter(packet -> packet.mapId().id() == mapAId).findFirst().orElse(null);
        var expectedFramePointer = authorized.getFirst();
        var ownerFrameDecorations = framePointer == null ? List.<net.minecraft.world.level.saveddata.maps.MapDecoration>of()
                : framePointer.decorations().orElse(List.of());
        var otherFrameDecorations = otherFramePacket == null ? List.<net.minecraft.world.level.saveddata.maps.MapDecoration>of()
                : otherFramePacket.decorations().orElse(List.of());
        require(framePointer != null && ownerFrameDecorations.contains(expectedFramePointer)
                        && !otherFrameDecorations.contains(expectedFramePointer),
                "native framed map sends the authorized yaw pointer only to its card holder; owner="
                        + ownerFrameDecorations + ", outsider=" + otherFrameDecorations);
        cameraData.links.put(target.id(), new SurveillanceCameras.Link(target.id(), target.entity(), target.name(),
                target.position(), target.installedAt(), 90.0f));
        ownerPackets.sent.clear();
        TrackingMapArrows.updateFrame(frame, List.of(owner, other));
        var rotatedFramePointer = ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                .map(ClientboundMapItemDataPacket.class::cast)
                .filter(packet -> packet.mapId().id() == mapAId).findFirst().orElse(null);
        require(rotatedFramePointer != null && rotatedFramePointer.decorations().orElse(List.of()).stream()
                        .anyMatch(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME)
                                && marker.rot() == 4),
                "native framed map updates target rotation without waiting for map decoration polling");
        var pencilLabel = net.minecraft.network.chat.Component.literal("Frame pencil probe");
        require(PencilMarks.markPixel(owner, framedMap, net.minecraft.world.item.DyeColor.RED,
                        pencilLabel, 64, 64).consumesAction(),
                "pencil mark is stored on the native framed map");
        ownerPackets.sent.clear(); otherPackets.sent.clear();
        TrackingMapArrows.updateFrame(frame, List.of(owner, other));
        var pencilFramePacket = ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                .map(ClientboundMapItemDataPacket.class::cast)
                .filter(packet -> packet.mapId().id() == mapAId).findFirst().orElse(null);
        require(pencilFramePacket != null && pencilFramePacket.decorations().orElse(List.of()).stream()
                        .anyMatch(marker -> marker.name().filter(pencilLabel::equals).isPresent())
                        && otherPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                        .map(ClientboundMapItemDataPacket.class::cast)
                        .filter(packet -> packet.mapId().id() == mapAId).anyMatch(packet -> packet.decorations()
                                .orElse(List.of()).stream().anyMatch(marker -> marker.name().filter(pencilLabel::equals).isPresent())),
                "native framed map pushes pencil decorations to its viewers without map polling");
        owner.getInventory().setItem(29,framedMap.copy());
        owner.setPos(mapA.centerX+5,80,mapA.centerZ+5);owner.setYRot(0);
        Items.FILLED_MAP.inventoryTick(owner.getInventory().getItem(29),level,owner,null);
        TrackingMapArrows.updateFrame(frame,List.of(owner,other));
        owner.setYRot(90);ownerPackets.sent.clear();
        Items.FILLED_MAP.inventoryTick(owner.getInventory().getItem(29),level,owner,null);
        TrackingMapArrows.updateFrame(frame,List.of(owner,other));
        require(ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                        .map(ClientboundMapItemDataPacket.class::cast).filter(packet->packet.mapId().id()==mapAId)
                        .flatMap(packet->packet.decorations().orElse(List.of()).stream())
                        .anyMatch(marker->marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.PLAYER)&&marker.rot()==4),
                "native white player pointer rotates immediately alongside personal tracking pointers");
        ownerPackets.sent.clear();
        TrackingMapArrows.updateFrame(frame, List.of(owner, other));
        require(ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                        .map(ClientboundMapItemDataPacket.class::cast)
                        .noneMatch(packet -> packet.mapId().id() == mapAId),
                "unchanged native frame pointers do not resend packets");
        mapA.removedFromFrame(frame.getPos(),frame.getId());
        } finally { mapA.setColor(0,0,before);owner.getInventory().setItem(29,oldMapSlot);
            owner.setPos(oldMarkerPosition);owner.setYRot(oldMarkerYaw); }
        var unrelated = TrackingMapArrows.arrows(mapB, List.of(target));
        require(unrelated.isEmpty(), "target outside a map gets no edge pointer on that map");
        var otherDimension = new SurveillanceCameras.Link(target.id(), UUID.randomUUID(), target.name(),
                net.minecraft.core.GlobalPos.of(net.minecraft.world.level.Level.NETHER, position.pos()), 1L, 45.0f);
        require(TrackingMapArrows.arrows(mapA, List.of(otherDimension)).isEmpty(),
                "target in another dimension produces no pointer");
        var stored = CartographerBags.visibleMaps(owner, List.of(target));
        require(stored.stream().anyMatch(map -> map.stack().get(DataComponents.MAP_ID).id() == mapAId),
                "target-cell lookup includes maps stored inside a carried cartographer bag");
        var base = new ArrayList<net.minecraft.world.level.saveddata.maps.MapDecoration>();
        mapA.getDecorations().forEach(base::add);
        var ownerPacketDecorations = TrackingMapArrows.overlay(mapA, base, ownerTargets);
        var outsiderPacketDecorations = TrackingMapArrows.overlay(mapA, base, otherTargets);
        require(ownerPacketDecorations.stream().anyMatch(marker -> marker.type().equals(
                        net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER))
                        && ownerPacketDecorations.size() == outsiderPacketDecorations.size() + 1,
                "recipient overlay preserves saved banner decorations and isolates the green pointer");
        ownerPackets.sent.clear(); otherPackets.sent.clear();
        TrackingMapArrows.updateMaps(owner);
        TrackingMapArrows.updateMaps(other);
        var authorizedPacket = ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                .map(ClientboundMapItemDataPacket.class::cast)
                .filter(packet -> packet.mapId().id() == mapAId).findFirst().orElse(null);
        require(authorizedPacket != null && authorizedPacket.decorations().orElse(List.of()).stream()
                        .anyMatch(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME))
                        && otherPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                        .map(ClientboundMapItemDataPacket.class::cast).noneMatch(packet -> packet.mapId().id() == mapAId),
                "native refresh sends the stored bag map pointer only to its authorized card holder");
        owner.getInventory().setItem(30, ItemStack.EMPTY);
        ownerPackets.sent.clear();
        TrackingMapArrows.updateMaps(owner);
        var clearedPacket = ownerPackets.sent.stream().filter(ClientboundMapItemDataPacket.class::isInstance)
                .map(ClientboundMapItemDataPacket.class::cast)
                .filter(packet -> packet.mapId().id() == mapAId).findFirst().orElse(null);
        require(SurveillanceCameras.visibleLinks(owner).isEmpty()
                        && TrackingMapArrows.arrows(mapA, SurveillanceCameras.visibleLinks(owner)).isEmpty()
                        && clearedPacket != null && clearedPacket.decorations().orElse(List.of()).stream()
                        .noneMatch(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME))
                        && clearedPacket.decorations().orElse(List.of()).stream().anyMatch(marker -> marker.type().equals(
                        net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_BANNER)),
                "removing the final card sends a clean map update that keeps saved banners");
        cameraData.links.remove(target.id());
        cameraData.revoked.add(target.id());
        cameraData.setDirty();
        var staleStorage = new net.minecraft.world.SimpleContainer(1);
        staleStorage.setItem(0, SurveillanceCameras.card(target));
        SurveillanceCameras.pruneContainer(staleStorage, level.getServer());
        var nestedCard = SurveillanceCameras.card(target);
        var staleBundle = new ItemStack(Items.BUNDLE);
        staleBundle.set(DataComponents.BUNDLE_CONTENTS, new net.minecraft.world.item.component.BundleContents(
                List.of(net.minecraft.world.item.ItemStackTemplate.fromStack(nestedCard.copy()))));
        SurveillanceCameras.pruneRevoked(staleBundle, level.getServer());
        var staleShulker = new ItemStack(Items.SHULKER_BOX);
        staleShulker.set(DataComponents.CONTAINER,
                net.minecraft.world.item.component.ItemContainerContents.fromItems(List.of(nestedCard.copy())));
        SurveillanceCameras.pruneRevoked(staleShulker, level.getServer());
        var staleCamera = new ItemStack(Content.SURVEILLANCE_CAMERA);
        SurveillanceCameras.addEntry(staleCamera, target.id());
        SurveillanceCameras.pruneRevoked(staleCamera, level.getServer());
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var savedRevocation = SurveillanceCameras.Data.CODEC.encodeStart(ops, cameraData).getOrThrow();
        var loadedRevocation = SurveillanceCameras.Data.CODEC.parse(ops, savedRevocation).getOrThrow();
        require(staleStorage.getItem(0).isEmpty()
                        && staleBundle.getOrDefault(DataComponents.BUNDLE_CONTENTS, net.minecraft.world.item.component.BundleContents.EMPTY)
                        .itemCopies().noneMatch(stack -> stack.is(Content.ENTITY_TRACKING_CARD))
                        && staleShulker.getOrDefault(DataComponents.CONTAINER, net.minecraft.world.item.component.ItemContainerContents.EMPTY)
                        .itemCopies().noneMatch(stack -> stack.is(Content.ENTITY_TRACKING_CARD))
                        && staleCamera.getOrDefault(SurveillanceCameras.ENTRIES, List.of()).isEmpty()
                        && loadedRevocation.revoked.contains(target.id()),
                "revoked card is purged from accessed storage and camera entries, and its tombstone survives saved-data round trip");
        require(java.util.stream.StreamSupport.stream(mapA.getDecorations().spliterator(), false)
                        .noneMatch(marker -> marker.type().equals(net.minecraft.world.level.saveddata.maps.MapDecorationTypes.FRAME)),
                "tracking pointers are packet-only and never enter saved map decorations");
        checks.add("tracking arrow yaw, privacy, authorization loss, dimension and edge filtering, bag-cell lookup");
        cameraData.revoked.remove(target.id()); cameraData.setDirty();
    }

    private void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        checks.add(message);
    }
}
