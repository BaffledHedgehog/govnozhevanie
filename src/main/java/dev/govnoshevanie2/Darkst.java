package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Ghast;

/** Forced-only roof ghast variant; the native Ghast retains movement, goals, and sounds. */
public final class Darkst {
    public static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable> LOOT =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE,
                    Govnoshevanie2.id("entities/darkst"));
    private static final MobVariant VARIANT = new MobVariant(
            "darkst", "darkst_health_initialized", EntityTypes.GHAST);

    private Darkst() {}

    public static boolean isDarkst(Entity entity) { return VARIANT.matches(entity); }

    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }

    /** Marks a controller-created Ghast before adding it to the level. */
    public static void markNatural(Ghast ghast) { VARIANT.mark(ghast); }

    /** Called before entity pairing; ordinary Ghasts are persisted as non-variants. */
    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof Ghast ghast) || !VARIANT.select(ghast, false)) return;
        VARIANT.health(ghast, 800);
        ghast.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(512);
        NetherRoofMobs.clearGeneratedName(ghast);
        if (!(PolymerEntity.get(ghast) instanceof DarkstPresentation))
            PolymerEntityUtils.setPolymerEntity(ghast, new DarkstPresentation(ghast));
    }

    public static void initialize() {
        PolymerEntityUtils.registerPolymerEntityConstructor(EntityTypes.GHAST,
                entity -> isDarkst(entity) ? new DarkstPresentation(entity) : null);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Ghast) prepareTracking(entity);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (isDarkst(entity) && PolymerEntity.get(entity) instanceof DarkstPresentation presentation) presentation.close();
        });
    }
}
