package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.*;
import net.minecraft.server.level.*;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.*;
import java.util.*;

/** Durable bug identities, item-bound access lists and owner-only remote views. */
public final class SurveillanceCameras {
    public static final Identifier ACTION = Govnoshevanie2.id("surveillance_camera");
    static final DataComponentType<List<String>> ENTRIES = Content.component("camera_entries", Codec.STRING.listOf());
    static final DataComponentType<String> CARD = Content.component("tracking_card", Codec.STRING);
    static final AttachmentType<String> BUG = AttachmentRegistry.createPersistent(Govnoshevanie2.id("tracking_bug"), Codec.STRING);
    private static final AttachmentType<Boolean> PERSISTENCE = AttachmentRegistry.createPersistent(Govnoshevanie2.id("tracking_bug_original_persistence"), Codec.BOOL);
    private static final AttachmentType<List<String>> OWNED = AttachmentRegistry.create(Govnoshevanie2.id("owned_tracking_bugs"), builder -> builder.persistent(Codec.STRING.listOf()).copyOnDeath());
    private static final Map<UUID, LivingEntity> LOADED = new HashMap<>();
    private static final Map<ServerPlayer, Menu> MENUS = new IdentityHashMap<>();
    private record Menu(String nonce, long expires, ItemStack camera, List<String> entries) {}
    record Link(String id, UUID entity, Component name, GlobalPos position) {
        static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Link::id), net.minecraft.core.UUIDUtil.CODEC.fieldOf("entity").forGetter(Link::entity),
                ComponentSerialization.CODEC.fieldOf("name").forGetter(Link::name), GlobalPos.CODEC.fieldOf("position").forGetter(Link::position)).apply(i, Link::new));
    }
    static final class Data extends SavedData {
        static final Codec<Data> CODEC = Link.CODEC.listOf().xmap(Data::new, Data::links);
        static final SavedDataType<Data> TYPE = new SavedDataType<>(Govnoshevanie2.id("tracking_bugs"), () -> new Data(List.of()), CODEC, DataFixTypes.LEVEL);
        final Map<String, Link> links = new LinkedHashMap<>();
        Data(List<Link> entries) { for (var link : entries) links.put(link.id(), link); }
        List<Link> links() { return List.copyOf(links.values()); }
    }
    private SurveillanceCameras() {}
    static Data data(MinecraftServer server) { return server.overworld().getDataStorage().computeIfAbsent(Data.TYPE); }
    private static AttachmentTarget attached(Entity entity) { return (AttachmentTarget) entity; }
    static String bug(Entity entity) { return attached(entity).getAttached(BUG); }
    static Link describe(String id, LivingEntity entity) { return new Link(id, entity.getUUID(), entity.getDisplayName().copy(), GlobalPos.of(entity.level().dimension(), entity.blockPosition())); }
    static void remember(LivingEntity entity) {
        String id = bug(entity); if (id == null) return;
        var data = data(entity.level().getServer());
        var old = data.links.get(id);
        // A release/death tombstone wins over stale entity saves.
        if (old == null || !old.entity().equals(entity.getUUID())) { attached(entity).removeAttached(BUG); restorePersistence(entity); return; }
        var next = describe(id, entity);
        if (!next.equals(old)) { data.links.put(id, next); data.setDirty(); }
    }
    public static void initialize() {
        RemoteSurveillanceView.initialize();
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof LivingEntity living && bug(entity) != null) { remember(living); if (bug(living) != null) { protectFromDespawn(living); LOADED.put(entity.getUUID(), living); } }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof LivingEntity living && bug(entity) != null
                    && (entity.getRemovalReason() == Entity.RemovalReason.DISCARDED || entity.getRemovalReason() == Entity.RemovalReason.KILLED)) {
                releaseBug(living, entity.getRemovalReason() == Entity.RemovalReason.KILLED); return;
            }
            if (entity instanceof LivingEntity living && LOADED.get(entity.getUUID()) == entity) { remember(living); LOADED.remove(entity.getUUID(), living); }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (bug(entity) != null) releaseBug(entity);
            if (entity instanceof ServerPlayer player) RemoteSurveillanceView.stop(player);
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
            if (pairUse(player, hand).consumesAction()) return InteractionResult.SUCCESS;
            if (player.getItemInHand(hand).is(Content.SURVEILLANCE_CAMERA)) {
                use(serverPlayer, hand);return InteractionResult.SUCCESS;
            }
            if (!player.getItemInHand(hand).is(Content.TRACKING_BUG)) return InteractionResult.PASS;
            if (entity instanceof LivingEntity living && !(entity instanceof ArmorStand) && !(entity instanceof Mannequin)) attach(serverPlayer, hand, living);
            else message(serverPlayer, "invalid_target");
            return InteractionResult.SUCCESS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            var paired=pairUse(player,hand);if(paired.consumesAction())return paired;
            if(player instanceof ServerPlayer serverPlayer && player.getItemInHand(hand).is(Content.SURVEILLANCE_CAMERA)) {
                use(serverPlayer,hand);return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register(SurveillanceCameras::pairUse);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { MENUS.remove(handler.player); RemoteSurveillanceView.stop(handler.player); });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 10 == 0) {
                for (var entity : List.copyOf(LOADED.values())) {
                    if (entity.isRemoved()) { LOADED.remove(entity.getUUID(), entity); continue; }
                    if (!entity.isAlive() || lodestoneFloor(entity)) releaseBug(entity); else remember(entity);
                }
                MENUS.entrySet().removeIf(e -> e.getValue().expires() < server.overworld().getGameTime());
            }
            RemoteSurveillanceView.tick();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> RemoteSurveillanceView.stopAll());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { LOADED.clear(); MENUS.clear(); });
    }
    private static InteractionResult pairUse(net.minecraft.world.entity.player.Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        ItemStack camera = heldCamera(serverPlayer), card = heldCard(serverPlayer);
        if (camera.isEmpty() || card.isEmpty()) return InteractionResult.PASS;
        importCard(serverPlayer, camera, card); return InteractionResult.SUCCESS;
    }
    // Signature shared with UseItemCallback's level-aware callback.
    private static InteractionResult pairUse(net.minecraft.world.entity.player.Player player, net.minecraft.world.level.Level level, InteractionHand hand) { return pairUse(player, hand); }
    static ItemStack heldCamera(ServerPlayer player) {
        if (player.getMainHandItem().is(Content.SURVEILLANCE_CAMERA)) return player.getMainHandItem();
        return player.getOffhandItem().is(Content.SURVEILLANCE_CAMERA) ? player.getOffhandItem() : ItemStack.EMPTY;
    }
    private static ItemStack heldCard(ServerPlayer player) {
        if (player.getMainHandItem().is(Content.ENTITY_TRACKING_CARD)) return player.getMainHandItem();
        return player.getOffhandItem().is(Content.ENTITY_TRACKING_CARD) ? player.getOffhandItem() : ItemStack.EMPTY;
    }
    static ItemStack inventoryCamera(ServerPlayer player) {
        var held = heldCamera(player); if (!held.isEmpty()) return held;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) { var stack = player.getInventory().getItem(i); if (stack.is(Content.SURVEILLANCE_CAMERA)) return stack; }
        return ItemStack.EMPTY;
    }
    static void attach(ServerPlayer player, InteractionHand hand, LivingEntity target) {
        if (player.isSpectator() || !player.isAlive() || !target.isAlive() || !player.getItemInHand(hand).is(Content.TRACKING_BUG)) return;
        var camera = inventoryCamera(player);
        if (bug(target) != null) { message(player, "already_attached"); return; }
        String id = UUID.randomUUID().toString();
        attached(target).setAttached(BUG, id); protectFromDespawn(target); var data = data(player.level().getServer());
        data.links.put(id, describe(id, target)); data.setDirty(); LOADED.put(target.getUUID(), target);
        var owned = new ArrayList<>(attached(player).getAttachedOrElse(OWNED, List.of())); owned.add(id); attached(player).setAttached(OWNED, List.copyOf(owned));
        if (!camera.isEmpty()) addEntry(camera, id);
        player.getItemInHand(hand).shrink(1); sync(player); message(player, "attached");
    }
    static void addEntry(ItemStack camera, String id) {
        var entries = new ArrayList<>(camera.getOrDefault(ENTRIES, List.of()));
        if (!entries.contains(id)) { entries.add(id); camera.set(ENTRIES, List.copyOf(entries)); }
    }
    private static void protectFromDespawn(LivingEntity entity) {
        if (entity instanceof Mob mob) {
            if (attached(mob).getAttached(PERSISTENCE) == null) attached(mob).setAttached(PERSISTENCE, mob.isPersistenceRequired());
            mob.setPersistenceRequired();
        }
    }
    private static void restorePersistence(LivingEntity entity) {
        Boolean original = attached(entity).getAttached(PERSISTENCE); attached(entity).removeAttached(PERSISTENCE);
        if (entity instanceof Mob mob && original != null && !original && !mob.hasCustomName())
            ((dev.govnoshevanie2.mixin.SurveillanceViewMixin.MobPersistence)(Object)mob).gv2$cameraPersistence(false);
    }
    static void releaseBug(LivingEntity entity) { releaseBug(entity, true); }
    private static void releaseBug(LivingEntity entity, boolean drop) {
        String id = bug(entity); if (id == null) return;
        attached(entity).removeAttached(BUG); restorePersistence(entity); LOADED.remove(entity.getUUID(), entity);
        var data = data(entity.level().getServer()); var link = data.links.remove(id); data.setDirty();
        RemoteSurveillanceView.stopTarget(id);
        if (drop && link != null) entity.level().addFreshEntity(new ItemEntity(entity.level(), entity.getX(), entity.getY(), entity.getZ(), new ItemStack(Content.TRACKING_BUG)));
    }
    private static boolean lodestoneFloor(LivingEntity entity) {
        if (!entity.onGround()) return false;
        var center = entity.blockPosition().below();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            var pos = center.offset(x, 0, z);
            if (!entity.level().hasChunkAt(pos) || !entity.level().getBlockState(pos).is(Blocks.LODESTONE)) return false;
        }
        return true;
    }
    static boolean importCard(ServerPlayer player, ItemStack camera, ItemStack card) {
        String id = card.get(CARD);
        if (id == null || !data(player.level().getServer()).links.containsKey(id)) { message(player, "invalid_card"); return false; }
        addEntry(camera, id); MENUS.remove(player); sync(player); message(player, "imported"); return true;
    }
    public static void use(ServerPlayer player, InteractionHand hand) {
        var camera = player.getItemInHand(hand); if (!camera.is(Content.SURVEILLANCE_CAMERA) || player.isSpectator() || !player.isAlive()) return;
        var card = heldCard(player); if (!card.isEmpty()) { importCard(player, camera, card); return; }
        open(player, camera);
    }
    static void open(ServerPlayer player, ItemStack camera) {
        var data = data(player.level().getServer());
        var owned = attached(player).getAttachedOrElse(OWNED, List.of()).stream().filter(data.links::containsKey).toList();
        attached(player).setAttached(OWNED, owned);
        for (String id : owned) addEntry(camera, id);
        List<String> entries = camera.getOrDefault(ENTRIES, List.<String>of()).stream().filter(data.links::containsKey).distinct().toList();
        camera.set(ENTRIES, entries);
        var menu = new Menu(UUID.randomUUID().toString(), player.level().getServer().overworld().getGameTime() + 1200, camera, entries); MENUS.put(player, menu);
        var buttons = new ArrayList<ActionButton>(); var body = new ArrayList<DialogBody>();
        for (String id : entries) {
            var link = data.links.get(id); var pos = link.position().pos();
            body.add(new PlainMessage(Component.translatable("text.govnoshevanie2.camera.entry", link.name(), pos.getX(), pos.getY(), pos.getZ(), link.position().dimension().identifier().toString()), 380));
            buttons.add(button(Component.translatable("text.govnoshevanie2.camera.watch", link.name()), menu, id, "watch"));
            buttons.add(button(Component.translatable("text.govnoshevanie2.camera.export", link.name()), menu, id, "export"));
        }
        if (entries.isEmpty()) body.add(new PlainMessage(Component.translatable("text.govnoshevanie2.camera.empty"), 380));
        var common = new CommonDialogData(Component.translatable("item.govnoshevanie2.surveillance_camera"), Optional.empty(), true, false, DialogAction.CLOSE, body, List.of());
        var exit = new ActionButton(new CommonButtonData(Component.translatable("gui.done"), 150), Optional.empty());
        player.connection.send(new ClientboundShowDialogPacket(Holder.direct(new MultiActionDialog(common, buttons, Optional.of(exit), 2))));
    }
    private static ActionButton button(Component label, Menu menu, String id, String action) {
        var tag = new CompoundTag(); tag.putString("nonce", menu.nonce()); tag.putString("bug", id); tag.putString("action", action);
        return new ActionButton(new CommonButtonData(label, 190), Optional.of(new StaticAction(new ClickEvent.Custom(ACTION, Optional.of(tag)))));
    }
    public static void handle(ServerPlayer player, Optional<Tag> payload) {
        var menu = MENUS.get(player);
        if (menu == null || !player.isAlive() || player.isSpectator() || menu.camera() != heldCamera(player)
                || menu.expires() < player.level().getServer().overworld().getGameTime() || payload.isEmpty() || !(payload.get() instanceof CompoundTag tag)
                || !menu.nonce().equals(tag.getStringOr("nonce", ""))) return;
        String id = tag.getStringOr("bug", "");
        if (!menu.entries().contains(id) || !menu.camera().getOrDefault(ENTRIES, List.of()).contains(id)) return;
        var link = data(player.level().getServer()).links.get(id);
        if (link == null) { open(player, menu.camera()); return; }
        switch (tag.getStringOr("action", "")) {
            case "export" -> { var card = new ItemStack(Content.ENTITY_TRACKING_CARD); card.set(CARD, id); player.getInventory().placeItemBackInInventory(card, net.minecraft.util.Prediction.SERVER_ONLY); sync(player); MENUS.remove(player); message(player, "exported"); }
            case "watch" -> {
                if (!link.position().dimension().equals(player.level().dimension())) { message(player, "other_dimension"); return; }
                MENUS.remove(player); RemoteSurveillanceView.start(player, link);
            }
            default -> { }
        }
    }
    static void message(ServerPlayer player, String suffix) { player.sendSystemMessage(Component.translatable("text.govnoshevanie2.camera." + suffix)); }
    private static void sync(ServerPlayer player) { player.inventoryMenu.broadcastChanges(); player.containerMenu.broadcastChanges(); }
}
