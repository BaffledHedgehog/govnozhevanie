package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.BlockDisplayElement;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.List;

/** Global-to-the-dimension viewers: native projectile tracking cannot reach Y=1000. */
final class MeteorPresentation implements AutoCloseable {
    private static final IdentityHashMap<LargeFireball, MeteorPresentation> ACTIVE = new IdentityHashMap<>();
    private static final PolymerEntity SHELL = new PolymerEntity() {
        @Override public EntityType<?> getPolymerEntityType(PacketContext context) { return EntityTypes.INTERACTION; }
    };
    private final IdentityHashMap<ServerPlayer, View> views = new IdentityHashMap<>();
    private final LargeFireball fireball;
    private final ServerLevel level;

    private MeteorPresentation(ServerLevel level, LargeFireball fireball) {
        this.fireball = fireball; this.level = level;
        tick();
    }

    static void initialize() {
        PolymerEntityUtils.registerPolymerEntityConstructor(EntityTypes.FIREBALL,
                entity -> MeteorExplosions.marked(entity) ? SHELL : null);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof LargeFireball fireball && MeteorExplosions.marked(fireball)) add(level, fireball);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof LargeFireball fireball) remove(fireball);
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            for (var entry : List.copyOf(ACTIVE.values())) if (entry.level == level) {
                if (entry.fireball.isRemoved()) remove(entry.fireball);
                else entry.tick();
            }
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            for (var entry : List.copyOf(ACTIVE.values())) if (entry.level == level) remove(entry.fireball);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var entry : List.copyOf(ACTIVE.values())) if (entry.level.getServer() == server) remove(entry.fireball);
        });
    }

    static void hideNative(LargeFireball fireball) { PolymerEntityUtils.setPolymerEntity(fireball, SHELL); }
    static void add(ServerLevel level, LargeFireball fireball) {
        hideNative(fireball);
        if (!fireball.isRemoved()) ACTIVE.computeIfAbsent(fireball, ignored -> new MeteorPresentation(level, fireball));
    }
    static void remove(LargeFireball fireball) { var old = ACTIVE.remove(fireball); if (old != null) old.close(); }
    static MeteorPresentation get(LargeFireball fireball) { return ACTIVE.get(fireball); }
    static int activeCount() { return ACTIVE.size(); }
    View view(ServerPlayer player) { return views.get(player); }
    int viewerCount() { return views.size(); }
    void tick() {
        var iterator = views.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry.getKey().level() != level || !level.players().contains(entry.getKey())) {
                entry.getValue().holder.destroy(); iterator.remove();
            }
        }
        for (var player : level.players()) views.computeIfAbsent(player, View::new).tick();
    }
    @Override public void close() { views.values().forEach(view -> view.holder.destroy()); views.clear(); }

    /** A perspective-preserving proxy bypasses the vanilla far plane and fog distance.
     *  First-person direction and apparent size match a three-block cube; distant depth
     *  and third-person parallax cannot both be preserved by a vanilla display proxy. */
    final class View {
        final ElementHolder holder = new ElementHolder();
        final BlockDisplayElement display = new BlockDisplayElement(Blocks.MAGMA_BLOCK.defaultBlockState());
        private final ServerPlayer viewer;
        View(ServerPlayer viewer) {
            this.viewer = viewer;
            display.setScale(new Vector3f(3)); display.setViewRange(Float.MAX_VALUE);
            display.setDisplaySize(0, 0); display.setBrightness(Brightness.FULL_BRIGHT);
            display.setShadowRadius(0); display.setShadowStrength(0);
            display.setTeleportDuration(1); display.setInterpolationDuration(1);
            holder.addElement(display);
            new ManualAttachment(holder, level, viewer::getEyePosition);
            updateTranslation(); holder.startWatching(viewer);
        }
        private void updateTranslation() {
            var relative = fireball.position().subtract(viewer.getEyePosition());
            double distance=relative.length();
            float factor=(float)Math.min(1,16/Math.max(16,distance));
            float half=1.5f*factor;
            display.setScale(new Vector3f(3*factor));
            display.setTranslation(new Vector3f((float)(relative.x*factor)-half,
                    (float)(relative.y*factor)-half,(float)(relative.z*factor)-half));
        }
        void tick() { updateTranslation(); display.startInterpolationIfDirty(); holder.tick(); }
    }
}
