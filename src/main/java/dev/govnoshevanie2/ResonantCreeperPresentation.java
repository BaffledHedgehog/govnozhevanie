package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.EntityAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Brightness;
import net.minecraft.world.level.LightLayer;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import dev.govnoshevanie2.mixin.CreeperPresentationAccessor;
import dev.govnoshevanie2.mixin.EntityFlagsAccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Replaces the client creeper mesh with six tracked Polymer item-display parts. */
public final class ResonantCreeperPresentation implements PolymerEntity {
    private static final String[] PARTS = {
            "head", "body", "right_hind_leg", "left_hind_leg", "right_front_leg", "left_front_leg"
    };
    private static final float[][] PIVOTS = {
            {0, 6, 0}, {0, 6, 0}, {-2, 18, 4}, {2, 18, 4}, {-2, 18, -4}, {2, 18, -4}
    };

    private final Creeper creeper;
    private final TrackedMobMotion motion;
    private final ElementHolder holder = new ElementHolder();
    private final EntityAttachment attachment;
    private final ItemDisplayElement[] parts = new ItemDisplayElement[PARTS.length];
    private final MobHurtOverlay hurtOverlay = new MobHurtOverlay();
    private final ArrayList<ServerGamePacketListenerImpl> visibleConnections = new ArrayList<>();

    public ResonantCreeperPresentation(Creeper creeper) {
        this.creeper = creeper;
        this.motion = new TrackedMobMotion(creeper);
        for (int i = 0; i < parts.length; i++) {
            var stack = new ItemStack(Content.RESONANT_CREEPER_MODEL);
            stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("resonant_creeper_" + PARTS[i]));
            var display = parts[i] = new ItemDisplayElement(stack);
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setInterpolationDuration(1);
            display.setTeleportDuration(3);
            display.setDisplaySize(3, 4);
            display.setViewRange(32);
            display.setShadowRadius(0);
            display.setShadowStrength(0);
            display.setScale(new Vector3f(creeper.getScale()));
            display.setVisibilityPredicate(player -> !creeper.isInvisible() || TelescopeVision.isTarget(player, creeper));
            holder.addElement(display);
        }
        attachment = EntityAttachment.of(holder, creeper);
        updateParts();
    }

    @Override
    public EntityType<?> getPolymerEntityType(PacketContext context) {
        return EntityTypes.CREEPER;
    }

    @Override
    public void beforeEntityTrackerTick(Set<ServerPlayerConnection> connections) {
        if (!connections.isEmpty()) {
            motion.tick(creeper);
            updateParts();
        }
        visibleConnections.clear();
        if (creeper.isInvisible()) {
            for (var connection : connections) {
                ServerPlayer player = connection.getPlayer();
                if (TelescopeVision.isTarget(player, creeper)) visibleConnections.add(player.connection);
            }
        } else {
            for (var connection : connections) visibleConnections.add(connection.getPlayer().connection);
        }
        attachment.updateCurrentlyTracking(visibleConnections);
        // EntityAttachment.of is not auto-ticking: its tick() deliberately does nothing.
        // Flush both the real mob position and changed limb transforms to its viewers.
        holder.tick();
    }

    @Override
    public void onEntityPacketSent(Consumer<Packet<?>> consumer, Packet<?> packet) {
        if (packet instanceof ClientboundMoveEntityPacket movement && movement.hasPosition()) {
            motion.receiveMovement(creeper);
        } else if (packet instanceof ClientboundTeleportEntityPacket) {
            motion.teleported(creeper);
        }
        consumer.accept(packet);
    }

    @Override
    public void modifyRawTrackedData(List<SynchedEntityData.DataValue<?>> data, ServerPlayer viewer,
                                    boolean initial) {
        var flags = EntityFlagsAccess.govnoshevanie2$flags();
        byte currentFlags = creeper.getEntityData().get(flags);
        byte presentedFlags = (byte)(currentFlags | 0x20);
        if (TelescopeVision.isTarget(viewer, creeper)) presentedFlags |= 0x40;
        update(data, flags, presentedFlags, initial);
        update(data, CreeperPresentationAccessor.govnoshevanie2$swellDir(), -1, initial);
        update(data, CreeperPresentationAccessor.govnoshevanie2$powered(), false, initial);
        update(data, CreeperPresentationAccessor.govnoshevanie2$ignited(), false, initial);
    }

    private static <T> void update(List<SynchedEntityData.DataValue<?>> data, EntityDataAccessor<T> key,
                                   T value, boolean initial) {
        for (int i = 0; i < data.size(); i++) {
            if (data.get(i).id() == key.id()) {
                data.set(i, SynchedEntityData.DataValue.create(key, value));
                return;
            }
        }
        if (initial) data.add(SynchedEntityData.DataValue.create(key, value));
    }

    private void updateParts() {
        hurtOverlay.update(creeper,parts);
        float scale = creeper.getScale();
        float deathProgress = creeper.deathTime > 0 ? Math.clamp((float)Math.sqrt((creeper.deathTime - 1) / 20f * 1.6f), 0f, 1f) : 0f;
        Quaternionf deathTilt = new Quaternionf().rotationZ(deathProgress * (float)(Math.PI / 2));
        BlockPos lightProbe = BlockPos.containing(creeper.getLightProbePosition(1));
        int blockLight = creeper.isOnFire() ? 15 : creeper.level().getBrightness(LightLayer.BLOCK, lightProbe);
        int skyLight = creeper.level().getBrightness(LightLayer.SKY, lightProbe);
        Brightness brightness = new Brightness(blockLight, skyLight);
        float bodyYaw = creeper.yBodyRot;
        float headYaw = (float)Math.toRadians(net.minecraft.util.Mth.wrapDegrees(creeper.yHeadRot - bodyYaw));
        float headPitch = (float)Math.toRadians(creeper.getXRot());
        float gait = (float)Math.cos(motion.walkPosition() * .6662) * 1.4f * motion.walkSpeed();
        for (int i = 0; i < parts.length; i++) {
            var pivot = PIVOTS[i];
            ItemDisplayElement display = parts[i];
            display.setBrightness(brightness);
            display.setYaw(bodyYaw);
            Quaternionf partRotation;
            if (i == 0) partRotation = new Quaternionf().rotationZYX(0, -headYaw, headPitch);
            else if (i >= 2) {
                float sign = (i == 2 || i == 5) ? 1 : -1;
                partRotation = new Quaternionf().rotationX(gait * sign);
            } else partRotation = new Quaternionf();
            display.setLeftRotation(new Quaternionf(deathTilt).mul(partRotation));
            Vector3f translation = new Vector3f(pivot[0] / 16f, 1.501f - pivot[1] / 16f,
                    -pivot[2] / 16f).mul(scale);
            deathTilt.transform(translation);
            display.setTranslation(translation);
            display.setScale(new Vector3f(scale));
            display.startInterpolationIfDirty();
        }
    }

    /** Destroys the per-creeper virtual attachment when its server entity unloads. */
    public void close() {
        attachment.destroy();
        holder.destroy();
    }
}
