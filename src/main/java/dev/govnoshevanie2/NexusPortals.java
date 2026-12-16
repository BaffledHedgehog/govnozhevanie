package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.*;

/** Twelve explicitly keyed frames, never a mixture with vanilla eyes. */
public final class NexusPortals {
    private record ChunkRef(ServerLevel level,long pos){}
    private static final ArrayDeque<ChunkRef> MIGRATION=new ArrayDeque<>();
    private static final Set<ChunkRef> QUEUED=new HashSet<>();
    private record ExitGate(ServerLevel level,AABB bounds){
        ExitGate(ServerLevel level,BlockPos center){this(level,
                new AABB(center.getX()-1,center.getY()-.1,center.getZ()-1,center.getX()+2,center.getY()+2,center.getZ()+2));}
        boolean contains(Entity entity){return entity.level()==level&&entity.getBoundingBox().intersects(bounds);}
    }
    private static final Map<UUID,ExitGate> WAITING_FOR_EXIT=new HashMap<>();
    private NexusPortals(){}
    static void initialize(){NexusGateways.initialize();NexusPortalView.initialize();ServerChunkEvents.CHUNK_LOAD.register((level,chunk,generated)->{
        NexusWorlds.portalChunkLoaded(level,chunk);
        var at=chunk.getPos();
        for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++){
            var neighbor=x==0&&z==0?chunk:level.getChunkSource().getChunkNow(at.x()+x,at.z()+z);if(neighbor==null)continue;
            boolean eyes=false;for(var section:neighbor.getSections())if(section.maybeHas(state->state.is(Content.NEXUS_PORTAL_FRAME)
                    ||state.is(Blocks.END_PORTAL_FRAME)&&state.getValue(EndPortalFrameBlock.HAS_EYE))){eyes=true;break;}
            if(eyes){var ref=new ChunkRef(level,neighbor.getPos().pack());if(QUEUED.add(ref))MIGRATION.add(ref);}
        }
    });}
    static void clear(){MIGRATION.clear();QUEUED.clear();WAITING_FOR_EXIT.clear();}
    static void tick(MinecraftServer server){
        WAITING_FOR_EXIT.entrySet().removeIf(entry->{
            if(entry.getValue().level.getServer()!=server)return false;
            var entity=entry.getValue().level.getEntity(entry.getKey());
            return entity==null?!NexusWorlds.configuring(entry.getKey()):!entry.getValue().contains(entity);
        });
        if(MIGRATION.isEmpty())return;var ref=MIGRATION.remove();QUEUED.remove(ref);
        var c=net.minecraft.world.level.ChunkPos.unpack(ref.pos);var chunk=ref.level.getChunkSource().getChunkNow(c.x(),c.z());
        if(chunk!=null)migrate(ref.level,chunk);
    }
    private static void migrate(ServerLevel level,LevelChunk chunk){
        NexusPortalFrameBlock.reconcile(level,chunk);
        var sections=chunk.getSections();var base=chunk.getPos();var pos=new BlockPos.MutableBlockPos();
        for(int s=0;s<sections.length;s++){
            var section=sections[s];if(!section.maybeHas(state->state.is(Blocks.END_PORTAL_FRAME)&&state.getValue(EndPortalFrameBlock.HAS_EYE)))continue;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                var state=section.getBlockState(x,y,z);if(!state.is(Blocks.END_PORTAL_FRAME)||!state.getValue(EndPortalFrameBlock.HAS_EYE))continue;
                pos.set(base.getMinBlockX()+x,level.getMinY()+s*16+y,base.getMinBlockZ()+z);
                boolean active=false,known=true;
                for(int dz=-4;dz<=4;dz++)for(int dx=-4;dx<=4;dx++){
                    var nearby=loadedState(level,pos.offset(dx,0,dz));if(nearby==null){known=false;continue;}
                    if(nearby.is(Blocks.END_PORTAL))active=true;
                }
                if(known&&!active)level.setBlock(pos,state.setValue(EndPortalFrameBlock.HAS_EYE,false),3);
            }
        }
        // Revisit adjacent loaded chunks when a cross-border portal's final neighbor arrives.
        // No background retries or loading of unexplored chunks.
    }
    public static boolean insert(ServerPlayer player,BlockPos pos,ItemStack held){
        var level=(ServerLevel)player.level();var state=loadedState(level,pos);if(state==null)return false;
        if(!(state.is(Blocks.END_PORTAL_FRAME)||state.is(Content.NEXUS_PORTAL_FRAME))||state.getValue(EndPortalFrameBlock.HAS_EYE))return false;
        level.setBlock(pos,Content.NEXUS_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.FACING,state.getValue(EndPortalFrameBlock.FACING)).setValue(EndPortalFrameBlock.HAS_EYE,true),3);
        if(!player.isCreative())held.shrink(1);
        level.playSound(null,pos,SoundEvents.END_PORTAL_FRAME_FILL,SoundSource.BLOCKS,1,1);
        level.gameEvent(player,net.minecraft.world.level.gameevent.GameEvent.BLOCK_CHANGE,pos);
        var inward=state.getValue(EndPortalFrameBlock.FACING);
        for(int side=-1;side<=1;side++){
            var center=pos.relative(inward,2).relative(inward.getClockWise(),side);
            if(complete(level,center)){NexusWorlds.activate(level,center);break;}
        }
        return true;
    }
    static boolean complete(ServerLevel level,BlockPos center){
        for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++){
            var pos=center.relative(direction,2).relative(direction.getClockWise(),side);
            var state=loadedState(level,pos);if(state==null)return false;
            if(!state.is(Content.NEXUS_PORTAL_FRAME)||!state.getValue(EndPortalFrameBlock.HAS_EYE)||state.getValue(EndPortalFrameBlock.FACING)!=direction.getOpposite())return false;
        }
        return true;
    }
    static boolean isOpen(ServerLevel level,BlockPos center){
        for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++){var state=loadedState(level,center.offset(x,0,z));if(state==null||!state.is(Blocks.END_PORTAL))return false;}return true;
    }
    private static net.minecraft.world.level.block.state.BlockState loadedState(ServerLevel level,BlockPos pos){
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk==null?null:chunk.getBlockState(pos);
    }
    static void open(ServerLevel level,BlockPos center){
        if(isOpen(level,center)){NexusPortalSurface.show(level,center);return;}
        var gate=new ExitGate(level,center.immutable());
        for(var entity:level.getEntities((Entity)null,gate.bounds,Entity::isAlive))WAITING_FOR_EXIT.put(entity.getUUID(),gate);
        for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++)level.setBlock(center.offset(x,0,z),Blocks.END_PORTAL.defaultBlockState(),3);
        NexusPortalSurface.show(level,center);
        level.playSound(null,center,SoundEvents.END_PORTAL_SPAWN,SoundSource.BLOCKS,1,1);
    }
    public static boolean waitingForExit(Entity entity){
        var gate=WAITING_FOR_EXIT.get(entity.getUUID());
        if(gate==null)return false;
        if(gate.contains(entity))return true;
        WAITING_FOR_EXIT.remove(entity.getUUID());return false;
    }
}
