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
import net.minecraft.world.inventory.ShulkerBoxMenu;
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
        var matePos = chestPos.east();
        var shulkerPos = chestPos.east(3);
        var report = new LinkedHashMap<String, Object>();
        boolean placed = false;
        try {
            if (!level.getBlockState(chestPos).isAir() || !level.getBlockState(shulkerPos).isAir()
                    || !level.getBlockState(matePos).isAir())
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
            ItemStack polymerCarrier = new ItemStack(Content.PACKAGER);
            require(Content.PACKAGER.canFitInsideContainerItems(),
                    "packager is eligible for native container item slots");
            var polymerPackagerItem = ((eu.pb4.polymer.core.api.item.PolymerItem) Content.PACKAGER)
                    .getPolymerItem(polymerCarrier, null);
            require(polymerPackagerItem == Items.AMETHYST_SHARD
                            && polymerPackagerItem.canFitInsideContainerItems(),
                    "packager Polymer carrier is eligible for native container item slots");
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

            // Exercise the real native shulker menu, including pickup and quick-move paths.
            destination.clearContent();
            player.getInventory().clearContent();
            ItemStack packedSnapshot = carrier.copy();
            var shulkerMenu = new ShulkerBoxMenu(31, player.getInventory(), destination);
            player.getInventory().setItem(9, carrier);
            require(shulkerMenu.getSlot(0).mayPlace(carrier),
                    "native shulker slot accepts a filled Packager");
            shulkerMenu.clicked(27, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
            shulkerMenu.clicked(0, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
            require(player.getInventory().getItem(9).isEmpty()
                            && destination.getItem(0).is(Content.PACKAGER)
                            && ItemStack.matches(destination.getItem(0), packedSnapshot),
                    "pickup carries the filled Packager into a shulker without changing its payload");
            shulkerMenu.clicked(0, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, player);
            ItemStack returnedPackager = find(player, Content.PACKAGER);
            require(returnedPackager != null && ItemStack.matches(returnedPackager, packedSnapshot),
                    "Packager shulker roundtrip preserves item components and contents");

            player.getInventory().clearContent();
            ItemStack bag = new ItemStack(Content.CARTOGRAPHER_BAG);
            java.util.UUID bagId = CartographerBags.ensureId(bag);
            CartographerBags.storage(level, bagId).set(0,
                    net.minecraft.world.item.MapItem.create(level, 0, 0, (byte) 0, true, false));
            player.getInventory().setItem(9, bag);
            require(shulkerMenu.getSlot(0).mayPlace(bag),
                    "native shulker slot accepts a Cartographer Bag containing a map");
            shulkerMenu.clicked(27, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, player);
            ItemStack storedBag = destination.getItem(0);
            require(player.getInventory().getItem(9).isEmpty() && storedBag.is(Content.CARTOGRAPHER_BAG)
                            && CartographerBags.id(storedBag).filter(bagId::equals).isPresent()
                            && CartographerBags.storage(level, bagId).get(0).has(DataComponents.MAP_ID),
                    "quick-move inserts the filled Cartographer Bag without losing its map storage");
            shulkerMenu.clicked(0, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
            shulkerMenu.clicked(54, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
            ItemStack returnedBag = player.getInventory().getItem(0);
            require(destination.getItem(0).isEmpty() && returnedBag.is(Content.CARTOGRAPHER_BAG)
                            && CartographerBags.id(returnedBag).filter(bagId::equals).isPresent()
                            && CartographerBags.storage(level, bagId).get(0).has(DataComponents.MAP_ID),
                    "pickup returns the Cartographer Bag with its saved map storage intact");
            shulkerMenu.removed(player);

            chest.clearContent();destination.clearContent();
            var pair = Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.FACING,Direction.NORTH);
            level.setBlock(chestPos,pair.setValue(net.minecraft.world.level.block.ChestBlock.TYPE,
                    net.minecraft.world.level.block.state.properties.ChestType.LEFT),3);
            level.setBlock(matePos,pair.setValue(net.minecraft.world.level.block.ChestBlock.TYPE,
                    net.minecraft.world.level.block.state.properties.ChestType.RIGHT),3);
            var mate=(Container)level.getBlockEntity(matePos);
            chest.setItem(0,new ItemStack(Items.DIAMOND,11));mate.setItem(0,new ItemStack(Items.EMERALD,13));
            carrier=new ItemStack(Content.PACKAGER);player.getInventory().setSelectedItem(carrier);
            use(player,chestPos);
            require(chest.isEmpty()&&mate.getItem(0).getCount()==13,"capturing a double chest leaves the other physical half untouched");
            require(carrier.get(DataComponents.CONTAINER).size()<=27,"new chest payload uses at most 27 slots");
            use(player,chestPos);
            require(chest.getItem(0).getCount()==11&&mate.getItem(0).getCount()==13&&!carrier.has(DataComponents.CONTAINER),
                    "unpacking into one half works while the other half contains items");
            use(player,matePos);
            require(chest.getItem(0).getCount()==11&&mate.isEmpty(),"capture from the opposite half also stays local");
            use(player,matePos);
            require(chest.getItem(0).getCount()==11&&mate.getItem(0).getCount()==13,"both half inventories conserve their contents");
            chest.clearContent();mate.clearContent();
            var legacy=new ArrayList<ItemStack>();for(int i=0;i<54;i++)legacy.add(ItemStack.EMPTY);
            legacy.set(0,new ItemStack(Items.COAL,3));legacy.set(53,new ItemStack(Items.IRON_INGOT,7));
            carrier.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(legacy));
            use(player,chestPos);
            int coal=0,iron=0;for(var half:List.of(chest,mate))for(int i=0;i<half.getContainerSize();i++){
                var item=half.getItem(i);if(item.is(Items.COAL))coal+=item.getCount();if(item.is(Items.IRON_INGOT))iron+=item.getCount();
            }
            require(!carrier.has(DataComponents.CONTAINER)&&coal==3&&iron==7,"legacy 54-slot payload still unloads without loss");
            report.put("status", "PASS");
        } catch (Throwable failure) {
            report.put("status", "FAIL");
            report.put("failure", failure.toString());
        } finally {
            if (placed) for (var pos : List.of(chestPos, matePos, shulkerPos)) {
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

    private static ItemStack find(ServerPlayer player, net.minecraft.world.item.Item item) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (stack.is(item)) return stack;
        }
        return null;
    }

    private void require(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        checks.add(label);
    }
}
