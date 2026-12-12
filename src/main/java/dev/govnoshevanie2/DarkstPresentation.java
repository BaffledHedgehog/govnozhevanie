package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.EntityAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Darkst's five native-form ghast meshes, carried as a single attached display rig. */
public final class DarkstPresentation implements PolymerEntity {
    private static final int COUNT = 46;
    private static final float[] LENGTHS = {8,13,9,11,11,10,12,9,12};
    private static final float UNIT = 1f / 16f;
    private final Ghast ghast;
    private final ElementHolder holder = new ElementHolder();
    private final MobHurtOverlay hurtOverlay = new MobHurtOverlay();
    private final EntityAttachment attachment;
    private final ItemDisplayElement[] parts = new ItemDisplayElement[COUNT];
    private boolean charging;
    private final ArrayList<net.minecraft.server.network.ServerGamePacketListenerImpl> visibleConnections = new ArrayList<>();

    public DarkstPresentation(Ghast ghast) {
        this.ghast = ghast;
        for (int i = 0; i < COUNT; i++) {
            ItemStack stack = new ItemStack(Content.PHASE_ECHO);
            int length = i == 0 ? 0 : (int)LENGTHS[(i - 1) % 9];
            stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(i == 0 ? "darkst_body" : "darkst_tentacle_" + length));
            ItemDisplayElement display = parts[i] = new ItemDisplayElement(stack);
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setInterpolationDuration(1);
            display.setTeleportDuration(3);
            display.setDisplaySize(3, 4);
            display.setViewRange(32);
            display.setScale(new Vector3f(4.5f));
            display.setVisibilityPredicate(viewer -> !ghast.isInvisible() || TelescopeVision.isTarget(viewer, ghast));
            display.setShadowRadius(0);
            display.setShadowStrength(0);
            holder.addElement(display);
        }
        parts[0].setShadowRadius(1.5f);
        parts[0].setShadowStrength(1);
        attachment = EntityAttachment.of(holder, ghast);
        updateParts();
    }

    @Override public EntityType<?> getPolymerEntityType(PacketContext context) { return EntityTypes.GHAST; }

    @Override public void beforeEntityTrackerTick(Set<ServerPlayerConnection> connections) {
        visibleConnections.clear();
        for (ServerPlayerConnection connection : connections) visibleConnections.add(connection.getPlayer().connection);
        attachment.updateCurrentlyTracking(visibleConnections);
        if (!connections.isEmpty()) updateParts();
        holder.tick();
    }

    private void updateParts() {
        if (charging != ghast.isCharging()) {
            charging = ghast.isCharging();
            var stack = parts[0].getItem().copy();
            stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(charging ? "darkst_body_charging" : "darkst_body"));
            parts[0].setItem(stack);
        }
        hurtOverlay.update(ghast, parts);
        float death = ghast.deathTime > 0 ? Math.clamp((float)Math.sqrt((ghast.deathTime - 1) / 20f * 1.6f), 0f, 1f) : 0f;
        Quaternionf deathTilt = new Quaternionf().rotationZ(death * (float)(Math.PI / 2));
        BlockPos probe = BlockPos.containing(ghast.getLightProbePosition(1));
        Brightness light = new Brightness(ghast.isOnFire() ? 15 : ghast.level().getBrightness(LightLayer.BLOCK, probe),
                ghast.level().getBrightness(LightLayer.SKY, probe));
        // Cancel ItemDisplayRenderer's extra Y rotation on the mesh, rather
        // than the entity: entity yaw also rotates the tentacle translations.
        float yaw = ghast.yBodyRot;
        for (int i = 0; i < COUNT; i++) {
            ItemDisplayElement display = parts[i];
            display.setBrightness(light);
            display.setYaw(yaw);
            Quaternionf rotation = new Quaternionf();
            Vector3f translation;
            if (i == 0) {
                // GhastModel's layer transformer scales 4.5 and offsets Y by 24.016*(1-4.5).
                translation = new Vector3f(0, 1.5f - (17.6f * 4.5f + 24.016f * (1f - 4.5f)) / 16f, 0);
            } else {
                int group = (i - 1) / 9;
                int n = (i - 1) % 9;
                int row = n / 3, col = n % 3;
                float x = (col - .5f * (row % 2) - .75f) * 5f;
                float z = (row - 1f) * 5f;
                display.setScale(new Vector3f(4.5f));
                Quaternionf face = group == 0 ? new Quaternionf() : switch (group) {
                    case 1 -> new Quaternionf().rotationX((float)Math.PI);
                    case 2 -> new Quaternionf().rotationZ((float)(-Math.PI / 2));
                    case 3 -> new Quaternionf().rotationZ((float)(Math.PI / 2));
                    default -> new Quaternionf().rotationX((float)(Math.PI / 2));
                };
                float phase = ghast.tickCount * .3f + n;
                rotation.set(face).rotateX(.2f * (float)Math.sin(phase) + .4f);
                translation = new Vector3f(x, -7, -z).mul(4.5f / 16f).rotate(face);
                translation.y += 1.5f - (17.6f * 4.5f + 24.016f * (1f - 4.5f)) / 16f;
            }
            display.setLeftRotation(new Quaternionf(deathTilt).mul(rotation).rotateY((float)Math.PI));
            display.setTranslation(translation.rotate(deathTilt));
            display.startInterpolationIfDirty();
        }
    }

    @Override public void onEntityPacketSent(Consumer<Packet<?>> consumer, Packet<?> packet) {
        if (packet instanceof ClientboundMoveEntityPacket || packet instanceof ClientboundTeleportEntityPacket) updateParts();
        consumer.accept(packet);
    }

    @Override public void modifyRawTrackedData(List<SynchedEntityData.DataValue<?>> data, ServerPlayer viewer,
                                               boolean initial) {
        EntityDataAccessor<Byte> flags = dev.govnoshevanie2.mixin.EntityFlagsAccess.govnoshevanie2$flags();
        byte hidden = (byte)(ghast.getEntityData().get(flags) | 0x20);
        for (int i = 0; i < data.size(); i++) {
            if (data.get(i).id() == flags.id()) {
                data.set(i, SynchedEntityData.DataValue.create(flags, hidden));
                return;
            }
        }
        if (initial) data.add(SynchedEntityData.DataValue.create(flags, hidden));
    }

    public void close() { attachment.destroy(); holder.destroy(); }
}
