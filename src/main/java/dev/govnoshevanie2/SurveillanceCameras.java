package dev.govnoshevanie2;

import net.minecraft.ChatFormatting;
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
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.body.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.*;
import java.util.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Durable bug identities, item-bound access lists and owner-only remote views. */
public final class SurveillanceCameras {
    public static final Identifier ACTION = Govnoshevanie2.id("surveillance_camera");
    static final DataComponentType<List<String>> ENTRIES = Content.component("camera_entries", Codec.STRING.listOf());
    static final DataComponentType<String> CARD = Content.component("tracking_card", Codec.STRING);
    private static final DateTimeFormatter CARD_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy | HH:mm").withZone(ZoneId.of("Europe/Moscow"));
    static final AttachmentType<String> BUG = AttachmentRegistry.createPersistent(Govnoshevanie2.id("tracking_bug"), Codec.STRING);
    private static final AttachmentType<Boolean> PERSISTENCE = AttachmentRegistry.createPersistent(Govnoshevanie2.id("tracking_bug_original_persistence"), Codec.BOOL);
    private static final AttachmentType<List<String>> OWNED = AttachmentRegistry.create(Govnoshevanie2.id("owned_tracking_bugs"), builder -> builder.persistent(Codec.STRING.listOf()).copyOnDeath());
    private static final Map<UUID, LivingEntity> LOADED = new HashMap<>();
    private static final Map<ServerPlayer, Menu> MENUS = new IdentityHashMap<>();
    private record Menu(String nonce, long expires, ItemStack camera, List<String> entries) {}
    record Link(String id, UUID entity, Component name, GlobalPos position, long installedAt, float yaw) {
        static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Link::id), net.minecraft.core.UUIDUtil.CODEC.fieldOf("entity").forGetter(Link::entity),
                ComponentSerialization.CODEC.fieldOf("name").forGetter(Link::name), GlobalPos.CODEC.fieldOf("position").forGetter(Link::position),
                Codec.LONG.optionalFieldOf("installed_at", 0L).forGetter(Link::installedAt), Codec.FLOAT.optionalFieldOf("yaw", 0.0F).forGetter(Link::yaw)).apply(i, Link::new));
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
    static Link describe(String id, LivingEntity entity) { return new Link(id, entity.getUUID(), entity.getDisplayName().copy(),
            GlobalPos.of(entity.level().dimension(), entity.blockPosition()), System.currentTimeMillis(), entity.getYRot()); }
    static void remember(LivingEntity entity) {
        String id = bug(entity); if (id == null) return;
        var data = data(entity.level().getServer());
        var old = data.links.get(id);
        // A release/death tombstone wins over stale entity saves.
        if (old == null || !old.entity().equals(entity.getUUID())) { attached(entity).removeAttached(BUG); restorePersistence(entity); return; }
        var current = describe(id, entity);
        var next = new Link(id, old.entity(), old.name(), current.position(), old.installedAt(), current.yaw());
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
        if (bug(target) != null) { message(player, "already_attached"); return; }
        String id = UUID.randomUUID().toString();
        var link = describe(id, target);
        if (!giveCard(player, card(link), true)) { message(player, "card_delivery_failed"); return; }
        attached(target).setAttached(BUG, id); protectFromDespawn(target); var data = data(player.level().getServer());
        data.links.put(id, link); data.setDirty(); LOADED.put(target.getUUID(), target);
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
        if (!camera.is(Content.SURVEILLANCE_CAMERA) || !card.is(Content.ENTITY_TRACKING_CARD)) return false;
        String id = card.get(CARD);
        if (id == null || !data(player.level().getServer()).links.containsKey(id)) { message(player, "invalid_card"); return false; }
        if (camera.getOrDefault(ENTRIES, List.of()).contains(id)) { message(player, "already_in_camera"); return false; }
        addEntry(camera, id); card.shrink(1); MENUS.remove(player); sync(player); message(player, "imported"); return true;
    }
    public static void use(ServerPlayer player, InteractionHand hand) {
        var camera = player.getItemInHand(hand); if (!camera.is(Content.SURVEILLANCE_CAMERA) || player.isSpectator() || !player.isAlive()) return;
        var card = heldCard(player); if (!card.isEmpty()) { importCard(player, camera, card); return; }
        open(player, camera);
    }
    static void open(ServerPlayer player, ItemStack camera) {
        var data = data(player.level().getServer());
        List<String> entries = camera.getOrDefault(ENTRIES, List.<String>of()).stream().filter(data.links::containsKey).distinct().toList();
        camera.set(ENTRIES, entries);
        var menu = new Menu(UUID.randomUUID().toString(), player.level().getServer().overworld().getGameTime() + 1200, camera, entries); MENUS.put(player, menu);
        var body = new ArrayList<DialogBody>();
        for (String id : entries) {
            var link = data.links.get(id); var pos = link.position().pos();
            var row = Component.translatable("text.govnoshevanie2.camera.entry.inline", link.name(), pos.getX(), pos.getY(), pos.getZ(), link.position().dimension().identifier().toString())
                    .append(Component.literal(" "))
                    .append(icon(menu, id, "watch", "text.govnoshevanie2.camera.watch.tooltip", '\uE240'))
                    .append(Component.literal(" "))
                    .append(icon(menu, id, "export", "text.govnoshevanie2.camera.export.tooltip", '\uE241'));
            body.add(new PlainMessage(row, 380)); body.add(new PlainMessage(Component.literal(" "), 380));
        }
        if (entries.isEmpty()) body.add(new PlainMessage(Component.translatable("text.govnoshevanie2.camera.empty"), 380));
        var common = new CommonDialogData(Component.translatable("item.govnoshevanie2.surveillance_camera"), Optional.empty(), true, false, DialogAction.CLOSE, body, List.of());
        var exit = new ActionButton(new CommonButtonData(Component.translatable("gui.done"), 150), Optional.empty());
        player.connection.send(new ClientboundShowDialogPacket(Holder.direct(new NoticeDialog(common, exit))));
    }
    private static Component icon(Menu menu, String id, String action, String tooltip, char glyph) {
        var tag = new CompoundTag(); tag.putString("nonce", menu.nonce()); tag.putString("bug", id); tag.putString("action", action);
        return Component.literal(String.valueOf(glyph)).withStyle(style -> style.withFont(new FontDescription.Resource(Govnoshevanie2.id("surveillance_camera")))
                .withColor(ChatFormatting.WHITE).withoutShadow().withClickEvent(new ClickEvent.Custom(ACTION, Optional.of(tag)))
                .withHoverEvent(new HoverEvent.ShowText(Component.translatable(tooltip))));
    }
    public static void handle(ServerPlayer player, Optional<Tag> payload) {
        var menu = MENUS.get(player);
        var camera = heldCamera(player);
        if (menu == null || !player.isAlive() || player.isSpectator() || !ItemStack.isSameItemSameComponents(menu.camera(),camera)
                || menu.expires() < player.level().getServer().overworld().getGameTime() || payload.isEmpty() || !(payload.get() instanceof CompoundTag tag)
                || !menu.nonce().equals(tag.getStringOr("nonce", ""))) return;
        String id = tag.getStringOr("bug", "");
        if (!menu.entries().contains(id) || !camera.getOrDefault(ENTRIES, List.of()).contains(id)) return;
        var link = data(player.level().getServer()).links.get(id);
        if (link == null) { open(player, camera); return; }
        switch (tag.getStringOr("action", "")) {
            case "export" -> {
                if (!exportCard(player, camera, id)) { message(player, "card_delivery_failed"); return; }
                sync(player); MENUS.remove(player); message(player, "exported");
            }
            case "watch" -> {
                MENUS.remove(player); RemoteSurveillanceView.start(player, link);
            }
            default -> { }
        }
    }
    static boolean exportCard(ServerPlayer player, ItemStack camera, String id) {
        var link = data(player.level().getServer()).links.get(id);
        if (link == null || !camera.is(Content.SURVEILLANCE_CAMERA)
                || !camera.getOrDefault(ENTRIES, List.of()).contains(id)) return false;
        if (!giveCard(player, card(link), true)) return false;
        var entries = new ArrayList<>(camera.getOrDefault(ENTRIES, List.of()));
        entries.removeIf(id::equals); camera.set(ENTRIES, List.copyOf(entries));
        sync(player);
        return true;
    }
    static ItemStack card(Link link) {
        var stack = new ItemStack(Content.ENTITY_TRACKING_CARD);
        stack.set(CARD, link.id());
        var custom = new CompoundTag();
        custom.putLong("installed_at", link.installedAt());
        custom.putString("name", link.name().getString());
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(custom));
        var lore = new ArrayList<>(stack.getOrDefault(net.minecraft.core.component.DataComponents.LORE, net.minecraft.world.item.component.ItemLore.EMPTY).lines());
        lore.add(Component.translatable("item.govnoshevanie2.entity_tracking_card.target", link.name())
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withItalic(false)));
        Component timestamp = link.installedAt() > 0
                ? Component.literal(CARD_TIME.format(Instant.ofEpochMilli(link.installedAt())))
                : Component.translatable("item.govnoshevanie2.entity_tracking_card.unknown_date");
        lore.add(Component.translatable("item.govnoshevanie2.entity_tracking_card.installed", timestamp)
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withItalic(false)));
        stack.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lore));
        return stack;
    }
    private static boolean giveCard(ServerPlayer player, ItemStack card, boolean animatePickup) {
        ItemStack stored = card.copy();
        if (player.getInventory().add(stored)) {
            if (animatePickup) animatePickup(player, card);
            return true;
        }
        var drop = new ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), card.copy());
        drop.setDeltaMovement(player.getLookAngle().scale(0.1));
        return player.level().addFreshEntity(drop);
    }
    private static void animatePickup(ServerPlayer player, ItemStack stack) {
        var visual = new ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), stack.copy());
        player.connection.send(new ClientboundAddEntityPacket(visual.getId(), visual.getUUID(), visual.getX(), visual.getY(), visual.getZ(),
                visual.getXRot(), visual.getYRot(), visual.getType(), 0, visual.getDeltaMovement(), visual.getYHeadRot()));
        var metadata = visual.getEntityData().getNonDefaultValues();
        if (metadata != null && !metadata.isEmpty()) player.connection.send(new ClientboundSetEntityDataPacket(visual.getId(), metadata));
        player.connection.send(new ClientboundTakeItemEntityPacket(visual.getId(), player.getId(), stack.getCount()));
        player.connection.send(new ClientboundRemoveEntitiesPacket(visual.getId()));
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, 1.0F);
    }
    static List<Link> visibleLinks(ServerPlayer viewer) {
        var data = data(viewer.level().getServer());
        var ids = new LinkedHashSet<String>();
        var inventory = viewer.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) collectVisibleIds(inventory.getItem(slot), ids);
        collectVisibleIds(viewer.getOffhandItem(), ids);
        var result = new LinkedHashMap<UUID, Link>();
        for (String id : ids) {
            var link = data.links.get(id);
            if (link == null) continue;
            result.putIfAbsent(link.entity(), link);
        }
        return List.copyOf(result.values());
    }
    static LivingEntity loadedTarget(Link link) {
        var entity = LOADED.get(link.entity());
        return entity != null && !entity.isRemoved() && entity.isAlive() && link.id().equals(bug(entity)) ? entity : null;
    }
    public static boolean hasTrackingCard(ServerPlayer viewer) {
        var inventory = viewer.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++)
            if (inventory.getItem(slot).is(Content.ENTITY_TRACKING_CARD)) return true;
        return viewer.getOffhandItem().is(Content.ENTITY_TRACKING_CARD);
    }
    private static void collectVisibleIds(ItemStack stack, Set<String> ids) {
        if (stack.is(Content.ENTITY_TRACKING_CARD)) {
            String id = stack.get(CARD); if (id != null) ids.add(id);
        } else if (stack.is(Content.SURVEILLANCE_CAMERA)) ids.addAll(stack.getOrDefault(ENTRIES, List.of()));
    }
    static void message(ServerPlayer player, String suffix) { player.sendSystemMessage(Component.translatable("text.govnoshevanie2.camera." + suffix)); }
    private static void sync(ServerPlayer player) { player.inventoryMenu.broadcastChanges(); player.containerMenu.broadcastChanges(); }
}
