package dev.govnoshevanie2.mixin;

import com.github.retrooper.packetevents.protocol.component.StaticComponentMap;
import com.github.retrooper.packetevents.protocol.item.enchantment.EnchantmentCost;
import com.github.retrooper.packetevents.protocol.item.enchantment.EnchantmentDefinition;
import com.github.retrooper.packetevents.protocol.item.enchantment.type.EnchantmentType;
import com.github.retrooper.packetevents.protocol.item.enchantment.type.EnchantmentTypes;
import com.github.retrooper.packetevents.protocol.item.enchantment.type.StaticEnchantmentType;
import com.github.retrooper.packetevents.protocol.mapper.MappedEntitySet;
import com.github.retrooper.packetevents.protocol.mapper.MappedEntity;
import com.github.retrooper.packetevents.util.mappings.IRegistry;
import com.github.retrooper.packetevents.util.mappings.TypesBuilder;
import com.github.retrooper.packetevents.resources.ResourceLocation;
import com.github.retrooper.packetevents.util.mappings.TypesBuilderData;
import com.github.retrooper.packetevents.util.VersionRange;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.NexusGrimConversionRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.enchantment.Enchantment;
import net.kyori.adventure.text.Component;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.Optional;
import java.util.Arrays;

/** Decodes enchantment IDs against the exact registry used to encode Grim's native stack. */
@Pseudo
@Mixin(targets = "com.github.retrooper.packetevents.protocol.component.builtin.item.ItemEnchantments", remap = false)
abstract class NexusPacketEventsEnchantmentDecodeMixin {
    @WrapOperation(
            method = "lambda$read$0",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/github/retrooper/packetevents/wrapper/PacketWrapper;readMappedEntity(Lcom/github/retrooper/packetevents/util/mappings/IRegistry;)Lcom/github/retrooper/packetevents/protocol/mapper/MappedEntity;",
                    remap = false),
            remap = false)
    private static MappedEntity nexus$readNativeEnchantment(PacketWrapper<?> wrapper, IRegistry<?> peRegistry,
                                                              Operation<MappedEntity> original) {
        RegistryAccess access = NexusGrimConversionRegistry.current();
        if (access == null) return original.call(wrapper, peRegistry);

        @SuppressWarnings("unchecked")
        Registry<Enchantment> nativeRegistry = NexusGrimConversionRegistry.enchantments(access);
        int id = ((NexusPacketWrapperVarIntAccess) (Object) wrapper).nexus$readVarInt();
        Enchantment value = nativeRegistry.byId(id);
        if (value == null) {
            throw new IllegalArgumentException("Native enchantment registry has no entry at id " + id);
        }
        Identifier key = nativeRegistry.getKey(value);
        if (key == null) throw new IllegalArgumentException("Native enchantment at id " + id + " has no registry key");
        String identifier = key.toString();

        ResourceLocation peKey = new ResourceLocation(identifier);
        TypesBuilder builder = EnchantmentTypes.getRegistry().getTypesBuilder();
        ClientVersion[] versions = builder.getVersions();
        int[] nativeIds = new int[versions.length];
        if (nativeIds.length == 0) throw new IllegalStateException("PacketEvents enchantment mappings are not initialized");
        Arrays.fill(nativeIds, id);
        var typeData = new TypesBuilderData(peKey, nativeIds, builder, VersionRange.ALL_VERSIONS);
        EnchantmentType existing = EnchantmentTypes.getByName(identifier);
        if (existing instanceof StaticEnchantmentType staticType) return staticType.copy(typeData);
        if (existing != null) throw new IllegalStateException("Unsupported PacketEvents enchantment type: " + identifier);

        var emptyItems = MappedEntitySet.<com.github.retrooper.packetevents.protocol.item.type.ItemType>createEmpty();
        var definition = new EnchantmentDefinition(emptyItems, Optional.empty(), 1, 1,
                new EnchantmentCost(1, 0), new EnchantmentCost(1, 0), 0, List.of());
        return new StaticEnchantmentType(typeData, Component.text(identifier), definition,
                MappedEntitySet.createEmpty(), StaticComponentMap.EMPTY);
    }
}
