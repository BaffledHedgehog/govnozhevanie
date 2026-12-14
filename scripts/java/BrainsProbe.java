package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.server.network.FilteredText;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Server-only probes for brain harvest geometry, native drops, and receiver text views. */
public final class BrainsProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer viewer, target, plainViewer;
    private boolean done;
    private int age;private boolean forced;
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> savedHeadBlocks = new LinkedHashMap<>();
    private final BlockPos headSupport = new BlockPos(4, 239, 4), placedHead = new BlockPos(4, 240, 4);

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level=server.overworld();forced=!level.getForceLoadedChunks().contains(0);
            if(forced)level.setChunkForced(0,0,true);level.getChunk(0,0);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            if(done || ++age<40)return;
            try {
                if(age==40){viewer = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2BrainView"));
                target = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2BrainTarget"));
                plainViewer = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2BrainPlain"));
                level.getChunk(0,0);
                target.setPos(8.5,240,8.5);viewer.setPos(8.5,240,11.5);plainViewer.setPos(15.5,240,15.5);
                for(var actor:List.of(viewer,target,plainViewer)){
                    actor.setNoGravity(true);actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);level.addNewPlayer(actor);
                }
                return;}
                if(age<45)return;
                run("rotated head ray selection", this::headAim);
                run("torso aim is blocked without selecting a head", this::torsoAim);
                run("harvest creates one named textured head and is once per life", this::harvestOnce);
                run("brain head profile survives native Polymer projection", this::brainProjection);
                run("brain head places, drops, and projects with its native profile", this::placedHeadRoundtrip);
                run("failed harvest leaves phantom tool unchanged", this::failedHarvest);
                run("sign NBT projection is recipient-only and copy-on-write", this::signProjection);
                run("unchanged projected sign components survive edits while intentional edits apply", this::signEditRoundtrip);
                run("book projection preserves source and Unicode codepoint counts", this::bookProjection);
                run("unchanged projected writable-book pages survive edits", this::bookEditRoundtrip);
                run("enchantment clues mirror only for brainless viewers", this::enchantmentClue);
                run("respawn clears per-life state while alive transfers preserve it", this::respawnState);
            } catch (Throwable failure) {
                failure.printStackTrace();
                failures.add("probe setup: " + failure);
            } finally {
                if(age>=45){cleanup();finish();}
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) { cleanup(); failures.add("server stopped before probe setup completed"); finish(); }
        });
    }

    private void headAim() {
        target.setPos(8.5, 240, 8.5);
        viewer.setPos(40.5, 240, 40.5);
        int passed = 0;
        for (float yaw : new float[]{0, 90, 180, -90}) {
            for (float pitch : new float[]{0, -25, 25}) {
                target.setYRot(yaw); target.setXRot(pitch);
                Brains.Head head = Brains.head(target);
                Vec3 toward = head.forward().scale(3.0).add(head.right().scale(0.05));
                Vec3 eye = head.center().add(toward);
                viewer.setPos(eye.x, eye.y - viewer.getEyeHeight(), eye.z);
                aimAt(viewer, eye, head.center());
                Brains.Aim result = Brains.aim(viewer);
                require(result.player() == target, "head ray missed yaw=" + yaw + " pitch=" + pitch + " result=" + result);
                passed++;
            }
        }
        require(passed == 12, "all head rays exercised");
        checks.add("head is selectable from front/back and across target yaw/pitch rotations");
    }

    private void torsoAim() {
        target.setPos(8.5, 240, 8.5); target.setYRot(0); target.setXRot(0);
        Vec3 torso = new Vec3(target.getX(), target.getY() + 0.9, target.getZ());
        Vec3 eye = torso.add(0, 0, -3);
        viewer.setPos(eye.x, eye.y - viewer.getEyeHeight(), eye.z);
        aimAt(viewer, eye, torso);
        Brains.Aim result = Brains.aim(viewer);
        require(result.player() == null && result.blocked(), "torso should block through-aim: " + result);
        checks.add("torso ray is blocked and does not resolve as a head target");
    }

    private void harvestOnce() {
        target.setPos(8.5, 240, 8.5); viewer.setPos(8.5, 240, 0.5);
        ItemStack before = BrainBlockItem.forPlayer(target);
        ResolvableProfile profile = before.get(DataComponents.PROFILE);
        require(profile != null && profile.name().orElse("").equals(target.getPlainTextName()), "head profile must retain victim name");
        require(profile.skinPatch().body().isPresent()
                && profile.skinPatch().body().get().texturePath().equals(Govnoshevanie2.id("textures/entity/brain_block.png")),
                "head profile must use the packaged local brain texture");
        target.setYRot(90);target.setXRot(-15);
        target.getRandom().setSeed(781);
        var expectedThrow=target.createItemStackToDrop(before.copy(),false,false);
        require(expectedThrow!=null,"native throw fixture exists");
        var expectedVelocity=expectedThrow.getDeltaMovement();expectedThrow.discard();
        target.getRandom().setSeed(781);
        require(Brains.harvest(viewer, target), "first harvest failed");
        require(Brains.missing(target), "harvest did not set per-life missing-brains state");
        List<ItemEntity> drops = brainDrops(target.blockPosition());
        require(drops.size() == 1 && drops.getFirst().getItem().getCount() == 1, "expected one brain head drop");
        require(drops.getFirst().getDeltaMovement().distanceTo(expectedVelocity)<1e-8,
                "brain uses the victim's native forward throw velocity");
        ItemStack dropped = drops.getFirst().getItem();
        require(dropped.get(DataComponents.PROFILE).name().orElse("").equals(target.getPlainTextName()), "drop profile name mismatch");
        require(dropped.get(DataComponents.ITEM_NAME) != null
                && dropped.get(DataComponents.ITEM_NAME).getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents,
                "drop translated victim-specific name missing");
        require(!Brains.harvest(viewer, target), "second harvest should fail");
        require(brainDrops(target.blockPosition()).size() == 1, "second harvest duplicated drop");
        checks.add("harvest stores the victim-specific local-skin head once, then refuses repeat harvest");
    }

    private void failedHarvest() {
        ItemStack tool = new ItemStack(Content.PHANTOM_PICKAXE);
        viewer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, tool);
        int damage = tool.getDamageValue();
        require(!Brains.harvest(viewer, target), "already-harvested target should refuse harvest");
        require(tool.getDamageValue() == damage, "failed attempt damaged the phantom tool");
        checks.add("failed repeat attempt does not change held-tool damage");
    }

    private void brainProjection(){
        ItemStack original=BrainBlockItem.forPlayer(target);final ItemStack[] shown=new ItemStack[1];
        PacketContext.runWithContext(context(viewer),()->shown[0]=PolymerItemUtils.getPolymerItemStack(original,PacketContext.get(),level.registryAccess()));
        require(Objects.equals(original.get(DataComponents.PROFILE),shown[0].get(DataComponents.PROFILE)),"Polymer changed head profile: "+shown[0].get(DataComponents.PROFILE));
        checks.add("native Polymer projection preserves the brain head's local skin profile");
    }

    private void placedHeadRoundtrip() {
        target.setPos(8.5, 240, 8.5);
        viewer.setPos(4.5, 240, 1.5);
        require(level.getBlockState(headSupport).isAir() && level.getBlockState(placedHead).isAir(),"head fixture cells are occupied");
        savedHeadBlocks.put(headSupport, level.getBlockState(headSupport));
        savedHeadBlocks.put(placedHead, level.getBlockState(placedHead));
        level.setBlock(headSupport, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(placedHead, Blocks.AIR.defaultBlockState(), 3);

        ItemStack original = BrainBlockItem.forPlayer(target);
        var originalProfile = original.get(DataComponents.PROFILE);
        viewer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, original);
        var hit = new BlockHitResult(Vec3.atCenterOf(headSupport), net.minecraft.core.Direction.UP, headSupport, false);
        var placed = Content.BRAIN_BLOCK.useOn(new net.minecraft.world.item.context.UseOnContext(
                viewer, net.minecraft.world.InteractionHand.MAIN_HAND, hit));
        require(placed.consumesAction() && level.getBlockState(placedHead).is(Blocks.PLAYER_HEAD),
                "BrainBlockItem places a native standing player head");

        var blockEntity = level.getBlockEntity(placedHead);
        require(blockEntity instanceof SkullBlockEntity, "placed native player head has a SkullBlockEntity");
        if (!(blockEntity instanceof SkullBlockEntity skull)) return;
        var placedProfile = skull.getOwnerProfile();
        require(Objects.equals(originalProfile, placedProfile),
                "native SkullBlockEntity preserves the complete victim profile on placement");
        require(placedProfile != null && placedProfile.name().orElse("").equals(target.getPlainTextName())
                        && placedProfile.skinPatch().body().isPresent()
                        && placedProfile.skinPatch().body().get().texturePath().equals(
                        Govnoshevanie2.id("textures/entity/brain_block.png")),
                "placed skull retains victim name and packaged local skin texture");

        var drops = Blocks.PLAYER_HEAD.getDrops(level.getBlockState(placedHead), level, placedHead, skull, viewer,
                viewer.getMainHandItem());
        require(drops.size() == 1 && drops.getFirst().is(Items.PLAYER_HEAD),
                "native player-head loot returns one ordinary player-head item");
        if (drops.isEmpty()) return;
        ItemStack dropped = drops.getFirst();
        ItemStack beforeProjection=dropped.copy();
        var droppedProfile = dropped.get(DataComponents.PROFILE);
        require(Objects.equals(placedProfile, droppedProfile),
                "native block drop retains the placed skull profile");

        final ItemStack[] shown = new ItemStack[1];
        PacketContext.runWithContext(context(viewer), () -> shown[0] = PolymerItemUtils.getPolymerItemStack(
                dropped, PacketContext.get(), level.registryAccess()));
        require(Objects.equals(droppedProfile, shown[0].get(DataComponents.PROFILE)),
                "native PLAYER_HEAD Polymer projection preserves the victim profile");
        require(ItemStack.matches(beforeProjection,dropped) && shown[0].get(DataComponents.ITEM_NAME)!=null,
                "Polymer preserves the canonical drop and supplies the brain name");
        require(shown[0].getHoverName().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents visible
                && visible.getKey().equals("block.govnoshevanie2.brain_block"),"placed and broken brain keeps actual visible brain name");
        require(Boolean.FALSE.equals(shown[0].getHoverName().getStyle().isItalic()),"brain name has no italics after placement");
        var renamed=dropped.copy();renamed.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Renamed brain"));
        PacketContext.runWithContext(context(viewer),()->shown[0]=PolymerItemUtils.getPolymerItemStack(renamed,PacketContext.get(),level.registryAccess()));
        require(shown[0].getHoverName().getString().equals("Renamed brain"),"anvil rename survives native brain projection");
        var plain=new ItemStack(Items.PLAYER_HEAD);plain.set(DataComponents.PROFILE,ResolvableProfile.createUnresolved("NativeHead"));
        PacketContext.runWithContext(context(viewer),()->shown[0]=PolymerItemUtils.getPolymerItemStack(plain,PacketContext.get(),level.registryAccess()));
        require(Objects.equals(plain.get(DataComponents.PROFILE),shown[0].get(DataComponents.PROFILE)),"ordinary player-head profiles remain unchanged");
        checks.add("native head placement, loot, and Polymer projection preserve the victim skin profile");
    }

    private void respawnState(){
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(target,target,true);
        require(Brains.missing(target),"an alive transfer must keep the missing-brain state");
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(target,target,false);
        require(!Brains.missing(target) && Brains.harvest(viewer,target),"a death respawn must allow one new harvest");
        checks.add("native respawn lifecycle event resets the per-life harvest limit; alive transfers keep it");
    }

    private void signProjection() {
        Brains.take(viewer);
        CompoundTag source = new CompoundTag();
        source.put("front_text", signSide("front Ω🙂"));
        source.put("back_text", signSide("back 漢🙂"));
        CompoundTag untouched = source.copy();
        PacketContextProvider affected = context(viewer);
        final CompoundTag[] projected = new CompoundTag[1];
        PacketContext.runWithContext(affected, () -> projected[0] = Brains.signTag(source));
        require(projected[0] != source && source.equals(untouched), "sign packet projection mutated source or failed to copy");
        checkSignSide(projected[0].getCompoundOrEmpty("front_text"), "front Ω🙂");
        checkSignSide(projected[0].getCompoundOrEmpty("back_text"), "back 漢🙂");
        PacketContextProvider unaffected = context(plainViewer);
        final CompoundTag[] vanilla = new CompoundTag[1];
        PacketContext.runWithContext(unaffected, () -> vanilla[0] = Brains.signTag(source));
        require(vanilla[0] == source && source.equals(untouched), "unaffected recipient should receive unchanged original tag");
        checks.add("front/back visible and filtered sign lines scramble per viewer without mutating persistent NBT");
    }

    private void bookProjection() {
        String pageText = "Read Ω🙂 and 漢字";
        ItemStack source = new ItemStack(Items.WRITTEN_BOOK);
        source.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                Filterable.passThrough("Title🙂"), "Author", 0,
                List.of(Filterable.passThrough(Component.literal(pageText))), true));
        source.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Lore🙂"))));
        ItemStack original = source.copy();
        final ItemStack[] projected = new ItemStack[1];
        PacketContext.runWithContext(context(viewer), () -> projected[0] = PolymerItemUtils.getPolymerItemStack(
                source, PacketContext.get(), level.registryAccess()));
        require(projected[0] != null && ItemStack.matches(source,original), "book projection changed the saved source stack");
        WrittenBookContent shown = projected[0].get(DataComponents.WRITTEN_BOOK_CONTENT);
        require(shown != null && !shown.pages().getFirst().raw().getString().equals(pageText), "affected viewer still sees original page text");
        require(codepoints(shown.pages().getFirst().raw().getString()) == codepoints(pageText), "scrambled page changed codepoint count");
        require(projected[0].get(DataComponents.LORE).lines().stream().anyMatch(line->codepoints(line.getString())==codepoints("Lore🙂")),
                "scrambled authored lore line missing among native Polymer tooltip lines: "+projected[0].get(DataComponents.LORE));
        final ItemStack[] recovered=new ItemStack[1];
        PacketContext.runWithContext(context(viewer),()->recovered[0]=PolymerItemUtils.getRealItemStack(projected[0],PacketContext.get(),level.registryAccess()));
        require(ItemStack.matches(source,recovered[0]),"client book roundtrip did not restore the canonical source");
        final ItemStack[] vanilla = new ItemStack[1];
        PacketContext.runWithContext(context(plainViewer), () -> vanilla[0] = PolymerItemUtils.getPolymerItemStack(
                source, PacketContext.get(), level.registryAccess()));
        WrittenBookContent plain = vanilla[0].get(DataComponents.WRITTEN_BOOK_CONTENT);
        require(plain != null && plain.pages().getFirst().raw().getString().equals(pageText), "unaffected viewer book differs from source");
        require(ItemStack.matches(source,original), "book source mutated by either recipient projection");
        checks.add("Polymer book output is viewer-scoped, source remains unchanged, and Unicode codepoint lengths match");
    }

    private void signEditRoundtrip() {
        BlockPos pos = new BlockPos(14, 240, 14);
        var oldState = level.getBlockState(pos);
        require(oldState.isAir(), "sign edit fixture cell is occupied: " + pos);
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        try {
            var sign = (SignBlockEntity) level.getBlockEntity(pos);
            require(sign != null, "native sign block entity missing");
            sign.setAllowedPlayerEditor(viewer.getUUID());

            Component rawOriginal = Component.literal("keep styled")
                    .withStyle(style -> style.withColor(net.minecraft.network.chat.TextColor.fromRgb(0x44AAFF)).withBold(true))
                    .append(Component.literal(" sibling").withStyle(style -> style.withItalic(true)));
            Component filteredOriginal = Component.literal("filtered styled")
                    .withStyle(style -> style.withColor(net.minecraft.network.chat.TextColor.fromRgb(0xAA44FF)))
                    .append(Component.literal(" filtered child").withStyle(style -> style.withUnderlined(true)));
            Component editedRawOriginal = Component.literal("edit me").withStyle(ChatFormatting.GREEN)
                    .append(Component.literal(" old sibling").withStyle(ChatFormatting.BOLD));
            SignText original = new SignText(
                    List.of(rawOriginal, editedRawOriginal, Component.literal(""), Component.literal("")),
                    List.of(filteredOriginal, Component.literal("filtered old edit"), Component.literal(""), Component.literal("")),
                    DyeColor.BLACK, false);
            sign.setText(original, SignTextSlot.FRONT);

            final CompoundTag[] projectedTag = new CompoundTag[1];
            var update = sign.getUpdatePacket();
            require(update != null, "native sign update packet missing");
            PacketContext.runWithContext(context(viewer), () -> projectedTag[0] = update.getTag());
            ListTag shownLines = projectedTag[0].getCompoundOrEmpty("front_text").getListOrEmpty("messages");
            String unchangedProjection = decode(shownLines.get(0)).getString();
            require(!unchangedProjection.equals(rawOriginal.getString()), "fixture sign line did not project");

            List<FilteredText> submitted = List.of(
                    FilteredText.fullyFiltered(unchangedProjection),
                    FilteredText.passThrough("intentional edit"),
                    FilteredText.passThrough(""),
                    FilteredText.passThrough(""));
            sign.updateSignText(viewer, SignTextSlot.FRONT, submitted);

            SignText result = sign.getText(SignTextSlot.FRONT);
            require(result.getMessages(false).get(0).equals(rawOriginal),
                    "unchanged raw line lost its exact style/sibling component tree");
            require(result.getMessages(true).get(0).equals(filteredOriginal),
                    "unchanged filtered line was not restored exactly");
            require(result.getMessages(false).get(1).getString().equals("intentional edit"),
                    "intentional line edit was not applied");
            require(!result.getMessages(false).get(1).equals(editedRawOriginal),
                    "intentional edit incorrectly restored the old component tree");
            checks.add("native sign edit preserves unchanged raw/filtered component trees and applies changed lines");
        } finally {
            level.setBlock(pos, oldState, 3);
        }
    }

    private void bookEditRoundtrip() {
        int slot = 0;
        ItemStack originalStack = viewer.getInventory().getItem(slot).copy();
        String first = "unchanged page \uD83D\uDE42";
        String second = "editable page";
        ItemStack writable = new ItemStack(Items.WRITABLE_BOOK);
        writable.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(List.of(
                Filterable.passThrough(first), Filterable.passThrough(second))));
        viewer.getInventory().setItem(slot, writable);
        try {
            final ItemStack[] displayed = new ItemStack[1];
            PacketContext.runWithContext(context(viewer), () -> displayed[0] = PolymerItemUtils.getPolymerItemStack(
                    writable, PacketContext.get(), level.registryAccess()));
            WritableBookContent contents = displayed[0].get(DataComponents.WRITABLE_BOOK_CONTENT);
            require(contents != null, "projected writable-book component missing");
            List<String> visible = new ArrayList<>(contents.pages().stream().map(Filterable::raw).toList());
            require(!visible.get(0).equals(first), "affected viewer still sees original writable-book page");

            var unchanged = Brains.editBook(viewer, new ServerboundEditBookPacket(slot, visible, Optional.empty()));
            require(unchanged.pages().equals(List.of(first, second)), "unchanged displayed pages did not restore their source text");

            visible.set(1, "intentional book edit");
            var edited = Brains.editBook(viewer, new ServerboundEditBookPacket(slot, visible, Optional.empty()));
            require(edited.pages().equals(List.of(first, "intentional book edit")),
                    "book restoration changed an intentional edit or failed to restore the untouched page");
            require(writable.get(DataComponents.WRITABLE_BOOK_CONTENT).pages().get(0).raw().equals(first),
                    "writable-book source component was mutated during projection/edit conversion");
            checks.add("direct native writable-book edit conversion restores unchanged pages and leaves intentional edits intact");
        } finally {
            viewer.getInventory().setItem(slot, originalStack);
        }
    }

    private void enchantmentClue() {
        viewer.containerMenu = new EnchantmentMenu(501, viewer.getInventory());
        plainViewer.containerMenu = new EnchantmentMenu(502, plainViewer.getInventory());
        var registry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var original = registry.getOrThrow(Enchantments.MENDING);
        var originalId = registry.getId(original.value());
        var mirror = registry.get(Brains.mirror(registry.getKey(original.value())));
        require(mirror.isPresent(), "Mending mirror enchantment is not registered");
        var clue = new ClientboundContainerSetDataPacket(viewer.containerMenu.containerId, 4, originalId);
        var projected = Brains.clue(viewer, clue);
        require(projected != clue && projected.getId() == 4 && projected.getContainerId() == clue.getContainerId()
                && projected.getValue() == registry.getId(mirror.get().value()), "enchantment clue did not map to mirror");
        var plain = new ClientboundContainerSetDataPacket(plainViewer.containerMenu.containerId, 4, originalId);
        require(Brains.clue(plainViewer, plain) == plain, "unaffected viewer clue packet was replaced");
        var cost = new ClientboundContainerSetDataPacket(viewer.containerMenu.containerId, 0, 3);
        require(Brains.clue(viewer, cost) == cost, "enchantment cost slot should not be transformed");
        checks.add("native clue data ID 4 mirrors only for brainless viewers; cost data is unchanged");
    }

    private CompoundTag signSide(String text) {
        CompoundTag side = new CompoundTag();
        ListTag messages = new ListTag(), filtered = new ListTag();
        for (int i = 0; i < 4; i++) {
            String line = i == 0 ? text : "";
            messages.add(encode(Component.literal(line)));
            filtered.add(encode(Component.literal(line)));
        }
        side.put("messages", messages); side.put("filtered_messages", filtered);
        return side;
    }

    private void checkSignSide(CompoundTag side, String expected) {
        for (String field : List.of("messages", "filtered_messages")) {
            ListTag list = side.getListOrEmpty(field);
            for (int i = 0; i < 4; i++) {
                Component line = decode(list.get(i));
                String shown = line.getString();
                require(codepoints(shown) == codepoints(i == 0 ? expected : ""), "sign line codepoint length changed");
                if (i == 0) require(!shown.equals(expected), "sign line remained readable");
            }
        }
    }

    private static Tag encode(Component component) {
        return ComponentSerialization.CODEC.encodeStart(NbtOps.INSTANCE, component).getOrThrow();
    }
    private static Component decode(Tag tag) {
        return ComponentSerialization.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
    }
    private static int codepoints(String text) { return text.codePointCount(0, text.length()); }

    private PacketContextProvider context(ServerPlayer recipient) {
        PacketContext actual = new PacketContext() {
            @Override @SuppressWarnings("unchecked") public <T> T get(ReadKey<T> key) {
                if (key == PacketContext.GAME_PROFILE) return (T) recipient.getGameProfile();
                if (key == PacketContext.REGISTRY_ACCESS) return (T) level.registryAccess();
                if (key == PacketContext.SERVER_INSTANCE) return (T) level.getServer();
                if (key == PacketContext.CONNECTION) return (T) new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
                return null;
            }
            @Override public <T> void set(Key<T> key, T value) { }
        };
        return new PacketContextProvider(){@Override public PacketContext getPacketContext(){return actual;}};
    }

    private void aimAt(ServerPlayer player, Vec3 eye, Vec3 point) {
        Vec3 direction = point.subtract(eye).normalize();
        player.setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
        player.setXRot((float) Math.toDegrees(Math.atan2(-direction.y, Math.sqrt(direction.x * direction.x + direction.z * direction.z))));
    }

    private List<ItemEntity> brainDrops(BlockPos center) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(3), e -> e.getItem().is(Content.BRAIN_BLOCK));
    }
    private void run(String name, Runnable test) {
        try { test.run(); }
        catch (Throwable failure) { failure.printStackTrace(); failures.add(name + ": " + failure); }
    }
    private static void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }
    private void cleanup() {
        if (level != null) {
            var restored=new ArrayList<>(savedHeadBlocks.entrySet());Collections.reverse(restored);
            for(var entry:restored)level.setBlock(entry.getKey(),entry.getValue(),3);
        }
        if (level != null && target != null) brainDrops(target.blockPosition()).forEach(ItemEntity::discard);
        if (viewer != null) viewer.discard();
        if (target != null) target.discard();
        if (plainViewer != null) plainViewer.discard();
        if(forced)level.setChunkForced(0,0,false);
    }
    private void finish() {
        if (done) return; done = true;
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(Map.of(
                "status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures,
                "clientChecksRequired", List.of("actionbar status delivery", "live vanilla-client head rotation and crack overlay", "actual book/sign edit preservation", "death/respawn reset")))); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }
}
