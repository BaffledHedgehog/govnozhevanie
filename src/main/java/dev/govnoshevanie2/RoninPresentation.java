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
    private static final float KATANA_SCALE = 1f;
    private static final int ECHO_LIFETIME = 4;
    static final RigAnimation RIG = RigAnimation.load("/govnoshevanie2/ronin_animation.json");
    private static final int[] BONE_INDICES = java.util.Arrays.stream(PARTS).mapToInt(RIG::index).toArray();
    private static final int KATANA_BONE = RIG.index("katana"), EYES_BONE = RIG.index("eyes_emissive");
    private static final RigAnimation.Frame BIND = bindPose();
    private static final int TRANSITION_TICKS = 4;

    private static RigAnimation.Frame bindPose() {
        var frame = RIG.frame(); RIG.bind(frame); RIG.forward(frame); return frame;
    }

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
    private final MobHurtOverlay hurtOverlay = new MobHurtOverlay();
    private final RigAnimation.Player animation = RIG.new Player();
    private Ronin.Phase previousPhase;
    private int idleBegan;
    private boolean sheath, walking;
    private Pose eyesPose;
    private final ArrayList<ServerGamePacketListenerImpl> visibleConnections = new ArrayList<>();
    private final ArrayList<ServerGamePacketListenerImpl> scopeConnections = new ArrayList<>();
    private final Pose[] pose = new Pose[PARTS.length + 2];

    public RoninPresentation(Enderman enderman) {
        this.enderman = enderman;
        this.motion = new TrackedMobMotion(enderman);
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
        katana.setDisplaySize(8, 6);
        katana.setVisibilityPredicate(player -> !enderman.isInvisible() || TelescopeVision.isTarget(player, enderman));
        holder.addElement(katana);
        hiltGlow = display("ronin_hilt_marker", KATANA_SCALE);
        hiltGlow.setDisplaySize(8, 6);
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
                || packet instanceof net.minecraft.network.protocol.game.ClientboundAnimatePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket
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
        hurtOverlay.update(enderman,parts);
        Ronin.State state = Ronin.state(enderman);
        boolean clone = Ronin.isClone(enderman);
        Ronin.Phase phase = state == null || clone ? Ronin.Phase.IDLE : state.phase;
        int tick = enderman.tickCount;
        if (phase != previousPhase) {
            // Running already keeps the sword at the belt; do not replay a
            // hand-to-belt animation when merely stopping a chase.
            sheath = phase == Ronin.Phase.IDLE && previousPhase != null && previousPhase != Ronin.Phase.CHASE;
            idleBegan = tick;
            previousPhase = phase;
        }
        if (motion.walkSpeed() > .03f) walking = true;
        else if (motion.walkSpeed() < .01f) walking = false;
        float age = state == null ? motion.age() : state.age;
        String clip = switch (phase) {
            case DRAW -> "draw";
            case STANCE -> "stance";
            case SLASH -> "slash";
            case DASH_CHARGE -> "dash_prepare";
            case DASH -> "dash";
            case STORM -> "storm";
            default -> "idle";
        };
        String transition = phase.name();
        if (phase == Ronin.Phase.IDLE) {
            float elapsed = (tick - idleBegan) / 20f;
            if (sheath && elapsed < RIG.duration("sheath") && !walking) {
                clip = "sheath"; age = tick - idleBegan; transition = "sheath";
            } else { age = motion.age(); transition = walking ? "idle_walk" : "idle"; }
        }
        RIG.sample(clip, age / 20f, animation.target);
        // The resting left forearm otherwise passes through the sheathed blade.
        // Open the shoulder slightly while retaining the authored sword anchor;
        // this pose participates in the same four-tick transition as the rig.
        if (phase == Ronin.Phase.IDLE && !walking && clip.equals("idle"))
            animation.target.rotation[BONE_INDICES[4]].rotateZ(8 * Mth.DEG_TO_RAD);
        boolean melee = clone || phase == Ronin.Phase.MELEE || phase == Ronin.Phase.RECOVERY_MELEE || phase == Ronin.Phase.ORBIT;
        boolean run = phase == Ronin.Phase.CHASE;
        if (melee || run || phase == Ronin.Phase.IDLE && walking) {
            nativePose(animation.target, run, melee);
            if (clone) transition = "clone";
        } else {
            int head = BONE_INDICES[0];
            // Look remains dynamic; authored local head motion is retained.
            animation.target.rotation[head].mul(rotation(enderman.getXRot() * Mth.DEG_TO_RAD,
                    Mth.wrapDegrees(enderman.yHeadRot - enderman.yBodyRot) * Mth.DEG_TO_RAD, 0));
        }
        var frame = animation.mix(transition, tick, TRANSITION_TICKS);
        // Edited cubes can shift their visible joint away from the bone pivot.
        // Reconnect that joint after blending, retaining the authored mesh and bend.
        for (int limb = 0; limb < 4; limb++) {
            int upper = BONE_INDICES[2 + limb * 2], lower = BONE_INDICES[3 + limb * 2];
            Quaternionf direction = new Quaternionf(frame.worldRotation[upper]).mul(RIG.bones[upper].jointRotation());
            Vector3f joint = new Vector3f(RIG.bones[upper].jointRoot()).rotate(frame.worldRotation[upper])
                    .add(frame.worldPosition[upper]).add(new Vector3f(0, -RIG.bones[upper].length(), 0).rotate(direction));
            Vector3f origin = new Vector3f(RIG.bones[lower].jointRoot()).rotate(frame.worldRotation[lower])
                    .negate().add(joint);
            RIG.world(frame, lower, origin, new Quaternionf(frame.worldRotation[lower]));
        }
        for (int i = 0; i < PARTS.length; i++) pose[i] = rendered(frame, BONE_INDICES[i], "ronin_enderman_" + PARTS[i]);
        pose[PARTS.length] = rendered(frame, KATANA_BONE, "ronin_katana");
        Vector3f grip = new Vector3f(frame.worldPosition[KATANA_BONE]).mul(UNIT * enderman.getScale());
        float pulse = !clone && phase == Ronin.Phase.STORM ? state.swing : 0;
        CustomModelData tint = hiltTint(pulse);
        pose[PARTS.length + 1] = new Pose("ronin_hilt_marker", enderman.yBodyRot, grip,
                new Quaternionf(frame.worldRotation[KATANA_BONE]), new Vector3f(enderman.getScale()), tint);
        eyesPose = rendered(frame, EYES_BONE, "ronin_enderman_eyes");
        if(enderman.deathTime>0){
            float amount=Math.clamp((float)Math.sqrt((enderman.deathTime-1)/20f*1.6f),0,1);
            var tilt=new Quaternionf().rotationZ(amount*(float)(Math.PI/2));
            for(int i=0;i<pose.length;i++)pose[i]=deathPose(pose[i],tilt);
            eyesPose=deathPose(eyesPose,tilt);
        }
        if (!tint.equals(appliedHiltTint)) {
            appliedHiltTint = tint;
            ItemStack stack = hiltGlow.getItem().copy(); stack.set(DataComponents.CUSTOM_MODEL_DATA, tint); hiltGlow.setItem(stack);
        }
        applyPose();
    }
    private static Pose deathPose(Pose value,Quaternionf tilt){
        return new Pose(value.model,value.yaw,new Vector3f(value.translation).rotate(tilt),
                new Quaternionf(tilt).mul(value.rotation),new Vector3f(value.scale),value.tint);
    }

    private Pose rendered(RigAnimation.Frame frame, int bone, String model) {
        Vector3f position = new Vector3f(RIG.bones[bone].modelOffset()).mul(frame.worldScale[bone])
                .rotate(frame.worldRotation[bone]).add(frame.worldPosition[bone]).mul(UNIT * enderman.getScale());
        return new Pose(model, enderman.yBodyRot, position, new Quaternionf(frame.worldRotation[bone]),
                new Vector3f(frame.worldScale[bone]).mul(enderman.getScale()), null);
    }

    private void nativePose(RigAnimation.Frame frame, boolean run, boolean melee) {
        RIG.forward(frame);
        float headYaw = Mth.wrapDegrees(enderman.yHeadRot - enderman.yBodyRot) * Mth.DEG_TO_RAD;
        float headPitch = enderman.getXRot() * Mth.DEG_TO_RAD;
        var swing = enderman.getCurrentSwing();
        boolean left = swing != null && swing.hand().asArm(enderman.getMainArm()) == net.minecraft.world.entity.HumanoidArm.LEFT;
        var vanilla = HumanoidPose.captureEnderman(headYaw, headPitch, motion.walkPosition(), motion.walkSpeed(),
                motion.age(), enderman.isCreepy(), melee ? enderman.getSwingAnimation(1) : 0, left);
        int body = BONE_INDICES[1], head = BONE_INDICES[0];
        RIG.world(frame, body, BIND.worldPosition[body], rotation(0, vanilla[1].yRot(), 0));
        RIG.world(frame, head, new Vector3f(BIND.worldPosition[head]),
                rotation(headPitch, headYaw, 0));
        Vector3f hand = null; Quaternionf handRotation = null;
        for (int limb = 0; limb < 4; limb++) {
            int index = 2 + limb * 2, upper = BONE_INDICES[index], lower = BONE_INDICES[index + 1];
            HumanoidPose.Part part = vanilla[2 + limb];
            Quaternionf direction;
            if (run && limb < 2) direction = rotation((float)Math.PI / 6, 0, (limb == 0 ? 1 : -1) * (float)Math.PI / 6);
            else direction = rotation(part.xRot(), part.yRot(), part.zRot());
            Vector3f root = new Vector3f(BIND.worldPosition[upper]);
            if (limb < 2) root.add(part.x() - (limb == 0 ? -5 : 5), 0, -part.z());
            RIG.segment(frame, upper, root, direction);
            Vector3f elbow = new Vector3f(0, -RIG.bones[upper].length(), 0).rotate(direction).add(root);
            RIG.segment(frame, lower, elbow, direction);
            if (limb == 0) {
                hand = new Vector3f(0, -RIG.bones[lower].length(), 0).rotate(direction).add(elbow);
                // Blade +Y becomes hand-forward +Z, exactly perpendicular to the arm.
                handRotation = new Quaternionf(direction).rotateX((float)Math.PI / 2);
            }
        }
        if (melee) RIG.world(frame, KATANA_BONE, hand, handRotation);
    }

    static Vector3f katanaOffset(Quaternionf rotation, float scale) {
        return new Vector3f(RIG.bones[KATANA_BONE].modelOffset()).mul(UNIT * scale).rotate(rotation);
    }

    /** Preserve the authored thin 3D geometry without a separate width/depth multiplier. */
    static Vector3f katanaScale(float entityScale) {
        return new Vector3f(KATANA_SCALE * entityScale);
    }

    private void applyPose() {
        for (int i = 0; i < parts.length; i++) applyTransform(parts[i], pose[i]);
        applyTransform(katana, pose[PARTS.length]);
        applyTransform(hiltGlow, pose[PARTS.length + 1]);
        applyTransform(eyes, eyesPose);
        eyes.setScale(new Vector3f(eyesPose.scale).mul(1.002f));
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
