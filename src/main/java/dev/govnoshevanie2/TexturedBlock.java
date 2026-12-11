package dev.govnoshevanie2;

import eu.pb4.polymer.blocks.api.*;
import dev.govnoshevanie2.mixin.PolymerBlockResourceAccess;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.BlockHitResult;

/** Stable full-cube carriers; optional vanilla random ticks, no entities or global ticker. */
public class TexturedBlock extends Block implements PolymerTexturedBlock {
    public static final BooleanProperty REACTING = BooleanProperty.create("reacting");
    private final BlockState clientState;
    private final BlockState reactingClientState;
    private final TagKey<Block> movementHosts;
    public TexturedBlock(Properties properties, String model) {
        this(properties, model, null);
    }
    public TexturedBlock(Properties properties, String model, TagKey<Block> movementHosts) {
        this(properties, model, movementHosts, null);
    }
    public TexturedBlock(Properties properties, String model, TagKey<Block> movementHosts, String reactingModel) {
        super(properties);
        this.movementHosts = movementHosts;
        clientState = allocateModel(model);
        reactingClientState = reactingModel == null ? clientState : allocateModel(reactingModel);
        registerDefaultState(stateDefinition.any().setValue(REACTING, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(REACTING);
    }

    @Override protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
        var facing = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        var horizontal = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        if (state.hasProperty(facing)) return state.setValue(facing, rotation.rotate(state.getValue(facing)));
        if (state.hasProperty(horizontal)) return state.setValue(horizontal, rotation.rotate(state.getValue(horizontal)));
        return state;
    }

    @Override protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
        var facing = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        var horizontal = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        if (state.hasProperty(facing)) return state.rotate(mirror.getRotation(state.getValue(facing)));
        if (state.hasProperty(horizontal)) return state.rotate(mirror.getRotation(state.getValue(horizontal)));
        return state;
    }

    private static BlockState allocateModel(String model) {
        return allocateModel(PolymerBlockModel.of(Govnoshevanie2.id("block/" + model)));
    }

    protected static BlockState allocateModel(PolymerBlockModel polymerModel) {
        var creator = PolymerBlockResourceAccess.govnoshevanie2$creator();
        var available = ((PolymerBlockResourceAccess.States)(Object)creator)
                .govnoshevanie2$available().get(BlockModelType.FULL_BLOCK);
        // Honey levels 1..4 have no neighbor/redstone transitions or harvesting interaction.
        // TexturedBlockItem supplies every carrier property, overriding placement-facing prediction.
        for (var state : available) {
            if (state.is(Blocks.BEEHIVE) || state.is(Blocks.BEE_NEST))
                return creator.requestBlock(BlockModelType.FULL_BLOCK, state::equals, polymerModel);
        }
        // If the compact pool fills, keep the old prediction-safe note-family fallback.
        for (int note = 1; note <= 24; note++) {
            int value = note;
            var family = Blocks.NOTE_BLOCK.getStateDefinition().getPossibleStates().stream()
                    .filter(state -> state.getValue(NoteBlock.NOTE) == value).toList();
            if (!available.containsAll(family)) continue;
            for (var state : family) {
                if (creator.requestBlock(BlockModelType.FULL_BLOCK, state::equals, polymerModel) != state) {
                    throw new IllegalStateException("Polymer note family reservation changed for " + polymerModel);
                }
            }
            return Blocks.NOTE_BLOCK.defaultBlockState().setValue(NoteBlock.NOTE, value);
        }
        // Polymer also reserves target powers. They have no block entities or
        // placement/neighbor shape transitions; the real server block retains
        // its own redstone and projectile behavior.
        for (var state : available) {
            if (state.is(Blocks.TARGET))
                return creator.requestBlock(BlockModelType.FULL_BLOCK, state::equals, polymerModel);
        }
        throw new IllegalStateException("No stable Polymer full-block state available for " + polymerModel);
    }

    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return state.getValue(REACTING) ? reactingClientState : clientState;
    }

    @Override protected boolean hasAnalogOutputSignal(BlockState state) {
        return CopperContacts.isMechanicalConductor(state);
    }

    @Override protected void onProjectileHit(Level level, BlockState state, BlockHitResult hit,
                                              net.minecraft.world.entity.projectile.Projectile projectile) {
        // A client arrow can predict a target carrier's power change. The real
        // custom block has no target behavior; resynchronize its exact model.
        if (level instanceof ServerLevel serverLevel && getPolymerBlockState(state, null).is(Blocks.TARGET))
            serverLevel.getChunkSource().blockChanged(hit.getBlockPos());
    }

    @Override protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
        return level instanceof ServerLevel serverLevel ? CopperNetworks.comparatorOutput(serverLevel, pos) : 0;
    }

    @Override public boolean isIgnoringBlockInteractionPlaySoundExceptedEntity(BlockState state,
            ServerPlayer player, InteractionHand hand, ItemStack stack, ServerLevel level, BlockHitResult hit) {
        // Only the note fallback consumes a non-crouched client click before item prediction.
        return getPolymerBlockState(state, null).is(Blocks.NOTE_BLOCK) && !player.isSecondaryUseActive();
    }

    @Override public boolean isPolymerBlockInteraction(BlockState state, ServerPlayer player,
            InteractionHand hand, ItemStack stack, ServerLevel level, BlockHitResult hit, InteractionResult result) {
        // A native PASS already tried both hands; do not replay it at the end of the client tick.
        return result != InteractionResult.PASS;
    }

    @Override public void spawnDestroyByEntityParticles(Level level, Entity entity, BlockPos pos, BlockState state) {
        // Keep vanilla's observer exclusion: creative/instant mining already predicts this event.
        level.levelEvent(entity, LevelEvent.PARTICLES_AND_SOUND_DESTROY_BLOCK, pos, Block.getId(state));
        if (entity instanceof ServerPlayer player && !player.getAbilities().instabuild
                && PolymerBlockUtils.shouldMineServerSide(player, pos, state)) {
            var context = ((PacketContextProvider)player.connection).getPacketContext();
            var client = PolymerBlockUtils.getPolymerBlockState(state, context);
            // Slower server-controlled mining never reaches the client's destroyBlock path.
            if (client.getDestroyProgress(player, level, pos) < 1) {
                player.connection.send(new ClientboundLevelEventPacket(
                        LevelEvent.PARTICLES_AND_SOUND_DESTROY_BLOCK, pos, Block.getId(state), false));
            }
        }
    }

    @Override protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (movementHosts != null) OreMovement.randomTick(state, level, pos, random, movementHosts);
    }
}
