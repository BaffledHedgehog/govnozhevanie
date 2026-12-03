package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PencilMarks;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

@Mixin(MapItemSavedData.class)
public abstract class PencilMapDataMixin implements PencilMarks.MapAccess {
    @Unique private boolean gv2$pencilMarksLoaded;
    @Shadow @Final private Map<String, MapDecoration> decorations;

    @Override public boolean gv2$pencilMarksLoaded() { return gv2$pencilMarksLoaded; }
    @Override public void gv2$pencilMarksLoaded(boolean loaded) { gv2$pencilMarksLoaded = loaded; }

    @Override @Invoker("addDecoration")
    public abstract void gv2$addPencilDecoration(Holder<MapDecorationType> type, LevelAccessor level, String id,
                                               double x, double z, double rotation, Component name);

    @Override @Invoker("removeDecoration")
    public abstract void gv2$removePencilDecoration(String id);

    @Override public void gv2$setPencilDecorationPixels(String id, byte x, byte y) {
        MapDecoration current = decorations.get(id);
        if (current == null || current.x() == x && current.y() == y) return;
        decorations.put(id, new MapDecoration(current.type(), x, y, current.rot(), current.name()));
        gv2$setDecorationsDirty();
    }

    @Invoker("setDecorationsDirty")
    protected abstract void gv2$setDecorationsDirty();
}
