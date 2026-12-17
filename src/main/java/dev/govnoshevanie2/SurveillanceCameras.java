package dev.govnoshevanie2;

import net.minecraft.ChatFormatting;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mojang.datafixers.util.Either;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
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
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.world.phys.HitResult;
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
    static final AttachmentType<String> BUG = AttachmentRegistry.create(Govnoshevanie2.id("tracking_bug"), builder -> builder.persistent(Codec.STRING).copyOnDeath());
    private static final AttachmentType<Boolean> PERSISTENCE = AttachmentRegistry.createPersistent(Govnoshevanie2.id("tracking_bug_original_persistence"), Codec.BOOL);
    private static final AttachmentType<List<String>> OWNED = AttachmentRegistry.create(Govnoshevanie2.id("owned_tracking_bugs"), builder -> builder.persistent(Codec.STRING.listOf()).copyOnDeath());
    private static final Map<UUID, Entity> LOADED = new HashMap<>();
    private static final Set<Entity> REMOVAL_RELEASES = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<String, UUID> TRANSFERS = new HashMap<>();
    private static final Map<ServerPlayer, Menu> MENUS = new IdentityHashMap<>();
    private static final Map<ServerLevel, LinkedHashMap<Long, net.minecraft.world.level.chunk.LevelChunk>> STORAGE_LOADS = new IdentityHashMap<>();
    private record Pruned(Data data, long revision) {}
    private static final Map<Container, Pruned> PRUNED = new WeakHashMap<>();
    private record Menu(String nonce, long expires, ItemStack camera, List<String> entries) {}
    record Link(String id, UUID entity, Component name, GlobalPos position, long installedAt, float yaw) {
        static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Link::id), net.minecraft.core.UUIDUtil.CODEC.fieldOf("entity").forGetter(Link::entity),
                ComponentSerialization.CODEC.fieldOf("name").forGetter(Link::name), GlobalPos.CODEC.fieldOf("position").forGetter(Link::position),
                Codec.LONG.optionalFieldOf("installed_at", 0L).forGetter(Link::installedAt), Codec.FLOAT.optionalFieldOf("yaw", 0.0F).forGetter(Link::yaw)).apply(i, Link::new));
    }
    static final class Data extends SavedData {
        private record Saved(List<Link> links, List<String> revoked) {
            static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Link.CODEC.listOf().fieldOf("links").forGetter(Saved::links),
                    Codec.STRING.listOf().optionalFieldOf("revoked", List.of()).forGetter(Saved::revoked)).apply(i, Saved::new));
        }
        static final Codec<Data> CODEC = Codec.either(Saved.CODEC, Link.CODEC.listOf()).xmap(
                saved -> saved.map(value -> new Data(value.links(), value.revoked()), Data::new),
                data -> Either.left(data.saved()));
        static final SavedDataType<Data> TYPE = new SavedDataType<>(Govnoshevanie2.id("tracking_bugs"), () -> new Data(List.of()), CODEC, DataFixTypes.LEVEL);
        final Map<String, Link> links = new LinkedHashMap<>();
        final Set<String> revoked = new HashSet<>();
        long revision;
        Data(List<Link> entries) { this(entries, List.of()); }
        Data(List<Link> entries, List<String> revoked) { for (var link : entries) links.put(link.id(), link); this.revoked.addAll(revoked); }
        List<Link> links() { return List.copyOf(links.values()); }
        Saved saved() { return new Saved(links(), List.copyOf(revoked)); }
    }
    private SurveillanceCameras() {}
    static Data data(MinecraftServer server) { return server.overworld().getDataStorage().computeIfAbsent(Data.TYPE); }
    private static AttachmentTarget attached(Entity entity) { return (AttachmentTarget) entity; }
    static String bug(Entity entity) { return attached(entity).getAttached(BUG); }
    static Link describe(String id, Entity entity) { return new Link(id, entity.getUUID(), entity.getName().copy(),
            GlobalPos.of(entity.level().dimension(), entity.blockPosition()), System.currentTimeMillis(), entity.getYRot()); }
    static void remember(Entity entity) {
        String id = bug(entity); if (id == null) return;
        var data = data(entity.level().getServer());
        var old = data.links.get(id);
        // A release/death tombstone wins over stale entity saves.
        if (old != null && !old.entity().equals(entity.getUUID())) {
            UUID transfer = TRANSFERS.get(id);
            if (old.entity().equals(transfer)) {
                TRANSFERS.remove(id);
                var current = describe(id, entity);
                data.links.put(id, new Link(id, entity.getUUID(), old.name(), current.position(), old.installedAt(), current.yaw()));
                data.setDirty();
                return;
            }
        }
        if (old == null || !old.entity().equals(entity.getUUID())) {
            attached(entity).removeAttached(BUG); if (entity instanceof LivingEntity living) restorePersistence(living);
            if (data.revoked.add(id)) data.setDirty();
            RemoteSurveillanceView.stopTarget(id); refreshMenus(id); return;
        }
        TRANSFERS.remove(id);
        var current = describe(id, entity);
        var next = new Link(id, old.entity(), old.name(), current.position(), old.installedAt(), current.yaw());
        if (!next.equals(old)) { data.links.put(id, next); data.setDirty(); }
    }
    public static void initialize() {
        RemoteSurveillanceView.initialize();
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            pruneContainer(handler.player.getInventory(), server);
            pruneContainer(handler.player.getEnderChestInventory(), server);
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            if (entity instanceof ItemEntity item) pruneRevoked(item.getItem(), level.getServer());
            if (bug(entity) != null) { remember(entity); if (bug(entity) != null) { if (entity instanceof LivingEntity living) protectFromDespawn(living); LOADED.put(entity.getUUID(), entity); } }
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            // C2ME publishes this event before getBlockState/getItem can safely re-enter
            // the chunk. Defer all inventory access until publication is complete.
            var pending = STORAGE_LOADS.computeIfAbsent(level, key -> new LinkedHashMap<>());
            if (pending.size() < 64) pending.put(chunk.getPos().pack(), chunk);
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var pending = STORAGE_LOADS.get(level); if (pending != null) pending.remove(chunk.getPos().pack());
        });
        ServerTickEvents.END_LEVEL_TICK.register(SurveillanceCameras::pruneLoadedStorage);
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (LOADED.get(entity.getUUID()) == entity) {
                if (bug(entity) != null) remember(entity);
                LOADED.remove(entity.getUUID(), entity);
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer) && bug(entity) != null) releaseBug(entity);
            if (entity instanceof ServerPlayer player) RemoteSurveillanceView.stop(player);
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> {
            LOADED.remove(oldPlayer.getUUID(), oldPlayer);
            if (bug(player) != null) {
                remember(player);
                if (bug(player) != null) LOADED.put(player.getUUID(), player);
            }
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
            if (pairUse(player, hand).consumesAction()) return InteractionResult.SUCCESS;
            if (player.getItemInHand(hand).is(Content.SURVEILLANCE_CAMERA)) {
                use(serverPlayer, hand);return InteractionResult.SUCCESS;
            }
            if (!player.getItemInHand(hand).is(Content.TRACKING_BUG)) return InteractionResult.PASS;
            attach(serverPlayer, hand, entity);
            return InteractionResult.SUCCESS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            var pair = pairUse(player, hand);
            if (pair.consumesAction()) return pair;
            if (player instanceof ServerPlayer actor && actor.getItemInHand(hand).is(Content.TRACKING_BUG)) {
                Entity target = aimedEntity(actor);
                if (target != null) { attach(actor, hand, target); return InteractionResult.SUCCESS; }
                if (actor.isShiftKeyDown() && aimsAtAir(actor)) { attach(actor, hand, actor); return InteractionResult.SUCCESS; }
            }
            return InteractionResult.PASS;
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { MENUS.remove(handler.player); RemoteSurveillanceView.stop(handler.player); });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var entity : List.copyOf(REMOVAL_RELEASES)) {
                REMOVAL_RELEASES.remove(entity);
                releaseBug(entity);
            }
            for (var entity : List.copyOf(LOADED.values())) {
                if (entity.isRemoved()) { LOADED.remove(entity.getUUID(), entity); continue; }
                if ((entity instanceof LivingEntity living && !(entity instanceof ServerPlayer) && !living.isAlive())
                        || lodestoneFloor(entity)) releaseBug(entity); else remember(entity);
            }
            MENUS.entrySet().removeIf(e -> e.getValue().expires() < server.overworld().getGameTime());
            RemoteSurveillanceView.tick();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> RemoteSurveillanceView.stopAll());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { LOADED.clear(); REMOVAL_RELEASES.clear(); TRANSFERS.clear(); MENUS.clear(); STORAGE_LOADS.clear(); PRUNED.clear(); });
    }
    static void pruneLoadedStorage(ServerLevel level) {
        var pending = STORAGE_LOADS.get(level); if (pending == null || pending.isEmpty()) return;
        // Even getChunkNow can publish C2ME chunk events and re-enter this queue.
        // Finish the bounded dequeue before calling any world/container code.
        var batch = new ArrayList<net.minecraft.world.level.chunk.LevelChunk>(2);
        var entries = pending.entrySet().iterator();
        while (entries.hasNext() && batch.size() < 2) {
            batch.add(entries.next().getValue()); entries.remove();
        }
        for (var chunk : batch) {
            var current = level.getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z());
            if (current != chunk) {
                if (current == null && pending.size() < 64) pending.putIfAbsent(chunk.getPos().pack(), chunk);
                continue;
            }
            // Inventory callbacks may also add/remove block entities in this chunk.
            for (var blockEntity : List.copyOf(chunk.getBlockEntities().values()))
                if (blockEntity instanceof Container container) pruneContainer(container, level.getServer());
        }
    }
    private static InteractionResult pairUse(net.minecraft.world.entity.player.Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        ItemStack camera = heldCamera(serverPlayer), card = heldCard(serverPlayer);
        if (camera.isEmpty() || card.isEmpty()) return InteractionResult.PASS;
        importCard(serverPlayer, camera, card); return InteractionResult.SUCCESS;
    }
    private static boolean aimsAtAir(ServerPlayer player) {
        var eye = player.getEyePosition(); var look = player.getLookAngle();
        double loaded = LoadedRay.loadedDistance(player.level(), eye, look,
                Math.max(player.blockInteractionRange(), player.entityInteractionRange()));
        var blockEnd = eye.add(look.scale(Math.min(loaded, player.blockInteractionRange())));
        if (player.level().clip(new ClipContext(eye, blockEnd, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) return false;
        double reach = Math.min(loaded, player.entityInteractionRange());
        var end = eye.add(look.scale(reach));
        return ProjectileUtil.getEntityHitResult(player, eye, end,
                player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1),
                entity -> !entity.isSpectator() && entity.isPickable(), reach * reach) == null;
    }
    private static Entity aimedEntity(ServerPlayer player) {
        var eye = player.getEyePosition(); var look = player.getLookAngle();
        double reach = Math.min(LoadedRay.loadedDistance(player.level(), eye, look, player.entityInteractionRange()), player.entityInteractionRange());
        var end = eye.add(look.scale(reach));
        var block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) reach = eye.distanceTo(block.getLocation());
        if (reach <= 0) return null;
        var rayEnd = eye.add(look.scale(reach));
        var bounds = player.getBoundingBox().expandTowards(rayEnd.subtract(eye)).inflate(1.0);
        Entity best = null; double bestDistance = reach * reach;
        // Pickable targets use the native entity-interaction packet. This fallback
        // only supplies targets the vanilla crosshair cannot select at all.
        for (var candidate : player.level().getEntities(player, bounds, e -> !e.isRemoved() && !e.isSpectator() && !e.isPickable())) {
            var hit = candidate.getBoundingBox().inflate(0.1).clip(eye, rayEnd);
            if (hit.isPresent()) { double distance = eye.distanceToSqr(hit.get()); if (distance < bestDistance) { bestDistance = distance; best = candidate; } }
        }
        return best;
    }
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
    static void attach(ServerPlayer player, InteractionHand hand, Entity target) {
        if (player.isSpectator() || !player.isAlive() || target.isRemoved() || (target instanceof LivingEntity living && !living.isAlive()) || !player.getItemInHand(hand).is(Content.TRACKING_BUG)) return;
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
    private static void protectFromDespawn(Entity entity) {
        if (entity instanceof Mob mob) {
            if (attached(mob).getAttached(PERSISTENCE) == null) attached(mob).setAttached(PERSISTENCE, mob.isPersistenceRequired());
            mob.setPersistenceRequired();
        }
    }
    private static void restorePersistence(Entity entity) {
        Boolean original = attached(entity).getAttached(PERSISTENCE); attached(entity).removeAttached(PERSISTENCE);
        if (entity instanceof Mob mob && original != null && !original && !mob.hasCustomName())
            ((dev.govnoshevanie2.mixin.SurveillanceViewMixin.MobPersistence)(Object)mob).gv2$cameraPersistence(false);
    }
    static void releaseBug(Entity entity) { releaseBug(entity, true); }
    private static void releaseBug(Entity entity, boolean drop) {
        String id = bug(entity); if (id == null) return;
        attached(entity).removeAttached(BUG); if (entity instanceof LivingEntity living) restorePersistence(living); LOADED.remove(entity.getUUID(), entity);
        var data = data(entity.level().getServer()); data.links.remove(id);
        TRANSFERS.remove(id);
        boolean firstRelease = data.revoked.add(id); data.revision++; data.setDirty();
        RemoteSurveillanceView.stopTarget(id);
        for (var player : entity.level().getServer().getPlayerList().getPlayers()) {
            pruneContainer(player.getInventory(), entity.level().getServer());
            pruneContainer(player.getEnderChestInventory(), entity.level().getServer());
            pruneMenu(player.containerMenu, entity.level().getServer());
            player.inventoryMenu.broadcastChanges(); player.containerMenu.broadcastChanges();
        }
        refreshMenus(id);
        if (drop && firstRelease) {
            double y = Math.max(entity.level().getMinY() + 2.0, entity.getY());
            var returned = new ItemEntity(entity.level(), entity.getX(), y, entity.getZ(), new ItemStack(Content.TRACKING_BUG));
            returned.setPermanentlyInvulnerable(true);
            returned.setDefaultPickUpDelay();
            entity.level().addFreshEntity(returned);
        }
    }
    private static boolean lodestoneFloor(Entity entity) {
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
        if (id == null || !data(player.level().getServer()).links.containsKey(id)) { card.setCount(0); message(player, "invalid_card"); return false; }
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
        pruneRevoked(camera, player.level().getServer());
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
    private static void refreshMenus(String revokedId) {
        for (var entry : List.copyOf(MENUS.entrySet())) {
            var menu = entry.getValue();
            if (menu.entries().contains(revokedId)) open(entry.getKey(), menu.camera());
        }
    }
    static boolean revoked(MinecraftServer server, String id) {
        return id != null && data(server).revoked.contains(id);
    }
    public static boolean pruneRevoked(ItemStack stack, MinecraftServer server) {
        var current = data(server);
        boolean changed = pruneDirect(stack, current);
        if (!stack.isEmpty() && (stack.has(DataComponents.CONTAINER) || stack.has(DataComponents.BUNDLE_CONTENTS)
                || stack.has(DataComponents.CHARGED_PROJECTILES)))
            changed |= pruneNested(stack, current, 0, new int[]{512});
        return changed;
    }
    private static boolean pruneNested(ItemStack stack, Data current, int depth, int[] budget) {
        if (stack.isEmpty() || depth > 16 || --budget[0] < 0) return false;
        boolean changed = pruneDirect(stack, current);
        if (depth >= 16 || budget[0] <= 0) return changed;
        changed |= pruneContents(stack, DataComponents.CONTAINER, current, depth, budget);
        changed |= pruneContents(stack, DataComponents.BUNDLE_CONTENTS, current, depth, budget);
        changed |= pruneContents(stack, DataComponents.CHARGED_PROJECTILES, current, depth, budget);
        return changed;
    }
    private static boolean pruneDirect(ItemStack stack, Data current) {
        if (stack.isEmpty()) return false;
        boolean changed = false;
        if (stack.is(Content.ENTITY_TRACKING_CARD)) {
            String id = stack.get(CARD);
            if (id != null && (current.revoked.contains(id) || !current.links.containsKey(id))) {
                stack.setCount(0); return true;
            }
            var lore = stack.getOrDefault(DataComponents.LORE, net.minecraft.world.item.component.ItemLore.EMPTY);
            String hint = "item.govnoshevanie2.entity_tracking_card.description.3";
            if (lore.lines().stream().noneMatch(line -> line.getContents() instanceof TranslatableContents text && text.getKey().equals(hint))) {
                var lines = new ArrayList<>(lore.lines()); lines.add(Content.description(hint));
                stack.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lines)); changed = true;
            }
        } else if (stack.is(Content.SURVEILLANCE_CAMERA)) {
            var old = stack.getOrDefault(ENTRIES, List.<String>of());
            var valid = old.stream().filter(id -> current.links.containsKey(id)).distinct().toList();
            if (!old.equals(valid)) { stack.set(ENTRIES, valid); changed = true; }
        }
        return changed;
    }
    private static <T extends ContainerComponent<T>> boolean pruneContents(ItemStack owner,
            DataComponentType<T> type, Data current, int depth, int[] budget) {
        T component = owner.get(type);
        if (component == null || budget[0] <= 0) return false;
        var copies = component.itemCopies().toList();
        boolean changed = false;
        for (var item : copies) {
            if (budget[0] <= 0) break;
            changed |= pruneNested(item, current, depth + 1, budget);
        }
        if (!changed) return false;
        if (component instanceof BundleContents bundle) {
            int selected = bundle.getSelectedItemIndex();
            var rows = new ArrayList<ItemStackTemplate>();
            int newSelected = -1;
            for (int i = 0; i < copies.size(); i++) {
                var item = copies.get(i);
                if (item.isEmpty()) continue;
                if (i == selected) newSelected = rows.size();
                rows.add(ItemStackTemplate.fromStack(item));
            }
            var editor = new BundleContents(rows).asMutable();
            if (newSelected >= 0) editor.toggleSelectedItem(newSelected);
            owner.set(DataComponents.BUNDLE_CONTENTS, editor.toImmutable());
        } else owner.set(type, component.copyWithContents(copies.stream()));
        return true;
    }
    public static void pruneContainer(Container container, MinecraftServer server) {
        // An unopened loot table cannot contain a player-created tracking card.
        // Inspecting it would roll loot early and can synchronously load neighbors.
        if (container instanceof RandomizableContainer randomizable && randomizable.getLootTable() != null) return;
        var current = data(server); var previous = PRUNED.get(container);
        if (previous != null && previous.data == current && previous.revision == current.revision) return;
        var budget = new int[]{4096};
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            var stack = container.getItem(slot);
            if (pruneNested(stack, current, 0, budget)) container.setItem(slot, stack.isEmpty() ? ItemStack.EMPTY : stack);
            if (budget[0] <= 0) break;
        }
        if (budget[0] > 0) PRUNED.put(container, new Pruned(current, current.revision));
    }
    public static void pruneMenu(net.minecraft.world.inventory.AbstractContainerMenu menu, MinecraftServer server) {
        var visited = Collections.newSetFromMap(new IdentityHashMap<Container, Boolean>());
        for (var slot : menu.slots) {
            if (visited.add(slot.container)) pruneContainer(slot.container, server);
        }
        var carried = menu.getCarried();
        if (pruneRevoked(carried, server)) menu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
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
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot); pruneDirect(stack, data); collectVisibleIds(stack, ids);
        }
        var offhand = viewer.getOffhandItem(); pruneDirect(offhand, data); collectVisibleIds(offhand, ids);
        var result = new LinkedHashMap<UUID, Link>();
        for (String id : ids) {
            var link = data.links.get(id);
            if (link == null) continue;
            result.putIfAbsent(link.entity(), link);
        }
        return List.copyOf(result.values());
    }
    static Entity loadedTarget(Link link) {
        var entity = LOADED.get(link.entity());
        return entity != null && !entity.isRemoved() && link.id().equals(bug(entity)) ? entity : null;
    }
    /** Called by Entity.setRemoved. Removal processing is deferred to the server tick. */
    public static void onEntityRemoved(Entity entity) {
        if (entity instanceof ServerPlayer || bug(entity) == null) return;
        var reason = entity.getRemovalReason();
        if (reason == Entity.RemovalReason.CHANGED_DIMENSION) TRANSFERS.put(bug(entity), entity.getUUID());
        else if (reason != null && reason.shouldDestroy()) REMOVAL_RELEASES.add(entity);
    }
    public static boolean hasTrackingCard(ServerPlayer viewer) {
        var data = data(viewer.level().getServer());
        var inventory = viewer.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot); pruneDirect(stack, data);
            if (stack.is(Content.ENTITY_TRACKING_CARD)) return true;
        }
        var offhand = viewer.getOffhandItem(); pruneDirect(offhand, data);
        return offhand.is(Content.ENTITY_TRACKING_CARD);
    }
    private static void collectVisibleIds(ItemStack stack, Set<String> ids) {
        if (stack.is(Content.ENTITY_TRACKING_CARD)) {
            String id = stack.get(CARD); if (id != null) ids.add(id);
        } else if (stack.is(Content.SURVEILLANCE_CAMERA)) ids.addAll(stack.getOrDefault(ENTRIES, List.of()));
    }
    static void message(ServerPlayer player, String suffix) { player.sendSystemMessage(Component.translatable("text.govnoshevanie2.camera." + suffix)); }
    private static void sync(ServerPlayer player) { player.inventoryMenu.broadcastChanges(); player.containerMenu.broadcastChanges(); }
}
