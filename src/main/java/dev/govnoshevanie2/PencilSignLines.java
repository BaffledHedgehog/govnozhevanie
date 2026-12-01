package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.PlainSignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Server-side line picking based on the transforms used by vanilla sign renderers. */
final class PencilSignLines {
    private static final double GEOMETRY_EPSILON = 1.0E-5;
    private static final double HORIZONTAL_PICK_MARGIN = 0.025;

    private PencilSignLines() {}

    static InteractionResult color(ServerPlayer player, BlockHitResult hit, int rgb) {
        BlockPos pos = hit.getBlockPos();
        if (!(player.level().getBlockEntity(pos) instanceof SignBlockEntity sign)) return InteractionResult.PASS;
        BlockState state = sign.getBlockState();
        BlockPos blockPos = sign.getBlockPos();
        boolean hanging = state.getBlock() instanceof CeilingHangingSignBlock
                || state.getBlock() instanceof WallHangingSignBlock;
        boolean wall = state.getBlock() instanceof WallSignBlock || state.getBlock() instanceof WallHangingSignBlock;
        if (!(state.getBlock() instanceof PlainSignBlock)
                && !(state.getBlock() instanceof CeilingHangingSignBlock)
                && !(state.getBlock() instanceof WallHangingSignBlock)) return InteractionResult.PASS;

        float degrees;
        if (state.getBlock() instanceof WallSignBlock) {
            degrees = state.getValue(WallSignBlock.FACING).toYRot();
        } else if (state.getBlock() instanceof WallHangingSignBlock) {
            degrees = state.getValue(WallHangingSignBlock.FACING).toYRot();
        } else if (hanging) {
            degrees = RotationSegment.convertToDegrees(state.getValue(CeilingHangingSignBlock.ROTATION));
        } else {
            degrees = RotationSegment.convertToDegrees(state.getValue(StandingSignBlock.ROTATION));
        }

        double scale = hanging ? 0.0140625 : 0.010416667;
        double lineHeight = sign.getTextLineHeight();
        double width = sign.getMaxTextLineWidth() * scale;
        Vec3 hitPoint = hit.getLocation();
        double bestDistance = Double.POSITIVE_INFINITY;
        int selectedLine = -1;
        SignTextSlot selectedSide = null;

        for (boolean front : new boolean[]{true, false}) {
            double angle = Math.toRadians(-degrees + (front ? 0.0 : 180.0));
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            Vec3 right = new Vec3(cos, 0.0, -sin);
            Vec3 normal = new Vec3(sin, 0.0, cos);
            double wallY = hanging ? 0.0 : (wall ? -0.3125 : 0.0);
            double wallZ = hanging || wall ? -0.3125 : 0.0;
            if (!hanging && wall) wallZ = -0.4375;
            double textY = hanging ? -0.32 : 0.33333334;
            double textZ = hanging ? 0.073 : 0.046666667;
            double wallAngle = Math.toRadians(-degrees);
            double wallSin = Math.sin(wallAngle);
            double wallCos = Math.cos(wallAngle);
            double textSin = sin;
            double textCos = cos;
            Vec3 plane = new Vec3(blockPos.getX() + 0.5 + wallZ * wallSin + textZ * textSin,
                    blockPos.getY() + (hanging ? 0.9375 : 0.5) + wallY + textY,
                    blockPos.getZ() + 0.5 + wallZ * wallCos + textZ * textCos);
            int line = pickLine(hitPoint, plane, normal, right, scale, lineHeight, width);
            double distance = Math.abs(hitPoint.subtract(plane).dot(normal));
            if (line >= 0 && distance < bestDistance) {
                bestDistance = distance;
                selectedLine = line;
                selectedSide = front ? SignTextSlot.FRONT : SignTextSlot.BACK;
            }
        }
        // A pencil click on a sign must never fall through to the sign editor.
        if (selectedLine < 0) return InteractionResult.SUCCESS;

        SignText text = sign.getText(selectedSide);
        List<Component> messages = new ArrayList<>(text.getMessages(false));
        List<Component> filteredMessages = new ArrayList<>(text.getMessages(true));
        int color = rgb & 0xFFFFFF;
        messages.set(selectedLine, PencilItem.tint(messages.get(selectedLine), color));
        filteredMessages.set(selectedLine, PencilItem.tint(filteredMessages.get(selectedLine), color));
        SignText updated = new SignText(List.copyOf(messages), List.copyOf(filteredMessages),
                text.getColor(), text.hasGlowingText());
        if (updated.equals(text)) return InteractionResult.SUCCESS;
        sign.setText(updated, selectedSide);
        return InteractionResult.SUCCESS;
    }

    static int pickLine(Vec3 hitPoint, Vec3 plane, Vec3 normal, Vec3 right,
                        double scale, double lineHeight, double width) {
        Vec3 point = hitPoint.subtract(plane);
        if (Math.abs(point.dot(normal)) > 0.12
                || Math.abs(point.dot(right)) > width * 0.5 + HORIZONTAL_PICK_MARGIN) return -1;
        // AbstractSignRenderer submits rows at i*h - 2*h. Undo its negative vertical
        // scale and partition the actual [top, top+h) glyph band; adjacent rows never overlap.
        double fontY = -point.y / scale;
        if (fontY < -2.0 * lineHeight - GEOMETRY_EPSILON
                || fontY >= 2.0 * lineHeight - GEOMETRY_EPSILON) return -1;
        int line = (int) Math.floor((fontY + 2.0 * lineHeight) / lineHeight);
        return line >= 0 && line < SignText.LINES ? line : -1;
    }
}
