package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.BlockWithElementHolder;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The cube uses a Polymer block model; its explicit eight-block blade is one virtual display. */
public final class CircularSawBlock extends TexturedBlock implements BlockWithElementHolder {
    public CircularSawBlock(Properties properties) { super(properties, "circular_saw"); }

    @Override public ElementHolder createElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
        return new Blade(level);
    }
    @Override public Vec3 getElementHolderOffset(ServerLevel level, BlockPos pos, BlockState state) {
        // BlockBoundAttachment already starts at Vec3.atCenterOf(pos).
        return Vec3.ZERO;
    }
    @Override public boolean tickElementHolder(ServerLevel level, BlockPos pos, BlockState state) { return false; }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel serverLevel && placer instanceof ServerPlayer player)
            CopperNetworks.setSawOwner(serverLevel, pos, player.getGameProfile());
    }
    static void powered(ServerLevel level, BlockPos pos, boolean powered) {
        if (!level.hasChunkAt(pos)) return;
        var attachment = BlockBoundAttachment.get(level, pos);
        if (attachment != null && attachment.holder() instanceof Blade blade) {
            if (powered) blade.lastPaid = level.getGameTime();
            else blade.stop();
            // Only paid machines advance their visual; idle/unconnected holders need no ticker.
            blade.tick();
        }
    }
    static final class Blade extends ElementHolder {
        private final ServerLevel level;
        private final ItemDisplayElement display = new ItemDisplayElement(new ItemStack(Content.CIRCULAR_SAW_BLADE));
        private long lastPaid = Long.MIN_VALUE;
        private float angle;
        private boolean spinning;
        Blade(ServerLevel level) {
            this.level = level;
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setScale(new Vector3f(8, 1, 8));
            display.setShadowRadius(0);
            display.setShadowStrength(0);
            display.setBrightness(new net.minecraft.util.Brightness(15, 15));
            display.setDisplaySize(0, 0);
            addElement(display);
        }
        @Override protected void onTick() {
            long now = level.getGameTime();
            if (lastPaid < now - 1) { stop(); return; }
            angle = (angle + (float)(Math.PI / 10)) % (float)(Math.PI * 2);
            if (!spinning || now % 5 == 0) {
                display.setInterpolationDuration(5);
                display.setLeftRotation(new Quaternionf().rotationY(angle + (float)(Math.PI / 2)));
                display.startInterpolation();
            }
            spinning = true;
        }
        void stop() {
            lastPaid = Long.MIN_VALUE;
            if (!spinning) return;
            spinning = false;
            display.setInterpolationDuration(0);
            display.setLeftRotation(new Quaternionf().rotationY(angle + (float)(Math.PI / 2)));
            display.startInterpolation();
        }
    }
}
