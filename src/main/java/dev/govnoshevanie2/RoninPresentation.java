package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.EntityFlagsAccess;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.EntityAttachment;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.Brightness;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Client-only segmented Enderman mesh; native Enderman AI and state remain authoritative. */
public final class RoninPresentation implements PolymerEntity {
    private static final String[] PARTS = {
            "head", "body", "right_upper_arm", "right_lower_arm", "left_upper_arm", "left_lower_arm",
            "right_upper_leg", "right_lower_leg", "left_upper_leg", "left_lower_leg"
    };
    private static final float UNIT = 1f / 16f;
    private static final float ROOT_Y = 25f / 16f;
    private static final float KATANA_SCALE = 1f;
    private static final float IDLE_ELBOW = -.08f;
    private static final int ECHO_LIFETIME = 4;

    private final Enderman enderman;
    private final TrackedMobMotion motion;
    private final ElementHolder holder = new ElementHolder();
    private final EntityAttachment attachment;
    private final ItemDisplayElement[] parts = new ItemDisplayElement[PARTS.length];
    private final ItemDisplayElement katana;
    private final ItemDisplayElement hiltGlow;
    private final ItemDisplayElement eyes;
    private final List<SynchedEntityData.DataValue<?>> interactionData;
    private final int firstInteractionField;
    private ElementHolder scopeHolder;
    private EntityAttachment scopeAttachment;
    private ItemDisplayElement[] scopeParts;
    private CustomModelData appliedHiltTint;
    private float weaponDraw, rightGrip;
    private float bodyLean, bodyBank, bodyCrouch;
    private Vector3f rightHandPosition;
    private int weaponPoseTick = Integer.MIN_VALUE;
    private final ArrayList<ServerGamePacketListenerImpl> visibleConnections = new ArrayList<>();
    private final ArrayList<ServerGamePacketListenerImpl> scopeConnections = new ArrayList<>();
    private final Pose[] pose = new Pose[PARTS.length + 2];
    private final Quaternionf[] limbRotations = new Quaternionf[8];

    public RoninPresentation(Enderman enderman) {
        this.enderman = enderman;
        this.motion = new TrackedMobMotion(enderman);
        if (Ronin.isClone(enderman)) { weaponDraw = 1; rightGrip = 1; }
        // An Enderman's native eye layer renders even while invisible. A native
        // interaction shell supplies the exact client hitbox without stray eyes.
        var shell = new Interaction(EntityTypes.INTERACTION, enderman.level());
        var dimensions = new CompoundTag();
        dimensions.putFloat("width", enderman.getBbWidth());
        dimensions.putFloat("height", enderman.getBbHeight());
        shell.load(TagValueInput.create(ProblemReporter.DISCARDING, enderman.registryAccess(), dimensions));
        interactionData = List.copyOf(shell.getEntityData().getNonDefaultValues());
        firstInteractionField = interactionData.stream().mapToInt(SynchedEntityData.DataValue::id).min().orElseThrow();
        for (int i = 0; i < parts.length; i++) {
            parts[i] = display("ronin_enderman_" + PARTS[i], 1f);
            ItemDisplayElement part = parts[i];
            part.setVisibilityPredicate(player -> !enderman.isInvisible() || TelescopeVision.isTarget(player, enderman));
            holder.addElement(part);
        }
        katana = display("ronin_katana", KATANA_SCALE);
        katana.setVisibilityPredicate(player -> !enderman.isInvisible() || TelescopeVision.isTarget(player, enderman));
        holder.addElement(katana);
        hiltGlow = display("ronin_hilt_marker", KATANA_SCALE);
        appliedHiltTint = hiltTint(0);
        var glowStack = hiltGlow.getItem().copy();
        glowStack.set(DataComponents.CUSTOM_MODEL_DATA, appliedHiltTint);
        hiltGlow.setItem(glowStack);
        hiltGlow.setVisibilityPredicate(player -> !enderman.isInvisible() || TelescopeVision.isTarget(player, enderman));
        holder.addElement(hiltGlow);
        eyes = display("ronin_enderman_eyes", 1);
        eyes.setBrightness(Brightness.FULL_BRIGHT);
        eyes.setVisibilityPredicate(player -> !enderman.isInvisible() || TelescopeVision.isTarget(player, enderman));
        holder.addElement(eyes);
        attachment = EntityAttachment.of(holder, enderman);
        updateParts();
    }

    private ItemDisplayElement display(String model, float scale) {
        var stack = new ItemStack(Content.PHASE_ECHO);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(model));
        var display = new ItemDisplayElement(stack);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setInterpolationDuration(1);
        display.setTeleportDuration(3);
        display.setDisplaySize(3, 4);
        display.setViewRange(32);
        display.setScale(new Vector3f(scale * enderman.getScale()));
        return display;
    }

    @Override public EntityType<?> getPolymerEntityType(PacketContext context) { return EntityTypes.INTERACTION; }

    @Override public void beforeEntityTrackerTick(Set<ServerPlayerConnection> connections) {
        if (!connections.isEmpty()) {
            motion.tick(enderman);
            updateParts();
        }
        visibleConnections.clear();
        if (enderman.isInvisible()) {
            for (var connection : connections) {
                ServerPlayer player = connection.getPlayer();
                if (TelescopeVision.isTarget(player, enderman)) visibleConnections.add(player.connection);
            }
        } else {
            for (var connection : connections) visibleConnections.add(connection.getPlayer().connection);
        }
        attachment.updateCurrentlyTracking(visibleConnections);
        holder.tick();
        updateScope();
    }

    @Override public void onEntityPacketSent(Consumer<Packet<?>> consumer, Packet<?> packet) {
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket) return;
        if (packet instanceof ClientboundMoveEntityPacket movement && movement.hasPosition()) {
            motion.receiveMovement(enderman);
        } else if (packet instanceof ClientboundTeleportEntityPacket) {
            motion.teleported(enderman);
        }
        consumer.accept(packet);
    }

    @Override public void modifyRawTrackedData(List<SynchedEntityData.DataValue<?>> data, ServerPlayer viewer,
                                               boolean initial) {
        var flags = EntityFlagsAccess.govnoshevanie2$flags();
        byte currentFlags = enderman.getEntityData().get(flags);
        byte presentedFlags = TelescopeVision.isTarget(viewer, enderman)
                ? TelescopeVision.visibleFlags(currentFlags) : (byte)(currentFlags | 0x20);
        update(data, flags, presentedFlags, initial);
        data.removeIf(value -> value.id() >= firstInteractionField);
        data.addAll(interactionData);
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
        Ronin.State state = Ronin.state(enderman);
        boolean clone = Ronin.isClone(enderman);
        Ronin.Phase phase = state == null || clone ? Ronin.Phase.IDLE : state.phase;
        float age = state == null ? motion.age() : state.age;
        float swing = state == null || clone ? 0 : Mth.clamp(state.swing, 0, 1);
        float stormSwing = swing * (state == null ? 1 : state.swingSide);
        float gait = (float)Math.cos(motion.walkPosition() * .6662f) * 1.4f * motion.walkSpeed();
        float headYaw = Mth.wrapDegrees(enderman.yHeadRot - enderman.yBodyRot) * Mth.DEG_TO_RAD;
        float headPitch = enderman.getXRot() * Mth.DEG_TO_RAD;

        float bodyPitch = 0, bodyRoll = 0, rightArm = gait * .25f, leftArm = -gait * .25f;
        float rightLeg = (float)Math.cos(motion.walkPosition() * .6662f + Math.PI) * 1.4f * motion.walkSpeed();
        float leftLeg = -rightLeg;
        float rightElbow = IDLE_ELBOW, leftElbow = IDLE_ELBOW, rightKnee = .04f, leftKnee = -.04f;
        float rightArmZ = 0, leftArmZ = 0;
        float crouch = 0;

        switch (phase) {
            case DRAW -> {
                float t = smooth(age / 19f);
                crouch = .68f * t;
                bodyPitch = .27f * t;
                rightArm = -1.1f * t; rightArmZ = -.55f * t; rightElbow = Mth.lerp(t, IDLE_ELBOW, 1.05f);
                leftArm = -.28f * t; leftArmZ = .2f * t; leftElbow = Mth.lerp(t, IDLE_ELBOW, -.3f);
                rightLeg = .62f * t; leftLeg = -.62f * t;
                rightKnee = .04f - 1.04f * t; leftKnee = -.04f + 1.04f * t;
            }
            case STANCE -> {
                crouch = .68f;
                bodyPitch = .27f;
                rightArm = -1.1f; rightArmZ = -.55f; rightElbow = 1.05f;
                leftArm = -.28f; leftArmZ = .2f; leftElbow = -.3f;
                rightLeg = .62f; leftLeg = -.62f; rightKnee = -1.0f; leftKnee = 1.0f;
            }
            case SLASH -> {
                float t = age / 2f;
                bodyRoll = .22f * (float)Math.sin(t * Math.PI);
                rightArm = -2.35f + .62f * t;
                rightArmZ = -.2f - .95f * t;
                rightElbow = 1.35f;
                leftArm = .35f; leftElbow = .5f;
                crouch = .2f;
            }
            case DASH_CHARGE -> {
                float t = smooth(age / 19f);
                crouch = .78f * t;
                bodyPitch = .42f * t;
                rightArm = -1.85f * t; rightArmZ = -.65f * t; rightElbow = 1.25f * t;
                leftArm = -.5f * t; leftElbow = .75f * t;
                rightLeg = .8f * t; leftLeg = -.8f * t;
                rightKnee = -1.15f * t; leftKnee = 1.15f * t;
            }
            case DASH -> {
                bodyPitch = .88f;
                rightArm = .8f; leftArm = .8f;
                rightArmZ = -.45f; leftArmZ = .45f;
                rightElbow = -.15f; leftElbow = -.15f;
                rightLeg = -.75f; leftLeg = .75f;
                rightKnee = .55f; leftKnee = .25f;
            }
            case STORM -> {
                float t = stormSwing;
                bodyRoll = .18f * t;
                bodyPitch = .12f;
                rightArm = -1.75f + .55f * t;
                rightArmZ = -.7f + .9f * t;
                rightElbow = 1.05f + .25f * t;
                leftArm = .18f - .3f * t; leftElbow = .35f;
                crouch = .18f;
            }
            case CHASE -> {
                bodyPitch = .5f;
                rightArm = .72f + gait * .08f; leftArm = .72f - gait * .08f;
                rightArmZ = -.3f; leftArmZ = .3f;
                rightElbow = .6f; leftElbow = .6f;
                rightLeg = -gait * .65f; leftLeg = gait * .65f;
                rightKnee = .08f + Math.max(0, gait) * .65f;
                leftKnee = .08f + Math.max(0, -gait) * .65f;
            }
            case MELEE, RECOVERY_MELEE -> {
                rightArm = -1.65f + gait * .18f; rightArmZ = -.18f; rightElbow = .95f;
                leftArm = -gait * .25f; leftElbow = .12f;
            }
            case ORBIT -> {
                rightArm = -1.6f; rightArmZ = -.28f; rightElbow = .9f;
                leftArm = .25f; leftElbow = .25f;
            }
            default -> { }
        }
        if (clone) {
            rightArm = -1.6f + gait * .2f; rightArmZ = -.2f; rightElbow = .9f;
        }
        if (phase == Ronin.Phase.IDLE || phase == Ronin.Phase.DRAW || phase == Ronin.Phase.STANCE || phase == Ronin.Phase.SLASH) {
            // Leave room between the hanging left arm and the sword at the hip.
            leftArmZ = Math.max(leftArmZ, .20f * (1 - weaponDraw));
        }

        // Blend the common pelvis/torso before solving its children. A phase
        // switch must not drop the shoulder while the wrist is still drawing.
        bodyLean = Mth.approach(bodyLean, bodyPitch, .12f);
        bodyBank = Mth.approach(bodyBank, bodyRoll, .1f);
        bodyCrouch = Mth.approach(bodyCrouch, crouch, .1f);
        bodyPitch = bodyLean; bodyRoll = bodyBank; crouch = bodyCrouch;

        float crouchY = 3.2f * crouch;
        float legOffsetZ = 4f * crouch;
        Quaternionf bodyRot = rotation(bodyPitch, 0, bodyRoll);
        float bodyY = -8 + crouchY;
        Vector3f bodyPivot = local(0, bodyY, 0);
        Vector3f headPosition = new Vector3f(0, 9 * UNIT, 0).mul(enderman.getScale()).rotate(bodyRot).add(bodyPivot);
        Quaternionf headRotation = new Quaternionf(bodyRot).mul(rotation(headPitch, headYaw, 0));
        pose[0] = new Pose("ronin_enderman_head", enderman.yBodyRot, headPosition, headRotation,
                new Vector3f(enderman.getScale()), null);
        put(1, 0, bodyY, 0, bodyRot, null);
        putLimb(2, -5, -14 + crouchY, 0, rightArm, 0, rightArmZ, rightElbow, bodyRot, bodyY);
        putLimb(4, 5, -14 + crouchY, 0, leftArm, 0, leftArmZ, leftElbow, bodyRot, bodyY);
        putLimb(6, -2, -5 + crouchY, legOffsetZ, rightLeg, 0, .01f, rightKnee, bodyRot, bodyY);
        putLimb(8, 2, -5 + crouchY, legOffsetZ, leftLeg, 0, -.01f, leftKnee, bodyRot, bodyY);
        if (phase == Ronin.Phase.DRAW || phase == Ronin.Phase.STANCE || phase == Ronin.Phase.DASH_CHARGE) {
            float blend = phase == Ronin.Phase.STANCE ? 1 : smooth(age / 19f);
            solveLimb(6, new Vector3f(-2 * UNIT, 0, -.15f).mul(enderman.getScale()), blend, new Vector3f(0, 0, 1));
            solveLimb(8, new Vector3f(2 * UNIT, 0, .15f).mul(enderman.getScale()), blend, new Vector3f(0, 0, 1));
        }

        boolean handKatana = clone || switch (phase) {
            case SLASH, DASH_CHARGE, DASH, STORM, MELEE, ORBIT, RECOVERY_MELEE -> true;
            default -> false;
        };
        if (weaponPoseTick != enderman.tickCount) {
            weaponPoseTick = enderman.tickCount;
            weaponDraw = handKatana ? Mth.approach(weaponDraw, 1, 1f / 3)
                    : weaponDraw > 0 ? Math.max(.001f, weaponDraw - .25f) : 0;
            float grip = phase == Ronin.Phase.DRAW ? smooth(age / 19f)
                    : handKatana || weaponDraw > 0 || phase == Ronin.Phase.STANCE ? 1 : 0;
            rightGrip = handKatana || weaponDraw > 0 ? 1 : Mth.approach(rightGrip, grip,
                    .25f);
        }
        WeaponPlacement weapon = weaponPlacement(phase, age, phase == Ronin.Phase.STORM ? stormSwing : swing, bodyRot, bodyPivot);
        // A drawn sword stays in front of the wrist; keep the elbow outboard,
        // rather than folding the forearm forward into its own blade.
        Vector3f elbowPole = new Vector3f(-.7f, 0, 1).rotate(bodyRot);
        Vector3f gripTarget = weapon.grip;
        boolean releasing = weaponDraw == 0 && rightGrip > 0 && phase != Ronin.Phase.DRAW && phase != Ronin.Phase.STANCE;
        if (releasing) {
            // Release toward the front before returning the hand to the running
            // pose; a direct downward return follows the sheathed blade itself.
            float release = 1 - rightGrip;
            Vector3f front = new Vector3f(0, .25f, .8f).mul(enderman.getScale()).rotate(bodyRot).add(weapon.grip);
            Vector3f right = new Vector3f(-1.1f, 0, 0).mul(enderman.getScale()).rotate(bodyRot).add(front);
            if (release < .4f) {
                gripTarget = new Vector3f(weapon.grip).lerp(front, smooth(release / .4f));
            } else if (release < .8f) {
                gripTarget = front.lerp(right, smooth((release - .4f) / .4f));
            } else {
                Pose wrist = pose[3];
                Vector3f rest = new Vector3f(0, -15 * UNIT * enderman.getScale(), 0)
                        .rotate(wrist.rotation).add(wrist.translation);
                gripTarget = right.lerp(rest, smooth((release - .8f) / .2f));
            }
        }
        if (rightGrip > 0) {
            Pose wrist = pose[3];
            Vector3f rest = new Vector3f(0, -15 * UNIT * enderman.getScale(), 0)
                    .rotate(wrist.rotation).add(wrist.translation);
            Vector3f target = rest.lerp(gripTarget, releasing ? 1 : rightGrip);
            if (rightHandPosition == null) rightHandPosition = new Vector3f(rest);
            Vector3f step = new Vector3f(target).sub(rightHandPosition);
            float distance = step.length(), maximum = .65f * enderman.getScale();
            rightHandPosition.add(step.mul(distance > maximum ? maximum / distance : 1));
            solveLimb(2, rightHandPosition, 1, elbowPole);
        } else rightHandPosition = null;
        stabilizeLimbs();
        if (weaponDraw > 0) {
            Pose wrist = pose[3];
            Vector3f handEnd = new Vector3f(0, -15 * UNIT * enderman.getScale(), 0)
                    .rotate(wrist.rotation).add(wrist.translation);
            if (!handKatana && weaponDraw <= .001f && handEnd.distanceSquared(weapon.grip) < .0064f * enderman.getScale() * enderman.getScale()) {
                weaponDraw = 0;
            } else {
                float palmOffset = .08f * smooth((weaponDraw - .34f) / .32f);
                Vector3f hand = new Vector3f(0, 0, palmOffset * enderman.getScale()).rotate(wrist.rotation).add(handEnd);
                weapon = new WeaponPlacement(hand, weaponDraw < .34f ? weapon.rotation : handWeaponRotation(wrist.rotation, weapon.rotation));
            }
        }
        putWeaponAtHilt(weapon.grip, weapon.rotation);
        float pulse = swing;
        CustomModelData nextTint = hiltTint(pulse);
        pose[PARTS.length + 1] = pose[PARTS.length + 1].withTint(nextTint);
        if (!nextTint.equals(appliedHiltTint)) {
            appliedHiltTint = nextTint;
            ItemStack stack = hiltGlow.getItem().copy();
            stack.set(DataComponents.CUSTOM_MODEL_DATA, nextTint);
            hiltGlow.setItem(stack);
        }
        applyPose();
    }

    private void putLimb(int upperIndex, float x, float y, float z, float pitch, float yaw, float roll,
                         float lowerPitch, Quaternionf bodyRotation, float bodyY) {
        Quaternionf upper = new Quaternionf(bodyRotation).mul(rotation(pitch, yaw, roll));
        Vector3f pivot = new Vector3f(x * UNIT, -(y - bodyY) * UNIT, -z * UNIT)
                .mul(enderman.getScale()).rotate(bodyRotation).add(local(0, bodyY, 0));
        pose[upperIndex] = new Pose("ronin_enderman_" + PARTS[upperIndex], enderman.yBodyRot,
                pivot, upper, new Vector3f(enderman.getScale()), null);
        Vector3f knee = new Vector3f(0, -15 * UNIT, 0).rotate(upper);
        var lowerPosition = new Vector3f(pivot).add(knee.mul(enderman.getScale()));
        Quaternionf lower = new Quaternionf(upper).mul(rotation(lowerPitch, 0, 0));
        pose[upperIndex + 1] = new Pose("ronin_enderman_" + PARTS[upperIndex + 1], enderman.yBodyRot,
                lowerPosition, lower, new Vector3f(enderman.getScale()), null);
    }

    /** Two equal bones keep the planted feet and the belt grip joined while drawing. */
    private void solveLimb(int upperIndex, Vector3f destination, float blend, Vector3f bend) {
        if (blend <= 0) return;
        float length = 15 * UNIT * enderman.getScale();
        Pose upper = pose[upperIndex], lower = pose[upperIndex + 1];
        Vector3f oldEnd = new Vector3f(0, -length, 0).rotate(lower.rotation).add(lower.translation);
        Vector3f end = oldEnd.lerp(destination, blend);
        Vector3f axis = new Vector3f(end).sub(upper.translation);
        float distance = axis.length();
        if (distance < .0001f) return;
        axis.div(distance);
        distance = Math.min(distance, length * 1.999f);
        end.set(upper.translation).add(new Vector3f(axis).mul(distance));
        bend.sub(new Vector3f(axis).mul(bend.dot(axis)));
        if (bend.lengthSquared() < .0001f) bend.set(1, 0, 0);
        bend.normalize().mul((float)Math.sqrt(Math.max(0, length * length - distance * distance / 4)));
        Vector3f joint = new Vector3f(upper.translation).add(new Vector3f(axis).mul(distance / 2)).add(bend);
        Vector3f upperDirection = new Vector3f(joint).sub(upper.translation).normalize();
        Vector3f lowerDirection = new Vector3f(end).sub(joint).normalize();
        pose[upperIndex] = new Pose(upper.model, upper.yaw, upper.translation,
                new Quaternionf().rotationTo(0, -1, 0, upperDirection.x, upperDirection.y, upperDirection.z), upper.scale, null);
        pose[upperIndex + 1] = new Pose(lower.model, lower.yaw, joint,
                new Quaternionf().rotationTo(0, -1, 0, lowerDirection.x, lowerDirection.y, lowerDirection.z), lower.scale, null);
    }

    private record WeaponPlacement(Vector3f grip, Quaternionf rotation) {}

    /** Keep the blade in front of the palm even while the arm catches up to a new pose. */
    private static Quaternionf handWeaponRotation(Quaternionf forearm, Quaternionf desired) {
        Vector3f outward = new Vector3f(0, -1, 0).rotate(forearm);
        Vector3f direction = new Vector3f(0, 1, 0).rotate(desired);
        float alongArm = direction.dot(outward);
        if (alongArm >= .2f) return desired;
        direction.sub(new Vector3f(outward).mul(alongArm));
        if (direction.lengthSquared() < .0001f) direction.set(0, 0, 1).rotate(forearm);
        direction.normalize().mul((float)Math.sqrt(.96f)).add(outward.mul(.2f));
        return new Quaternionf().rotationTo(0, 1, 0, direction.x, direction.y, direction.z);
    }

    /** Limit angular steps so native display interpolation cannot open visible joints. */
    private void stabilizeLimbs() {
        float length = 15 * UNIT * enderman.getScale();
        for (int upperIndex = 2; upperIndex < PARTS.length; upperIndex += 2) {
            Pose upper = pose[upperIndex], lower = pose[upperIndex + 1];
            Quaternionf upperRotation = limitedRotation(upperIndex - 2, upper.rotation);
            Quaternionf lowerRotation = limitedRotation(upperIndex - 1, lower.rotation);
            Vector3f joint = new Vector3f(0, -length, 0).rotate(upperRotation).add(upper.translation);
            pose[upperIndex] = new Pose(upper.model, upper.yaw, upper.translation, upperRotation, upper.scale, null);
            pose[upperIndex + 1] = new Pose(lower.model, lower.yaw, joint, lowerRotation, lower.scale, null);
        }
    }

    private Quaternionf limitedRotation(int index, Quaternionf target) {
        Quaternionf previous = limbRotations[index];
        if (previous == null) {
            limbRotations[index] = new Quaternionf(target);
            return target;
        }
        float angle = 2 * (float)Math.acos(Mth.clamp(Math.abs(previous.dot(target)), 0, 1));
        float maximum = index < 2 ? (index == 0 ? 18 : 26) : (index % 2 == 0 ? 10 : 20);
        Quaternionf next = new Quaternionf(previous).slerp(target,
                angle > .0001f ? Math.min(1, maximum * Mth.DEG_TO_RAD / angle) : 1);
        previous.set(next);
        return next;
    }

    /** Draw outside the left side, then cross to the right only in front of the torso. */
    private WeaponPlacement weaponPlacement(Ronin.Phase phase, float age, float swing,
                                              Quaternionf bodyRotation, Vector3f bodyPivot) {
        Vector3f belt = new Vector3f(.28125f, -5.5f * UNIT, .2f);
        Vector3f down = new Vector3f(0, -(float)Math.cos(12 * Mth.DEG_TO_RAD), -(float)Math.sin(12 * Mth.DEG_TO_RAD));
        Vector3f hand = new Vector3f(-.35f, -.3f, .95f);
        Vector3f aim = new Vector3f(-.3f, .8f, .7f);
        if (phase == Ronin.Phase.SLASH || phase == Ronin.Phase.STORM) {
            float yaw = phase == Ronin.Phase.SLASH ? Mth.lerp(Mth.clamp(age / 2, 0, 1), 75, -75) * Mth.DEG_TO_RAD
                    : swing * 70 * Mth.DEG_TO_RAD;
            aim.set((float)Math.sin(yaw), .15f, (float)Math.cos(yaw));
        } else if (phase == Ronin.Phase.DASH) {
            aim.set(-.25f, .1f, 1);
            hand.set(-.5f, -.35f, 1.2f);
        } else if (phase == Ronin.Phase.MELEE || phase == Ronin.Phase.RECOVERY_MELEE) {
            aim.set((float)Math.sin(swing * 1.6f - .4f), .7f, .8f);
        }
        Vector3f grip, direction;
        if (weaponDraw < .34f) {
            float t = smooth(weaponDraw / .34f);
            grip = belt.lerp(new Vector3f(.52f, -.3f, .3f), t);
            direction = down;
        } else if (weaponDraw < .66f) {
            float t = smooth((weaponDraw - .34f) / .32f);
            grip = new Vector3f(.52f, -.3f, .3f).lerp(new Vector3f(.36f, -.16f, .65f), t);
            direction = down.lerp(new Vector3f(.95f, .2f, .2f), t).normalize();
        } else {
            float t = smooth((weaponDraw - .66f) / .34f);
            grip = new Vector3f(.36f, -.16f, .65f).lerp(hand, t);
            direction = new Vector3f(.95f, .2f, .2f).normalize().lerp(aim.normalize(), t).normalize();
        }
        grip.mul(enderman.getScale()).rotate(bodyRotation).add(bodyPivot);
        var rotation = new Quaternionf(bodyRotation).mul(new Quaternionf().rotationTo(0, 1, 0,
                direction.x, direction.y, direction.z));
        return new WeaponPlacement(grip, rotation);
    }

    private void put(int index, float x, float y, float z, Quaternionf rotation, CustomModelData tint) {
        pose[index] = new Pose("ronin_enderman_" + PARTS[index], enderman.yBodyRot, local(x, y, z),
                rotation, new Vector3f(enderman.getScale()), tint);
    }

    private void putWeaponAtHilt(Vector3f hiltPosition, Quaternionf rotation) {
        var scale = katanaScale(enderman.getScale());
        // The imported model is translated so its real grip is exactly at the item origin.
        pose[PARTS.length] = new Pose("ronin_katana", enderman.yBodyRot, new Vector3f(hiltPosition), rotation, scale, null);
        pose[PARTS.length + 1] = new Pose("ronin_hilt_marker", enderman.yBodyRot, new Vector3f(hiltPosition),
                new Quaternionf(rotation), new Vector3f(enderman.getScale()), hiltTint(0));
    }

    /** Preserve the authored thin 3D geometry without a separate width/depth multiplier. */
    static Vector3f katanaScale(float entityScale) {
        return new Vector3f(KATANA_SCALE * entityScale);
    }

    private Vector3f local(float x, float y, float z) {
        return new Vector3f(x * UNIT, ROOT_Y - y * UNIT, -z * UNIT).mul(enderman.getScale());
    }

    private void applyPose() {
        for (int i = 0; i < parts.length; i++) applyTransform(parts[i], pose[i]);
        applyTransform(katana, pose[PARTS.length]);
        applyTransform(hiltGlow, pose[PARTS.length + 1]);
        applyTransform(eyes, pose[0]);
        eyes.setScale(new Vector3f(pose[0].scale).mul(1.002f));
    }

    /** Scope-only masks share this exact pose and never reveal the hidden hitbox shell. */
    private void updateScope() {
        scopeConnections.clear();
        for(var connection:visibleConnections) if(TelescopeVision.isTarget(connection.player,enderman)) scopeConnections.add(connection);
        if(scopeConnections.isEmpty()) {
            if(scopeHolder!=null){scopeAttachment.destroy();scopeHolder.destroy();scopeHolder=null;scopeParts=null;scopeAttachment=null;}
            return;
        }
        if(scopeHolder==null){
            scopeHolder=new ElementHolder();scopeParts=new ItemDisplayElement[PARTS.length+1];
            for(int i=0;i<scopeParts.length;i++){
                var part=scopeParts[i]=display(echoModel(pose[i].model),1);
                var stack=part.getItem().copy();stack.set(DataComponents.CUSTOM_MODEL_DATA,echoTint(0));part.setItem(stack);
                part.setGlowing(true);part.setGlowColorOverride(0xFF55FF);scopeHolder.addElement(part);
            }
            scopeAttachment=EntityAttachment.of(scopeHolder,enderman);
        }
        for(int i=0;i<scopeParts.length;i++)applyTransform(scopeParts[i],pose[i]);
        scopeAttachment.updateCurrentlyTracking(scopeConnections);scopeHolder.tick();
    }

    private static void applyTransform(ItemDisplayElement display, Pose pose) {
        display.setYaw(pose.yaw);
        display.setTranslation(new Vector3f(pose.translation));
        display.setLeftRotation(new Quaternionf(pose.rotation));
        display.setScale(new Vector3f(pose.scale));
        display.startInterpolationIfDirty();
    }

    private static void applyEcho(ItemDisplayElement display, Pose pose, float opacity) {
        var stack = new ItemStack(Content.PHASE_ECHO);
        stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id(echoModel(pose.model)));
        stack.set(DataComponents.CUSTOM_MODEL_DATA, echoTint(opacity));
        display.setItem(stack);
        applyTransform(display, pose);
    }

    private static String echoModel(String model) {
        if (model.startsWith("ronin_enderman_")) return model.replace("ronin_enderman_", "ronin_enderman_echo_");
        if (model.equals("ronin_katana")) return "ronin_katana_echo";
        return model;
    }

    private static CustomModelData hiltTint(float pulse) {
        int green = Math.round(255 * Mth.clamp(pulse, 0, 1));
        return new CustomModelData(List.of(), List.of(), List.of(), List.of((184 << 16) | (green << 8) | 255));
    }

    private static CustomModelData echoTint(float opacity) {
        int green = 62 + Math.round(193 * (1 - Mth.clamp(opacity, 0, 1)));
        return new CustomModelData(List.of(), List.of(), List.of(), List.of((213 << 16) | (green << 8) | 255));
    }

    private static Quaternionf rotation(float pitch, float yaw, float roll) {
        return new Quaternionf().rotationZYX(-roll, -yaw, pitch);
    }

    private static float smooth(float value) {
        float x = Mth.clamp(value, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** Captures the current world-anchored pose for a short, fading storm afterimage. */
    public Echo echo() { return new Echo((ServerLevel)enderman.level(), enderman.position(), pose.clone()); }

    private record Pose(String model, float yaw, Vector3f translation, Quaternionf rotation,
                        Vector3f scale, CustomModelData tint) {
        Pose withTint(CustomModelData value) { return new Pose(model, yaw, translation, rotation, scale, value); }
        Pose copy() { return new Pose(model, yaw, new Vector3f(translation), new Quaternionf(rotation), new Vector3f(scale), tint); }
    }

    /** Independently tracked, frozen four-tick model effect. */
    public static final class Echo implements AutoCloseable {
        private final ElementHolder holder = new ElementHolder();
        private final ServerLevel level;
        private final ChunkPos chunk;
        // The separate hilt bloom is transient lighting; do not freeze it into echoes.
        private final ItemDisplayElement[] displays = new ItemDisplayElement[PARTS.length + 1];
        private int age;
        private boolean closed;

        private Echo(ServerLevel level, Vec3 origin, Pose[] snapshot) {
            this.level = level;
            this.chunk = ChunkPos.containing(BlockPos.containing(origin));
            new ManualAttachment(holder, level, () -> origin);
            for (int i = 0; i < displays.length; i++) {
                displays[i] = new ItemDisplayElement(new ItemStack(Content.PHASE_ECHO));
                displays[i].setItemDisplayContext(ItemDisplayContext.NONE);
                displays[i].setInterpolationDuration(0);
                displays[i].setDisplaySize(3, 4);
                displays[i].setViewRange(32);
                holder.addElement(displays[i]);
                applyEcho(displays[i], snapshot[i].copy(), 1);
            }
            viewers();
        }

        /** Advances once per server tick; returns true when the caller should close and remove it. */
        public boolean tick() {
            if (closed) return true;
            age++;
            float opacity = 1 - age / (float)ECHO_LIFETIME;
            for (var display : displays) {
                var stack = display.getItem().copy();
                stack.set(DataComponents.CUSTOM_MODEL_DATA, echoTint(opacity));
                display.setItem(stack);
            }
            viewers();
            holder.tick();
            return age >= ECHO_LIFETIME;
        }

        private void viewers() {
            var players = PlayerLookup.tracking(level, chunk);
            for (var connection : List.copyOf(holder.getWatchingPlayers()))
                if (!players.contains(connection.player)) holder.stopWatching(connection);
            for (var player : players) holder.startWatching(player);
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            holder.destroy();
        }
    }

    /** Destroys the virtual attachment when the Ronin unloads. */
    public void close() {
        if(scopeHolder!=null){scopeAttachment.destroy();scopeHolder.destroy();scopeHolder=null;scopeParts=null;scopeAttachment=null;}
        attachment.destroy();
        holder.destroy();
    }
}
