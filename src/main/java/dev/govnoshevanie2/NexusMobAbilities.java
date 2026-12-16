package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.List;

/** Immutable, native-NBT-persistent ability programs owned by an individual mob. */
public final class NexusMobAbilities {
    private static final AttachmentType<List<NexusAbility>> ABILITIES = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nexus_mob_abilities"), NexusAbility.CODEC.listOf(1, Integer.MAX_VALUE));
    private static final AttachmentType<Double> QUALITY = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nexus_mob_quality"), Codec.DOUBLE);

    private NexusMobAbilities() {}

    /** Must run during mod initialization, before decoding saved entity attachments. */
    public static void initialize() {}

    public static List<NexusAbility> abilities(LivingEntity entity) {
        var stored = ((AttachmentTarget) entity).getAttached(ABILITIES);
        return stored == null ? List.of() : stored;
    }

    public static boolean has(LivingEntity entity) {
        return ((AttachmentTarget) entity).hasAttached(ABILITIES);
    }

    public static double quality(LivingEntity entity) {
        var stored = ((AttachmentTarget) entity).getAttached(QUALITY);
        return stored == null ? 0 : stored;
    }

    static void attach(Mob mob, List<NexusAbility> abilities, double quality) {
        var target = (AttachmentTarget) mob;
        target.setAttached(ABILITIES, List.copyOf(abilities));
        target.setAttached(QUALITY, quality);
    }

    public static void enhance(Mob mob, NexusProfile profile, int slot) {
        NexusMobGenerator.enhance(mob, profile, slot);
    }

    public static boolean isGeneratingPassenger() {
        return NexusMobGenerator.isGeneratingPassenger();
    }
}
