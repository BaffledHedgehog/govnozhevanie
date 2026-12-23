package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.*;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Durable remote graph edges. Only endpoint chunks are loaded, never the space between them. */
public final class LaserExchangers {
    record Link(long first,long second,long lossFraction,long previous){
        Link(long first,long second,long lossFraction){this(first,second,lossFraction,Long.MIN_VALUE);}
        static final Codec<Link> CODEC=RecordCodecBuilder.create(i->i.group(Codec.LONG.fieldOf("first").forGetter(Link::first),Codec.LONG.fieldOf("second").forGetter(Link::second),Codec.LONG.optionalFieldOf("loss_fraction",0L).forGetter(Link::lossFraction),Codec.LONG.optionalFieldOf("previous_position",Long.MIN_VALUE).forGetter(Link::previous)).apply(i,Link::new));
    }
    private static final class Data extends SavedData {
        static final Codec<Data> CODEC=RecordCodecBuilder.create(i->i.group(Link.CODEC.listOf().optionalFieldOf("links",List.of()).forGetter(Data::links)).apply(i,Data::new));
        static final SavedDataType<Data> TYPE=new SavedDataType<>(Govnoshevanie2.id("laser_links"),()->new Data(List.of()),CODEC,DataFixTypes.LEVEL);
        final Long2LongOpenHashMap peers=new Long2LongOpenHashMap();
        final Long2LongOpenHashMap lossFraction=new Long2LongOpenHashMap();
        Data(List<Link> links){peers.defaultReturnValue(Long.MIN_VALUE);for(var link:links){peers.put(link.first,link.second);peers.put(link.second,link.first);lossFraction.put(Math.min(link.first,link.second),Math.max(0,Math.min(999_999,link.lossFraction)));}}
        List<Link> links(){var result=new ArrayList<Link>();for(var e:peers.long2LongEntrySet())if(e.getLongKey()<e.getLongValue())result.add(new Link(e.getLongKey(),e.getLongValue(),lossFraction.get(e.getLongKey())));return result;}
    }
    private static final AttachmentType<GlobalPos> PENDING=AttachmentRegistry.create(Govnoshevanie2.id("laser_pending"),b->b.persistent(GlobalPos.CODEC).copyOnDeath());
    static final AttachmentType<List<Link>> BACKUPS=AttachmentRegistry.create(
            Govnoshevanie2.id("laser_endpoint_backups"),b->b.persistent(Link.CODEC.listOf()));
    private static final TicketType TICKET=Registry.register(BuiltInRegistries.TICKET_TYPE,Govnoshevanie2.id("laser_endpoint"),new TicketType(TicketType.NO_TIMEOUT,TicketType.FORCED.flags()));
    private static final TicketType CHECK=Registry.register(BuiltInRegistries.TICKET_TYPE,Govnoshevanie2.id("laser_check"),new TicketType(100,TicketType.FLAG_LOADING));
    private static final IdentityHashMap<ServerLevel,Runtime> WORLDS=new IdentityHashMap<>();
    private static final Set<ServerPlayer> PENDING_PLAYERS=Collections.newSetFromMap(new IdentityHashMap<>());
    private static final IdentityHashMap<ServerPlayer,Object> CONNECTING=new IdentityHashMap<>();
    private record BreakCapture(ServerLevel level,long position,long partner,long tick){}
    private static final IdentityHashMap<ServerPlayer,BreakCapture> BREAK_CAPTURES=new IdentityHashMap<>();
    private LaserExchangers(){}
    private static final class Source implements AutoCloseable {
        final IdentityHashMap<ServerPlayer,WorldBeam> views=new IdentityHashMap<>();
        void update(ServerLevel level,Vec3 first,Vec3 second,boolean linked){
            var iterator=views.entrySet().iterator();while(iterator.hasNext()){var e=iterator.next();if(e.getKey().isRemoved()||!e.getKey().connection.hasClientLoaded()||e.getKey().level()!=level||!WorldBeam.inRange(e.getKey(),first,second)){e.getValue().close();iterator.remove();}}
            for(var player:level.players())if(player.connection.hasClientLoaded()&&WorldBeam.inRange(player,first,second))views.computeIfAbsent(player,p->new WorldBeam(p,linked)).update(first,second);
        }
        void forget(ServerPlayer player){var beam=views.remove(player);if(beam!=null)beam.close();}
        public void close(){views.values().forEach(WorldBeam::close);views.clear();}
    }
    private static final class Runtime implements AutoCloseable {
        final ServerLevel level;final Data data;final Long2IntOpenHashMap chunks=new Long2IntOpenHashMap();
        final Long2ObjectOpenHashMap<LongOpenHashSet> endpoints=new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<Source> beams=new Long2ObjectOpenHashMap<>();
        final IdentityHashMap<ServerPlayer,Source> pendingBeams=new IdentityHashMap<>();
        final LongOpenHashSet recoveryQueue=new LongOpenHashSet();
        int recoveryLoads;
        Runtime(ServerLevel level){this.level=level;data=level.getDataStorage().computeIfAbsent(Data.TYPE);for(long pos:data.peers.keySet())ticket(pos,true);}
        void ticket(long packed,boolean add){
            var pos=BlockPos.of(packed);long key=ChunkPos.pack(pos.getX()>>4,pos.getZ()>>4);
            if(add){if(chunks.addTo(key,1)==0)level.getChunkSource().addTicketWithRadius(TICKET,ChunkPos.unpack(key),0);endpoints.computeIfAbsent(key,k->new LongOpenHashSet()).add(packed);}
            else{var set=endpoints.get(key);if(set!=null){set.remove(packed);if(set.isEmpty())endpoints.remove(key);}if(chunks.addTo(key,-1)==1){chunks.remove(key);level.getChunkSource().removeTicketWithRadius(TICKET,ChunkPos.unpack(key),0);}}
        }
        void tick(){
            recoverBackups();
            if(level.players().isEmpty()){
                beams.values().forEach(Source::close);beams.clear();pendingBeams.values().forEach(Source::close);pendingBeams.clear();return;
            }
            if(level.getGameTime()%5==0)for(var entry:data.peers.long2LongEntrySet())if(entry.getLongKey()<entry.getLongValue())
                beams.computeIfAbsent(entry.getLongKey(),p->new Source()).update(level,Vec3.atCenterOf(BlockPos.of(entry.getLongKey())),Vec3.atCenterOf(BlockPos.of(entry.getLongValue())),true);
            var iterator=pendingBeams.entrySet().iterator();while(iterator.hasNext()){
                var entry=iterator.next();var player=entry.getKey();var pending=((AttachmentTarget)player).getAttached(PENDING);
                if(player.isRemoved()||pending==null||!pending.dimension().equals(level.dimension())||player.level()!=level){entry.getValue().close();iterator.remove();continue;}
                var chunk=level.getChunkSource().getChunkNow(pending.pos().getX()>>4,pending.pos().getZ()>>4);
                if(chunk!=null&&!PistonLinks.matches(level,pending.pos(),Content.LASER_EXCHANGER)){
                    ((AttachmentTarget)player).removeAttached(PENDING);PENDING_PLAYERS.remove(player);entry.getValue().close();iterator.remove();continue;
                }
                entry.getValue().update(level,player.getBoundingBox().getCenter(),Vec3.atCenterOf(pending.pos()),false);
            }
        }
        void recoverBackups(){
            while(recoveryLoads<2&&!recoveryQueue.isEmpty()){
                var iterator=recoveryQueue.iterator();long packed=iterator.nextLong();iterator.remove();
                if(data.peers.containsKey(packed))continue;
                var pos=BlockPos.of(packed);var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
                var link=chunk==null?null:backup(chunk,packed);
                if(link==null||!PistonLinks.matches(chunk,pos,Content.LASER_EXCHANGER))continue;
                var other=BlockPos.of(link.second());
                if(other.equals(pos)||level.isOutsideBuildHeight(other)||!level.getWorldBorder().isWithinBounds(other))continue;
                recoveryLoads++;
                level.getChunkSource().addTicketAndLoadWithRadius(CHECK,ChunkPos.containing(other),0)
                        .whenCompleteAsync((loaded,failure)->{
                    recoveryLoads--;
                    if(failure!=null||WORLDS.get(level)!=this||data.peers.containsKey(packed)
                            ||data.peers.containsKey(link.second()))return;
                    var source=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
                    var target=level.getChunkSource().getChunkNow(other.getX()>>4,other.getZ()>>4);
                    var forward=source==null?null:backup(source,packed);
                    var reverse=target==null?null:backup(target,link.second());
                    if(forward==null||reverse==null||forward.second()!=link.second()
                            ||reverse.second()!=packed&&(forward.previous()==Long.MIN_VALUE||reverse.second()!=forward.previous())
                            ||!PistonLinks.matches(source,pos,Content.LASER_EXCHANGER)
                            ||!PistonLinks.matches(target,other,Content.LASER_EXCHANGER))return;
                    connect(level,pos,other);
                    System.getLogger("govnoshevanie2").log(System.Logger.Level.INFO,
                            "Restored laser link from reciprocal chunk backups: "+level.dimension()+" "+pos+" -> "+other);
                },level.getServer());
            }
        }
        @Override public void close(){beams.values().forEach(Source::close);pendingBeams.values().forEach(Source::close);for(long chunk:chunks.keySet())level.getChunkSource().removeTicketWithRadius(TICKET,ChunkPos.unpack(chunk),0);}
    }
    public static void initialize(){
        ServerLevelEvents.LOAD.register((server,level)->WORLDS.put(level,new Runtime(level)));
        ServerLevelEvents.UNLOAD.register((server,level)->{var runtime=WORLDS.remove(level);if(runtime!=null)runtime.close();});
        ServerTickEvents.END_LEVEL_TICK.register(level->{var runtime=WORLDS.get(level);if(runtime!=null)runtime.tick();});
        ServerChunkEvents.CHUNK_LOAD.register((level,chunk,generated)->loaded(level,chunk));
        PlayerBlockBreakEvents.BEFORE.register((world,player,pos,state,blockEntity)->{
            if(!(world instanceof ServerLevel level)||!(player instanceof ServerPlayer serverPlayer)
                    ||!state.is(Content.LASER_EXCHANGER)||!serverPlayer.isShiftKeyDown()){
                if(player instanceof ServerPlayer serverPlayer)BREAK_CAPTURES.remove(serverPlayer);
                return true;
            }
            long paired=peer(level,pos.asLong());
            BREAK_CAPTURES.put(serverPlayer,new BreakCapture(level,pos.asLong(),paired,level.getGameTime()));
            return true;
        });
        PlayerBlockBreakEvents.AFTER.register((world,entity,pos,state,blockEntity)->{
            if(!(world instanceof ServerLevel level)||!(entity instanceof ServerPlayer player)
                    ||!state.is(Content.LASER_EXCHANGER))return;
            var capture=BREAK_CAPTURES.remove(player);
            long partner=capture!=null&&capture.level()==level&&capture.position()==pos.asLong()
                    &&capture.tick()==level.getGameTime()?capture.partner():Long.MIN_VALUE;
            removed(level,pos);
            if(partner==Long.MIN_VALUE)return;
            var partnerPos=BlockPos.of(partner);
            if(level.hasChunkAt(partnerPos)&&level.getBlockState(partnerPos).is(Content.LASER_EXCHANGER))
                setPending(player,GlobalPos.of(level.dimension(),partnerPos.immutable()));
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->resume(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->server.execute(()->{
            PENDING_PLAYERS.remove(handler.player);CONNECTING.remove(handler.player);BREAK_CAPTURES.remove(handler.player);
        }));
        // Respawn replaces the client's entity world even when the observer returns
        // before our five-tick beam update. Saved graph edges must remain untouched.
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player,origin,destination)->forgetViews(player));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer,player,alive)->{
            forgetViews(oldPlayer);PENDING_PLAYERS.remove(oldPlayer);CONNECTING.remove(oldPlayer);
            BREAK_CAPTURES.remove(oldPlayer);resume(player);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{for(var player:PENDING_PLAYERS)resume(player);});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{
            PENDING_PLAYERS.clear();CONNECTING.clear();BREAK_CAPTURES.clear();WORLDS.clear();
        });
    }
    static void loaded(ServerLevel level,LevelChunk chunk){
        var runtime=WORLDS.get(level);if(runtime==null)return;
        var endpoints=runtime.endpoints.get(chunk.getPos().pack());
        if(endpoints!=null)for(long packed:endpoints.toLongArray()){
            long other=runtime.data.peers.get(packed);if(other==Long.MIN_VALUE)continue;
            if(!PistonLinks.matches(chunk,BlockPos.of(packed),Content.LASER_EXCHANGER)){
                clearBackup(chunk,packed);
                if(ChunkPos.containing(BlockPos.of(other)).equals(chunk.getPos()))clearBackup(chunk,other);
                removed(level,BlockPos.of(packed));
            } else writeBackup(chunk,packed,other);
        }
        var backups=((AttachmentTarget)chunk).getAttached(BACKUPS);
        if(backups!=null)for(var link:List.copyOf(backups)){
            var pos=BlockPos.of(link.first());
            if(!ChunkPos.containing(pos).equals(chunk.getPos())||!PistonLinks.matches(chunk,pos,Content.LASER_EXCHANGER))
                clearBackup(chunk,link.first());
            else if(!runtime.data.peers.containsKey(link.first()))runtime.recoveryQueue.add(link.first());
        }
    }
    private static Link backup(LevelChunk chunk,long packed){
        var links=((AttachmentTarget)chunk).getAttached(BACKUPS);
        if(links!=null)for(var link:links)if(link.first()==packed)return link;
        return null;
    }
    private static void writeBackup(LevelChunk chunk,long packed,long other){
        writeBackup(chunk,new Link(packed,other,0));
    }
    private static void writeBackup(LevelChunk chunk,Link record){
        long packed=record.first();
        var old=backup(chunk,packed);if(record.equals(old))return;
        var links=((AttachmentTarget)chunk).getAttached(BACKUPS);
        var updated=new ArrayList<Link>(links==null?List.of():links);
        updated.removeIf(link->link.first()==packed);updated.add(record);
        ((AttachmentTarget)chunk).setAttached(BACKUPS,List.copyOf(updated));chunk.markUnsaved();
    }
    private static void clearBackup(LevelChunk chunk,long packed){
        var links=((AttachmentTarget)chunk).getAttached(BACKUPS);if(links==null)return;
        var updated=new ArrayList<>(links);if(!updated.removeIf(link->link.first()==packed))return;
        if(updated.isEmpty())((AttachmentTarget)chunk).removeAttached(BACKUPS);
        else ((AttachmentTarget)chunk).setAttached(BACKUPS,List.copyOf(updated));
        chunk.markUnsaved();
    }
    private static void backup(ServerLevel level,long packed,long other){
        var pos=BlockPos.of(packed);var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return;
        if(other==Long.MIN_VALUE)clearBackup(chunk,packed);else writeBackup(chunk,packed,other);
    }
    private static void forgetViews(ServerPlayer player){
        for(var runtime:WORLDS.values()){
            for(var source:runtime.beams.values())source.forget(player);
            var pending=runtime.pendingBeams.remove(player);if(pending!=null)pending.close();
        }
    }
    static void clearPending(ServerPlayer player){
        PENDING_PLAYERS.remove(player);CONNECTING.remove(player);
        ((AttachmentTarget)player).removeAttached(PENDING);
        for(var runtime:WORLDS.values()){
            var beam=runtime.pendingBeams.remove(player);if(beam!=null)beam.close();
        }
    }
    static void setPending(ServerPlayer player,GlobalPos target){
        clearPending(player);((AttachmentTarget)player).setAttached(PENDING,target);resume(player);
    }
    static GlobalPos pending(ServerPlayer player){return ((AttachmentTarget)player).getAttached(PENDING);}
    static int pendingBeamRuntimeCount(ServerPlayer player){
        int count=0;for(var runtime:WORLDS.values())if(runtime.pendingBeams.containsKey(player))count++;
        return count;
    }
    private static void resume(ServerPlayer player){var pending=((AttachmentTarget)player).getAttached(PENDING);if(pending!=null){PENDING_PLAYERS.add(player);var runtime=WORLDS.get(player.level());if(runtime!=null&&pending.dimension().equals(player.level().dimension()))runtime.pendingBeams.computeIfAbsent(player,p->new Source());}}
    static long peer(ServerLevel level,long packed){var runtime=WORLDS.get(level);return runtime==null?Long.MIN_VALUE:runtime.data.peers.get(packed);}
    /** Returns whole-energy loss due and persists only the fractional remainder. */
    static int accrueLoss(ServerLevel level,long first,long second){
        var runtime=WORLDS.get(level); if(runtime==null||runtime.data.peers.get(first)!=second)return 0;
        long key=Math.min(first,second); var a=BlockPos.of(first);var b=BlockPos.of(second);
        long dx=(long)a.getX()-b.getX(),dy=(long)a.getY()-b.getY(),dz=(long)a.getZ()-b.getZ();
        long step=LaserLossRules.step(dx*dx+dy*dy+dz*dz,runtime.data.lossFraction.get(key));
        runtime.data.lossFraction.put(key,step&LaserLossRules.FRACTION_MASK);runtime.data.setDirty();
        return (int)(step>>>20);
    }
    static void placed(ServerPlayer player,BlockPos position){
        var marker=(AttachmentTarget)player;var first=marker.getAttached(PENDING);var level=player.level();var runtime=WORLDS.get(level);
        if(first==null||!first.dimension().equals(level.dimension())||peer(level,first.pos().asLong())!=Long.MIN_VALUE){
            setPending(player,GlobalPos.of(level.dimension(),position.immutable()));
            player.sendSystemMessage(Component.translatable("text.govnoshevanie2.laser.first").withStyle(ChatFormatting.YELLOW));return;
        }
        if(first.pos().equals(position)||CONNECTING.containsKey(player))return;
        Object attempt=new Object();CONNECTING.put(player,attempt);
        level.getChunkSource().addTicketAndLoadWithRadius(CHECK,ChunkPos.containing(first.pos()),0).whenCompleteAsync((loaded,failure)->{
            if(CONNECTING.get(player)!=attempt)return;
            CONNECTING.remove(player);
            if(failure!=null||player.isRemoved()||!first.equals(marker.getAttached(PENDING)))return;
            if(!level.getBlockState(first.pos()).is(Content.LASER_EXCHANGER)||!level.getBlockState(position).is(Content.LASER_EXCHANGER)
                    ||runtime.data.peers.containsKey(first.pos().asLong())||runtime.data.peers.containsKey(position.asLong()))return;
            connect(level,first.pos(),position);clearPending(player);
            player.sendSystemMessage(Component.translatable("text.govnoshevanie2.laser.connected").withStyle(ChatFormatting.GREEN));
        },level.getServer());
    }
    static void connect(ServerLevel level,BlockPos first,BlockPos second){
        var runtime=WORLDS.get(level);long a=first.asLong(),b=second.asLong();
        if(a==b||runtime.data.peers.containsKey(a)||runtime.data.peers.containsKey(b))throw new IllegalArgumentException("Exchanger already linked");
        runtime.data.peers.put(a,b);runtime.data.peers.put(b,a);runtime.ticket(a,true);runtime.ticket(b,true);runtime.data.setDirty();
        backup(level,a,b);backup(level,b,a);
        System.getLogger("govnoshevanie2").log(System.Logger.Level.INFO,
                "Laser link connected: "+level.dimension()+" "+first+" -> "+second);
        var network=CopperNetworks.get(level);if(network!=null){network.remoteChanged(first);network.remoteChanged(second);}
    }
    static void moved(ServerLevel level,Map<BlockPos,BlockPos> moves){
        var runtime=WORLDS.get(level);if(runtime==null)return;
        var pairs=new ArrayList<Link>();var seen=new HashSet<Long>();
        var pendingMoves=new ArrayList<Link>();
        var pendingOrigins=new Long2LongOpenHashMap();
        for(var source:moves.keySet())if(!runtime.data.peers.containsKey(source.asLong())){
            var chunk=level.getChunkSource().getChunkNow(source.getX()>>4,source.getZ()>>4);
            var saved=chunk==null?null:backup(chunk,source.asLong());if(saved==null)continue;
            var destination=moves.get(source);var partner=BlockPos.of(saved.second());
            pendingMoves.add(new Link(destination.asLong(),moves.getOrDefault(partner,partner).asLong(),0,
                    saved.previous()==Long.MIN_VALUE?saved.first():saved.previous()));
            pendingOrigins.put(destination.asLong(),source.asLong());
        }
        for(var source:moves.keySet())if(!runtime.data.peers.containsKey(source.asLong()))backup(level,source.asLong(),Long.MIN_VALUE);
        for(var source:moves.keySet()){
            long a=source.asLong(),b=runtime.data.peers.get(a);if(b==Long.MIN_VALUE||!seen.add(Math.min(a,b)))continue;
            pairs.add(new Link(a,b,runtime.data.lossFraction.get(Math.min(a,b))));
        }
        for(var pair:pairs){
            backup(level,pair.first,Long.MIN_VALUE);backup(level,pair.second,Long.MIN_VALUE);
            runtime.data.peers.remove(pair.first);runtime.data.peers.remove(pair.second);
            runtime.data.lossFraction.remove(Math.min(pair.first,pair.second));
            runtime.ticket(pair.first,false);runtime.ticket(pair.second,false);
            var beam=runtime.beams.remove(Math.min(pair.first,pair.second));if(beam!=null)beam.close();
        }
        for(var pair:pairs){
            BlockPos oldA=BlockPos.of(pair.first),oldB=BlockPos.of(pair.second);
            BlockPos a=moves.getOrDefault(oldA,oldA),b=moves.getOrDefault(oldB,oldB);
            runtime.data.peers.put(a.asLong(),b.asLong());runtime.data.peers.put(b.asLong(),a.asLong());
            backup(level,a.asLong(),b.asLong());backup(level,b.asLong(),a.asLong());
            runtime.data.lossFraction.put(Math.min(a.asLong(),b.asLong()),pair.lossFraction);
            runtime.ticket(a.asLong(),true);runtime.ticket(b.asLong(),true);
            var network=CopperNetworks.get(level);if(network!=null){network.remoteChanged(oldA);network.remoteChanged(oldB);network.remoteChanged(a);network.remoteChanged(b);}
        }
        // All old positions must be cleared before writing any destinations in a piston train.
        for(var saved:pendingMoves){
            var pos=BlockPos.of(saved.first());var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk!=null){writeBackup(chunk,saved);runtime.recoveryQueue.add(saved.first());}
        }
        for(var saved:pendingMoves){
            var other=BlockPos.of(saved.second());var chunk=level.getChunkSource().getChunkNow(other.getX()>>4,other.getZ()>>4);
            var reverse=chunk==null?null:backup(chunk,saved.second());
            if(reverse!=null&&(reverse.second()==pendingOrigins.get(saved.first())
                    ||reverse.second()==saved.previous()||reverse.second()==saved.first())){
                writeBackup(chunk,new Link(reverse.first(),saved.first(),0,reverse.previous()));
                runtime.recoveryQueue.add(reverse.first());
            }
        }
        if(!pairs.isEmpty())runtime.data.setDirty();
        for(var player:PENDING_PLAYERS){var pending=pending(player);if(pending!=null&&pending.dimension().equals(level.dimension())){
            var destination=moves.get(pending.pos());if(destination!=null)((AttachmentTarget)player).setAttached(PENDING,GlobalPos.of(level.dimension(),destination));
        }}
    }
    static void removed(ServerLevel level,BlockPos pos){
        if(PistonLinks.reserved(level,pos))return;
        var runtime=WORLDS.get(level);if(runtime==null)return;long a=pos.asLong(),b=runtime.data.peers.remove(a);
        if(b==Long.MIN_VALUE){backup(level,a,Long.MIN_VALUE);return;}
        runtime.data.peers.remove(b);runtime.data.lossFraction.remove(Math.min(a,b));runtime.ticket(a,false);runtime.ticket(b,false);runtime.data.setDirty();
        backup(level,a,Long.MIN_VALUE);backup(level,b,Long.MIN_VALUE);
        System.getLogger("govnoshevanie2").log(System.Logger.Level.INFO,
                "Laser link removed: "+level.dimension()+" "+pos+" -> "+BlockPos.of(b));
        var beam=runtime.beams.remove(Math.min(a,b));if(beam!=null)beam.close();
        var network=CopperNetworks.get(level);if(network!=null){network.remoteChanged(pos);network.remoteChanged(BlockPos.of(b));}
    }
}
