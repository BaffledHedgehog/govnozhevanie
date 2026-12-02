package dev.govnoshevanie2;

/** Frozen native avatar joints, in ModelPart coordinates (pixels, radians). No client classes. */
public final class HumanoidPose {
    public static final int HEAD = 0, BODY = 1, RIGHT_ARM = 2, LEFT_ARM = 3, RIGHT_LEG = 4, LEFT_LEG = 5;
    public record Part(float x, float y, float z, float xRot, float yRot, float zRot) {}
    private HumanoidPose() {}

    public static Part[] capture(float headYaw, float headPitch, float walk, float speed, float age,
                                 float swing, boolean leftSwing, boolean crouching, boolean passenger) {
        float rightArmX = cos(walk * .6662f + (float)Math.PI) * speed;
        float leftArmX = cos(walk * .6662f) * speed;
        float rightLegX = cos(walk * .6662f) * 1.4f * speed;
        float leftLegX = cos(walk * .6662f + (float)Math.PI) * 1.4f * speed;
        float rightArmY = 0, leftArmY = 0, rightArmZ = 0, leftArmZ = 0;
        float rightLegY = .005f, leftLegY = -.005f, rightLegZ = .005f, leftLegZ = -.005f;
        float rightArmPosX = -5, leftArmPosX = 5, rightArmPosZ = 0, leftArmPosZ = 0;
        float bodyY = 0;
        if (passenger) {
            rightArmX -= .62831855f;
            leftArmX -= .62831855f;
            rightLegX = leftLegX = -1.4137167f;
            rightLegY = .31415927f; leftLegY = -.31415927f;
            rightLegZ = .07853982f; leftLegZ = -.07853982f;
        }
        if (swing > 0) {
            bodyY = sin((float)Math.sqrt(swing) * (float)(Math.PI * 2)) * .2f * (leftSwing ? -1 : 1);
            rightArmPosZ = sin(bodyY) * 5;
            leftArmPosZ = -rightArmPosZ;
            rightArmPosX = -cos(bodyY) * 5;
            leftArmPosX = -rightArmPosX;
            rightArmY += bodyY;
            leftArmY += bodyY;
            leftArmX += bodyY;
            float eased = 1 - swing;
            eased = 1 - eased * eased * eased * eased;
            float bend = sin(eased * (float)Math.PI) * 1.2f
                    + sin(swing * (float)Math.PI) * -(headPitch - .7f) * .75f;
            float roll = sin(swing * (float)Math.PI) * -.4f;
            if (leftSwing) { leftArmX -= bend; leftArmY += bodyY * 2; leftArmZ += roll; }
            else { rightArmX -= bend; rightArmY += bodyY * 2; rightArmZ += roll; }
        }
        float headPosY = 0, bodyPosY = 0, armPosY = 2, legPosY = 12, legPosZ = 0;
        if (crouching) {
            rightArmX += .4f; leftArmX += .4f;
            headPosY = 4.2f; bodyPosY = 3.2f; armPosY = 5.2f;
            legPosZ = 4;
        }
        float bobX = sin(age * .067f) * .05f, bobZ = cos(age * .09f) * .05f + .05f;
        rightArmX += bobX; leftArmX -= bobX;
        rightArmZ += bobZ; leftArmZ -= bobZ;
        return new Part[]{
                new Part(0, headPosY, 0, headPitch, headYaw, 0),
                new Part(0, bodyPosY, 0, crouching ? .5f : 0, bodyY, 0),
                new Part(rightArmPosX, armPosY, rightArmPosZ, rightArmX, rightArmY, rightArmZ),
                new Part(leftArmPosX, armPosY, leftArmPosZ, leftArmX, leftArmY, leftArmZ),
                new Part(-1.9f, legPosY, legPosZ, rightLegX, rightLegY, rightLegZ),
                new Part(1.9f, legPosY, legPosZ, leftLegX, leftLegY, leftLegZ)};
    }

    /** Captures the native 26.3 Enderman walk pose, including its creeping head offset. */
    public static Part[] captureEnderman(float headYaw, float headPitch, float walk, float speed,
                                         float age, boolean creepy) {
        return captureEnderman(headYaw, headPitch, walk, speed, age, creepy, 0, false);
    }

    /** Also applies the native default attack swing when one is active. */
    public static Part[] captureEnderman(float headYaw, float headPitch, float walk, float speed,
                                         float age, boolean creepy, float swing, boolean leftSwing) {
        float rightArmX = cos(walk * .6662f + (float)Math.PI) * speed;
        float leftArmX = cos(walk * .6662f) * speed;
        float rightLegX = cos(walk * .6662f) * 1.4f * speed;
        float leftLegX = cos(walk * .6662f + (float)Math.PI) * 1.4f * speed;
        float rightArmY = 0, leftArmY = 0, rightArmZ = 0, leftArmZ = 0;
        float rightArmPosX = -5, leftArmPosX = 5, rightArmPosZ = 0, leftArmPosZ = 0;
        float bodyY = 0;
        if (swing > 0) {
            bodyY = sin((float)Math.sqrt(swing) * (float)(Math.PI * 2)) * .2f * (leftSwing ? -1 : 1);
            rightArmPosZ = sin(bodyY) * 5;
            leftArmPosZ = -rightArmPosZ;
            rightArmPosX = -cos(bodyY) * 5;
            leftArmPosX = -rightArmPosX;
            rightArmY += bodyY;
            leftArmY += bodyY;
            leftArmX += bodyY;
            float eased = 1 - swing;
            eased = 1 - eased * eased * eased * eased;
            float bend = sin(eased * (float)Math.PI) * 1.2f
                    + sin(swing * (float)Math.PI) * -(headPitch - .7f) * .75f;
            float roll = sin(swing * (float)Math.PI) * -.4f;
            if (leftSwing) { leftArmX -= bend; leftArmY += bodyY * 2; leftArmZ += roll; }
            else { rightArmX -= bend; rightArmY += bodyY * 2; rightArmZ += roll; }
        }
        float armBobX = sin(age * .067f) * .05f;
        float armBobZ = cos(age * .09f) * .05f + .05f;
        rightArmX += armBobX;
        leftArmX -= armBobX;
        float headY = creepy ? -18 : -13;
        return new Part[]{
                new Part(0, headY, 0, headPitch, headYaw, 0),
                new Part(0, -14, 0, 0, bodyY, 0),
                new Part(rightArmPosX, -12, rightArmPosZ, endermanLimbX(rightArmX * .5f), rightArmY, rightArmZ + armBobZ),
                new Part(leftArmPosX, -12, leftArmPosZ, endermanLimbX(leftArmX * .5f), leftArmY, leftArmZ - armBobZ),
                new Part(-2, -5, 0, endermanLimbX(rightLegX * .5f), .005f, .005f),
                new Part(2, -5, 0, endermanLimbX(leftLegX * .5f), -.005f, -.005f)};
    }

    private static float endermanLimbX(float rotation) { return Math.max(-.4f, Math.min(.4f, rotation)); }

    private static float sin(float value) { return (float)Math.sin(value); }
    private static float cos(float value) { return (float)Math.cos(value); }
}
