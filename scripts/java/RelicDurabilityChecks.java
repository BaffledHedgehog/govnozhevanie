package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.nbt.NbtOps;
import java.util.List;

/** Durable singleton relic and legacy overstack migration checks. */
final class RelicDurabilityChecks {
    private RelicDurabilityChecks() {}

    static void check(MinecraftServer server, List<String> checks) {
        var level = server.overworld();
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var carriers = List.of(Items.OAK_LOG, Items.ENCHANTED_BOOK, Items.POTION,
                Items.DIAMOND_SWORD, Items.DIAMOND_CHESTPLATE, Items.ELYTRA);

        for (var item : carriers) {
            var stack = item.getDefaultInstance();
            boolean durable = stack.has(DataComponents.MAX_DAMAGE);
            if (durable) stack.setDamageValue(13);
            NexusArtifacts.applyArtifact(stack, new NexusArtifacts.Stats(0, 0, 0, 0, 3));
            require(stack.getCount() == 1, "new relic starts as one item: " + item);
            require(stack.getMaxStackSize() == (durable ? 1 : 64), "new relic runtime limit: " + item);
            require(stack.isStackable() == !durable, "new relic stackability: " + item);
            require(!durable || stack.get(DataComponents.MAX_STACK_SIZE) == 1,
                    "durable relic keeps codec-valid raw stack limit: " + item);

            var restored = ItemStack.CODEC.parse(ops,
                    ItemStack.CODEC.encodeStart(ops, stack).getOrThrow()).getOrThrow();
            require(ItemStack.isSameItemSameComponents(stack, restored),
                    "native save codec preserves new relic: " + item);
            var template = net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(stack);
            var templateData = net.minecraft.world.item.ItemStackTemplate.CODEC.parse(ops,
                    net.minecraft.world.item.ItemStackTemplate.CODEC.encodeStart(ops, template).getOrThrow()).getOrThrow();
            require(templateData.create().getCount() == 1 && templateData.create().getMaxStackSize() == (durable ? 1 : 64),
                    "native template codec preserves new relic limit: " + item);
            if (!durable) {
                var full = stack.copyWithCount(64);
                var fullRestored = ItemStack.CODEC.parse(ops,
                        ItemStack.CODEC.encodeStart(ops, full).getOrThrow()).getOrThrow();
                var fullTemplate = net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(full);
                require(fullRestored.getCount() == 64 && fullTemplate.create().getCount() == 64,
                        "nondurable relic count64 survives native stack/template codecs: " + item);
            }

            var wire = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(stack,
                    net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), level.registryAccess());
            require(wire.getMaxStackSize() == (durable ? 1 : 64), "Polymer projection limit: " + item);
            require(durable == wire.has(DataComponents.MAX_DAMAGE)
                            && durable == wire.has(DataComponents.DAMAGE),
                    "Polymer projection carries native durability only for singleton relics: " + item);
            require(durable || !wire.has(DataComponents.MAX_DAMAGE), "nondurable relic has no client durability: " + item);

            var oneMutable = BundleContents.EMPTY.asMutable();
            var one = stack.copyWithCount(durable ? 1 : 64);
            require(oneMutable.tryInsert(one) == (durable ? 1 : 64) && one.isEmpty(),
                    "native bundle accepts the full allowed new stack: " + item);
            var extra = stack.copy();
            int extraInserted = oneMutable.tryInsert(extra);
            require(extraInserted == 0 && extra.getCount() == 1,
                    "native bundle enforces the new relic limit: " + item);
            var projectionContents = BundleContents.EMPTY.asMutable();
            var projectedExpected = stack.copyWithCount(durable ? 1 : 64);
            var projectedStack = projectedExpected.copy();
            require(projectionContents.tryInsert(projectedStack) == (durable ? 1 : 64), "bundle fixture accepts relic: " + item);
            var bundle = Items.BUNDLE.getDefaultInstance();
            bundle.set(DataComponents.BUNDLE_CONTENTS, projectionContents.toImmutable());
            var bundleWire = relicWireRoundtrip(level, bundle);
            var nested = bundleWire.get(DataComponents.BUNDLE_CONTENTS).items().getFirst().create();
            require(nested.getCount() == (durable ? 1 : 64) && nested.getMaxStackSize() == (durable ? 1 : 64)
                            && (durable == nested.has(DataComponents.MAX_DAMAGE)),
                    "actual bundle stream projects new relic natively: " + item);
            var nestedRestored = eu.pb4.polymer.core.api.item.PolymerItemUtils.getRealItemStack(nested, level.registryAccess());
            require(ItemStack.isSameItemSameComponents(projectedExpected, nestedRestored),
                    "actual bundle stream reverses new relic components: " + item);
        }
        checks.add("new relics: six ordinary/natural carriers save, template, and project with singleton durability or stack64 limits");

        var legacy = Items.DIAMOND_SWORD.getDefaultInstance();
        legacy.setDamageValue(13);
        NexusArtifacts.applyArtifact(legacy, new NexusArtifacts.Stats(0, 0, 0, 0, 3));
        legacy.setCount(64);
        var originalLegacy = legacy.copy();
        require(NexusArtifacts.legacyOverstack(legacy), "durable count64 relic recognized as legacy overstack");
        require(legacy.getMaxStackSize() == 1 && !legacy.isStackable(),
                "legacy overstack is not runtime-stackable");
        require(ItemStack.validateStrict(legacy).error().isEmpty(),
                "strict native validation accepts preserved legacy stack");
        require(ItemStack.validateStrict(new ItemStack(Items.DIAMOND_SWORD,64)).error().isPresent(),
                "legacy compatibility never relaxes ordinary equipment validation");
        var legacyTemplate = net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(legacy);
        var templateCopy = legacyTemplate.create();
        require(templateCopy.getCount() == 64 && templateCopy.getDamageValue() == 13
                        && ItemStack.isSameItemSameComponents(legacy, templateCopy),
                "legacy durable template materializes without losing count or wear");
        var templateData = net.minecraft.world.item.ItemStackTemplate.CODEC.parse(ops,
                net.minecraft.world.item.ItemStackTemplate.CODEC.encodeStart(ops, legacyTemplate).getOrThrow()).getOrThrow();
        require(templateData.create().getCount() == 64, "legacy durable template codec roundtrip");

        var container = Items.SHULKER_BOX.getDefaultInstance();
        container.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(legacy.copy())));
        var savedContainer = ItemStack.CODEC.parse(ops,
                ItemStack.CODEC.encodeStart(ops, container).getOrThrow()).getOrThrow();
        var containerRows = savedContainer.get(DataComponents.CONTAINER).itemCopies().toList();
        require(containerRows.size() == 1 && containerRows.getFirst().getCount() == 64
                        && containerRows.getFirst().getDamageValue() == 13,
                "saved container retains nested legacy durable relic");

        var bundleContents = new BundleContents(List.of(legacyTemplate));
        require(bundleContents.weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.ONE),
                "legacy 64-stack retains its saved bundle weight");
        var savedBundle = BundleContents.CODEC.parse(ops,
                BundleContents.CODEC.encodeStart(ops, bundleContents).getOrThrow()).getOrThrow();
        require(savedBundle.items().size() == 1 && savedBundle.items().getFirst().create().getCount() == 64,
                "bundle codec and template materialization preserve legacy count");
        var mutable = savedBundle.asMutable();
        var emptyBundle=BundleContents.EMPTY.asMutable();
        require(emptyBundle.tryInsert(legacy.copy())==0&&emptyBundle.toImmutable().isEmpty(),
                "new empty bundle rejects an unsplit legacy equipment pile");
        var materials=Items.OAK_LOG.getDefaultInstance();
        NexusArtifacts.applyArtifact(materials,new NexusArtifacts.Stats(0,0,0,0,1));materials.setCount(63);
        var almostFull=BundleContents.EMPTY.asMutable();
        require(almostFull.tryInsert(materials)==63,"partial bundle fixture holds 63 materials");
        var pair=legacy.copyWithCount(2);
        require(almostFull.tryInsert(pair)==0&&pair.getCount()==2
                &&almostFull.toImmutable().weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.getFraction(63,64)),
                "partial insertion cannot turn a legacy pair into an overweight singleton entry");
        var rejected = legacy.copy();
        require(mutable.tryInsert(rejected) == 0 && rejected.getCount() == 64,
                "bundle refuses new insertion of legacy overstack");
        var removed = mutable.removeOne();
        require(removed.getCount() == 64 && removed.getDamageValue() == 13
                        && mutable.toImmutable().isEmpty(),
                "removing legacy bundle row preserves its full count and wear");
        var legacyBundleStack = Items.BUNDLE.getDefaultInstance();
        legacyBundleStack.set(DataComponents.BUNDLE_CONTENTS, savedBundle);
        var legacyBundleWire = relicWireRoundtrip(level, legacyBundleStack);
        var legacyNested = legacyBundleWire.get(DataComponents.BUNDLE_CONTENTS).items().getFirst().create();
        require(legacyNested.getCount() == 64 && legacyNested.getMaxStackSize() == 64
                        && !legacyNested.has(DataComponents.MAX_DAMAGE) && !legacyNested.has(DataComponents.DAMAGE),
                "actual nested stream projects legacy stack with safe client components");
        var legacyNestedRestored = eu.pb4.polymer.core.api.item.PolymerItemUtils.getRealItemStack(legacyNested, level.registryAccess());
        require(ItemStack.isSameItemSameComponents(originalLegacy, legacyNestedRestored),
                "actual nested stream restores legacy server durability and count");
        var legacyContainerRoundTrip = ItemStack.CODEC.parse(ops,
                ItemStack.CODEC.encodeStart(ops, savedContainer).getOrThrow()).getOrThrow();
        require(legacyContainerRoundTrip.get(DataComponents.CONTAINER).itemCopies().findFirst().orElseThrow().getCount() == 64,
                "nested container can be saved repeatedly without changing legacy count");

        var breaking = originalLegacy.copy();
        var singleton=originalLegacy.copyWithCount(1);singleton.setDamageValue(0);
        singleton.hurtAndBreak(7,level,null,ignored->{});
        require(singleton.getCount()==1&&singleton.getDamageValue()==7,"singleton relic consumes native durability");
        singleton.hurtAndBreak(singleton.getMaxDamage(),level,null,ignored->{});
        require(singleton.isEmpty(),"native singleton break consumes exactly its item");
        var breakCalls = new int[1];
        breaking.hurtAndBreak(breaking.getMaxDamage() - breaking.getDamageValue(), level, null, ignored -> breakCalls[0]++);
        require(breaking.getCount() == 63 && breaking.getDamageValue() == 0 && breakCalls[0] == 1,
                "native break consumes one legacy relic and resets unused stack wear");

        var legacyWire = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(legacy,
                net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), level.registryAccess());
        require(legacyWire.getCount() == 64 && legacyWire.getMaxStackSize() == 64
                        && !legacyWire.has(DataComponents.MAX_DAMAGE) && !legacyWire.has(DataComponents.DAMAGE),
                "legacy overstack projection temporarily uses safe client stack64 components");
        require(legacyWire.get(DataComponents.LORE).lines().stream().noneMatch(RelicDurabilityChecks::fakeDurabilityLore),
                "legacy projection does not add fake durability lore");
        checks.add("legacy durable relics: strict/template/container/bundle persistence, old bundle weight and row removal survive; new insertion is blocked; client projection avoids invalid durability-stack components");

        var actor = ProbeActors.create(level,
                new com.mojang.authlib.GameProfile(java.util.UUID.fromString("d6ae1d70-1327-4eef-8fb1-3a5fbadbe064"), "GV2RelicDurability"));
        try {
            var inventory = actor.getInventory();
            inventory.clearContent();actor.inventoryMenu.setCarried(ItemStack.EMPTY);
            inventory.setItem(0,originalLegacy.copyWithCount(4));
            actor.inventoryMenu.clicked(-999,0,net.minecraft.world.inventory.ContainerInput.PICKUP,actor);
            require(countRelics(actor,Items.DIAMOND_SWORD)==4&&inventory.getItem(0).getCount()==1
                    &&actor.inventoryMenu.getCarried().isEmpty(),"native menu click really invokes lossless legacy unpacking");
            inventory.clearContent();
            var carried = Items.DIAMOND_SWORD.getDefaultInstance();
            carried.setDamageValue(9);
            NexusArtifacts.applyArtifact(carried, new NexusArtifacts.Stats(0, 0, 0, 0, 0));
            carried.setCount(4);
            inventory.setItem(0, carried);
            var cursor = carried.copyWithCount(3);
            var armor = Items.DIAMOND_CHESTPLATE.getDefaultInstance();
            armor.setDamageValue(5);
            NexusArtifacts.applyArtifact(armor, new NexusArtifacts.Stats(0, 0, 0, 0, 0));
            armor.setCount(2);
            actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, armor);
            var offhand = Items.ELYTRA.getDefaultInstance();
            offhand.setDamageValue(2);
            NexusArtifacts.applyArtifact(offhand, new NexusArtifacts.Stats(0, 0, 0, 0, 0));
            offhand.setCount(2);
            actor.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, offhand);

            NexusArtifacts.unpackLegacyPlayerStacks(actor, cursor);
            require(countRelics(actor, Items.DIAMOND_SWORD) + cursor.getCount() == 7
                            && countRelics(actor, Items.DIAMOND_CHESTPLATE) == 2
                            && countRelics(actor, Items.ELYTRA) == 2,
                    "player unpack conserves main, armor and offhand relics");
            require(cursor.isEmpty() || cursor.getCount() == 1 && cursor.getMaxStackSize() == 1,
                    "cursor relics unpack into free main inventory slots");
            for (int i = 0; i < 36; i++) {
                var row = inventory.getItem(i);
                require(row.isEmpty() || !NexusArtifacts.legacyOverstack(row),
                        "free player inventory slots receive singleton relics");
            }

            inventory.clearContent();
            for (int i = 0; i < 36; i++) inventory.setItem(i, Items.STONE.getDefaultInstance());
            var fullLegacy = carried.copy(); fullLegacy.setCount(64);
            inventory.setItem(0, fullLegacy);
            var fullCursor = carried.copyWithCount(2);
            NexusArtifacts.unpackLegacyPlayerStacks(actor, fullCursor);
            require(inventory.getItem(0).getCount() == 64 && fullCursor.getCount() == 2
                            && inventory.getItem(0).getDamageValue() == 9,
                    "full inventory preserves overstacked relic and cursor without drops or overwrites");
            checks.add("player lazy unpack: main/armor/offhand/cursor relics split into free main slots; a full inventory keeps the legacy stack and cursor intact");
        } finally {
            actor.discard();
        }
    }

    private static boolean fakeDurabilityLore(net.minecraft.network.chat.Component line) {
        return line.getString().contains("durability") || line.getString().contains("Прочность");
    }

    private static int countRelics(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.item.Item type) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            var stack = player.getInventory().getItem(i);
            if (stack.is(type) && NexusArtifacts.isArtifact(stack)) count += stack.getCount();
        }
        for (var slot : List.of(net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.OFFHAND)) {
            var stack = player.getItemBySlot(slot);
            if (stack.is(type) && NexusArtifacts.isArtifact(stack)) count += stack.getCount();
        }
        return count;
    }

    private static ItemStack relicWireRoundtrip(net.minecraft.server.level.ServerLevel level, ItemStack original) {
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var provider = (net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider) connection;
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess());
        try {
            net.fabricmc.fabric.api.networking.v1.context.PacketContext.runWithContext(provider, () ->
                    ItemStack.STREAM_CODEC.encode(buffer, original));
            buffer.readerIndex(0);
            var decoded = new ItemStack[1];
            net.fabricmc.fabric.api.networking.v1.context.PacketContext.runWithoutContext(() ->
                    decoded[0] = ItemStack.STREAM_CODEC.decode(buffer));
            require(buffer.readableBytes() == 0, "native relic wire roundtrip consumes complete packet value");
            return decoded[0];
        } finally {
            buffer.release();
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException("Relic durability check failed: " + message);
    }
}
