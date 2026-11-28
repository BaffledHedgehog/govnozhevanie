package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.BlockUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.portal.PortalShape;

import java.util.Optional;

/** The most recent successful Nether portal route for each player. */
public final class NetherPortalLinks {
    public record Endpoint(GlobalPos position, Direction.Axis axis, int width, int height) {
        private static final Codec<Endpoint> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                GlobalPos.CODEC.fieldOf("position").forGetter(Endpoint::position),
                Direction.Axis.CODEC.fieldOf("axis").forGetter(Endpoint::axis),
                Codec.INT.fieldOf("width").forGetter(Endpoint::width),
                Codec.INT.fieldOf("height").forGetter(Endpoint::height)
        ).apply(instance, Endpoint::new));
    }

    private record Route(Endpoint source, Endpoint destination) {
        private static final Codec<Route> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Endpoint.CODEC.fieldOf("source").forGetter(Route::source),
                Endpoint.CODEC.fieldOf("destination").forGetter(Route::destination)
        ).apply(instance, Route::new));
    }

    private static final AttachmentType<Route> ROUTE = AttachmentRegistry.create(
            Govnoshevanie2.id("last_nether_portal_route"), builder -> builder.persistent(Route.CODEC).copyOnDeath());

    private NetherPortalLinks() {}

    public static void initialize() {
        // Force attachment registration during mod initialization, before player data is loaded.
    }

    /** Return the previous portal endpoint only when this player is returning along the last route. */
    public static Optional<BlockPos> findReturn(Entity entity, BlockPos enteredPortal, ServerLevel requestedDestination,
            WorldBorder border) {
        if (!(entity instanceof ServerPlayer player) || !(entity.level() instanceof ServerLevel sourceLevel)) {
            return Optional.empty();
        }
        Route route = ((AttachmentTarget) player).getAttached(ROUTE);
        if (route == null) return Optional.empty();

        Endpoint current = endpointAt(sourceLevel, enteredPortal);
        if (current == null) return Optional.empty();
        Endpoint destination;
        if (current.equals(route.destination())
                && route.source().position().dimension().equals(requestedDestination.dimension())) {
            destination = route.source();
        } else if (current.equals(route.source())
                && route.destination().position().dimension().equals(requestedDestination.dimension())) {
            destination = route.destination();
        } else {
            return Optional.empty();
        }

        ServerLevel destinationLevel = sourceLevel.getServer().getLevel(destination.position().dimension());
        if (destinationLevel == null) {
            ((AttachmentTarget) player).removeAttached(ROUTE);
            return Optional.empty();
        }
        if (!border.isWithinBounds(destination.position().pos())) return Optional.empty();
        Endpoint validated = endpointAt(destinationLevel, destination.position().pos());
        if (!destination.equals(validated)) {
            ((AttachmentTarget) player).removeAttached(ROUTE);
            return Optional.empty();
        }
        BlockPos farEdge = destination.position().pos().relative(
                destination.axis() == Direction.Axis.X ? Direction.EAST : Direction.SOUTH, destination.width() - 1);
        if (!border.isWithinBounds(farEdge)) return Optional.empty();
        return Optional.of(destination.position().pos());
    }

    /** Called after vanilla has completed the dimension change. */
    public static void remember(Entity arrived, Endpoint source, Endpoint destination) {
        if (arrived instanceof ServerPlayer player)
            ((AttachmentTarget) player).setAttached(ROUTE, new Route(source, destination));
    }

    public static Endpoint endpoint(ServerLevel level, BlockUtil.FoundRectangle rectangle) {
        if (rectangle == null || rectangle.axis1Size < 2 || rectangle.axis1Size > 21
                || rectangle.axis2Size < 3 || rectangle.axis2Size > 21) return null;
        BlockState state = level.getBlockState(rectangle.minCorner);
        if (!state.is(Blocks.NETHER_PORTAL) || !state.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) return null;
        Direction.Axis axis = state.getValue(BlockStateProperties.HORIZONTAL_AXIS);
        if (axis != Direction.Axis.X && axis != Direction.Axis.Z) return null;
        if (PortalShape.findPortalShape(level, rectangle.minCorner, PortalShape::isComplete, axis).isEmpty()) return null;
        return new Endpoint(GlobalPos.of(level.dimension(), rectangle.minCorner),
                axis, rectangle.axis1Size, rectangle.axis2Size);
    }

    public static Endpoint endpointAt(ServerLevel level, BlockPos position) {
        BlockState state = level.getBlockState(position);
        if (!state.is(Blocks.NETHER_PORTAL) || !state.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) return null;
        Direction.Axis axis = state.getValue(BlockStateProperties.HORIZONTAL_AXIS);
        if (axis != Direction.Axis.X && axis != Direction.Axis.Z) return null;
        if (PortalShape.findPortalShape(level, position, PortalShape::isComplete, axis).isEmpty()) return null;
        BlockUtil.FoundRectangle rectangle = BlockUtil.getLargestRectangleAround(position, axis, 21,
                Direction.Axis.Y, 21, candidate -> level.getBlockState(candidate).equals(state));
        Endpoint endpoint = endpoint(level, rectangle);
        if (endpoint == null || !endpoint.position().pos().equals(rectangle.minCorner)) return null;
        return endpoint;
    }

    public static Endpoint sourceEndpoint(Entity entity, BlockPos position) {
        return entity.level() instanceof ServerLevel sourceLevel ? endpointAt(sourceLevel, position) : null;
    }
}
