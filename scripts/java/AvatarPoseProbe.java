import dev.govnoshevanie2.HumanoidPose;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Internal reference check against Minecraft's actual client avatar model, without starting a client. */
public final class AvatarPoseProbe {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var model = new PlayerModel(PlayerModel.createMesh(CubeDeformation.NONE, false).getRoot().bake(64, 64), false);
        int count = 0;
        for (boolean crouch : new boolean[]{false, true}) for (boolean passenger : new boolean[]{false, true})
        for (boolean left : new boolean[]{false, true}) for (float swing : new float[]{0, .2f, .55f, .95f})
        for (float walk : new float[]{0, .7f, 2.5f, 5.1f}) {
            var state = new AvatarRenderState();
            state.mainArm = left ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
            state.speedValue = 1;
            state.yRot = 31;
            state.xRot = -17;
            state.walkAnimationPos = walk;
            state.walkAnimationSpeed = .73f;
            state.ageInTicks = 127.5f;
            state.swingAnimation = swing;
            state.currentSwing = swing == 0 ? null : new LivingEntity.SwingDescription(
                    InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, 6);
            state.isCrouching = crouch;
            state.isPassenger = passenger;
            model.setupAnim(state);
            var expected = new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
            var actual = HumanoidPose.capture((float)Math.toRadians(state.yRot), (float)Math.toRadians(state.xRot),
                    walk, state.walkAnimationSpeed, state.ageInTicks, swing, left, crouch, passenger);
            for (int i = 0; i < actual.length; i++) {
                var a = actual[i]; var e = expected[i];
                float[] ours = {a.x(), a.y(), a.z(), a.xRot(), a.yRot(), a.zRot()};
                float[] nativePose = {e.x, e.y, e.z, e.xRot, e.yRot, e.zRot};
                // Native Mth uses a sine lookup table; allow less than 1/1000 model pixel.
                for (int field = 0; field < ours.length; field++) if (Math.abs(ours[field] - nativePose[field]) > .001f)
                    throw new AssertionError("case=" + count + " part=" + i + " field=" + field + ": "
                            + ours[field] + " != native " + nativePose[field]);
                float scale = .46875f, yaw = .73f;
                var nativeMatrix = new Matrix4f().rotateY((float)Math.PI - yaw).scale(-scale, -scale, scale)
                        .translate(0, -1.501f, 0).translate(e.x / 16, e.y / 16, e.z / 16)
                        .rotateZYX(e.zRot, e.yRot, e.xRot);
                var echoMatrix = new Matrix4f().rotateY(-yaw).translate(a.x() / 16 * scale,
                        (1.501f - a.y() / 16) * scale, -a.z() / 16 * scale)
                        .rotateZYX(-a.zRot(), -a.yRot(), a.xRot()).scale(scale).rotateY((float)Math.PI);
                var local = new Vector3f(.17f, .23f, -.12f);
                var expectedPoint = nativeMatrix.transformPosition(new Vector3f(-local.x, -local.y, local.z));
                var actualPoint = echoMatrix.transformPosition(new Vector3f(local));
                if (expectedPoint.distance(actualPoint) > .0001f || echoMatrix.determinant3x3() <= 0)
                    throw new AssertionError("Echo bone basis/culling differs from native avatar: " + i);
            }
            count++;
        }
        System.out.println("AvatarPoseProbe PASS: " + count + " poses match native client bones");
    }
}
