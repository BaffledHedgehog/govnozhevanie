package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/** Fixed world-space warning meshes; only their transforms and private opacity tint change. */
final class RoninTelegraph implements AutoCloseable {
    private static final CustomModelData[] OPACITY = new CustomModelData[21];
    static {
        for (int i = 0; i < OPACITY.length; i++) OPACITY[i] = new CustomModelData(
                List.of(), List.of(), List.of(), List.of((184 << 16) | (Math.round(i * 255f / 20) << 8) | 255));
    }
    private final WorldEffect effect;
    private final ItemDisplayElement border, outer, inner;
    private final float width, length;
    private int opacity = -1;
    private RoninTelegraph(WorldEffect effect, ItemDisplayElement border, ItemDisplayElement outer,
                            ItemDisplayElement inner, float width, float length) {
        this.effect = effect; this.border = border; this.outer = outer; this.inner = inner;
        this.width = width; this.length = length;
        opacity(0);
        effect.tick(0);
    }
    static RoninTelegraph circle(Enderman owner, float radius) {
        var effect = new WorldEffect(owner);
        var circle = effect.model("ronin_warning_circle", new Vector3f(radius * 2, 1, radius * 2));
        circle.setTranslation(new Vector3f(0, .512f, 0));
        return new RoninTelegraph(effect, circle, null, null, radius * 2, radius * 2);
    }
    static RoninTelegraph rectangle(Enderman owner, Vec3 origin, Vec3 vector, float width) {
        float length = (float) vector.length();
        var center = origin.add(vector.scale(.5)).add(0, .514, 0);
        var effect = new WorldEffect((ServerLevel) owner.level(), center);
        var border = effect.model("ronin_warning_border", new Vector3f(width, 1, length));
        var outer = effect.model("ronin_warning_band_outer", new Vector3f(.001f, 1, length));
        var inner = effect.model("ronin_warning_band_inner", new Vector3f(.001f, 1, length));
        var rotation = new Quaternionf().rotationY((float) Math.atan2(vector.x, vector.z));
        for (var display : new ItemDisplayElement[]{border, outer, inner}) {
            display.setLeftRotation(rotation);
            display.setInterpolationDuration(1);
        }
        outer.setTranslation(new Vector3f(0, .0001f, 0));
        inner.setTranslation(new Vector3f(0, .0002f, 0));
        return new RoninTelegraph(effect, border, outer, inner, width, length);
    }
    void opacity(float value) {
        int step = Math.max(0, Math.min(20, Math.round(value * 20)));
        if (opacity == step) return;
        opacity = step;
        for (var display : new ItemDisplayElement[]{border, outer, inner}) {
            if (display == null) continue;
            var stack = display.getItem().copy();
            stack.set(DataComponents.CUSTOM_MODEL_DATA, OPACITY[step]); display.setItem(stack);
        }
    }
    void progress(float value) {
        opacity(value);
        float ease = 1 - (1 - value) * (1 - value);
        outer.setScale(new Vector3f(Math.max(.001f, width * ease), 1, length));
        inner.setScale(new Vector3f(Math.max(.001f, width * ease * .68f), 1, length));
        outer.startInterpolationIfDirty(); inner.startInterpolationIfDirty();
    }
    void tick(int age) { effect.tick(age); }
    @Override public void close() { effect.close(); }
}
