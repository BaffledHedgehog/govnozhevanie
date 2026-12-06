package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Console-only, two-process native frame placement, conservation and persistence checks. */
public final class UnloadingFrameProbe implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.unloadingWork"));
    private static final Path RESULT = Path.of(System.getProperty("gv2.unloadingResult", "unloading-frame.json"));
    private static final BlockPos CLOCK = new BlockPos(120, 90, 120);
    private static final BlockPos PERSISTENT_HOPPER = new BlockPos(108, 90, 124);
    private static final AABB AREA = new AABB(96, 75, 96, 128, 97, 128);
    private static final boolean RESTART = Boolean.getBoolean("gv2.unloadingRestart");
    public static boolean rejectNextItem;
    public static Container changeSourceOnSpawn;
    private final List<String> checks = new ArrayList<>();
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<ItemFrame> frames = new ArrayList<>();
    private final List<net.minecraft.world.level.ChunkPos> forced = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer actor;
    private ItemFrame clock;
    private ItemFrame physicsFrame;
    private ItemEntity physicsDrop;
    private Vec3 physicsStart;
    private long physicsStarted;
    private long start;
    private int ticks;
    private boolean finished, prepared, forcedForOwnPhase;
    private boolean hopperChecked;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (finished || level == null || ++ticks < 80) return;
        try {
            // These fixtures share four chunks in the combined runner. Start after
            // the conveyor fixture releases its force flags, then own our tickets.
            if (Boolean.getBoolean("gv2.unloadingAfterConveyor")
                    && !Files.exists(WORK.resolve("conveyor-container.json"))) return;
            if (!forcedForOwnPhase) {
                for (int x = 6; x <= 7; x++) for (int z = 6; z <= 7; z++)
                    if (level.setChunkForced(x, z, true)) forced.add(new net.minecraft.world.level.ChunkPos(x, z));
                forcedForOwnPhase = true;
            }
            for (int x = 6; x <= 7; x++) for (int z = 6; z <= 7; z++)
                if (!level.areEntitiesActuallyLoadedAndTicking(new net.minecraft.world.level.ChunkPos(x, z))) return;
            if (RESTART) { restartChecks(); finish(server, null, false); return; }
            if (!prepared) {
                prepared = true;
                clearDrops();
                var profile = new GameProfile(UUID.nameUUIDFromBytes("GV2Unloading".getBytes()), "GV2Unloading");
                ProbeActors.create(level, profile); // Initialize Ledger identity, as for a normal login.
                actor = new ServerPlayer(server, level, profile, net.minecraft.server.level.ClientInformation.createDefault());
                actor.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(actor);
                actor.initInventoryMenu();
                actor.setGameMode(GameType.SURVIVAL);
                recipeAndWire();
                HopperEnhancerChecks.run(level, actor, checks);
                // EasyAuth intentionally rejects unauthenticated native players. Use the Fabric
                // automation actor for interaction tests; advancement tests above use a real tracker.
                actor = ProbeActors.create(level, profile);
                actor.setGameMode(GameType.SURVIVAL);
                for (Direction face : Direction.values()) direction(face);
                filtersAndFailure();
                sharedFrames();
                sharedSelectedSlot();
                doubleChest();
                sided();
                saturatedBelt();
                unloadedMate();
                nativeBreak();
                HopperEnhancerChecks.cleanup(level);
                restoreBlocks();
                clearDrops();
                preparePhysicsDrop();
                return;
            }
            if (physicsDrop != null) {
                if (level.getGameTime() - physicsStarted < 5) return;
                require(physicsDrop.isAlive() && physicsDrop.getY() < physicsStart.y - .02,
                        "ejected item follows native gravity inside the frame cell");
                require(Math.abs(physicsDrop.getX() - physicsStart.x) < .001
                                && Math.abs(physicsDrop.getZ() - physicsStart.z) < .001
                                && Math.abs(physicsDrop.getDeltaMovement().x) < .001
                                && Math.abs(physicsDrop.getDeltaMovement().z) < .001,
                        "zero-velocity frame ejection has no horizontal drift after five gravity ticks");
                physicsDrop.discard();
                physicsFrame.discard();
                physicsDrop=null;physicsFrame=null;
                restoreBlocks();clearDrops();
                clock = place(CLOCK, Direction.SOUTH, true);
                var template = namedDirt();
                clock.setItem(template, false);
                for (int slot = 0; slot < 4; slot++) MachineInventory.containerAt(level, CLOCK).setItem(slot, template.copyWithCount(64));
                put(PERSISTENT_HOPPER, Blocks.HOPPER.defaultBlockState().setValue(net.minecraft.world.level.block.HopperBlock.FACING, Direction.EAST));
                HopperEnhancers.install((net.minecraft.world.level.block.entity.HopperBlockEntity) level.getBlockEntity(PERSISTENT_HOPPER));
                start = level.getGameTime();
                return;
            }
            long age = level.getGameTime() - start;
            if (!hopperChecked && HopperEnhancerChecks.tick(level)) {
                hopperChecked = true;
                HopperEnhancerChecks.cleanup(level);
                clearDrops();
            }
            int count = countStored(MachineInventory.containerAt(level, CLOCK));
            if (count != 256 - age / UnloadingFrames.INTERVAL * 64)
                throw new AssertionError("native frame cadence: age=" + age + " count=" + count
                        + " next=" + ((AttachmentTarget) clock).getAttached(UnloadingFrameItem.NEXT_WORK)
                        + " now=" + level.getGameTime() + " frameAlive=" + clock.isAlive());
            require(true, "native ticks eject exactly one stack per second");
            if (age < 46) return;
            var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            clock.saveWithoutId(saved);
            var loaded = new ItemFrame(EntityTypes.ITEM_FRAME, level);
            loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
            require(UnloadingFrames.isUnloading(loaded) && ItemStack.isSameItemSameComponents(loaded.getItem(), namedDirt()),
                    "native entity NBT roundtrip preserves variant and filter");
            require(((AttachmentTarget) loaded).getAttached(UnloadingFrameItem.NEXT_WORK)
                    .equals(((AttachmentTarget) clock).getAttached(UnloadingFrameItem.NEXT_WORK)), "native NBT preserves the pending work time");
            var state = new LinkedHashMap<String, Object>();
            state.put("count", count); state.put("game_time", level.getGameTime());
            Files.createDirectories(WORK);
            Files.writeString(WORK.resolve("restart.json"), new GsonBuilder().create().toJson(state));
            finish(server, null, !Boolean.getBoolean("gv2.probesNoHalt"));
        } catch (Throwable error) { finish(server, error, false); }
    }

    private void recipeAndWire() {
        var id = ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("unloading_frame"));
        var holder = level.recipeAccess().byKey(id).orElseThrow();
        var recipe = (net.minecraft.world.item.crafting.CraftingRecipe) holder.value();
        var input = CraftingInput.of(2, 1, List.of(new ItemStack(Content.HOPPER_ENHANCER), new ItemStack(Items.ITEM_FRAME)));
        require(recipe.matches(input, level) && recipe.assemble(input).is(Content.UNLOADING_FRAME), "native shapeless crafting recipe uses frame and hopper enhancer");
        var advancement = level.getServer().getAdvancements().get(Govnoshevanie2.id("recipes/unlock_custom_recipes"));
        actor.getAdvancements().award(advancement, "joined_world");
        actor.getAdvancements().award(advancement, "vanilla_recipes_v2");
        require(!actor.getRecipeBook().contains(id), "old completed recipe criteria alone do not satisfy the added criterion");
        CriteriaTriggers.TICK.trigger(actor);
        require(!actor.getRecipeBook().contains(id), "tick criteria cannot grant the ingredient-gated frame recipe");
        actor.getInventory().add(new ItemStack(Items.LEATHER));
        CriteriaTriggers.INVENTORY_CHANGED.trigger(actor,actor.getInventory(),new ItemStack(Items.LEATHER));
        require(actor.getRecipeBook().contains(id), "leather grants the frame recipe through the native inventory criterion");
        var wire = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(new ItemStack(Content.UNLOADING_FRAME),
                net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), level.registryAccess());
        require(wire.is(Items.ITEM_FRAME), "Polymer sends a native item frame to vanilla clients");
        for (var line : new ItemStack(Content.UNLOADING_FRAME).get(DataComponents.LORE).lines())
            require(line.getStyle().getColor().getValue() == 0x55ffff && !line.getStyle().isItalic(), "frame lore is aqua and non-italic");
    }

    private ItemFrame place(BlockPos support, Direction face, boolean custom) {
        put(support, Blocks.BARREL.defaultBlockState());
        actor.teleportTo(level, support.getX() + .5 + face.getStepX() * 2, support.getY() + face.getStepY() * 2,
                support.getZ() + .5 + face.getStepZ() * 2, Set.of(), 0, 0, true);
        actor.setShiftKeyDown(true);
        var held = new ItemStack(custom ? Content.UNLOADING_FRAME : Items.ITEM_FRAME, 2);
        actor.setItemInHand(InteractionHand.MAIN_HAND, held);
        var hit = new BlockHitResult(Vec3.atCenterOf(support).relative(face, .5), face, support, false);
        var result = actor.gameMode.useItemOn(actor, level, held, InteractionHand.MAIN_HAND, hit);
        require(result.consumesAction() && actor.getMainHandItem().getCount() == 1,
                "native placement consumes one frame on " + face + ": result=" + result + ", held=" + actor.getMainHandItem());
        var frame = level.getEntitiesOfClass(ItemFrame.class, new AABB(support).inflate(2)).stream()
                .filter(f -> !f.isRemoved() && f.getPos().equals(support.relative(face))).findFirst().orElseThrow();
        require(frame.getDirection() == face && UnloadingFrames.isUnloading(frame) == custom, "placement preserves facing and variant on " + face);
        frames.add(frame);
        return frame;
    }

    private void direction(Direction face) {
        var pos = new BlockPos(103 + face.ordinal() * 3, 90, 103);
        var frame = place(pos, face, true);
        var source = MachineInventory.containerAt(level, pos);
        Set<UUID> preexisting = level.getEntitiesOfClass(ItemEntity.class, AREA).stream()
                .map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
        source.setItem(0, new ItemStack(Items.DIRT, 5));
        require(UnloadingFrames.unload(level, frame) && source.getItem(0).isEmpty(), "whole source stack ejected on " + face);
        var drops = level.getEntitiesOfClass(ItemEntity.class, AREA,
                entity -> !entity.isRemoved() && !preexisting.contains(entity.getUUID()));
        if (drops.size() != 1 || !drops.getFirst().getItem().is(Items.DIRT) || drops.getFirst().getItem().getCount() != 5)
            throw new AssertionError("Unexpected frame drops on " + face + ": count=" + drops.size() + ", sample="
                    + drops.stream().limit(8).map(entity -> entity.position() + " " + entity.getItem()).toList());
        require(true, "one newly spawned world entity carries the whole stack on " + face);
        requireInsideFrameCell(drops.getFirst(),frame,"directional output "+face);
        require(drops.getFirst().getDeltaMovement().lengthSqr()==0,"directional output starts at rest on "+face);
        frame.discard(); drops.forEach(ItemEntity::discard);
    }

    private void requireInsideFrameCell(ItemEntity item,ItemFrame frame,String label){
        var box=item.getBoundingBox();var cell=frame.getPos();
        require(box.minX>=cell.getX()+.125&&box.maxX<=cell.getX()+.875
                        &&box.minY>=cell.getY()+.125&&box.maxY<=cell.getY()+.875
                        &&box.minZ>=cell.getZ()+.125&&box.maxZ<=cell.getZ()+.875,
                label+" stays inside its frame cell with collision clearance");
    }

    private void filtersAndFailure() {
        var pos = new BlockPos(104, 90, 109);
        var ordinary = place(pos, Direction.NORTH, false);
        var source = MachineInventory.containerAt(level, pos);
        source.setItem(0, new ItemStack(Items.DIRT, 3));
        UnloadingFrames.tick(ordinary);
        require(source.getItem(0).getCount() == 3 && dropsNear(pos).isEmpty(), "ordinary vanilla frames never unload");
        ordinary.discard();
        var frame = place(pos, Direction.NORTH, true);
        source = MachineInventory.containerAt(level, pos);
        source.setItem(0, new ItemStack(Items.DIRT, 3));
        source.setItem(1, new ItemStack(Items.STONE, 3));
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE, 2));
        frame.interact(actor, InteractionHand.MAIN_HAND, Vec3.ZERO);
        require(actor.getMainHandItem().getCount() == 1 && frame.getItem().is(Items.STONE), "native frame interaction inserts one filter item");
        frame.setRotation(3);
        require(UnloadingFrames.unload(level, frame) && source.getItem(0).getCount() == 3 && source.getItem(1).isEmpty()
                && frame.getItem().getCount() == 1, "rotation preserves filter and filter item is not consumed by unloading");
        dropsNear(pos).forEach(ItemEntity::discard);
        source.setItem(1, namedDirt().copyWithCount(5));
        frame.setItem(new ItemStack(Items.DIRT), false);
        source.setItem(0, ItemStack.EMPTY);
        require(UnloadingFrames.unload(level, frame) && source.getItem(1).isEmpty(),
                "same item type passes the frame filter even when components differ");
        var typeOnlyDrops = dropsNear(pos);
        require(typeOnlyDrops.size() == 1 && ItemStack.isSameItemSameComponents(typeOnlyDrops.getFirst().getItem(), namedDirt()),
                "type-only filtering preserves the extracted stack's components");
        typeOnlyDrops.forEach(ItemEntity::discard);
        source.setItem(1, namedDirt().copyWithCount(5));
        frame.setItem(namedDirt(), false);
        put(frame.getPos(), Blocks.STONE.defaultBlockState());
        require(!UnloadingFrames.unload(level, frame) && source.getItem(1).getCount() == 5, "blocked output never consumes inventory");
        put(frame.getPos(), Blocks.AIR.defaultBlockState());
        rejectNextItem = true;
        require(!UnloadingFrames.unload(level, frame) && !rejectNextItem && source.getItem(1).getCount() == 5
                && dropsNear(pos).isEmpty(), "refused entity registration leaves inventory and filter intact");
        changeSourceOnSpawn = source;
        require(!UnloadingFrames.unload(level, frame) && changeSourceOnSpawn == null && source.getItem(1).getCount() == 4
                && dropsNear(pos).isEmpty(), "source change during spawn discards preview without a second extraction");
        frame.setItem(ItemStack.EMPTY, false);
        require(frame.getPickResult().is(Content.UNLOADING_FRAME), "empty-frame pick block preserves the unloading item");
        frame.discard();
    }

    private void sharedFrames() {
        // Keep the four output cells away from the simultaneously ticking hopper fixture.
        var pos = new BlockPos(105, 94, 113);
        put(pos, Blocks.BARREL.defaultBlockState());
        ItemFrame first = fixtureFrame(pos, Direction.NORTH);
        ItemFrame second = fixtureFrame(pos, Direction.SOUTH);
        ItemFrame mismatched = fixtureFrame(pos, Direction.WEST);
        ItemFrame blocked = fixtureFrame(pos, Direction.EAST);
        first.setItem(new ItemStack(Items.DIRT), false);
        second.setItem(namedDirt(), false);
        mismatched.setItem(new ItemStack(Items.STONE), false);
        blocked.setItem(new ItemStack(Items.DIRT), false);
        Container source = MachineInventory.containerAt(level, pos);
        BlockPos belt = blocked.getPos().below(6);
        for (int y = pos.getY() - 1; y > belt.getY(); y--)
            put(new BlockPos(blocked.getPos().getX(), y, blocked.getPos().getZ()), Blocks.AIR.defaultBlockState());
        put(belt, Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.DOWN));
        List<ItemEntity> backlog = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ItemEntity item = new ItemEntity(level, belt.getX() + .3 + i * .1, belt.getY() + 1.5,
                    belt.getZ() + .5, new ItemStack(Items.DIRT));
            item.setNoGravity(true);
            if (!level.addFreshEntity(item)) throw new AssertionError("failed to prepare shared-frame conveyor backlog");
            backlog.add(item);
        }

        source.setItem(0, new ItemStack(Items.DIRT, 5));
        require(UnloadingFrames.unload(level, first) && source.getItem(0).isEmpty(),
                "one source stack is extracted once for the matching frame group");
        require(droppedFrom(first, Items.DIRT) == 3 && droppedFrom(second, Items.DIRT) == 2
                        && droppedFrom(mismatched, Items.DIRT) == 0 && droppedFrom(blocked, Items.DIRT) == 0,
                "odd stack remainder excludes mismatched filters and full-conveyor frames");
        clearFrameDrops(first, second, mismatched, blocked);

        source.setItem(0, new ItemStack(Items.DIRT, 5));
        require(UnloadingFrames.unload(level, first), "second shared stack unloads");
        require(droppedFrom(first, Items.DIRT) == 2 && droppedFrom(second, Items.DIRT) == 3,
                "odd stack remainder rotates to the other frame on the next unload");
        clearFrameDrops(first, second, mismatched, blocked);

        source.setItem(0, new ItemStack(Items.DIRT, 1));
        require(UnloadingFrames.unload(level, first), "single item unloads to one available frame");
        int firstSingle = droppedFrom(first, Items.DIRT);
        int secondSingle = droppedFrom(second, Items.DIRT);
        require(firstSingle + secondSingle == 1, "single item is assigned to exactly one frame");
        clearFrameDrops(first, second, mismatched, blocked);
        source.setItem(0, new ItemStack(Items.DIRT, 1));
        require(UnloadingFrames.unload(level, first)
                        && droppedFrom(first, Items.DIRT) == secondSingle
                        && droppedFrom(second, Items.DIRT) == firstSingle,
                "single-item destination rotates to the other frame");
        clearFrameDrops(first, second, mismatched, blocked);

        first.setItem(new ItemStack(Items.DIRT), false);
        second.setItem(new ItemStack(Items.STONE), false);
        source.setItem(0, new ItemStack(Items.DIRT, 3));
        source.setItem(1, new ItemStack(Items.STONE, 3));
        long due = level.getGameTime() - 1;
        ((AttachmentTarget) first).setAttached(UnloadingFrameItem.NEXT_WORK, due);
        ((AttachmentTarget) second).setAttached(UnloadingFrameItem.NEXT_WORK, due);
        UnloadingFrames.tick(first);
        UnloadingFrames.tick(second);
        require(source.getItem(0).getCount() + source.getItem(1).getCount() == 3
                        && droppedFrom(first, Items.DIRT) + droppedFrom(second, Items.DIRT)
                        + droppedFrom(first, Items.STONE) + droppedFrom(second, Items.STONE)
                        + droppedFrom(mismatched, Items.STONE) == 3,
                "multiple frames share one one-second container timer");
        clearFrameDrops(first, second, mismatched, blocked);
        backlog.forEach(ItemEntity::discard);
        first.discard(); second.discard(); mismatched.discard(); blocked.discard();
    }

    private void sharedSelectedSlot() {
        var pos = new BlockPos(124, 90, 122);
        put(pos, Blocks.BARREL.defaultBlockState());
        ItemFrame filtered = fixtureFrame(pos, Direction.NORTH);
        ItemFrame unfiltered = fixtureFrame(pos, Direction.SOUTH);
        filtered.setItem(new ItemStack(Items.DIRT), false);
        unfiltered.setItem(ItemStack.EMPTY, false);
        Container source = MachineInventory.containerAt(level, pos);
        source.setItem(0, new ItemStack(Items.STONE, 5));
        source.setItem(1, new ItemStack(Items.DIRT, 5));
        require(UnloadingFrames.unload(level, filtered) && source.getItem(0).getCount() == 5
                        && source.getItem(1).isEmpty(),
                "filtered frame selects its later matching source slot");
        require(droppedFrom(filtered, Items.DIRT) == 3 && droppedFrom(unfiltered, Items.DIRT) == 2,
                "unfiltered frame shares the selected slot even when its first slot differs");
        clearFrameDrops(filtered, unfiltered);
        filtered.discard(); unfiltered.discard();
    }

    private int droppedFrom(ItemFrame frame, net.minecraft.world.item.Item item) {
        var face = frame.getDirection();
        Vec3 spawn = frame.position().add(face.getStepX() * .3, face.getStepY() * .3 - .125, face.getStepZ() * .3);
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(spawn, spawn).inflate(.55),
                entity -> !entity.isRemoved() && entity.getItem().is(item)).stream()
                .mapToInt(entity -> entity.getItem().getCount()).sum();
    }

    private void clearFrameDrops(ItemFrame... group) {
        for (ItemFrame frame : group) {
            var face = frame.getDirection();
            Vec3 spawn = frame.position().add(face.getStepX() * .3,
                    face.getStepY() * .3 - .125, face.getStepZ() * .3);
            level.getEntitiesOfClass(ItemEntity.class, new AABB(spawn, spawn).inflate(.55)).forEach(ItemEntity::discard);
        }
    }

    private ItemFrame fixtureFrame(BlockPos support, Direction face) {
        ItemFrame frame = new ItemFrame(level, support.relative(face), face);
        require(frame.survives(), "fixture item frame has a valid native support on " + face);
        UnloadingFrames.mark(frame);
        require(level.addFreshEntity(frame), "fixture item frame is added on " + face);
        frames.add(frame);
        return frame;
    }

    private void doubleChest() {
        var pos = new BlockPos(110, 90, 110);
        var left = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.LEFT);
        put(pos, left);
        BlockPos mate = ChestBlock.getConnectedBlockPos(pos, left);
        put(mate, left.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        var frame = fixtureFrame(pos, Direction.NORTH);
        var otherHalfFrame = fixtureFrame(mate, Direction.NORTH);
        frame.setItem(new ItemStack(Items.DIAMOND), false);
        otherHalfFrame.setItem(new ItemStack(Items.DIAMOND), false);
        var source = MachineInventory.containerAt(level, pos);
        require(source != null && source.getContainerSize() == 54, "native double chest resolves both halves");
        source.setItem(53, new ItemStack(Items.DIAMOND, 2));
        require(UnloadingFrames.unload(level, frame) && source.getItem(53).isEmpty(),
                "two frames on separate double-chest halves share one source stack");
        require(droppedFrom(frame, Items.DIAMOND) == 1 && droppedFrom(otherHalfFrame, Items.DIAMOND) == 1,
                "container grouping includes frames on both chest halves");
        frame.discard(); otherHalfFrame.discard(); dropsNear(pos).forEach(ItemEntity::discard);
    }

    private void sided() {
        var pos = new BlockPos(116, 90, 110);
        var frame = place(pos, Direction.EAST, true);
        put(pos, Blocks.FURNACE.defaultBlockState());
        var source = MachineInventory.containerAt(level, pos);
        source.setItem(0, new ItemStack(Items.ANCIENT_DEBRIS, 3)); source.setItem(1, new ItemStack(Items.COAL, 3));
        frame.setItem(new ItemStack(Items.NETHERITE_SCRAP), false);
        var furnace = (net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity) source;
        var recipe = level.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.SMELTING,
                new net.minecraft.world.item.crafting.SingleRecipeInput(new ItemStack(Items.ANCIENT_DEBRIS)), level).orElseThrow();
        int expectedExperience = Math.round(recipe.value().experience() * 40.0F);
        for (int i = 0; i < 40; i++) furnace.setRecipeUsed(recipe);
        level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new AABB(pos).inflate(3))
                .forEach(net.minecraft.world.entity.ExperienceOrb::discard);
        int successfulOutputs=0;
        for (int output = 0; output < 9; output++) {
            source.setItem(2, new ItemStack(Items.NETHERITE_SCRAP));
            require(UnloadingFrames.unload(level, frame) && source.getItem(0).getCount() == 3
                            && source.getItem(1).getCount() == 3 && source.getItem(2).isEmpty(),
                    "frame output "+(output+1)+" succeeds once and empties the result slot");
            successfulOutputs++;
            int earned = experienceNear(pos);
            require(earned == expectedExperience, "furnace output "+(output+1)+" XP is "+earned
                    +"; native recipe-use total is "+expectedExperience);
            dropsNear(pos).forEach(ItemEntity::discard);
        }
        require(successfulOutputs==9&&source.getItem(2).isEmpty(),
                "nine independent result stacks were successfully extracted from one furnace");
        furnace.awardUsedRecipesAndPopExperience(actor);
        require(experienceNear(pos) == expectedExperience,
                "manual furnace recipe claim after frame extraction awards no extra XP");
        require(level.destroyBlock(pos, true), "native break succeeds after repeated frame extraction");
        require(experienceNear(pos) == expectedExperience,
                "breaking the furnace after frame extraction awards no extra XP");
        frame.discard(); dropsNear(pos).forEach(ItemEntity::discard);
        level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new AABB(pos).inflate(3))
                .forEach(net.minecraft.world.entity.ExperienceOrb::discard);
    }

    private void preparePhysicsDrop() {
        BlockPos support=new BlockPos(118,90,112);
        physicsFrame=place(support,Direction.EAST,true);
        Container source=MachineInventory.containerAt(level,support);
        source.setItem(0,new ItemStack(Items.DIRT,5));
        require(UnloadingFrames.unload(level,physicsFrame),"native frame allocation creates the physics fixture drop");
        var drops=dropsNear(support);
        require(drops.size()==1&&drops.getFirst().getItem().getCount()==5,
                "one native item entity receives the full allocated stack");
        physicsDrop=drops.getFirst();physicsStart=physicsDrop.position();physicsStarted=level.getGameTime();
        requireInsideFrameCell(physicsDrop,physicsFrame,"allocated item spawn footprint");
        require(physicsDrop.getDeltaMovement().lengthSqr()==0,
                "allocated item starts with zero velocity");
    }

    private int experienceNear(BlockPos pos) {
        return level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new AABB(pos).inflate(3))
                .stream().mapToInt(orb -> orb.getValue()
                        * ((dev.govnoshevanie2.frameprobe.mixin.FurnaceFrameExperienceCountAccess)(Object)orb).gv2$getCount())
                .sum();
    }

    private void saturatedBelt() {
        BlockPos pos = new BlockPos(120, 90, 108);
        ItemFrame frame = place(pos, Direction.EAST, true);
        put(pos, Blocks.FURNACE.defaultBlockState());
        var source = MachineInventory.containerAt(level, pos);
        source.setItem(2, new ItemStack(Items.IRON_INGOT, 3));
        frame.setItem(new ItemStack(Items.IRON_INGOT), false);
        BlockPos belt = frame.getPos().below(6);
        for (int y = pos.getY() - 1; y > belt.getY(); y--)
            put(new BlockPos(belt.getX(), y, belt.getZ()), Blocks.AIR.defaultBlockState());
        put(belt, Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.DOWN));
        List<ItemEntity> backlog = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ItemEntity item = new ItemEntity(level, belt.getX() + .3 + i * .1, belt.getY() + 1.5,
                    belt.getZ() + .5, new ItemStack(Items.DIRT));
            item.setNoGravity(true);
            if (!level.addFreshEntity(item)) throw new AssertionError("failed to prepare conveyor saturation fixture");
            backlog.add(item);
        }
        require(!UnloadingFrames.unload(level, frame) && source.getItem(2).getCount() == 3,
                "unloading pauses when a loaded conveyor below has more than four resident items");
        backlog.forEach(ItemEntity::discard);
        require(UnloadingFrames.unload(level, frame) && source.getItem(2).isEmpty(),
                "unloading resumes after conveyor backlog clears");
        frame.discard();
        dropsNear(pos).forEach(ItemEntity::discard);
    }

    private void unloadedMate() {
        var pos = new BlockPos(1615, 90, 1608);
        level.getChunk(pos);
        var state = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.LEFT);
        var mate = ChestBlock.getConnectedBlockPos(pos, state);
        require(!level.hasChunkAt(mate), "boundary fixture partner chunk starts unloaded");
        originals.put(pos, level.getBlockState(pos)); level.setBlock(pos, state, 18);
        require(MachineInventory.containerAt(level, pos) == null && !level.hasChunkAt(mate), "double chest lookup never loads an absent partner chunk");
    }

    private void nativeBreak() {
        var pos = new BlockPos(110, 90, 116);
        var frame = place(pos, Direction.NORTH, true);
        frame.setItem(new ItemStack(Items.DIAMOND), false);
        frame.hurtServer(level, level.damageSources().playerAttack(actor), 1);
        require(!frame.isRemoved() && frame.getItem().isEmpty() && countNear(pos, Items.DIAMOND) == 1, "first native hit releases only the filter");
        frame.hurtServer(level, level.damageSources().playerAttack(actor), 1);
        require(frame.isRemoved() && countNear(pos, Content.UNLOADING_FRAME) == 1 && countNear(pos, Items.ITEM_FRAME) == 0,
                "breaking the empty frame drops exactly one custom frame");
        dropsNear(pos).forEach(ItemEntity::discard);
    }

    private void restartChecks() throws Exception {
        var state = com.google.gson.JsonParser.parseString(Files.readString(WORK.resolve("restart.json"))).getAsJsonObject();
        clock = level.getEntitiesOfClass(ItemFrame.class, new AABB(CLOCK).inflate(2)).stream()
                .filter(UnloadingFrames::isUnloading).findFirst().orElseThrow();
        require(ItemStack.isSameItemSameComponents(clock.getItem(), namedDirt()), "full server restart preserves the frame and filter");
        var source = MachineInventory.containerAt(level, CLOCK);
        int before = state.get("count").getAsInt(), after = countStored(source);
        long elapsed = level.getGameTime() - state.get("game_time").getAsLong();
        require(after <= before && before - after <= (elapsed / UnloadingFrames.INTERVAL + 1) * 64 && (before - after) % 64 == 0,
                "restart resumes bounded work without an unloaded-time burst");
        require(countNear(CLOCK, Items.DIRT) + after == 256, "world drops plus stored items conserve all inventory across restart");
        clock.hurtServer(level, level.damageSources().explosion(null, null), 1);
        require(countNear(CLOCK, Content.UNLOADING_FRAME) == 1 && countNear(CLOCK, Items.DIRT) + after == 257,
                "native explosion break after restart returns one frame and one filter");
        level.setBlock(CLOCK, Blocks.AIR.defaultBlockState(), 3);
        var hopper = (net.minecraft.world.level.block.entity.HopperBlockEntity) level.getBlockEntity(PERSISTENT_HOPPER);
        require(hopper != null && HopperEnhancers.enhanced(hopper), "hopper upgrade survives a full server restart");
        require(((AttachmentTarget) hopper).getAttached(HopperEnhancers.VISUAL) != null,
                "Polymer upgrade visual is recreated after a full server restart");
        put(PERSISTENT_HOPPER.east(), Blocks.BARREL.defaultBlockState());
        hopper.setItem(0, new ItemStack(Items.GOLD_INGOT, 64));
        net.minecraft.world.level.block.entity.HopperBlockEntity.pushItemsTick(level, PERSISTENT_HOPPER, hopper.getBlockState(), hopper);
        require(hopper.isEmpty() && MachineInventory.containerAt(level, PERSISTENT_HOPPER.east()).getItem(0).getCount() == 64,
                "restored upgraded hopper resumes whole-stack transfers");
        level.setBlock(PERSISTENT_HOPPER, Blocks.AIR.defaultBlockState(), 3);
        require(countNear(PERSISTENT_HOPPER, Content.HOPPER_ENHANCER) == 1,
                "destroying the upgraded hopper returns exactly one accelerator");
    }

    private static ItemStack namedDirt() {
        var stack = new ItemStack(Items.DIRT); stack.set(DataComponents.CUSTOM_NAME, Component.literal("Frame filter fixture")); return stack;
    }
    private void put(BlockPos pos, BlockState state) { originals.putIfAbsent(pos, level.getBlockState(pos)); level.setBlock(pos, state, 3); }
    private List<ItemEntity> dropsNear(BlockPos pos) { return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(5, 16, 5), e -> !e.isRemoved()); }
    private int countNear(BlockPos pos, net.minecraft.world.item.Item item) { return dropsNear(pos).stream().filter(e -> e.getItem().is(item)).mapToInt(e -> e.getItem().getCount()).sum(); }
    private static int countStored(Container source) { int count = 0; for (int i = 0; i < source.getContainerSize(); i++) count += source.getItem(i).getCount(); return count; }
    private void require(boolean value, String message) { if (!value) throw new AssertionError(message); if (!checks.contains(message)) checks.add(message); }
    private void restoreBlocks() { for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 18); originals.clear(); }
    private void clearDrops() { for (var e : level.getEntitiesOfClass(ItemEntity.class, AREA)) e.discard(); }

    private void finish(MinecraftServer server, Throwable error, boolean preserve) {
        if (finished) return; finished = true;
        try {
            for (var frame : frames) if (!preserve || frame != clock) frame.discard();
            if (preserve) { originals.remove(CLOCK); originals.remove(PERSISTENT_HOPPER); }
            HopperEnhancerChecks.cleanup(level);
            restoreBlocks();
            if (!preserve) clearDrops();
            for (var chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
            var result = new LinkedHashMap<String, Object>(); result.put("status", error == null ? "PASS" : "FAIL");
            result.put("restart", RESTART); result.put("checks", checks);
            if (error != null) { result.put("error", error.toString()); error.printStackTrace(); }
            Files.createDirectories(WORK);
            Files.writeString(WORK.resolve(RESTART ? "phase2.json" : "phase1.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
            Files.createDirectories(RESULT.toAbsolutePath().getParent());
            Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(result));
            System.out.println("GV2_UNLOADING_FRAME " + result);
        } catch (Throwable cleanup) { cleanup.printStackTrace(); }
        finally { if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false); }
    }
}
