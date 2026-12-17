package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.function.BiConsumer;

/** Native entity checks for extra-jump and projectile-physics mixins. */
public final class ArtifactMobilityChecks {
    private ArtifactMobilityChecks() {}

    public static void check(ServerPlayer player, BiConsumer<Boolean,String> require) {
        var oldMain = player.getMainHandItem();
        boolean oldGround = player.onGround();
        Vec3 oldVelocity = player.getDeltaMovement();
        ItemStack artifact = artifact();
        try {
            ArtifactPassives.refresh(player, List.of(artifact), true);
            player.setOnGround(false);
            player.setDeltaMovement(0, 0, 0);
            ArtifactMobility.input(player, true, false);
            require.accept(player.getDeltaMovement().y >= 0.4199,
                    "vanilla jump press edge grants an airborne extra jump");
            player.setDeltaMovement(0, 0, 0);
            ArtifactMobility.input(player, true, true);
            require.accept(player.getDeltaMovement().y == 0,
                    "holding jump does not repeat the extra-jump impulse");

            var arrow = new TestArrow(player);
            double gravityWithBonus = arrow.getGravity();
            ArtifactPassives.refresh(player, List.of(), false);
            double nativeGravity = arrow.getGravity();
            ArtifactPassives.refresh(player, List.of(artifact), true);
            double gravityWithBonusAgain = arrow.getGravity();
            require.accept(nativeGravity > 0 && gravityWithBonus < nativeGravity
                            && Math.abs(gravityWithBonus - gravityWithBonusAgain) < 1.0e-8,
                    "native projectile gravity getter applies and removes artifact reduction");

            float dragWithBonus = arrow.drag();
            ArtifactPassives.refresh(player, List.of(), false);
            float nativeDrag = arrow.drag();
            require.accept(dragWithBonus > nativeDrag,
                    "native projectile air-drag getter reduces velocity loss");
            arrow.discard();
            var bounce=artifact();
            CustomData.update(DataComponents.CUSTOM_DATA,bounce,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putString("stat_0","projectile_ricochets");tag.putDouble("base_0",1);tag.putBoolean("relative_0",false);root.put("gv2_passive_artifact",tag);});
            ArtifactPassives.refresh(player,List.of(bounce),true);
            var bouncing=new TestArrow(player);bouncing.setDeltaMovement(1,0,0);
            bouncing.bounce(new net.minecraft.world.phys.BlockHitResult(bouncing.position(),net.minecraft.core.Direction.WEST,player.blockPosition(),false));
            require.accept(bouncing.getDeltaMovement().x<0&&!bouncing.embedded()&&bouncing.isAlive(),"native arrow block-hit ricochet skips embedding and reverses motion");
            bouncing.discard();
        } finally {
            player.setItemSlot(EquipmentSlot.MAINHAND, oldMain);
            player.setOnGround(oldGround);
            player.setDeltaMovement(oldVelocity);
            ArtifactPassives.refresh(player, List.of(), false);
            ArtifactMobility.tick(player);
        }
    }

    private static ItemStack artifact() {
        ItemStack stack = ArtifactItems.create(4, 2381);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            var tag = root.getCompoundOrEmpty("gv2_passive_artifact").copy();
            tag.putInt("substats", 4);tag.putInt("balance_version",2);
            String[] ids = {"extra_jumps", "projectile_gravity_reduction", "projectile_drag_reduction", "max_health", "protection"};
            double[] values = {1, 1, 1, 0, 0};
            for (int i = 0; i < ids.length; i++) {
                tag.putString("stat_" + i, ids[i]); tag.putDouble("base_" + i, values[i]);
                tag.putBoolean("relative_" + i, false);
            }
            root.put("gv2_passive_artifact", tag);
        });
        ArtifactItems.refresh(stack);
        return stack;
    }

    private static final class TestArrow extends Arrow {
        TestArrow(ServerPlayer owner) { super(owner.level(), owner, new ItemStack(Items.ARROW), new ItemStack(Items.BOW)); }
        float drag() { return getAirDrag(); }
        void bounce(net.minecraft.world.phys.BlockHitResult hit) { super.hitTargetOrDeflectSelf(hit); }
        boolean embedded() { return super.isInGround(); }
    }
}
