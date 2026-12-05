package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.arrow.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Native bow releases/collisions, equipment menus, armor damage, persistence and copper contact. */
public final class ShoeCoversProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>();
    final List<Entity> spawned = new ArrayList<>();
    final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    final Set<UUID> initialItems = new HashSet<>();
    final BlockPos wire = new BlockPos(44, 269, 10);
    ServerLevel world; ServerPlayer player, target; Zombie zombie; ProbePackets packets;
    boolean done, forced, ready; int age, stage; AbstractArrow flying;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            world = server.overworld(); forced = world.getForceLoadedChunks().contains(ChunkPos.pack(2, 0));
            if (!forced) world.setChunkForced(2, 0, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || world == null || world.getChunkSource().getChunkNow(2, 0) == null) return;
            try {
                if (!ready) { prepare(); ready = true; return; }
                if (++age < 12) return;
                if (stage == 0) {
                    basics(); swaps(); ammunition();
                    launch(Items.BOW, 20); stage = 1; age = 0;
                } else if (stage == 1 || stage == 2) {
                    if (!ShoeCoversItem.isPair(zombie.getItemBySlot(EquipmentSlot.FEET))) {
                        if (age > 25) throw new AssertionError("native bow projectile missed target: " + flying.position());
                        return;
                    }
                    require(flying.isRemoved() && zombie.getHealth() == zombie.getMaxHealth(),
                            (stage == 1 ? "vanilla" : "steel") + " bow flies into target, equips one pair without damage");
                    require(player.getOffhandItem().getCount() == 3 && zombie.getItemBySlot(EquipmentSlot.FEET).getCount() == 1,
                            "bow consumes exactly one stored pair");
                    if (stage == 1) { launch(Content.STEEL_EQUIPMENT.get("steel_bow"), 30); stage = 2; age = 0; }
                    else { copper(); finish(null); }
                }
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done) finish(new AssertionError("stopped early")); });
    }
    void prepare() {
        ground().forEach(item -> initialItems.add(item.getUUID()));
        for (int x = 33; x <= 46; x++) for (int z = 1; z <= 11; z++) {
            BlockPos floor = new BlockPos(x, 269, z);
            require(world.getBlockState(floor).isAir() && world.getBlockState(floor.above()).isAir(), "free probe cell");
            put(floor, Blocks.STONE.defaultBlockState());
        }
        checks.clear();
        player = actor("GV2ShoeShooter"); player.setPos(34.5, 270, 3.5); player.setYRot(-90); player.setXRot(0);
        target = actor("GV2ShoeTarget"); target.setPos(40.5, 270, 6.5);
        packets = new ProbePackets(target);
        world.addNewPlayer(player); world.addNewPlayer(target);
        world.getServer().getPlayerList().getPlayers().add(target);
        // These simulated connections are not in the real socket manager, which normally calls doTick.
        player.doTick(); target.doTick();
        zombie = EntityTypes.ZOMBIE.create(world, EntitySpawnReason.COMMAND);
        zombie.setPos(40.5, 270, 3.5); zombie.setNoAi(true);
        put(new BlockPos(40, 273, 3), Blocks.STONE.defaultBlockState());
        world.addFreshEntity(zombie); spawned.add(zombie);
        put(wire, Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
        put(wire.east(), Content.MECHANISM_HEART.defaultBlockState());
        put(wire.east().north(), Blocks.LODESTONE.defaultBlockState());
    }
    ServerPlayer actor(String name) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        // Initialize Ledger's player identity before native inventory/game-mode interactions.
        ProbeActors.create(world, profile);
        var result = new ServerPlayer(world.getServer(), world, profile, ClientInformation.createDefault());
        new ProbePackets(result); result.initInventoryMenu(); result.setGameMode(GameType.SURVIVAL);
        spawned.add(result); return result;
    }
    void basics() {
        var full = new ItemStack(Content.SHOE_COVERS, 64);
        require(full.getMaxStackSize() == 64 && !full.isDamageableItem(), "fresh pairs stack to 64 without an invalid damage/stack combination");
        valid(full); wire(full, 64, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, full);
        player.gameMode.useItem(player, world, full, InteractionHand.MAIN_HAND);
        var worn = player.getItemBySlot(EquipmentSlot.FEET);
        require(worn.getCount() == 1 && worn.getMaxStackSize() == 1 && worn.getMaxDamage() == 15
                && player.getMainHandItem().getCount() == 63, "native right click equips one pair and preserves 63 in hand");
        valid(worn); wire(worn, 1, true);
        var persisted = roundtrip(worn);
        require(persisted.getMaxDamage() == 15 && persisted.getMaxStackSize() == 1, "equipped state survives native item NBT roundtrip");
        player.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        require(worn.getMaxStackSize() == 64 && !worn.has(DataComponents.MAX_DAMAGE), "unequipped undamaged pair stacks again immediately");
        player.setItemSlot(EquipmentSlot.FEET, worn);
        worn.hurtAndBreak(14, player, EquipmentSlot.FEET);
        require(worn.getDamageValue() == 14 && worn.getMaxDamage() == 15, "native damage consumes fourteen of fifteen durability");
        player.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY); valid(worn);
        wire(worn, 1, true);
        require(worn.getMaxStackSize() == 1 && roundtrip(worn).getDamageValue() == 14, "damaged unequipped pair remains single and preserves damage through saving");
        player.setItemSlot(EquipmentSlot.FEET, worn); worn.hurtAndBreak(1, player, EquipmentSlot.FEET);
        require(player.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "fifteenth durability point breaks exactly one pair");
        clear(player);
        player.getInventory().setItem(9, new ItemStack(Content.SHOE_COVERS, 10));
        int menuSlot = -1;
        for (int i = 0; i < player.inventoryMenu.slots.size(); i++) {
            var slot = player.inventoryMenu.getSlot(i);
            if (slot.container == player.getInventory() && slot.getContainerSlot() == 9) menuSlot = i;
        }
        player.inventoryMenu.quickMoveStack(player, menuSlot);
        require(player.getItemBySlot(EquipmentSlot.FEET).getCount() == 1 && player.getInventory().getItem(9).getCount() == 9,
                "native shift click separates one pair from a stack into the armor slot");
        valid(player.getItemBySlot(EquipmentSlot.FEET));
        var copied = player.getItemBySlot(EquipmentSlot.FEET).copy();
        player.inventoryMenu.setCarried(copied);
        require(copied.getMaxStackSize() == 64 && !copied.isDamageableItem(), "full pair moved onto native cursor immediately becomes stackable");
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        copied = player.getItemBySlot(EquipmentSlot.FEET).copy();
        var container = new net.minecraft.world.SimpleContainer(1);
        new net.minecraft.world.inventory.Slot(container, 0, 0, 0).set(copied);
        require(container.getItem(0).getMaxStackSize() == 64 && !container.getItem(0).has(Content.SHOE_COVERS_WORN),
                "full pair transferred directly to a container immediately becomes stackable");
        copied = player.getItemBySlot(EquipmentSlot.FEET).copy();
        var dropped = new net.minecraft.world.entity.item.ItemEntity(world, 38.5, 270, 8.5, copied);
        require(dropped.getItem().getMaxStackSize() == 64 && !dropped.getItem().has(Content.SHOE_COVERS_WORN),
                "dropped full pair immediately becomes stackable");
        require(player.getItemBySlot(EquipmentSlot.FEET).getMaxStackSize() == 1,
                "normalizing transferred copies does not alter original equipped pair");
        dropped.discard();
        player.inventoryMenu.clicked(8, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        require(player.getItemBySlot(EquipmentSlot.FEET).isEmpty() && player.inventoryMenu.getCarried().getMaxStackSize() == 64,
                "actual armor pickup normalizes the cursor pair");
        player.inventoryMenu.clicked(menuSlot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        require(player.inventoryMenu.getCarried().isEmpty() && player.getInventory().getItem(9).getCount() == 10,
                "actual cursor pair merges back into the existing partial stack without loss");
        player.inventoryMenu.quickMoveStack(player, menuSlot);
        for (int i = 0; i < 36; i++) if (i != 9) player.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        player.inventoryMenu.quickMoveStack(player, 8);
        require(player.getItemBySlot(EquipmentSlot.FEET).isEmpty() && player.getInventory().getItem(9).getCount() == 10,
                "native armor shift-click merges into a partial stack even without an empty inventory slot");
        player.inventoryMenu.quickMoveStack(player, menuSlot);
        player.getInventory().setItem(9, new ItemStack(Items.STONE, 64));
        player.inventoryMenu.quickMoveStack(player, 8);
        require(ShoeCoversItem.isPair(player.getItemBySlot(EquipmentSlot.FEET))
                && player.getItemBySlot(EquipmentSlot.FEET).getMaxStackSize() == 1
                && Boolean.TRUE.equals(player.getItemBySlot(EquipmentSlot.FEET).get(Content.SHOE_COVERS_WORN)),
                "failed shift-click into a completely full inventory preserves equipped durability and ammo exclusion");
        var recipe = world.getServer().getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("shoe_covers"))).orElseThrow();
        var input = CraftingInput.of(3, 1, List.of(new ItemStack(Items.LAPIS_LAZULI), ItemStack.EMPTY, new ItemStack(Items.LAPIS_LAZULI)));
        var craft = (CraftingRecipe) recipe.value();
        require(craft.matches(input, world) && craft.assemble(input).is(Content.SHOE_COVERS), "native datapack recipe crafts from two lapis with one gap");
        var gate = world.getServer().getAdvancements().get(Govnoshevanie2.id("recipes/shoe_covers"));
        var lapis = new ItemStack(Items.LAPIS_LAZULI); player.getInventory().setItem(9, lapis);
        net.minecraft.advancements.triggers.CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), lapis);
        require(player.getAdvancements().getOrStartProgress(gate).isDone() && player.getRecipeBook().contains(recipe.id()),
                "native lapis inventory criterion rewards recipe-book discovery");
    }
    void swaps() {
        clear(target);
        var old = new ItemStack(Items.DIAMOND_BOOTS); old.setDamageValue(123); old.set(DataComponents.CUSTOM_NAME, Component.literal("saved boots"));
        var savedBoots = old.copy();
        target.setItemSlot(EquipmentSlot.FEET, old);
        var pair = new ItemStack(Content.SHOE_COVERS); pair.set(DataComponents.CUSTOM_NAME, Component.literal("flying pair"));
        packets.sent.clear();
        var shot = arrow(pair); shot.impact(target);
        require(shot.isRemoved() && target.getItemBySlot(EquipmentSlot.FEET).getHoverName().getString().equals("flying pair")
                && target.getInventory().contains(s -> s.is(Items.DIAMOND_BOOTS) && s.getDamageValue() == 123), "hit equips named cargo and returns original damaged/named boots to inventory");
        var sounds = packets.sent.stream().filter(p -> p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket)
                .map(p -> ((net.minecraft.network.protocol.game.ClientboundSoundPacket) p).getSound().value().location().toString()).toList();
        require(sounds.stream().filter(s -> s.contains("armor.equip")).count() == 1,
                "successful hit broadcasts exactly one native armor-equipment sound");
        long count = ground().stream().filter(e -> e.getItem().is(Items.DIAMOND_BOOTS)).count();
        for (int i = 0; i < 36; i++) target.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        target.setItemSlot(EquipmentSlot.FEET, savedBoots.copy());
        shot = arrow(new ItemStack(Content.SHOE_COVERS)); shot.impact(target); shot.impact(target);
        require(ground().stream().filter(e -> e.getItem().is(Items.DIAMOND_BOOTS) && e.getItem().getDamageValue() == 123).count() == count + 1,
                "full inventory drops displaced boots once; repeated collision cannot duplicate");
        var tangible = new ItemStack(Content.SHOE_COVERS); tangible.set(DataComponents.INTANGIBLE_PROJECTILE, net.minecraft.util.Unit.INSTANCE);
        target.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY); arrow(tangible).impact(target);
        require(target.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "survival intangible bonus arrows never generate free equipment");
        player.setGameMode(GameType.CREATIVE);
        arrow(tangible).impact(target);
        require(ShoeCoversItem.isPair(target.getItemBySlot(EquipmentSlot.FEET))
                && !target.getItemBySlot(EquipmentSlot.FEET).has(DataComponents.INTANGIBLE_PROJECTILE),
                "creative shooters can equip a target without leaving intangible projectile state in equipment");
        player.setGameMode(GameType.SURVIVAL);
        zombie.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        shot = arrow(new ItemStack(Content.SHOE_COVERS)); shot.impact(zombie);
        require(ShoeCoversItem.isPair(zombie.getItemBySlot(EquipmentSlot.FEET)) && ground().stream().anyMatch(e -> e.getItem().is(Items.IRON_BOOTS)),
                "wearable mob receives pair and drops displaced boots without an inventory");
        var pig = EntityTypes.PIG.create(world, EntitySpawnReason.COMMAND); pig.setPos(41.5, 270, 7.5); world.addFreshEntity(pig); spawned.add(pig);
        int before = ground().stream().filter(e -> ShoeCoversItem.isPair(e.getItem())).mapToInt(e -> e.getItem().getCount()).sum();
        arrow(new ItemStack(Content.SHOE_COVERS)).impact(pig);
        require(pig.getItemBySlot(EquipmentSlot.FEET).isEmpty() && ground().stream().filter(e -> ShoeCoversItem.isPair(e.getItem())).mapToInt(e -> e.getItem().getCount()).sum() == before + 1,
                "nonwearable mob is unharmed and returns physical ammunition");
        var missed = arrow(new ItemStack(Content.SHOE_COVERS)); missed.land(new BlockPos(38, 269, 5));
        missed.shakeTime = 0; clear(player); missed.playerTouch(player);
        require(missed.isRemoved() && player.getInventory().contains(s -> ShoeCoversItem.isPair(s)), "missed native arrow can be recovered as shoe covers");
    }
    void ammunition() {
        clear(player); player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Content.SHOE_COVERS));
        require(player.getProjectile(player.getMainHandItem()).isEmpty(), "worn pair alone is never selected by native bow inventory search");
        player.getInventory().setItem(9, new ItemStack(Content.SHOE_COVERS, 5));
        require(player.getProjectile(player.getMainHandItem()) == player.getInventory().getItem(9), "bow selects a stored stack while leaving worn pair untouched");
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ARROW, 2));
        require(player.getProjectile(player.getMainHandItem()).is(Items.ARROW), "native held-arrow priority is preserved");
    }
    void launch(Item bowItem, int draw) {
        zombie.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY); zombie.setPos(40.5, 270, 3.5);
        clear(player); player.setPos(34.5, 270, 3.5); player.setYRot(-90); player.setXRot(0);
        var weapon = new ItemStack(bowItem);
        weapon.enchant(world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.INFINITY), 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, weapon); player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Content.SHOE_COVERS, 4));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Content.SHOE_COVERS));
        var before = world.getEntitiesOfClass(AbstractArrow.class, bounds());
        player.startUsingItem(InteractionHand.MAIN_HAND);
        require(((BowItem) bowItem).releaseUsing(weapon, world, player, weapon.getUseDuration(player) - draw), "native bow release accepts shoe covers");
        player.stopUsingItem();
        flying = world.getEntitiesOfClass(AbstractArrow.class, bounds()).stream().filter(a -> !before.contains(a)).findFirst().orElseThrow();
        spawned.add(flying);
        require(player.getItemBySlot(EquipmentSlot.FEET).getCount() == 1 && player.getItemBySlot(EquipmentSlot.FEET).getMaxDamage() == 15,
                "actual bow release preserves equipped pair; Infinity does not duplicate shoe ammunition");
    }
    void copper() {
        zombie.setPos(wire.getX() + .5, wire.getY() + 1, wire.getZ() + .5);
        var network = CopperNetworks.get(world); var component = network.members.get(wire.asLong());
        require(component != null && !component.dirty, "native copper network built for contact check");
        require(zombie.getAttributeValue(Attributes.ARMOR) == 3, "equipped pair adds exactly one armor to zombie's native two");
        require(CopperNetworks.isShockImmune(zombie) && !network.shock(component, 100, world.getGameTime()),
                "wearer touching active copper is excluded from damage and network contact consumption");
        zombie.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        require(!CopperNetworks.isShockImmune(zombie) && network.shock(component, 100, world.getGameTime()),
                "removing shoe covers restores normal copper contact consumption");
    }
    ProbeArrow arrow(ItemStack cargo) { var result = new ProbeArrow(world, player, cargo); result.setPos(40.5, 270.2, 6.5); spawned.add(result); world.addFreshEntity(result); return result; }
    static final class ProbeArrow extends Arrow {
        ProbeArrow(ServerLevel level, LivingEntity owner, ItemStack cargo) { super(level, owner, cargo, new ItemStack(Items.BOW)); pickup = Pickup.ALLOWED; }
        void impact(Entity target) { super.onHitEntity(new EntityHitResult(target)); }
        void land(BlockPos pos) { super.onHitBlock(new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)); }
    }
    ItemStack roundtrip(ItemStack stack) { var ops = world.registryAccess().createSerializationContext(NbtOps.INSTANCE); return ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, stack).getOrThrow()).getOrThrow(); }
    void valid(ItemStack stack) { ItemStack.validateStrict(stack).getOrThrow(); roundtrip(stack); }
    void wire(ItemStack stack, int limit, boolean durable) {
        var client = PolymerItemUtils.getPolymerItemStack(stack, PacketContext.get(), world.registryAccess());
        boolean equipped = Boolean.TRUE.equals(stack.get(Content.SHOE_COVERS_WORN));
        require(client.is(equipped ? Items.LEATHER_BOOTS : Items.ARROW) && client.getMaxStackSize() == limit && client.isDamageableItem() == durable
                && client.has(DataComponents.EQUIPPABLE), "Polymer item retains native bow-ammo, equipment and stack/damage components"); valid(client);
    }
    AABB bounds() { return new AABB(32, 268, 0, 48, 278, 16); }
    List<net.minecraft.world.entity.item.ItemEntity> ground() { return world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, bounds()); }
    void clear(ServerPlayer p) { p.getInventory().clearContent(); for (var slot : EquipmentSlot.values()) p.setItemSlot(slot, ItemStack.EMPTY); }
    void put(BlockPos pos, BlockState state) { saved.putIfAbsent(pos, world.getBlockState(pos)); world.setBlock(pos, state, 3); }
    void require(boolean valid, String label) { if (!valid) throw new AssertionError(label); checks.add(label); }
    void finish(Throwable failure) {
        if (done) return; done = true;
        if (target != null) world.getServer().getPlayerList().getPlayers().remove(target);
        spawned.forEach(Entity::discard); if (world != null) ground().stream().filter(e -> !initialItems.contains(e.getUUID())).forEach(Entity::discard);
        saved.forEach((pos, state) -> world.setBlock(pos, state, 3));
        if (world != null && !forced) world.setChunkForced(2, 0, false);
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(Map.of("status", failure == null ? "PASS" : "FAIL", "checks", checks, "error", failure == null ? "" : failure.toString()))); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
}
