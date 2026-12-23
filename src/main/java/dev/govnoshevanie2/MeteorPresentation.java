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
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.List;

/** Global-to-the-dimension viewers: native projectile tracking cannot reach Y=5000. */
final class MeteorPresentation implements AutoCloseable {
    private static final IdentityHashMap<LargeFireball, MeteorPresentation> ACTIVE = new IdentityHashMap<>();
    private static final PolymerEntity SHELL = new PolymerEntity() {
        @Override public EntityType<?> getPolymerEntityType(PacketContext context) { return EntityTypes.INTERACTION; }
    };
    private final IdentityHashMap<ServerPlayer, View> views = new IdentityHashMap<>();
    private final LargeFireball fireball;
    private final ServerLevel level;
    private final MeteorChunks.Lease lease;
    private static net.minecraft.world.level.block.state.BlockState model;

    private MeteorPresentation(ServerLevel level, LargeFireball fireball) {
        this.fireball = fireball; this.level = level;
        lease=MeteorChunks.acquire(level,fireball.chunkPosition(),0);
        tick();
    }

    static void initialize() {
        MeteorChunks.initialize();
        // Feed the server state through Polymer exactly once. Supplying an
        // already reserved vanilla carrier here would sanitize it back to target=0.
        model=Content.block("meteor_visual",p->new TexturedBlock(p,"meteor")).defaultBlockState();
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
                else {MeteorExplosions.tickFlight(level,entry.fireball);if(!entry.fireball.isRemoved())entry.tick();}
            }
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            for (var entry : List.copyOf(ACTIVE.values())) if (entry.level == level) remove(entry.fireball);
            MeteorChunks.clear(level);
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
                entry.getValue().close(); iterator.remove();
            }
        }
        for (var player : level.players()) views.computeIfAbsent(player, View::new).tick();
    }
    @Override public void close() { views.values().forEach(View::close); views.clear();lease.close(); }

    /** Real world anchor; the marked magma material relaxes only the client's far plane. */
    final class View {
        final ElementHolder holder = new ElementHolder();
        final BlockDisplayElement display = new BlockDisplayElement(model);
        private final ServerPlayer viewer;
        private boolean sentChunk;
        View(ServerPlayer viewer) {
            this.viewer = viewer;
            display.setScale(new Vector3f(30)); display.setViewRange(Float.MAX_VALUE);
            display.setDisplaySize(0, 0); display.setBrightness(new Brightness(14,15));
            display.setShadowRadius(0); display.setShadowStrength(0);
            display.setTeleportDuration(1); display.setInterpolationDuration(1);
            holder.addElement(display);
            new ManualAttachment(holder, level, fireball::position);
            display.setTranslation(new Vector3f(-15));holder.startWatching(viewer);
            sendChunk();
        }
        private void sendChunk(){
            var chunk=level.getChunkSource().getChunkNow(fireball.chunkPosition().x(),fireball.chunkPosition().z());
            if(chunk==null||viewer.position().subtract(fireball.position()).horizontalDistanceSqr()>512*512)return;
            CacheLeases.add(viewer);
            sentChunk=true;
            PacketContext.runWithContext((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider)viewer.connection,
                    ()->viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(chunk,level.getChunkSource().getLightEngine(),null,null)));
        }
        void tick() { if(!sentChunk)sendChunk();display.startInterpolationIfDirty(); holder.tick(); }
        void close(){holder.destroy();if(sentChunk){CacheLeases.remove(viewer);sentChunk=false;}}
    }
    private static final class CacheLeases {
        private static final IdentityHashMap<ServerPlayer,Integer> counts=new IdentityHashMap<>();
        static void add(ServerPlayer player){if(counts.merge(player,1,Integer::sum)==1)player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket(32));}
        static void remove(ServerPlayer player){
            int n=counts.getOrDefault(player,0);if(n==0)return;
            if(n>1)counts.put(player,n-1);
            else{counts.remove(player);player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket(player.level().getServer().getPlayerList().getViewDistance()));}
        }
    }
}
