package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.NoticeDialog;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Native server regression for physical tracking-bug revocation and lazy storage cleanup. */
public final class TrackingRevocationProbe implements ModInitializer {
    private static final BlockPos CHEST = new BlockPos(36, 249, 32);
    private static final AABB AREA = new AABB(28, 246, 28, 40, 260, 40);
    private final Path report = Path.of(System.getProperty("gv2.edgeReport"));
    private final List<String> checks = new ArrayList<>();
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private final Set<UUID> foreignDrops = new LinkedHashSet<>();
    private ServerLevel level;
    private MinecraftServer server;
    private ServerPlayer player;
    private Cow target;
    private ChestBlockEntity chest;
    private boolean wasForced;
    private boolean done;
    private boolean armed;
    private int age;
    private String bugId;
    private ItemStack camera;
    private static final class CountingContainer extends net.minecraft.world.SimpleContainer {
        int reads;
        CountingContainer() { super(9); }
        @Override public ItemStack getItem(int slot) { reads++; return super.getItem(slot); }
    }
    private final CountingContainer idleStorage = new CountingContainer();
    private int originalBugDrops;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.overworld();
            long chunk = ChunkPos.pack(2, 2);
            wasForced = level.getForceLoadedChunks().contains(chunk);
            if (!wasForced) level.setChunkForced(2, 2, true);
            ServerTickEvents.END_SERVER_TICK.register(ticking -> {
                if (ticking == server && !done) tick();
            });
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!done) finish(new AssertionError("server stopped before revocation probe completed"));
        });
    }

    private void tick() {
        try {
            if (++age > 200) throw new AssertionError("revocation fixture timeout");
            if (!armed) { setup(); armed = true; return; }
            if (SurveillanceCameras.bug(target) != null) return;
            verifyRevocation();
            finish(null);
        } catch (Throwable failure) {
            failure.printStackTrace();
            finish(failure);
        }
    }

    private void setup() {
        level.getChunk(2, 2);
        for (int x = 30; x <= 38; x++) for (int z = 30; z <= 34; z++) {
            var pos = new BlockPos(x, 249, z);
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new AssertionError("occupied revocation fixture block " + pos);
            blocks.put(pos, level.getBlockState(pos));
        }
        for (var item : level.getEntitiesOfClass(ItemEntity.class, AREA)) foreignDrops.add(item.getUUID());

        var profile = new GameProfile(UUID.randomUUID(), "GV2RevokeProbe");
        ProbeActors.create(level, profile).discard();
        player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        new ProbePackets(player);
        player.initInventoryMenu();
        server.getPlayerList().getPlayers().add(player);
        level.addNewPlayer(player);
        player.setPos(37.5, 250, 32.5);
        player.setHealth(20);

        for (int x = 31; x <= 33; x++) for (int z = 31; z <= 33; z++)
            level.setBlock(new BlockPos(x, 249, z), Blocks.LODESTONE.defaultBlockState(), 3);
        level.setBlock(CHEST, Blocks.CHEST.defaultBlockState(), 3);
        chest = (ChestBlockEntity) level.getBlockEntity(CHEST);
        if (chest == null) throw new AssertionError("fixture chest block entity missing");

        target = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        if (target == null) throw new AssertionError("could not create fixture cow");
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setPos(32.5, 250, 32.5);
        target.setOnGround(false);
        if (!level.addFreshEntity(target)) throw new AssertionError("fixture cow was rejected");

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Content.TRACKING_BUG));
        SurveillanceCameras.attach(player, net.minecraft.world.InteractionHand.MAIN_HAND, target);
        bugId = SurveillanceCameras.bug(target);
        if (bugId == null) throw new AssertionError("native attach did not assign a bug id");
        var link = SurveillanceCameras.data(server).links.get(bugId);
        SurveillanceCameras.data(server).links.put(bugId, new SurveillanceCameras.Link(link.id(), link.entity(),
                net.minecraft.network.chat.Component.literal("RevocationTarget"), link.position(), link.installedAt(), link.yaw()));
        SurveillanceCameras.data(server).setDirty();
        var card = findCard(player);
        require(card != null, "native attachment creates the physical creature card");
        idleStorage.setItem(0, card.copy());
        SurveillanceCameras.pruneContainer(idleStorage, server);
        int initialReads = idleStorage.reads;
        for (int i = 0; i < 1000; i++) SurveillanceCameras.pruneContainer(idleStorage, server);
        require(idleStorage.reads == initialReads,
                "unchanged revocation state does not rescan idle container contents on hopper transfers");

        player.getInventory().setItem(20, card.copy());
        player.getEnderChestInventory().setItem(0, card.copy());
        chest.setItem(0, card.copy());
        var bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS,
                new BundleContents(List.of(ItemStackTemplate.fromStack(card.copy()))));
        player.getInventory().setItem(21, bundle);
        var shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(card.copy())));
        player.getInventory().setItem(22, shulker);

        player.openMenu(chest);
        camera = new ItemStack(Content.SURVEILLANCE_CAMERA);
        SurveillanceCameras.addEntry(camera, bugId);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, camera);
        SurveillanceCameras.open(player, camera);
        require(dialog().common().body().size() == 2 && dialogContains("RevocationTarget"),
                "camera dialog initially contains the attached target row");
        link = SurveillanceCameras.data(server).links.get(bugId);
        RemoteSurveillanceView.start(player, link);
        require(RemoteSurveillanceView.active(player), "native remote surveillance session starts for the target");
        originalBugDrops = bugDrops();
        target.setOnGround(true);
    }

    private void verifyRevocation() {
        SurveillanceCameras.pruneContainer(idleStorage, server);
        require(idleStorage.getItem(0).isEmpty(), "new revocation invalidates the previously checked container cache");
        require(SurveillanceCameras.data(server).revoked.contains(bugId)
                        && !SurveillanceCameras.data(server).links.containsKey(bugId) && target.isAlive(),
                "lodestone platform removes the live link and persists its revocation tombstone");
        require(!target.isPersistenceRequired(), "platform release restores the mob's original persistence");
        require(!RemoteSurveillanceView.active(player) && RemoteSurveillanceView.leaseCount() == 0,
                "platform release immediately stops surveillance and releases its chunk leases");
        require(findCard(player) == null && !containsCard(player.getEnderChestInventory())
                        && !containsCard(chest) && !containsCard(player.containerMenu),
                "revoked cards disappear from player, ender chest, opened chest and nested bundle or shulker storage");
        require(camera.getOrDefault(SurveillanceCameras.ENTRIES, List.of()).isEmpty(),
                "camera tracking entry is removed with its target");
        require(dialog().common().body().size() == 1 && !dialogContains("RevocationTarget"),
                "open camera dialog immediately removes the revoked target row");
        require(bugDrops() == originalBugDrops + 1,
                "stepping onto the complete 3x3 lodestone platform drops exactly one tracking bug");

        SurveillanceCameras.releaseBug(target);
        require(bugDrops() == originalBugDrops + 1, "repeated release cannot duplicate the dropped bug");
        target.hurtServer(level, level.damageSources().genericKill(), 1000);
        require(bugDrops() == originalBugDrops + 1,
                "death after revocation cannot produce a second tracking bug");
    }

    private ItemStack findCard(ServerPlayer owner) {
        for (int slot = 0; slot < owner.getInventory().getContainerSize(); slot++) {
            var stack = owner.getInventory().getItem(slot);
            if (stack.is(Content.ENTITY_TRACKING_CARD) && bugId.equals(stack.get(SurveillanceCameras.CARD))) return stack;
        }
        return null;
    }

    private boolean containsCard(net.minecraft.world.Container container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++)
            if (containsCard(container.getItem(slot), 0)) return true;
        return false;
    }
    private boolean containsCard(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        for (var slot : menu.slots) if (containsCard(slot.getItem(), 0)) return true;
        return containsCard(menu.getCarried(), 0);
    }
    private boolean containsCard(ItemStack stack, int depth) {
        if (stack.isEmpty() || depth > 16) return false;
        if (stack.is(Content.ENTITY_TRACKING_CARD) && bugId.equals(stack.get(SurveillanceCameras.CARD))) return true;
        return containsCard(stack, DataComponents.CONTAINER, depth)
                || containsCard(stack, DataComponents.BUNDLE_CONTENTS, depth)
                || containsCard(stack, DataComponents.CHARGED_PROJECTILES, depth);
    }
    private <T extends ContainerComponent<T>> boolean containsCard(ItemStack stack, DataComponentType<T> type, int depth) {
        var contents = stack.get(type);
        return contents != null && contents.itemCopies().anyMatch(child -> containsCard(child, depth + 1));
    }

    private int bugDrops() {
        return level.getEntitiesOfClass(ItemEntity.class, AREA).stream()
                .filter(item -> !foreignDrops.contains(item.getUUID()) && item.getItem().is(Content.TRACKING_BUG))
                .mapToInt(item -> item.getItem().getCount()).sum();
    }

    private NoticeDialog dialog() {
        var packets = ((ProbePackets) player.connection).sent;
        return (NoticeDialog) packets.stream().filter(ClientboundShowDialogPacket.class::isInstance)
                .map(ClientboundShowDialogPacket.class::cast).map(packet -> packet.dialog().value())
                .reduce((first, second) -> second).orElseThrow(() -> new AssertionError("camera dialog packet missing"));
    }
    private boolean dialogContains(String text) {
        for (var body : dialog().common().body()) if (body instanceof PlainMessage message) {
            var found = message.contents().visit((style, contents) ->
                    contents.contains(text) ? java.util.Optional.of(true) : java.util.Optional.empty(), Style.EMPTY);
            if (found.isPresent()) return true;
        }
        return false;
    }

    private void require(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        checks.add(label);
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        try {
            if (player != null) {
                RemoteSurveillanceView.stop(player);
                player.closeContainer();
                player.getInventory().clearContent();
                player.getEnderChestInventory().clearContent();
                server.getPlayerList().getPlayers().remove(player);
                player.discard();
            }
            if (target != null && !target.isRemoved()) target.discard();
            for (var item : level.getEntitiesOfClass(ItemEntity.class, AREA))
                if (!foreignDrops.contains(item.getUUID())) item.discard();
            if (chest != null && !chest.isRemoved()) chest.clearContent();
            for (var entry : blocks.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (!wasForced) level.setChunkForced(2, 2, false);
        } catch (Throwable cleanup) {
            if (failure == null) failure = cleanup;
            cleanup.printStackTrace();
        }
        try {
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("status", failure == null ? "PASS" : "FAIL");
            output.put("checks", checks);
            output.put("error", failure == null ? "" : failure.toString());
            Files.writeString(report, new GsonBuilder().setPrettyPrinting().create().toJson(output));
        } catch (Throwable outputFailure) { outputFailure.printStackTrace(); }
    }
}
