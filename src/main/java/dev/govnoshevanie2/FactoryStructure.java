package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.BlockDisplayElement;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.*;

/** Structure-local change index; never scans the world or loads chunks to display construction guides. */
public final class FactoryStructure implements AutoCloseable {
    public static final net.minecraft.resources.Identifier TEMPLATE = Govnoshevanie2.id("microprocessor_factory");
    private static final IdentityHashMap<ServerLevel, Index> WORLDS = new IdentityHashMap<>();
    private static int revision;
    private static final class Index {
        final Long2ObjectOpenHashMap<Set<FactoryStructure>> blocks = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<Set<FactoryStructure>> chunks = new Long2ObjectOpenHashMap<>();
    }
    private record Cell(BlockPos pos,BlockState state) {}
    private final ServerLevel level;
    private final SteelFurnaceBlockEntity owner;
    private final List<Cell> cells = new ArrayList<>();
    private final Long2ObjectOpenHashMap<BlockDisplayElement> ghosts = new Long2ObjectOpenHashMap<>();
    private ElementHolder holder;
    private boolean dirty=true,complete,initialized,closed;
    private int version=-1;
    private long checked=Long.MIN_VALUE;
    FactoryStructure(ServerLevel level,SteelFurnaceBlockEntity owner){this.level=level;this.owner=owner;}
    static void initialize(){
        ServerChunkEvents.CHUNK_LOAD.register((world,chunk,generated)->chunkChanged(world,chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((world,chunk)->chunkChanged(world,chunk));
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server,resources,success)->{if(success)revision++;});
        ServerLevelEvents.UNLOAD.register((server,world)->{var index=WORLDS.remove(world);if(index!=null){var all=new HashSet<FactoryStructure>();index.chunks.values().forEach(all::addAll);all.forEach(FactoryStructure::close);}});
    }
    private static void chunkChanged(ServerLevel world,LevelChunk chunk){var index=WORLDS.get(world);if(index==null)return;var entries=index.chunks.get(chunk.getPos().pack());if(entries!=null)entries.forEach(FactoryStructure::invalidate);}
    public static void changed(LevelChunk chunk,BlockPos pos,BlockState old,BlockState state){
        if(old==null || old==state || !(chunk.getLevel() instanceof ServerLevel world))return;
        var index=WORLDS.get(world);if(index==null)return;var entries=index.blocks.get(pos.asLong());if(entries!=null)entries.forEach(FactoryStructure::invalidate);
    }
    void invalidate(){dirty=true;}
    boolean complete(){tick();return complete;}
    void tick(){
        if(closed)return;
        if(version!=revision){unindex();clearGhosts();load();version=revision;dirty=true;}
        if(!dirty || checked==level.getGameTime())return;
        checked=level.getGameTime();dirty=false;
        boolean valid=!cells.isEmpty();
        for(var cell:cells){
            boolean loaded=level.hasChunkAt(cell.pos());
            var actual=loaded?level.getBlockState(cell.pos()):null;
            boolean match=actual!=null && matches(actual,cell.state());
            valid&=match;
            boolean show=actual!=null && actual.isAir();
            var ghost=ghosts.get(cell.pos().asLong());
            if(show && ghost==null){
                if(holder==null){holder=new ElementHolder();ChunkAttachment.of(holder,level,Vec3.atLowerCornerOf(owner.getBlockPos()));}
                ghost=new BlockDisplayElement(cell.state());
                ghost.setScale(new Vector3f(.49f));ghost.setOffset(Vec3.atLowerCornerOf(cell.pos().subtract(owner.getBlockPos())).add(.255,.255,.255));
                ghost.setShadowRadius(0);ghost.setShadowStrength(0);ghost.setViewRange(.75f);
                holder.addElement(ghost);ghosts.put(cell.pos().asLong(),ghost);
            }else if(!show && ghost!=null){holder.removeElement(ghost);ghosts.remove(cell.pos().asLong());}
        }
        if(valid){
            clearGhosts();
            if(!complete && initialized){
                var pos=owner.getBlockPos();
                level.playSound(null,pos,SoundEvents.PLAYER_LEVELUP,SoundSource.BLOCKS,1,1);
                level.gameEvent(null,net.minecraft.world.level.gameevent.GameEvent.BLOCK_ACTIVATE,pos);
                int minX=pos.getX(),minY=pos.getY(),minZ=pos.getZ(),maxX=minX,maxY=minY,maxZ=minZ;
                for(var cell:cells){var p=cell.pos();minX=Math.min(minX,p.getX());minY=Math.min(minY,p.getY());minZ=Math.min(minZ,p.getZ());maxX=Math.max(maxX,p.getX());maxY=Math.max(maxY,p.getY());maxZ=Math.max(maxZ,p.getZ());}
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER,(minX+maxX+1)/2d,(minY+maxY+1)/2d,(minZ+maxZ+1)/2d,500,(maxX-minX+3)/2d,(maxY-minY+3)/2d,(maxZ-minZ+3)/2d,0);
            }
        }
        complete=valid;initialized=true;owner.structureComplete(valid);
        if(holder!=null)holder.tick();
    }
    private static boolean matches(BlockState actual,BlockState expected){
        if(actual.getBlock()!=expected.getBlock())return false;
        if(actual.is(Content.MICROPROCESSOR_FACTORY))return actual.getValue(BlockStateProperties.HORIZONTAL_FACING)==expected.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return actual==expected;
    }
    private void load(){
        try { loadTemplate(); }
        catch (RuntimeException error) {
            unindex(); cells.clear(); complete=false;
            org.slf4j.LoggerFactory.getLogger(FactoryStructure.class).warn("Invalid microprocessor factory template; production disabled",error);
        }
    }
    private void loadTemplate(){
        cells.clear();complete=owner.structureWasComplete;initialized=true;
        var template=level.getServer().getStructureTemplateManager().get(TEMPLATE).orElse(null);
        if(template==null)return; // The user's actual ASML structure has not been supplied yet.
        var data=template.save(new CompoundTag());
        var palette=data.getListOrEmpty("palette");var blocks=data.getListOrEmpty("blocks");
        if(palette.isEmpty() || blocks.size()>16_384)throw new IllegalArgumentException("Invalid microprocessor factory size/palette");
        var states=new ArrayList<BlockState>();
        for(int i=0;i<palette.size();i++)states.add(NbtUtils.readBlockState(level.holderLookup(net.minecraft.core.registries.Registries.BLOCK),palette.getCompoundOrEmpty(i)));
        BlockPos anchor=null;Direction sourceFacing=Direction.NORTH;
        for(int i=0;i<blocks.size();i++){var block=blocks.getCompoundOrEmpty(i);var state=states.get(block.getIntOr("state",-1));if(state.is(Content.MICROPROCESSOR_FACTORY)){if(anchor!=null)throw new IllegalArgumentException("Factory template needs exactly one controller");anchor=pos(block);sourceFacing=state.getValue(BlockStateProperties.HORIZONTAL_FACING);}}
        if(anchor==null)throw new IllegalArgumentException("Factory template lacks its controller");
        Direction target=owner.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        int turns=Math.floorMod(target.get2DDataValue()-sourceFacing.get2DDataValue(),4);
        Rotation rotation=Rotation.values()[turns];
        var index=WORLDS.computeIfAbsent(level,ignored->new Index());
        for(int i=0;i<blocks.size();i++){
            var block=blocks.getCompoundOrEmpty(i);var state=states.get(block.getIntOr("state",-1));
            if(state.isAir() || state.is(Blocks.STRUCTURE_VOID))continue;
            var offset=pos(block).subtract(anchor).rotate(rotation);
            var at=owner.getBlockPos().offset(offset);
            cells.add(new Cell(at,state.rotate(rotation)));
            index.blocks.computeIfAbsent(at.asLong(),ignored->new HashSet<>()).add(this);
            index.chunks.computeIfAbsent(ChunkPos.pack(at.getX()>>4,at.getZ()>>4),ignored->new HashSet<>()).add(this);
        }
    }
    private static BlockPos pos(CompoundTag tag){var p=tag.getListOrEmpty("pos");return new BlockPos(p.getIntOr(0,0),p.getIntOr(1,0),p.getIntOr(2,0));}
    private void unindex(){var index=WORLDS.get(level);if(index==null)return;for(var cell:cells){remove(index.blocks,cell.pos().asLong());remove(index.chunks,ChunkPos.pack(cell.pos().getX()>>4,cell.pos().getZ()>>4));}if(index.blocks.isEmpty())WORLDS.remove(level);}
    private void remove(Long2ObjectOpenHashMap<Set<FactoryStructure>> map,long key){var set=map.get(key);if(set!=null){set.remove(this);if(set.isEmpty())map.remove(key);}}
    private void clearGhosts(){ghosts.clear();if(holder!=null){holder.destroy();holder=null;}}
    @Override public void close(){if(closed)return;closed=true;unindex();clearGhosts();cells.clear();}
}
