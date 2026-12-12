package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.EntityFlagsAccess;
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
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.util.Brightness;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Native Enderman proportions, joints, UV model and walk pose with an inverted skin. */
public final class InvermanPresentation implements PolymerEntity {
    private static final String[] PARTS = {"head", "hat", "body", "right_arm", "left_arm", "right_leg", "left_leg", "eyes"};
    private final Enderman enderman;
    private final TrackedMobMotion motion;
    private final ElementHolder holder = new ElementHolder();
    private final MobHurtOverlay hurtOverlay = new MobHurtOverlay();
    private final EntityAttachment attachment;
    private final VirtualMobScope scope;
    private final List<SynchedEntityData.DataValue<?>> shellData;
    private final int shellFirstField;
    private final ItemDisplayElement[] parts = new ItemDisplayElement[PARTS.length];
    private final ArrayList<ServerGamePacketListenerImpl> visibleConnections = new ArrayList<>();

    public InvermanPresentation(Enderman enderman) {
        this.enderman = enderman;
        motion = new TrackedMobMotion(enderman);
        var shell = new net.minecraft.world.entity.Interaction(EntityTypes.INTERACTION, enderman.level());
        var dimensions = new net.minecraft.nbt.CompoundTag();
        dimensions.putFloat("width", enderman.getBbWidth());
        dimensions.putFloat("height", enderman.getBbHeight());
        shell.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,
                enderman.registryAccess(), dimensions));
        shellData = List.copyOf(shell.getEntityData().getNonDefaultValues());
        shellFirstField = shellData.stream().mapToInt(SynchedEntityData.DataValue::id).min().orElseThrow();
        scope = new VirtualMobScope(enderman);
        for (int i = 0; i < parts.length; i++) {
            ItemStack stack = new ItemStack(Content.PHASE_ECHO);
            stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("inverman_" + PARTS[i]));
            ItemDisplayElement display = parts[i] = new ItemDisplayElement(stack);
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setInterpolationDuration(1);
            display.setTeleportDuration(3);
            display.setDisplaySize(3, 4);
            display.setViewRange(32);
            display.setScale(new Vector3f(2 * enderman.getScale())); // Half-sized model coordinates preserve native long limbs.
            display.setVisibilityPredicate(viewer -> !enderman.isInvisible() || TelescopeVision.isTarget(viewer, enderman));
            display.setShadowRadius(0);
            display.setShadowStrength(0);
            holder.addElement(display);
        }
        attachment = EntityAttachment.of(holder, enderman);
        parts[2].setShadowRadius(.5f);
        parts[2].setShadowStrength(1);
        updateParts();
    }

    @Override public EntityType<?> getPolymerEntityType(PacketContext context) { return EntityTypes.INTERACTION; }

    @Override public void beforeEntityTrackerTick(Set<ServerPlayerConnection> connections) {
        if (!connections.isEmpty()) { motion.tick(enderman); updateParts(); }
        visibleConnections.clear();
        for (ServerPlayerConnection connection : connections) visibleConnections.add(connection.getPlayer().connection);
        attachment.updateCurrentlyTracking(visibleConnections);
        holder.tick();
        scope.update(visibleConnections, parts);
    }

    private void updateParts() {
        hurtOverlay.update(enderman, parts);
        float death = enderman.deathTime > 0 ? Math.clamp((float)Math.sqrt((enderman.deathTime - 1) / 20f * 1.6f), 0f, 1f) : 0f;
        Quaternionf deathTilt = new Quaternionf().rotationZ(death * (float)(Math.PI / 2));
        BlockPos probe = BlockPos.containing(enderman.getLightProbePosition(1));
        Brightness light = new Brightness(enderman.isOnFire() ? 15 : enderman.level().getBrightness(LightLayer.BLOCK, probe),
                enderman.level().getBrightness(LightLayer.SKY, probe));
        boolean left = enderman.getCurrentSwing() != null
                && enderman.getCurrentSwing().hand().asArm(enderman.getMainArm()) == net.minecraft.world.entity.HumanoidArm.LEFT;
        HumanoidPose.Part[] pose = HumanoidPose.captureEnderman(
                Mth.wrapDegrees(enderman.yHeadRot - enderman.yBodyRot) * Mth.DEG_TO_RAD,
                enderman.getXRot() * Mth.DEG_TO_RAD, motion.walkPosition(), motion.walkSpeed(), motion.age(),
                enderman.isCreepy(), enderman.getSwingAnimation(1), left);
        float yaw = enderman.yBodyRot;
        int[] poseForPart = {HumanoidPose.HEAD, HumanoidPose.HEAD, HumanoidPose.BODY,
                HumanoidPose.RIGHT_ARM, HumanoidPose.LEFT_ARM, HumanoidPose.RIGHT_LEG, HumanoidPose.LEFT_LEG, HumanoidPose.HEAD};
        for (int i = 0; i < parts.length; i++) {
            HumanoidPose.Part p = pose[poseForPart[i]];
            if (i == 1 && enderman.isCreepy())
                p = new HumanoidPose.Part(p.x(), p.y() + 5, p.z(), p.xRot(), p.yRot(), p.zRot());
            ItemDisplayElement display = parts[i];
            display.setBrightness(i == 7 ? Brightness.FULL_BRIGHT : light);
            display.setYaw(yaw);
            // Cancel ItemDisplayRenderer's fixed 180-degree model turn in the
            // element rotation. Keep the entity yaw on the display so it does
            // not rotate the model-part offsets around the entity.
            display.setLeftRotation(new Quaternionf(deathTilt)
                    .mul(new Quaternionf().rotationZYX(-p.zRot(), -p.yRot(), p.xRot()))
                    .rotateY((float)Math.PI));
            display.setTranslation(new Vector3f(p.x() / 16f, 1.5f - p.y() / 16f, -p.z() / 16f).rotate(deathTilt));
            display.startInterpolationIfDirty();
        }
    }

    @Override public void onEntityPacketSent(Consumer<Packet<?>> consumer, Packet<?> packet) {
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundAnimatePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket) return;
        if (packet instanceof ClientboundMoveEntityPacket movement && movement.hasPosition()) motion.receiveMovement(enderman);
        else if (packet instanceof ClientboundTeleportEntityPacket) motion.teleported(enderman);
        consumer.accept(packet);
    }

    @Override public void modifyRawTrackedData(List<SynchedEntityData.DataValue<?>> data, ServerPlayer viewer,
                                               boolean initial) {
        var flags = EntityFlagsAccess.govnoshevanie2$flags();
        byte hidden = (byte)(enderman.getEntityData().get(flags) | 0x20);
        data.removeIf(value -> value.id() >= shellFirstField);
        data.addAll(shellData);
        for (int i = 0; i < data.size(); i++) if (data.get(i).id() == flags.id()) {
            data.set(i, SynchedEntityData.DataValue.create(flags, hidden));
            return;
        }
        if (initial) data.add(SynchedEntityData.DataValue.create(flags, hidden));
    }

    public void close() { scope.close(); attachment.destroy(); holder.destroy(); }
}
