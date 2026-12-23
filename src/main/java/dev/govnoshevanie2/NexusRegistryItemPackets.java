package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.util.IdentityHashMap;
import java.util.Optional;

/** Inspect authoritative item NBT before Polymer is asked to encode with an older client registry. */
final class NexusRegistryItemPackets {
    private final RegistryAccess recipient, current;
    private final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();

    private NexusRegistryItemPackets(RegistryAccess recipient, RegistryAccess current) {
        this.recipient = recipient; this.current = current;
    }

    static void validate(Packet<?> packet, RegistryAccess recipient, RegistryAccess current) {
        new NexusRegistryItemPackets(recipient, current).packet(packet);
    }

    private void packet(Packet<?> packet) {
        if (packet instanceof ClientboundBundlePacket bundle) { for (var child : bundle.subPackets()) packet(child); }
        else if (packet instanceof ClientboundContainerSetContentPacket content) { value(content.items()); value(content.carriedItem()); }
        else if (packet instanceof ClientboundContainerSetSlotPacket slot) value(slot.getItem());
        else if (packet instanceof ClientboundSetCursorItemPacket cursor) value(cursor.contents());
        else if (packet instanceof ClientboundSetPlayerInventoryPacket inventory) value(inventory.contents());
        else if (packet instanceof ClientboundSetEquipmentPacket equipment) { for (var entry : equipment.getSlots()) value(entry.getSecond()); }
        else if (packet instanceof ClientboundMerchantOffersPacket merchant) value(merchant.getOffers());
        else if (packet instanceof ClientboundSetEntityDataPacket metadata) { for (var entry : metadata.packedItems()) value(entry.value()); }
        else if (packet instanceof ClientboundLevelParticlesPacket particles) value(particles.particle());
        else if (packet instanceof ClientboundUpdateAdvancementsPacket advancements) {
            for (var entry : advancements.added()) entry.advancement().value().display()
                    .ifPresent(display -> nativeValue(net.minecraft.advancements.DisplayInfo.CODEC, display));
        }
        else if (packet instanceof ClientboundRecipeBookAddPacket recipes) {
            for (var entry : recipes.entries()) nativeValue(net.minecraft.world.item.crafting.display.RecipeDisplay.CODEC, entry.contents().display());
        }
        else if (packet instanceof ClientboundSystemChatPacket chat) value(chat.content());
        else if (packet instanceof ClientboundDisguisedChatPacket chat) value(chat.message());
        else if (packet instanceof ClientboundPlayerChatPacket chat) value(chat.unsignedContent());
        else if (packet instanceof ClientboundOpenScreenPacket screen) value(screen.getTitle());
    }

    private void value(Object value) {
        if (value == null || seen.put(value, Boolean.TRUE) != null) return;
        if (value instanceof ItemStack stack) { if (!stack.isEmpty()) nativeValue(ItemStack.CODEC, stack); }
        else if (value instanceof ItemStackTemplate template) nativeValue(ItemStackTemplate.CODEC, template);
        else if (value instanceof MerchantOffers offers) nativeValue(MerchantOffers.CODEC, offers);
        else if (value instanceof MerchantOffer offer) nativeValue(MerchantOffer.CODEC, offer);
        else if (value instanceof ItemParticleOption particle) value(particle.getItem());
        else if (value instanceof Component component) nativeValue(ComponentSerialization.CODEC, component);
        else if (value instanceof Optional<?> optional) optional.ifPresent(this::value);
        else if (value instanceof Iterable<?> values) { for (var entry : values) value(entry); }
    }

    private <T> void nativeValue(Codec<T> codec, T value) {
        var tag = PacketContext.supplyWithoutContext(() -> codec.encodeStart(current.createSerializationContext(NbtOps.INSTANCE), value).getOrThrow());
        NexusRegistryPackets.validateNbt(tag, recipient, current);
    }
}
