package dev.govnoshevanie2.mixin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.*;
@Mixin(StructureTemplateManager.class)
public interface NexusTemplateAccess {@Accessor("structureRepository") Map<Identifier,Optional<StructureTemplate>> nexus$repository();}
