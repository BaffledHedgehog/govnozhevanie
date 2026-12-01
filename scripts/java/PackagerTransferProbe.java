package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Opt-in native inventory regression; shares the existing map-cache server check. */
public final class PackagerTransferProbe implements ModInitializer {
    private MinecraftServer server;
    private int age;
    private boolean done;
    private final List<String> checks = new ArrayList<>();

    @Override public void onInitialize() {
        if (System.getProperty("gv2.packagerResult") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(value -> server = value);
        ServerTickEvents.END_SERVER_TICK.register(value -> {
            if (done || ++age < 3) return;
            done = true;
            run();
        });
    }

    private void run() {
        var level = server.overworld();
        var chestPos = new BlockPos(48, 280, 48);
        var shulkerPos = chestPos.east(3);
        var report = new LinkedHashMap<String, Object>();
        boolean placed = false;
        try {
            if (!level.getBlockState(chestPos).isAir() || !level.getBlockState(shulkerPos).isAir())
                throw new AssertionError("Packager test cells are occupied");
            placed = true;
            level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            level.setBlock(shulkerPos, Blocks.SHULKER_BOX.defaultBlockState(), 3);
            var chest = (Container) level.getBlockEntity(chestPos);
            var destination = (Container) level.getBlockEntity(shulkerPos);
            ServerPlayer player = ProbeActors.create(level, new GameProfile(
                    UUID.nameUUIDFromBytes("gv2-packager-check".getBytes(java.nio.charset.StandardCharsets.UTF_8)), "GV2Packager"));
            player.setPos(48.5, 280, 46.5);
            player.getInventory().setSelectedSlot(0);
            var shulkers = BuiltInRegistries.ITEM.stream().filter(item -> item instanceof BlockItem block
                    && block.getBlock() instanceof ShulkerBoxBlock).toList();
            require(shulkers.size() == 17, "all 17 native shulker variants covered");
            for (var item : shulkers) {
                chest.clearContent();
                ItemStack box = new ItemStack(item);
                box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.EMERALD, 5))));
                require(box.is(ItemTags.SHULKER_BOXES), "native variant belongs to shulker tag");
                chest.setItem(0, box.copy());
                chest.setItem(8, new ItemStack(Items.DIAMOND, 37));
                chest.setItem(26, new ItemStack(Items.COAL));
                ItemStack carrier = new ItemStack(Content.PACKAGER);
                player.getInventory().setSelectedItem(carrier);
                use(player, chestPos);
                var packed = carrier.get(DataComponents.CONTAINER).itemCopies().toList();
                require(ItemStack.matches(chest.getItem(0), box) && chest.getItem(8).isEmpty()
                        && chest.getItem(26).isEmpty(), "mixed loading leaves the complete shulker in its source slot");
                require(packed.get(0).isEmpty() && packed.get(8).getCount() == 37
                        && packed.get(26).is(Items.COAL)
                        && packed.stream().noneMatch(stack -> stack.is(ItemTags.SHULKER_BOXES)), "packing retains item slots and excludes shulkers");
                chest.clearContent();
                use(player, chestPos);
                require(!carrier.has(DataComponents.CONTAINER) && chest.getItem(8).getCount() == 37,
                        "mixed payload unpacks once without duplication");
                chest.clearContent();
                chest.setItem(0, box.copy());
                use(player, chestPos);
                require(!carrier.has(DataComponents.CONTAINER) && ItemStack.matches(chest.getItem(0), box),
                        "shulker-only source leaves the packager empty");
                chest.clearContent();
                carrier.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(box.copy())));
                use(player, chestPos);
                require(!carrier.has(DataComponents.CONTAINER) && ItemStack.matches(chest.getItem(0), box),
                        "legacy packed shulkers can still be unloaded");
            }
            chest.clearContent();
            chest.setItem(8, new ItemStack(Items.DIAMOND, 37));
            ItemStack carrier = new ItemStack(Content.PACKAGER);
            player.getInventory().setSelectedItem(carrier);
            use(player, chestPos);
            use(player, shulkerPos);
            require(!carrier.has(DataComponents.CONTAINER) && destination.getItem(8).getCount() == 37,
                    "unpacking ordinary contents into a shulker box remains allowed");
            use(player, shulkerPos);
            require(destination.isEmpty() && carrier.has(DataComponents.CONTAINER),
                    "packing ordinary contents from a placed shulker remains allowed");
            report.put("status", "PASS");
        } catch (Throwable failure) {
            report.put("status", "FAIL");
            report.put("failure", failure.toString());
        } finally {
            if (placed) for (var pos : List.of(chestPos, shulkerPos)) {
                if (level.getBlockEntity(pos) instanceof Container container) container.clearContent();
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        report.put("checks", checks);
        try {
            Path output = Path.of(System.getProperty("gv2.packagerResult"));
            Files.createDirectories(output.toAbsolutePath().getParent());
            Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (java.io.IOException error) { throw new IllegalStateException(error); }
    }

    private void use(ServerPlayer player, BlockPos pos) {
        Content.PACKAGER.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false)));
    }

    private void require(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        checks.add(label);
    }
}
