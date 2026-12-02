import dev.govnoshevanie2.HumanoidPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.enderman.EndermanModel;
import net.minecraft.client.renderer.entity.state.EndermanRenderState;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;

import java.util.List;

/** Test-only exact-math comparison against the baked vanilla 26.3 Enderman model. */
public final class VanillaEndermanMathChecks {
    private static final float TOLERANCE = .001f;
    private static final String[] PART_NAMES = {"head", "body", "rightArm", "leftArm", "rightLeg", "leftLeg"};

    private VanillaEndermanMathChecks() {}

    public static List<String> verify(Minecraft client) {
        if (client == null) throw new IllegalArgumentException("Minecraft client is required");
        return verifyModel(new EndermanModel<>(client.getEntityModels().bakeLayer(ModelLayers.ENDERMAN)));
    }

    private static List<String> verifyModel(EndermanModel<EndermanRenderState> model) {
        var walkPositions = new float[]{0, .35f, 1.7f, 3.9f, 7.2f};
        var walkSpeeds = new float[]{0, .18f, .67f, 1};
        var ages = new float[]{0, 3.25f, 44.5f, 127.5f};
        var swings = new float[]{0, .12f, .43f, .81f};
        var yawDegrees = new float[]{-75, -13, 0, 44, 115};
        var pitchDegrees = new float[]{-62, -17, 0, 31, 78};
        int cases = 0;
        for (int i = 0; i < 128; i++) {
            float walk = walkPositions[i % walkPositions.length];
            float speed = walkSpeeds[(i / 3) % walkSpeeds.length];
            float age = ages[(i / 5) % ages.length];
            float swing = swings[(i / 7) % swings.length];
            float yaw = yawDegrees[(i / 2) % yawDegrees.length];
            float pitch = pitchDegrees[(i / 4) % pitchDegrees.length];
            boolean creepy = ((i / 11) & 1) != 0;
            boolean leftSwing = ((i / 13) & 1) != 0;

            var state = new EndermanRenderState();
            state.yRot = yaw;
            state.xRot = pitch;
            state.walkAnimationPos = walk;
            state.walkAnimationSpeed = speed;
            state.speedValue = 1;
            state.ageInTicks = age;
            state.ageScale = 1;
            state.mainArm = HumanoidArm.RIGHT;
            state.isCreepy = creepy;
            state.swingAnimation = swing;
            state.currentSwing = swing == 0 ? null : new LivingEntity.SwingDescription(
                    leftSwing ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND,
                    SwingAnimation.DEFAULT, 6);

            model.setupAnim(state);
            ModelPart[] nativeParts = {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
            var pose = HumanoidPose.captureEnderman((float)Math.toRadians(yaw), (float)Math.toRadians(pitch),
                    walk, speed, age, creepy, swing, leftSwing);
            for (int part = 0; part < pose.length; part++) {
                var actual = pose[part];
                var expected = nativeParts[part];
                float[] ours = {actual.x(), actual.y(), actual.z(), actual.xRot(), actual.yRot(), actual.zRot()};
                float[] vanilla = {expected.x, expected.y, expected.z,
                        expected.xRot, expected.yRot, expected.zRot};
                for (int field = 0; field < ours.length; field++) {
                    if (Math.abs(ours[field] - vanilla[field]) > TOLERANCE) {
                        throw new AssertionError("case=" + i + " part=" + PART_NAMES[part] + " field=" + field
                                + " expected=" + vanilla[field] + " actual=" + ours[field]
                                + " walk=" + walk + " speed=" + speed + " age=" + age + " swing=" + swing
                                + " creepy=" + creepy + " leftSwing=" + leftSwing);
                    }
                }
            }
            cases++;
        }
        return List.of("VanillaEndermanMathChecks PASS: " + cases + " native poses match");
    }

    /** Standalone no-window check using the exact native Enderman layer factory. */
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var model = new EndermanModel<EndermanRenderState>(EndermanModel.createBodyLayer().bakeRoot());
        System.out.println(verifyModel(model).getFirst());
    }
}
