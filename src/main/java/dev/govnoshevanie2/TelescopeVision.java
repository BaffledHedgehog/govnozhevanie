package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.EntityFlagsAccess;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.TeamColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Recipient-only projection. Work is bounded and runs only while this spyglass is in use. */
public final class TelescopeVision {
    private static final net.minecraft.resources.Identifier ZOOM = Govnoshevanie2.id("scope_zoom");
    private static final float SCOPE_FOV = 0.2f;
    private static final int MAX_MOBS = 128;
    // Client FOV/aspect ratio are not sent to the server. Keep a conservative front
    // cone; the client's projection clips the private masks to its actual viewport.
    static final double COS = Math.cos(Math.toRadians(80));
    private static final ConcurrentHashMap<ServerPlayer, Session> ACTIVE = new ConcurrentHashMap<>();

    private static final class Session {
        final ServerPlayer player;
        final boolean zoom;
        final ServerLevel level;
        final PlayerTeam team = new PlayerTeam(new Scoreboard(), "gv2_scope");
        final ElementHolder holder = new ElementHolder();
        Int2ObjectOpenHashMap<Entity> entities = new Int2ObjectOpenHashMap<>(), spareEntities = new Int2ObjectOpenHashMap<>();
        final ArrayList<Entity> candidates = new ArrayList<>();
        final ScopeOres ores;
        volatile Set<Integer> ids = Set.of();
        volatile boolean refreshMobs;
        volatile float movementSpeed;
        boolean flying;
        Vec3 anchor;
        Session(ServerPlayer player,boolean zoom) {
            this.zoom=zoom;
            this.player = player;
            level = player.level();
            ores = new ScopeOres(player, holder);
            anchor = player.getEyePosition();
            movementSpeed = (float) player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            flying = player.getAbilities().flying;
            team.setColor(Optional.of(TeamColor.LIGHT_PURPLE));
            var control = new ItemStack(Content.SCOPE_CONTROL);
            control.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(),List.of(),List.of(),List.of(0x11E9C7)));
            var display = new ItemDisplayElement(control);
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setGlowing(true);
            display.setGlowColorOverride(0x11E9C7);
            display.setDisplaySize(0, 0);
            display.setViewRange(8);
            holder.addElement(display);
            new ManualAttachment(holder, level, () -> anchor);
        }
    }

    private TelescopeVision() {}

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var session : ACTIVE.values()) {
                var p = session.player;
                boolean using=p.isUsingItem() && p.getUseItem().is(Content.REACTING_SPYGLASS);
                boolean passive=AdvancedArmor.equipped(p,net.minecraft.world.entity.EquipmentSlot.HEAD,AdvancedArmor.Ability.VISION);
                if (!p.isAlive() || p.isRemoved() || p.level() != session.level || !using && !passive) stop(p,true);
                else if(session.zoom!=using){stop(p,true);start(p,using);}
                else {
                    float speed = (float) p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
                    if (session.zoom && (session.movementSpeed != speed || session.flying != p.getAbilities().flying)) {
                        session.movementSpeed = speed;
                        session.flying = p.getAbilities().flying;
                        p.connection.send(new ClientboundPlayerAbilitiesPacket(p.getAbilities()));
                    }
                    if ((server.getTickCount() & 3) == 0) scan(session);
                    session.ores.tick();
                }
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> stop(handler.player, false)));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var player : ACTIVE.keySet()) stop(player, false);
        });
    }

    public static void start(ServerPlayer player) { start(player,true); }
    private static void start(ServerPlayer player,boolean zoom) {
        stop(player, true);
        var session = new Session(player,zoom);
        ACTIVE.put(player, session);
        if(zoom){player.connection.send(new ClientboundPlayerAbilitiesPacket(player.getAbilities()));
        if (player.addPostEffect(ZOOM)) player.sendPostEffects();}
        player.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(session.team, true));
        session.holder.startWatching(player);
        scan(session);
        session.ores.tick();
    }

    public static void stop(ServerPlayer player, boolean send) {
        var session = ACTIVE.remove(player);
        if ((session==null || session.zoom) && player.removePostEffect(ZOOM) && send) player.sendPostEffects();
        if (session == null) return;
        if (send) {
            if(session.zoom)player.connection.send(new ClientboundPlayerAbilitiesPacket(player.getAbilities()));
            player.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(session.team));
            for (var entity : session.entities.values()) {
                restoreTeam(player, entity);
                sendFlags(player, entity);
            }
        }
        session.holder.destroy();
    }

    public static void passive(ServerPlayer player,boolean enabled) {
        var session=ACTIVE.get(player);
        if(enabled && session==null)start(player,false);
        else if(!enabled && session!=null && !session.zoom)stop(player,true);
    }
    public static boolean isTarget(ServerPlayer player, Entity entity) {
        var session = ACTIVE.get(player);
        return session != null && !isHiddenFromLifeVision(entity) && session.ids.contains(entity.getId());
    }

    /** Recipient-only target filter; it never changes native invisibility or glowing state. */
    static boolean isHiddenFromLifeVision(Entity entity) {
        if (LifeFactorMaskers.isMasked(entity)) return true;
        if (LostEngineer.isEngineer(entity)) return true;
        if (!(entity instanceof ServerPlayer player)) return false;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++)
            if (inventory.getItem(slot).is(Content.LIFE_FACTOR_MASKER)) return true;
        return false;
    }

    public static byte visibleFlags(byte flags) { return (byte)((flags & ~0x20) | 0x40); }

    private static byte visibleFlags(Entity entity, byte flags) {
        // This mob's real client creeper supplies only the outline/hitbox; its custom
        // textured body is a virtual model, including when viewed through the scope.
        return entity instanceof Mob mob && ResonantCreeper.isResonant(mob)
                ? (byte)(flags | 0x60) : visibleFlags(flags);
    }

    private static void sendFlags(ServerPlayer player, Entity entity) {
        var accessor = EntityFlagsAccess.govnoshevanie2$flags();
        byte flags = entity.getEntityData().get(accessor);
        if (isTarget(player, entity)) flags = visibleFlags(entity, flags);
        var packet = new ClientboundSetEntityDataPacket(entity.getId(), List.of(SynchedEntityData.DataValue.create(accessor, flags)));
        PolymerEntityUtils.setEntityContext(packet, entity);
        player.connection.send(packet);
    }

    private static String teamEntry(Entity entity) {
        return entity instanceof ServerPlayer ? entity.getScoreboardName() : entity.getStringUUID();
    }

    private static void restoreTeam(ServerPlayer player, Entity entity) {
        if (entity.getTeam() instanceof PlayerTeam team) player.connection.send(
                ClientboundSetPlayerTeamPacket.createPlayerPacket(team, teamEntry(entity), ClientboundSetPlayerTeamPacket.Action.ADD));
    }

    static double trackingRange(ServerPlayer player) {
        // Entity tracking is capped by the recipient's chunk tracking view. The client's
        // entity-distance slider does not arrive as a separate server-side setting.
        if (player.getChunkTrackingView() instanceof net.minecraft.server.level.ChunkTrackingView.Positioned view)
            return (view.viewDistance() + 1) * 16;
        return Math.min(player.requestedViewDistance(), player.level().getServer().getPlayerList().getViewDistance()) * 16;
    }

    private static boolean inCone(Vec3 eye, Vec3 look, double x, double y, double z, double radius, double range) {
        double dx = x-eye.x, dy = y-eye.y, dz = z-eye.z;
        double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
        return distance <= range + radius && dx*look.x + dy*look.y + dz*look.z >= COS*distance-radius;
    }

    private static void scan(Session session) {
        var player = session.player;
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        double range = trackingRange(player);
        if ((BlockPos.containing(session.anchor).getX() >> 4) != (player.blockPosition().getX() >> 4)
                || (BlockPos.containing(session.anchor).getZ() >> 4) != (player.blockPosition().getZ() >> 4)) {
            session.anchor = eye;
            session.holder.tick();
        }
        session.candidates.clear();
        session.level.getEntities(EntityTypeTest.forClass(LivingEntity.class), new AABB(eye, eye).inflate(range + 2),
                entity -> entity != player && (entity instanceof Mob || entity instanceof ServerPlayer
                                || entity.getType() == net.minecraft.world.entity.EntityTypes.MANNEQUIN)
                        && entity.isAlive()
                        && !isHiddenFromLifeVision(entity)
                        && inCone(eye, look, entity.getX(), entity.getY()+entity.getBbHeight()*.5, entity.getZ(), entity.getBbWidth(), range)
                        && PlayerLookup.tracking(entity).contains(player), session.candidates, MAX_MOBS);
        var next = session.spareEntities;
        next.clear();
        for (var mob : session.candidates) next.put(mob.getId(), mob);
        var previous = session.entities;
        session.entities = next;
        session.spareEntities = previous;
        if (!previous.keySet().equals(next.keySet())) session.ids = Set.copyOf(next.keySet());
        for (var entity : previous.values()) if (!next.containsKey(entity.getId())) {
            player.connection.send(ClientboundSetPlayerTeamPacket.createPlayerPacket(session.team, teamEntry(entity), ClientboundSetPlayerTeamPacket.Action.REMOVE));
            restoreTeam(player, entity);
            sendFlags(player, entity);
        }
        boolean refreshMobs = session.refreshMobs;
        session.refreshMobs = false;
        for (var entity : next.values()) if (refreshMobs || !previous.containsKey(entity.getId())) {
            player.connection.send(ClientboundSetPlayerTeamPacket.createPlayerPacket(session.team, teamEntry(entity), ClientboundSetPlayerTeamPacket.Action.ADD));
            sendFlags(player, entity);
        }

    }

    public static Packet<?> beforeSend(ServerPlayer player, Packet<?> packet) {
        var session = ACTIVE.get(player);
        if (session == null) return packet;
        if(packet instanceof ClientboundBundlePacket bundle){
            if(!session.level.getServer().isSameThread()){session.refreshMobs=true;return packet;}
            ArrayList<Packet<? super ClientGamePacketListener>> nested=null;int index=0;
            for(var original:bundle.subPackets()){
                var projected=beforeSend(player,original);
                if(projected!=original){
                    if(nested==null){nested=new ArrayList<>();for(var entry:bundle.subPackets())nested.add(entry);}
                    @SuppressWarnings("unchecked") var typed=(Packet<? super ClientGamePacketListener>)projected;
                    nested.set(index,typed);
                }
                index++;
            }
            return nested==null?packet:new ClientboundBundlePacket(nested);
        }
        if (session.zoom && packet instanceof ClientboundPlayerAbilitiesPacket abilities) return scopeAbilities(abilities, session.movementSpeed);
        if (packet instanceof ClientboundSetPlayerTeamPacket team && !team.getName().equals(session.team.getName()))
            session.refreshMobs = true;
        if (!session.level.getServer().isSameThread()) {
            if (packet instanceof ClientboundSetEntityDataPacket data && session.ids.contains(data.id())) session.refreshMobs = true;
            return packet;
        }
        if (packet instanceof ClientboundSetEntityDataPacket data && session.ids.contains(data.id())) {
            var target = session.entities.get(data.id());
            if (target == null) return packet;
            int id = EntityFlagsAccess.govnoshevanie2$flags().id();
            var values = new ArrayList<SynchedEntityData.DataValue<?>>(data.packedItems());
            boolean changed = false;
            for (int i=0; i<values.size(); i++) if (values.get(i).id() == id
                && (Byte)values.get(i).value() != visibleFlags(target, (Byte)values.get(i).value())) {
                values.set(i,SynchedEntityData.DataValue.create(EntityFlagsAccess.govnoshevanie2$flags(), visibleFlags(target, (Byte)values.get(i).value())));
                changed = true;
            }
            if (changed) {
                var result = new ClientboundSetEntityDataPacket(data.id(),values);
                PolymerEntityUtils.setEntityContext(result,target);
                return result;
            }
        }
        return packet;
    }

    /** Client-only FOV denominator; authoritative abilities and movement attributes stay untouched. */
    private static ClientboundPlayerAbilitiesPacket scopeAbilities(ClientboundPlayerAbilitiesPacket packet, float speed) {
        var abilities = new net.minecraft.world.entity.player.Abilities();
        abilities.invulnerable = packet.isInvulnerable();
        abilities.flying = packet.isFlying();
        abilities.mayfly = packet.canFly();
        abilities.instabuild = packet.canInstabuild();
        abilities.setFlyingSpeed(packet.getFlyingSpeed());
        // Native FOV: flyingFactor * (movementSpeed / walkingSpeed + 1) / 2.
        // Solve that formula for the requested camera multiplier in either flight state.
        // The vanilla client's movement uses MOVEMENT_SPEED, not this denominator.
        float ratio = 2 * SCOPE_FOV / (packet.isFlying() ? 1.1f : 1) - 1;
        abilities.setWalkingSpeed(speed > 0 && ratio != 0 ? speed / ratio : Float.MAX_VALUE);
        return new ClientboundPlayerAbilitiesPacket(abilities);
    }
}
