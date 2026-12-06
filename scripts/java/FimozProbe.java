package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.Level;
import org.apache.commons.lang3.math.Fraction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only native regression checks for Fimoz bundle behavior. */
public final class FimozProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<ServerPlayer> ownedActors = new ArrayList<>();
    private final List<ItemEntity> ownedDrops = new ArrayList<>();
    private final Set<UUID> preexistingDrops = new HashSet<>();
    private ServerLevel world;
    private int ticks;
    private long forcedChunk;
    private boolean wasForced;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            world = server.overworld();
            var pos = world.getLevelData().getRespawnData().pos();
            forcedChunk = net.minecraft.world.level.ChunkPos.pack(pos.getX() >> 4,pos.getZ() >> 4);
            wasForced = world.getForceLoadedChunks().contains(forcedChunk);
            world.setChunkForced(pos.getX() >> 4,pos.getZ() >> 4,true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> { if (++ticks == 80) run(server); });
    }

    private void run(MinecraftServer server) {
        String error = "";
        try {
            world = server.overworld();
            capacityAndVanillaIsolation();
            nativeInventoryAndSelection();
            itemRulesAndDisplay();
            presentationChecks(world);
            persistenceAndDyeRecipe(server);
            destructionDropsOnce();
        } catch (Throwable failure) {
            failure.printStackTrace();
            error = failure.toString();
        } finally {
            for (ItemEntity entity : ownedDrops) entity.discard();
            for (ServerPlayer actor : ownedActors) actor.discard();
            if (!wasForced) world.setChunkForced(net.minecraft.world.level.ChunkPos.getX(forcedChunk),
                    net.minecraft.world.level.ChunkPos.getZ(forcedChunk),false);
        }
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(
                    Map.of("status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error)));
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private void capacityAndVanillaIsolation() {
        require(FimozBundleCapacity.capacity(BundleContents.EMPTY) == FimozBundleCapacity.VANILLA_CAPACITY,
                "shared native BundleContents.EMPTY remains vanilla capacity");

        ItemStack fimoz = fimoz();
        BundleContents.Mutable contents = fimoz.get(DataComponents.BUNDLE_CONTENTS).asMutable();
        int accepted = 0;
        for (int i = 0; i < 4; i++) accepted += contents.tryInsert(new ItemStack(Items.STONE, 64));
        require(accepted == 256 && contents.weight().equals(Fraction.getFraction(4, 1)),
                "native Fimoz contents accept four full 64-stone stacks: accepted="+accepted+", weight="+contents.weight()+", capacity="+FimozBundleCapacity.capacity(contents));
        require(contents.tryInsert(new ItemStack(Items.STONE, 64)) == 0,
                "native Fimoz contents reject a fifth full stone stack");
        fimoz.set(DataComponents.BUNDLE_CONTENTS, contents.toImmutable());
        require(fimoz.get(DataComponents.BUNDLE_CONTENTS).weight().getOrThrow().equals(Fraction.getFraction(4, 1)),
                "four-stack Fimoz contents retain four units of native weight");
        require(fimoz.get(DataComponents.BUNDLE_CONTENTS).items().size() == 4
                        && fimoz.get(DataComponents.BUNDLE_CONTENTS).itemCopies()
                        .allMatch(row -> !row.isEmpty() && row.getCount() == 64),
                "full bundle stores four valid native stacks, never an oversized or empty row");
        var partial = fimoz().get(DataComponents.BUNDLE_CONTENTS).asMutable();
        partial.tryInsert(new ItemStack(Items.STONE, 40));
        require(partial.tryInsert(new ItemStack(Items.STONE, 64)) == 64,
                "insertion splits a source stack between a partial row and a new row");
        var splitRows = partial.toImmutable().items();
        require(splitRows.stream().mapToInt(row -> row.count()).sum() == 104
                        && splitRows.stream().allMatch(row -> row.count() <= 64 && !row.create().isEmpty()),
                "partial merge preserves all 104 items as valid rows");
        var old = fimoz();
        old.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
                net.minecraft.world.item.ItemStackTemplate.fromStack(new ItemStack(Items.STONE, 128)))));
        require(old.get(DataComponents.BUNDLE_CONTENTS).items().size() == 2
                        && old.get(DataComponents.BUNDLE_CONTENTS).items().stream().mapToInt(row -> row.count()).sum() == 128,
                "previously saved oversized rows repair without losing items");

        BundleContents.Mutable ordinary = new ItemStack(Items.BUNDLE)
                .getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY).asMutable();
        require(ordinary.tryInsert(new ItemStack(Items.STONE, 64)) == 64
                        && ordinary.tryInsert(new ItemStack(Items.STONE, 64)) == 0,
                "ordinary native bundle remains capped at one full stone stack");
        require(FimozBundleCapacity.capacity(BundleContents.EMPTY) == 1,
                "Fimoz insertion does not mutate the shared empty contents singleton");
    }

    private void nativeInventoryAndSelection() {
        CapturingPlayer actor = actor("GV2FimozClick");
        FimozItem item = (FimozItem) Content.FIMOZ;

        ItemStack bundleInHand = fimoz();
        SimpleContainer clickedContainer = new SimpleContainer(new ItemStack(Items.STONE, 64));
        Slot clickedSlot = new Slot(clickedContainer, 0, 0, 0);
        require(item.overrideStackedOnOther(bundleInHand, clickedSlot, ClickAction.PRIMARY, actor),
                "native overrideStackedOnOther inserts the clicked slot stack into a Fimoz cursor stack");
        require(bundleInHand.get(DataComponents.BUNDLE_CONTENTS).items().stream().mapToInt(t -> t.count()).sum()
                        + clickedContainer.getItem(0).getCount() == 64,
                "hand-bundle insertion conserves clicked stack count");

        ItemStack bundleInSlot = fimoz();
        SimpleContainer bundleContainer = new SimpleContainer(bundleInSlot);
        Slot bundleSlot = new Slot(bundleContainer, 0, 0, 0);
        List<ItemStack> carried = new ArrayList<>(List.of(new ItemStack(Items.STONE, 64)));
        SlotAccess carriedAccess = SlotAccess.forListElement(carried, 0);
        require(item.overrideOtherStackedOnMe(bundleSlot.getItem(), carried.getFirst(), bundleSlot,
                        ClickAction.PRIMARY, actor, carriedAccess),
                "native overrideOtherStackedOnMe inserts the carried stack into a slotted Fimoz");
        require(bundleSlot.getItem().get(DataComponents.BUNDLE_CONTENTS).items().stream()
                        .mapToInt(t -> t.count()).sum() + carried.getFirst().getCount() == 64,
                "slot-bundle insertion conserves carried stack count");

        ItemStack selection = fimoz();
        BundleContents.Mutable many = selection.get(DataComponents.BUNDLE_CONTENTS).asMutable();
        List<Item> icons = List.of(Items.STONE, Items.DIRT, Items.COBBLESTONE, Items.SAND, Items.GRAVEL,
                Items.OAK_PLANKS, Items.STICK, Items.COAL, Items.IRON_INGOT, Items.GOLD_INGOT,
                Items.DIAMOND, Items.EMERALD);
        for (Item icon : icons) require(many.tryInsert(new ItemStack(icon)) == 1,
                "Fimoz accepts mini-grid item " + icon);
        selection.set(DataComponents.BUNDLE_CONTENTS, many.toImmutable());
        require(BundleItem.getNumberOfItemsToShow(selection) == 12,
                "Fimoz uses the native 12-item bundle mini-grid");
        for (int index = 0; index < 12; index++) {
            BundleItem.toggleSelectedItem(selection, index);
            require(BundleItem.getSelectedItemIndex(selection) == index
                            && BundleItem.getSelectedItem(selection).typeHolder().value() == selection.get(DataComponents.BUNDLE_CONTENTS).items().get(index).typeHolder().value(),
                    "native bundle selection index " + index + " identifies its item");
        }

        ItemStack extracted = fimoz();
        BundleContents.Mutable one = extracted.get(DataComponents.BUNDLE_CONTENTS).asMutable();
        one.tryInsert(new ItemStack(Items.STONE, 64));
        extracted.set(DataComponents.BUNDLE_CONTENTS, one.toImmutable());
        BundleItem.toggleSelectedItem(extracted, 0);
        actor.drop = null;
        item.onUseTick(world, actor, extracted, item.getUseDuration(extracted, actor));
        require(actor.drop != null && actor.drop.is(Items.STONE) && actor.drop.getCount() == 64
                        && extracted.get(DataComponents.BUNDLE_CONTENTS).isEmpty(),
                "native selected-item extraction conserves the complete contained stack");
    }

    private void itemRulesAndDisplay() {
        ItemStack fimoz = fimoz();
        BundleContents.Mutable full = fimoz.get(DataComponents.BUNDLE_CONTENTS).asMutable();
        full.tryInsert(new ItemStack(Items.STONE, 64));
        fimoz.set(DataComponents.BUNDLE_CONTENTS, full.toImmutable());
        require(Math.abs(BundleItem.getFullnessDisplay(fimoz) - 0.25f) < 0.0001f,
                "native bundle fullness hook reports 64 of 256 as one quarter");

        BundleContents.Mutable tools = fimoz().get(DataComponents.BUNDLE_CONTENTS).asMutable();
        int acceptedTools = 0;
        for (int i = 0; i < 4; i++) acceptedTools += tools.tryInsert(new ItemStack(Items.WOODEN_PICKAXE));
        require(acceptedTools == 4 && tools.tryInsert(new ItemStack(Items.WOODEN_PICKAXE)) == 0,
                "four unstackable tools fit Fimoz and a fifth is rejected at equal total weight");

        ItemStack nestedBundle = new ItemStack(Items.BUNDLE);
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        require(!BundleContents.canItemBeInBundle(shulker), "native shulker eligibility is unchanged");
        for (var candidate : List.of(nestedBundle, shulker, new ItemStack(Content.FIMOZ))) {
            var fimozRules = fimoz().get(DataComponents.BUNDLE_CONTENTS).asMutable();
            var vanillaRules = new ItemStack(Items.BUNDLE).get(DataComponents.BUNDLE_CONTENTS).asMutable();
            require(fimozRules.tryInsert(candidate.copy()) == vanillaRules.tryInsert(candidate.copy()),
                    "native nesting eligibility matches ordinary bundle for " + candidate.getItem());
        }
    }

    private void presentationChecks(ServerLevel level) {
        var actor=actor("GV2FimozWire");
        var context=((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider)actor.connection).getPacketContext();
        for(int amount=64;amount<=256;amount+=64){
            var original=fimoz();var editor=original.get(DataComponents.BUNDLE_CONTENTS).asMutable();
            for(int left=amount;left>0;left-=64)editor.tryInsert(new ItemStack(Items.STONE,64));
            original.set(DataComponents.BUNDLE_CONTENTS,editor.toImmutable());
            var wire=eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(original,context,level.registryAccess());
            var rows=wire.get(DataComponents.BUNDLE_CONTENTS).items();
            require(wire.is(Items.BUNDLE) && rows.stream().mapToInt(row->row.count()).sum()==amount
                    && rows.stream().allMatch(row->row.count()==64 && row.getMaxStackSize()<=99 && !row.create().isEmpty()),
                    "wire preserves real counts and valid native stacks at "+amount);
            require(Float.isFinite(BundleItem.getFullnessDisplay(wire)),"approximate client fullness stays finite");
            var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),level.registryAccess());
            try{
                var packet=new net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket(36,wire);
                net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket.STREAM_CODEC.encode(buffer,packet);
                var decoded=net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket.STREAM_CODEC.decode(buffer);
                var real=eu.pb4.polymer.core.api.item.PolymerItemUtils.getRealItemStack(decoded.itemStack(),level.registryAccess());
                require(real.is(Content.FIMOZ) && real.get(DataComponents.BUNDLE_CONTENTS).equals(original.get(DataComponents.BUNDLE_CONTENTS)),
                        "creative packet retains exact real contents at "+amount);
            }finally{buffer.release();}
        }
    }

    private void persistenceAndDyeRecipe(MinecraftServer server) {
        ItemStack saved = fimoz();
        BundleContents.Mutable contents = saved.get(DataComponents.BUNDLE_CONTENTS).asMutable();
        for (int i = 0; i < 3; i++) contents.tryInsert(new ItemStack(Items.STONE, 64));
        for (int i = 0; i < 12; i++) contents.tryInsert(new ItemStack(List.of(Items.DIRT, Items.SAND,
                Items.GRAVEL, Items.OAK_PLANKS, Items.STICK, Items.COAL, Items.IRON_INGOT,
                Items.GOLD_INGOT, Items.DIAMOND, Items.EMERALD, Items.COBBLESTONE, Items.GLASS).get(i)));
        contents.toggleSelectedItem(7);
        saved.set(DataComponents.BUNDLE_CONTENTS, contents.toImmutable());
        saved.set(DataComponents.CUSTOM_NAME, Component.literal("Regression Fimoz"));
        saved.set(DataComponents.MAX_DAMAGE, 100);
        saved.set(DataComponents.DAMAGE, 37);

        var ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        var encoded = ItemStack.CODEC.encodeStart(ops, saved).getOrThrow();
        ItemStack restored = ItemStack.CODEC.parse(ops, encoded).getOrThrow();
        BundleContents restoredContents = restored.get(DataComponents.BUNDLE_CONTENTS);
        require(restored.is(Content.FIMOZ) && restoredContents.items().stream().mapToInt(t -> t.count()).sum() == 204
                        && restoredContents.getSelectedItemIndex() == -1
                        && restored.get(DataComponents.CUSTOM_NAME).equals(saved.get(DataComponents.CUSTOM_NAME))
                        && restored.get(DataComponents.MAX_DAMAGE) == 100
                        && restored.get(DataComponents.DAMAGE) == 37,
                "native ItemStack data codec preserves full contents, name and damage; selection resets as in vanilla");

        var recipeId = ResourceKey.<net.minecraft.world.item.crafting.Recipe<?>>create(
                Registries.RECIPE, Govnoshevanie2.id("fimoz_dyed"));
        var holder = server.getRecipeManager().byKey(recipeId).orElseThrow();
        require(holder.value() instanceof CraftingRecipe, "fimoz_dyed resolves to a native crafting recipe");
        CraftingRecipe recipe = (CraftingRecipe) holder.value();
        ItemStack inputFimoz = saved.copy();
        ItemStack dye = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("red_dye")));
        CraftingInput input = CraftingInput.of(2, 1, List.of(inputFimoz, dye));
        require(recipe.matches(input, world), "native fimoz_dyed recipe matches a named full Fimoz and dye");
        ItemStack dyed = recipe.assemble(input);
        int expectedRed = DyedItemColor.applyDyes((DyedItemColor)null,
                List.of(DyeColor.RED)).rgb();
        require(dyed.is(Content.FIMOZ) && dyed.get(DataComponents.DYED_COLOR) != null
                        && dyed.get(DataComponents.DYED_COLOR).rgb() == expectedRed
                        && dyed.get(DataComponents.BUNDLE_CONTENTS).equals(saved.get(DataComponents.BUNDLE_CONTENTS))
                        && dyed.get(DataComponents.CUSTOM_NAME).equals(saved.get(DataComponents.CUSTOM_NAME))
                        && dyed.get(DataComponents.MAX_DAMAGE) == 100 && dyed.get(DataComponents.DAMAGE) == 37,
                "native dye crafting adds red color and preserves contents, selection, name and damage metadata");
    }

    private void destructionDropsOnce() {
        BlockPosAndEntities fixture = new BlockPosAndEntities(world);
        world.getChunk(net.minecraft.core.BlockPos.containing(fixture.x, fixture.y, fixture.z));
        for (ItemEntity entity : world.getEntitiesOfClass(ItemEntity.class, fixture.box(), ignored -> true)) {
            preexistingDrops.add(entity.getUUID());
        }
        ItemStack carrier = fimoz();
        BundleContents.Mutable contents = carrier.get(DataComponents.BUNDLE_CONTENTS).asMutable();
        for (int i = 0; i < 4; i++) contents.tryInsert(new ItemStack(Items.STONE, 64));
        carrier.set(DataComponents.BUNDLE_CONTENTS, contents.toImmutable());
        ItemEntity destroyed = new ItemEntity(world, fixture.x, fixture.y, fixture.z, carrier);

        ((FimozItem) Content.FIMOZ).onDestroyed(destroyed);
        require(destroyed.getItem().get(DataComponents.BUNDLE_CONTENTS).isEmpty(),
                "native Fimoz destruction clears its source contents before spawning drops");
        ownDropsAround(fixture, destroyed.getUUID());
        int firstTotal = ownedDrops.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
        require(firstTotal == 256, "native Fimoz destruction emits the contents exactly once: " + firstTotal);

        ((FimozItem) Content.FIMOZ).onDestroyed(destroyed);
        ownDropsAround(fixture, destroyed.getUUID());
        int secondTotal = ownedDrops.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
        require(secondTotal == firstTotal, "repeated native destruction callback emits no duplicate contents");
    }

    private void ownDropsAround(BlockPosAndEntities fixture, UUID excluded) {
        for (ItemEntity entity : world.getEntitiesOfClass(ItemEntity.class,
                fixture.box(), candidate -> !candidate.getUUID().equals(excluded)
                        && !preexistingDrops.contains(candidate.getUUID()))) {
            boolean alreadyOwned = ownedDrops.stream().anyMatch(owned -> owned.getUUID().equals(entity.getUUID()));
            if (!alreadyOwned) ownedDrops.add(entity);
        }
    }

    private ItemStack fimoz() { return new ItemStack(Content.FIMOZ); }

    private CapturingPlayer actor(String name) {
        CapturingPlayer player = new CapturingPlayer(world.getServer(), world,
                new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
        ownedActors.add(player);
        new ProbePackets(player);
        player.initInventoryMenu();
        return player;
    }

    private void require(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks.add(label);
    }

    private static final class CapturingPlayer extends ServerPlayer {
        private ItemStack drop;

        private CapturingPlayer(MinecraftServer server, ServerLevel level, GameProfile profile,
                                ClientInformation information) {
            super(server, level, profile, information);
        }

        @Override public ItemEntity drop(ItemStack stack, boolean throwRandomly,
                                         net.minecraft.util.Prediction prediction) {
            drop = stack.copy();
            return null;
        }
    }

    private record BlockPosAndEntities(double x, double y, double z, net.minecraft.world.phys.AABB box) {
        private BlockPosAndEntities(ServerLevel world) {
            this(world.getLevelData().getRespawnData().pos().getX() + 0.5, world.getLevelData().getRespawnData().pos().getY() + 1.0,
                    world.getLevelData().getRespawnData().pos().getZ() + 0.5,
                    new net.minecraft.world.phys.AABB(world.getLevelData().getRespawnData().pos()).inflate(4.0));
        }
    }
}
