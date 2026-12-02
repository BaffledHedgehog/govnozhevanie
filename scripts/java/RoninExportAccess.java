package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.RoninPresentation;
import dev.govnoshevanie2.TrackedMobMotion;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Test fixture only; direct access, no reflection or production export command. */
@Mixin(value=RoninPresentation.class,remap=false)
public interface RoninExportAccess {
    @Accessor("parts") ItemDisplayElement[] gv2$parts();
    @Accessor("katana") ItemDisplayElement gv2$katana();
    @Accessor("motion") TrackedMobMotion gv2$motion();
    @Invoker("updateParts") void gv2$pose();
}
