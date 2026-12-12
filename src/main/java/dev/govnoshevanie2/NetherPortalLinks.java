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
import java.util.*;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.util.datafix.DataFixTypes;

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
    private record Warmup(Endpoint target,long tick){}
    private static final AttachmentType<Warmup> WARMUP=AttachmentRegistry.create(Govnoshevanie2.id("portal_warmup"));
    private static final TicketType WARMUP_TICKET=Registry.register(BuiltInRegistries.TICKET_TYPE,Govnoshevanie2.id("portal_warmup"),new TicketType(120,TicketType.FLAG_LOADING));
    private static final class Pairs extends SavedData {
        static final Codec<Pairs> CODEC=RecordCodecBuilder.create(i->i.group(Route.CODEC.listOf().optionalFieldOf("pairs",List.of()).forGetter(p->List.copyOf(p.routes))).apply(i,Pairs::new));
        static final SavedDataType<Pairs> TYPE=new SavedDataType<>(Govnoshevanie2.id("nether_portal_pairs"),()->new Pairs(List.of()),CODEC,DataFixTypes.LEVEL);
        final ArrayList<Route> routes=new ArrayList<>();final HashMap<Endpoint,ArrayList<Endpoint>> targets=new HashMap<>();
        Pairs(List<Route> saved){for(var route:saved)add(route);}
        void add(Route route){
            if(targets.getOrDefault(route.source,new ArrayList<>()).contains(route.destination))return;
            routes.add(route);targets.computeIfAbsent(route.source,k->new ArrayList<>()).add(route.destination);targets.computeIfAbsent(route.destination,k->new ArrayList<>()).add(route.source);setDirty();
        }
        void remove(Endpoint endpoint){
            var neighbors=targets.remove(endpoint);if(neighbors==null)return;
            for(var other:neighbors){var list=targets.get(other);list.remove(endpoint);if(list.isEmpty())targets.remove(other);}
            routes.removeIf(route->route.source.equals(endpoint)||route.destination.equals(endpoint));setDirty();
        }
    }
    private static Pairs pairs(ServerLevel level){return level.getServer().overworld().getDataStorage().computeIfAbsent(Pairs.TYPE);}

    private NetherPortalLinks() {}

    public static void initialize() {
        // Force attachment registration during mod initialization, before player data is loaded.
    }

    /** Return the previous portal endpoint only when this player is returning along the last route. */
    public static Optional<BlockPos> findReturn(Entity entity, BlockPos enteredPortal, ServerLevel requestedDestination,
            WorldBorder border) {
        if (!(entity.level() instanceof ServerLevel sourceLevel)) {
            return Optional.empty();
        }
        Endpoint current = endpointAt(sourceLevel, enteredPortal);
        if (current == null) return Optional.empty();
        if (entity instanceof ServerPlayer player) NetherRoofAccess.portalDeparture(player, current);
        Endpoint destination=preferred(entity,current,requestedDestination);
        if(destination==null)return Optional.empty();

        ServerLevel destinationLevel = sourceLevel.getServer().getLevel(destination.position().dimension());
        if (destinationLevel == null) {
            if(entity instanceof ServerPlayer player)((AttachmentTarget) player).removeAttached(ROUTE);
            return Optional.empty();
        }
        if (!border.isWithinBounds(destination.position().pos())) return Optional.empty();
        Endpoint validated = endpointAt(destinationLevel, destination.position().pos());
        if (!destination.equals(validated)) {
            if(entity instanceof ServerPlayer player)((AttachmentTarget) player).removeAttached(ROUTE);
            pairs(sourceLevel).remove(destination);
            return Optional.empty();
        }
        BlockPos farEdge = destination.position().pos().relative(
                destination.axis() == Direction.Axis.X ? Direction.EAST : Direction.SOUTH, destination.width() - 1);
        if (!border.isWithinBounds(farEdge)) return Optional.empty();
        return Optional.of(destination.position().pos());
    }
    private static Endpoint preferred(Entity entity,Endpoint current,ServerLevel destinationLevel){
        Route route=entity instanceof ServerPlayer player?((AttachmentTarget)player).getAttached(ROUTE):null;
        if(route!=null){
            if(current.equals(route.destination)&&route.source.position.dimension().equals(destinationLevel.dimension()))return route.source;
            if(current.equals(route.source)&&route.destination.position.dimension().equals(destinationLevel.dimension()))return route.destination;
        }
        var candidates=pairs((ServerLevel)entity.level()).targets.get(current);if(candidates==null)return null;
        double scale=net.minecraft.world.level.dimension.DimensionType.getTeleportationScale(entity.level().dimensionType(),destinationLevel.dimensionType());
        var expected=new net.minecraft.world.phys.Vec3(entity.getX()*scale,entity.getY(),entity.getZ()*scale);
        Endpoint best=null;double distance=Double.POSITIVE_INFINITY;
        for(var candidate:candidates)if(candidate.position.dimension().equals(destinationLevel.dimension())){
            double next=net.minecraft.world.phys.Vec3.atCenterOf(candidate.position.pos()).distanceToSqr(expected);
            if(next<distance){distance=next;best=candidate;}
        }
        return best;
    }
    /** Begin cold endpoint requests during the native portal charge, before exit construction needs blocks. */
    public static void warmup(Entity entity,BlockPos entered){
        if(!(entity instanceof ServerPlayer player))return;
        var marker=(AttachmentTarget)player;long now=player.level().getGameTime();var previous=marker.getAttached(WARMUP);
        if(previous!=null&&now-previous.tick<40)return;
        var source=endpointAt(player.level(),entered);if(source==null)return;
        var key=player.level().dimension().equals(net.minecraft.world.level.Level.NETHER)?net.minecraft.world.level.Level.OVERWORLD:net.minecraft.world.level.Level.NETHER;
        var level=player.level().getServer().getLevel(key);if(level==null)return;
        var target=preferred(player,source,level);if(target==null)return;
        marker.setAttached(WARMUP,new Warmup(target,now));var start=target.position.pos();
        var finish=start.relative(target.axis==Direction.Axis.X?Direction.EAST:Direction.SOUTH,target.width-1);
        for(int x=(Math.min(start.getX(),finish.getX())-1)>>4;x<=(Math.max(start.getX(),finish.getX())+1)>>4;x++)
            for(int z=(Math.min(start.getZ(),finish.getZ())-1)>>4;z<=(Math.max(start.getZ(),finish.getZ())+1)>>4;z++)
                level.getChunkSource().addTicketAndLoadWithRadius(WARMUP_TICKET,new ChunkPos(x,z),0);
    }

    /** Called after vanilla has completed the dimension change. */
    public static void remember(Entity arrived, Endpoint source, Endpoint destination) {
        if(arrived.level() instanceof ServerLevel level)pairs(level).add(new Route(source,destination));
        if (arrived instanceof ServerPlayer player) {
            Route previous = ((AttachmentTarget) player).getAttached(ROUTE);
            boolean legacyReturn = previous != null && previous.source.equals(destination)
                    && previous.destination.equals(source);
            ((AttachmentTarget) player).setAttached(ROUTE, new Route(source, destination));
            // This post-teleport callback runs after the level-change heuristic and
            // before the next player safety tick. The route is exact and persisted.
            NetherRoofAccess.portalArrived(player, destination, legacyReturn);
        }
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

    /** Existing per-player route evidence for migration when the portal cooldown heuristic misses. */
    static boolean knownRoofReturn(ServerPlayer player, ServerLevel origin) {
        Route route = ((AttachmentTarget) player).getAttached(ROUTE);
        if (route == null || !route.source.position().dimension().equals(net.minecraft.world.level.Level.NETHER)
                || route.source.position().pos().getY() < 128
                || !route.destination.position().dimension().equals(origin.dimension())) return false;
        Endpoint entered = endpointAt((ServerLevel) player.level(), player.blockPosition());
        return route.source.equals(entered);
    }

    /** Removes every persisted fixture route attached to this exact endpoint after a probe. */
    static void forgetEndpoint(ServerLevel level, Endpoint endpoint) {
        pairs(level).remove(endpoint);
    }

    static boolean hasPair(ServerLevel level, Endpoint endpoint) {
        return pairs(level).targets.containsKey(endpoint);
    }
}
