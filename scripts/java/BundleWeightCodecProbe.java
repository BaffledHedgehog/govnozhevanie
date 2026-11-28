package dev.govnoshevanie2;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import org.apache.commons.lang3.math.Fraction;

import java.util.List;

/** Console-only 26.3 probe for bundle fullness and nested stack-limit component codecs. */
public final class BundleWeightCodecProbe implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            try {
                ServerLevel level = server.overworld();
                ItemStack singleDisc = new ItemStack(Items.MUSIC_DISC_13, 1);
                require(singleDisc.getMaxStackSize() == 64, "music disc server stack size must be 64");

                ItemStackTemplate singleTemplate = ItemStackTemplate.fromNonEmptyStack(singleDisc);
                require(singleTemplate.getMaxStackSize() == 64,
                        "single-disc ItemStackTemplate lost explicit MAX_STACK_SIZE");
                require(Integer.valueOf(64).equals(singleTemplate.components()
                                .get(DataComponentMap.EMPTY, DataComponents.MAX_STACK_SIZE)),
                        "single-disc ItemStackTemplate component patch must explicitly contain 64");

                BundleContents single = contents(singleTemplate);
                require(single.weight().getOrThrow().equals(Fraction.getFraction(1, 64)),
                        "one disc should use 1/64 bundle capacity");
                BundleContents dataRoundTrip = BundleContents.CODEC.parse(
                        RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()),
                        BundleContents.CODEC.encodeStart(
                                RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()), single).getOrThrow())
                        .getOrThrow();
                require(dataRoundTrip.weight().getOrThrow().equals(Fraction.getFraction(1, 64)),
                        "data-codec roundtrip changed one-disc bundle weight");

                var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
                try {
                    BundleContents.STREAM_CODEC.encode(buffer, single);
                    buffer.readerIndex(0);
                    BundleContents wireRoundTrip = BundleContents.STREAM_CODEC.decode(buffer);
                    ItemStackTemplate decodedDisc = wireRoundTrip.items().getFirst();
                    require(decodedDisc.getMaxStackSize() == 64
                                    && Integer.valueOf(64).equals(decodedDisc.components()
                                            .get(DataComponentMap.EMPTY, DataComponents.MAX_STACK_SIZE)),
                            "wire roundtrip lost nested disc stack limit");
                    require(wireRoundTrip.weight().getOrThrow().equals(Fraction.getFraction(1, 64)),
                            "wire roundtrip changed one-disc bundle weight");
                } finally {
                    buffer.release();
                }

                BundleContents duplicate = contents(singleTemplate, singleTemplate);
                require(duplicate.weight().getOrThrow().equals(Fraction.getFraction(1, 32)),
                        "duplicate disc entries should add to 2/64 bundle capacity");

                ItemStack nestedBundle = new ItemStack(Items.BUNDLE);
                nestedBundle.set(DataComponents.BUNDLE_CONTENTS, single);
                BundleContents nested = contents(ItemStackTemplate.fromNonEmptyStack(nestedBundle));
                require(nested.weight().getOrThrow().equals(Fraction.getFraction(5, 64)),
                        "nested bundle should weigh its 1/16 base plus its 1/64 contents");

                System.out.println("[bundle-weight-probe] PASS: single, codec, duplicate, and nested weights");
            } catch (Throwable error) {
                System.err.println("[bundle-weight-probe] FAIL: " + error);
            }
        }));
    }

    private static BundleContents contents(ItemStackTemplate... items) {
        return new BundleContents(List.of(items));
    }

    private static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }
}
