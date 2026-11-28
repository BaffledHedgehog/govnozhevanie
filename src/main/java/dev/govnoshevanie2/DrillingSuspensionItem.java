package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Breaks tagged valuable blocks in a 5x5 column and gathers their generated drops above the click. */
public final class DrillingSuspensionItem extends eu.pb4.polymer.core.api.item.SimplePolymerItem {
    private static final TagKey<Block> TARGETS = TagKey.create(Registries.BLOCK,
            Identifier.fromNamespaceAndPath("govnoshevanie2", "drilling_suspension_targets"));

    public DrillingSuspensionItem(Properties properties) {
        super(properties, Items.GUNPOWDER, true);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel serverLevel)) return InteractionResult.PASS;

        ItemStack consumed = context.getItemInHand();
        Vec3 activation = context.getClickLocation();
        serverLevel.playSound(null, activation.x, activation.y, activation.z, Content.SUSPENSION_USE,
                net.minecraft.sounds.SoundSource.PLAYERS, 1, 1);
        serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER,
                activation.x, activation.y, activation.z, 1, 0, 0, 0, 0);
        scanAndBreak(serverLevel, serverPlayer, context.getClickedPos(), activation);
        if (!serverPlayer.getAbilities().instabuild) consumed.shrink(1);
        return InteractionResult.SUCCESS;
    }

    private static void scanAndBreak(ServerLevel level, ServerPlayer player, BlockPos clicked, Vec3 activation) {
        ItemStack heldTool = player.getInventory().getSelectedItem();
        ItemStack miningTool = new ItemStack(Items.NETHERITE_PICKAXE);
        // An ability can mine more than one pickaxe's durability in a dense column.
        miningTool.set(net.minecraft.core.component.DataComponents.UNBREAKABLE, net.minecraft.util.Unit.INSTANCE);
        player.getInventory().setSelectedItem(miningTool);
        try (MiningDrops.Scope ignored = MiningDrops.open(level,
                () -> randomDropPosition(level, activation), () -> randomDropPosition(level, Vec3.ZERO), stack -> false)) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int minY = level.getMinY();
            for (int y = minY; y <= clicked.getY(); y++) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        pos.set(clicked.getX() + dx, y, clicked.getZ() + dz);
                        if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                                || !level.hasChunkAt(pos)) continue;
                        BlockState state = level.getBlockState(pos);
                        if (!OreOrigins.isOre(state) && (!state.is(TARGETS)
                                || !state.isCollisionShapeFullBlock(level, pos))) continue;
                        var blockEntity = level.getBlockEntity(pos);
                        // This vanilla path preserves break permissions, Fabric break events and player attribution.
                        // Event/log consumers retain this position after the scan advances its cursor.
                        boolean broken = player.gameMode.destroyBlock(pos.immutable());
                        // The ability promises mining drops in creative as well. Native creative
                        // removal handles permissions, but deliberately skips its loot and XP path.
                        if (broken && player.isCreative()) Block.dropResources(state, level, pos, blockEntity, player, miningTool);
                    }
                }
            }
        } finally {
            player.getInventory().setSelectedItem(heldTool);
        }
    }

    private static Vec3 randomDropPosition(ServerLevel level, Vec3 origin) {
        var random = level.getRandom();
        double dx, dz;
        do {
            dx = random.nextDouble() * 3.0 - 1.5;
            dz = random.nextDouble() * 3.0 - 1.5;
        } while (dx * dx + dz * dz > 4.0);
        return new Vec3(origin.x + dx, origin.y + random.nextDouble() * 4.0,
                origin.z + dz);
    }
}
