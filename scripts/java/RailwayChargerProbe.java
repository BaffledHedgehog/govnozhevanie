package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.DetectorRailBlock;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import java.nio.file.*;
import java.util.*;

/** Native rail behavior plus a two-process saved, unloaded 5000-rail topology fixture. */
public final class RailwayChargerProbe implements ModInitializer {
    private static final int START=1024, END=6024, Z=1024, Y=300;
    private static final int GAP_START=4000, GAP_END=4015, GAP_CHUNK=GAP_START>>4;
    private static final BlockPos SOURCE=new BlockPos(START,Y,Z), FAR=new BlockPos(END,Y,Z);
    private final String run=System.getProperty("gv2.railwayPhase","prepare");
    private final Path report=Path.of(System.getProperty("gv2.edgeReport"));
    private final List<String> checks=new ArrayList<>();
    private final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    private final Map<Long,Boolean> forced=new LinkedHashMap<>();
    private ServerLevel level;
    private int stage,age,total;
    private boolean done,keepLong;
    private Map<String,Object> diagnostic=Map.of();
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();
            if(run.equals("prepare"))for(int x=-1;x<=4;x++)force(x,0);
            else force(END>>4,Z>>4);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||level==null)return;try{
            if(++total>800)throw new AssertionError("railway timeout stage="+stage+" age="+age);
            if(run.equals("prepare"))prepare();else verifyRestart();
        }catch(Throwable failure){failure.printStackTrace();finish(failure);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    private void force(int x,int z){long key=ChunkPos.pack(x,z);forced.putIfAbsent(key,level.getForceLoadedChunks().contains(key));level.setChunkForced(x,z,true);level.getChunk(x,z);}
    private void put(BlockPos pos,BlockState state){saved.putIfAbsent(pos.immutable(),level.getBlockState(pos));level.setBlock(pos,state,2);}
    private void rail(BlockPos pos,RailShape shape){put(pos.below(),Blocks.STONE.defaultBlockState());put(pos,Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE,shape));}
    private static BlockPos shortRail(int x){return new BlockPos(x,Y,8);}
    private void next(){stage++;age=0;}
    private void prepare() throws Exception {
        if(stage==0){
            checkMigration();
            require(level.getServer().getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE,Govnoshevanie2.id("railway_charger"))).isPresent(),"native railway charger recipe loads");
            if(Boolean.getBoolean("gv2.railwayGeometryTest")){
                for(int x=2;x<=5;x++)force(x,2);
                for(int i=0;i<64;i++)put(new BlockPos(95-i,249+i,40),Blocks.STONE.defaultBlockState());
                // Place top-down like a player building a long downhill railway.
                // Native onPlace recursively turns requested flat rails into slopes.
                for(int i=63;i>=0;i--)put(new BlockPos(95-i,250+i,40),Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE,RailShape.EAST_WEST));
                put(new BlockPos(80,265,41),Content.RAILWAY_CHARGER.defaultBlockState());next();return;
            }
            for(int x=0;x<64;x++)rail(shortRail(x),RailShape.EAST_WEST);
            rail(new BlockPos(10,Y,9),RailShape.EAST_WEST);
            put(Boolean.getBoolean("gv2.railwaySupportTest")?shortRail(0).below().below():shortRail(-1),Content.RAILWAY_CHARGER.defaultBlockState());
            next();return;
        }
        if(++age<15)return;
        switch(stage){
            case 1 -> {
                if(Boolean.getBoolean("gv2.railwayGeometryTest")){
                    var data=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
                    for(int i=0;i<64;i++){
                        var pos=new BlockPos(95-i,250+i,40);var actual=level.getBlockState(pos).getValue(PoweredRailBlock.SHAPE);
                        require(data.nodes.get(pos.asLong()).kind()==actual.ordinal()+1,"indexed shape equals actual post-onPlace shape at "+pos);
                        require(power(pos)&&RailwayCharging.charged(level,pos),"full native slope powered at "+pos);
                    }
                    finish(null);return;
                }
                if(Boolean.getBoolean("gv2.railwaySupportTest")){
                    require(power(shortRail(63))&&RailwayCharging.charged(level,shortRail(63)),"charger below solid rail support powers the whole 64-block native line");
                    put(shortRail(0).below().below(),Blocks.AIR.defaultBlockState());put(shortRail(-1),Content.RAILWAY_CHARGER.defaultBlockState());
                    for(int z=9;z<=72;z++){
                        force(4,z>>4);rail(new BlockPos(64,Y,z),RailShape.NORTH_SOUTH);
                    }
                    put(shortRail(64).below(),Blocks.STONE.defaultBlockState());
                    put(shortRail(64),Blocks.RAIL.defaultBlockState().setValue(net.minecraft.world.level.block.RailBlock.SHAPE,RailShape.SOUTH_WEST));
                    stage=10;age=0;return;
                }
                for(int x=0;x<64;x++)require(power(shortRail(x))&&RailwayCharging.charged(level,shortRail(x)),"64-block native rail line powered at "+x);
                require(!power(new BlockPos(10,Y,9))&&!RailwayCharging.charged(level,new BlockPos(10,Y,9)),"parallel adjacent rail does not acquire special charge");
                var charger=level.getBlockState(shortRail(-1));
                for(var direction:Direction.values())require(charger.getSignal(level,shortRail(-1),direction)==15&&charger.getDirectSignal(level,shortRail(-1),direction)==15,"charger weak/strong redstone 15 toward "+direction);
                require(level.getBlockEntity(shortRail(-1))==null,"charger has no block entity");
                for(int x=10;x<64;x+=3)level.neighborChanged(shortRail(x),Blocks.STONE,null);
                require(power(shortRail(63)),"native neighbor updates preserve long-range charge");
                put(shortRail(32),Blocks.RAIL.defaultBlockState().setValue(net.minecraft.world.level.block.RailBlock.SHAPE,RailShape.EAST_WEST));
                stage=16;age=0;
            }
            case 16 -> {
                require(!power(shortRail(50))&&!RailwayCharging.charged(level,shortRail(50)),"plain rail interrupts a previously charged 64-block route");
                require(!RailwayCharging.charged(level,shortRail(32)),"plain rail never retains a special charge entry");
                rail(shortRail(32),RailShape.EAST_WEST);stage=17;age=0;
            }
            case 17 -> {
                require(power(shortRail(50))&&RailwayCharging.charged(level,shortRail(50)),"restoring a powered rail reconnects the route after a plain rail");
                put(shortRail(32),Blocks.ACTIVATOR_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE,RailShape.EAST_WEST));stage=18;age=0;
            }
            case 18 -> {
                require(!power(shortRail(50))&&!RailwayCharging.charged(level,shortRail(50)),"activator rail is not a powered-rail charge relay");
                rail(shortRail(32),RailShape.EAST_WEST);stage=19;age=0;
            }
            case 19 -> {
                require(power(shortRail(50))&&RailwayCharging.charged(level,shortRail(50)),"restoring a powered rail reconnects the route after an activator");
                put(shortRail(32),Blocks.DETECTOR_RAIL.defaultBlockState().setValue(DetectorRailBlock.SHAPE,RailShape.EAST_WEST));stage=20;age=0;
            }
            case 20 -> {
                require(!power(shortRail(50))&&!RailwayCharging.charged(level,shortRail(50)),"detector rail is not a powered-rail charge relay");
                rail(shortRail(32),RailShape.EAST_WEST);stage=21;age=0;
            }
            case 21 -> {
                require(power(shortRail(50))&&RailwayCharging.charged(level,shortRail(50)),"restoring a powered rail reconnects the route after a detector");
                put(shortRail(32),Blocks.AIR.defaultBlockState());stage=2;age=0;
            }
            case 2 -> {
                require(power(shortRail(20))&&!power(shortRail(50)),"breaking a rail depowers only the disconnected side");
                put(shortRail(64),Content.RAILWAY_CHARGER.defaultBlockState());next();
            }
            case 3 -> {
                require(power(shortRail(50)),"second charger powers disconnected section");
                put(shortRail(32),Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE,RailShape.EAST_WEST));
                put(shortRail(-1),Blocks.AIR.defaultBlockState());next();
            }
            case 4 -> {
                require(power(shortRail(10)),"removing one of two chargers retains power through remaining charger");
                put(shortRail(64),Blocks.AIR.defaultBlockState());next();
            }
            case 5 -> {
                require(!power(shortRail(10))&&!power(shortRail(50)),"removing last charger clears both ends");
                level.setBlock(shortRail(10).below(),Blocks.REDSTONE_BLOCK.defaultBlockState(),3);
                next();
            }
            case 6 -> {
                require(power(shortRail(10))&&!RailwayCharging.charged(level,shortRail(10)),"ordinary redstone power works without special charge");
                level.setBlock(shortRail(10).below(),Blocks.STONE.defaultBlockState(),3);
                put(shortRail(-1),Content.RAILWAY_CHARGER.defaultBlockState());
                put(shortRail(32),Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE,RailShape.NORTH_SOUTH));
                next();
            }
            case 7 -> {
                require(!RailwayCharging.charged(level,shortRail(50)),"rotating a rail interrupts the charged topology");
                // Ascending paths in all four horizontal directions, spaced apart.
                int index=0;
                for(var direction:List.of(Direction.EAST,Direction.WEST,Direction.NORTH,Direction.SOUTH)){
                    var low=new BlockPos(index++*12,Y,32);force(low.getX()>>4,2);force(low.relative(direction,2).getX()>>4,low.relative(direction,2).getZ()>>4);
                    var shape=switch(direction){case EAST->RailShape.ASCENDING_EAST;case WEST->RailShape.ASCENDING_WEST;case NORTH->RailShape.ASCENDING_NORTH;default->RailShape.ASCENDING_SOUTH;};
                    rail(low.relative(direction).above(),direction.getAxis()==Direction.Axis.X?RailShape.EAST_WEST:RailShape.NORTH_SOUTH);rail(low,shape);
                    put(low.relative(direction.getOpposite()),Content.RAILWAY_CHARGER.defaultBlockState());
                }
                next();
            }
            case 8 -> {
                int index=0;for(var direction:List.of(Direction.EAST,Direction.WEST,Direction.NORTH,Direction.SOUTH)){
                    var high=new BlockPos(index++*12,Y,32).relative(direction).above();
                    require(power(high)&&RailwayCharging.charged(level,high),"charged rail follows "+direction+" slope; low="+level.getBlockState(high.relative(direction.getOpposite()).below())+", high="+level.getBlockState(high));
                }
                restoreShort();buildLong();next();
            }
            case 9 -> {
                if(age<50)return;
                var indexed=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
                var missingBefore=new ArrayList<Integer>();
                for(int x=START;x<=END;x++)if(!indexed.nodes.containsKey(BlockPos.asLong(x,Y,Z)))missingBefore.add(x);
                diagnostic=Map.of("missing_count",missingBefore.size(),"missing_first",missingBefore.stream().limit(24).toList(),"source",String.valueOf(indexed.nodes.get(SOURCE.asLong())),"far",String.valueOf(indexed.nodes.get(FAR.asLong())));
                require(power(FAR)&&RailwayCharging.charged(level,FAR),"5000 saved rail nodes propagate charge to real far endpoint: "+diagnostic);
                require(level.getChunkSource().getChunkNow(200,Z>>4)==null,"topology walk never loads middle chunks");
                var data=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
                require(data.nodes.get(FAR.asLong()).charged(),"far rail's charged flag is saved");
                // Reproduce extending a long existing route at its loaded far end.
                // The old endpoint and charger remain separated by unloaded indexed chunks.
                rail(FAR.east(),RailShape.EAST_WEST);
                stage=14;age=0;
            }
            case 14 -> {
                if(age<50)return;
                var extension=FAR.east();
                require(power(extension)&&RailwayCharging.charged(level,extension),
                        "new powered rail appended beyond 5000 indexed nodes inherits charger power");
                require(level.getChunkSource().getChunkNow(200,Z>>4)==null,
                        "incremental endpoint extension never loads middle chunks");
                put(extension,Blocks.AIR.defaultBlockState());
                stage=15;age=0;
            }
            case 15 -> {
                if(age<50)return;
                var extension=FAR.east();
                require(!level.getBlockState(extension).is(Blocks.POWERED_RAIL)
                                && !RailwayCharging.charged(level,extension),
                        "removing the appended endpoint clears only its special power");
                var data=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
                for(int x=GAP_START;x<=GAP_END;x++){
                    var gapRail=new BlockPos(x,Y,Z);
                    require(level.getBlockState(gapRail).is(Blocks.POWERED_RAIL),"physical saved gap rail exists at "+x);
                    require(data.nodes.remove(gapRail.asLong())!=null,"gap rail starts indexed before fixture removal at "+x);
                }
                if(Boolean.getBoolean("gv2.railwayPlainGapTest"))
                    put(new BlockPos(GAP_START+8,Y,Z),Blocks.RAIL.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.RailBlock.SHAPE,RailShape.EAST_WEST));
                data.setDirty();
                checks.add("removed one physical saved chunk from the railway index before restart");
                keepLong=true;finish(null);
            }
            case 10 -> {
                require(!power(new BlockPos(64,Y,72))&&!RailwayCharging.charged(level,new BlockPos(64,Y,72)),"ordinary curved rail blocks special charge from entering the next 64 powered rails");
                put(new BlockPos(64,Y,40),Blocks.RAIL.defaultBlockState().setValue(net.minecraft.world.level.block.RailBlock.SHAPE,RailShape.NORTH_SOUTH));
                stage=12;age=0;
            }
            case 11 -> {
                require(!power(new BlockPos(64,Y,72))&&!RailwayCharging.charged(level,new BlockPos(64,Y,72)),"breaking ordinary curve disconnects the charged far section");finish(null);
            }
            case 12 -> {
                require(!power(new BlockPos(64,Y,72))&&!RailwayCharging.charged(level,new BlockPos(64,Y,72)),"ordinary straight rail cannot relay special charge");
                put(new BlockPos(64,Y,40),Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE,RailShape.NORTH_SOUTH));
                next();
            }
            case 13 -> {
                require(!power(new BlockPos(64,Y,40))&&!power(new BlockPos(64,Y,72)),"powered rail beyond an ordinary curve remains disconnected");
                put(shortRail(64),Blocks.AIR.defaultBlockState());stage=11;age=0;
            }
        }
    }
    private void buildLong(){
        // Most route nodes are saved index entries; the middle fixture chunk is physical NBT.
        // Force exactly the small physical fixture spans before inspecting old
        // remnants; ticket-border publication is not a synchronous load guarantee.
        for(int cx=START>>4;cx<=((END+1)>>4);cx++)if(physical(cx<<4))force(cx,Z>>4);
        // Earlier interrupted runs can leave a supported rail after the source
        // was already removed. Validate the reserved corridor before touching it.
        validateLongFixture();
        cleanupLong();
        var data=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
        for(int x=START;x<=END;x++)if(data.nodes.containsKey(BlockPos.asLong(x,Y,Z)))throw new AssertionError("occupied fixture index "+x);
        checks.add("all 5001 saved fixture positions are initially empty");
        for(int x=START+1;x<=END;x++)data.nodes.put(BlockPos.asLong(x,Y,Z),new RailwayCharging.Entry(BlockPos.asLong(x,Y,Z),RailShape.EAST_WEST.ordinal()+1,false));
        data.setDirty();force(START>>4,Z>>4);force(END>>4,Z>>4);
        // Force tickets also publish a two-chunk border. Those indexed rails
        // must exist physically; only the genuinely unloaded middle is synthetic.
        for(int x=START+1;x<=END;x++)if(physical(x)){
            var pos=new BlockPos(x,Y,Z);require(level.getBlockState(pos).isAir()&&level.getBlockState(pos.below()).isAir(),"long physical fixture position empty "+x);
            rail(pos,RailShape.EAST_WEST);
        }
        put(SOURCE,Content.RAILWAY_CHARGER.defaultBlockState());
    }
    private void verifyRestart(){
        if(++age<40)return;
        if(stage==0){
            require(level.getChunkSource().getChunkNow(START>>4,Z>>4)==null,"restart leaves charger chunk unloaded");
            require(level.getChunkSource().getChunkNow(200,Z>>4)==null,"restart leaves middle rail chunks unloaded");
            var data=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
            var source=data.nodes.get(SOURCE.asLong());var far=data.nodes.get(FAR.asLong());
            int missing=0;for(int x=START;x<=END;x++)if(!data.nodes.containsKey(BlockPos.asLong(x,Y,Z)))missing++;
            diagnostic=Map.of("source_entry",String.valueOf(source),"far_entry",String.valueOf(far),"missing_route_entries",missing,"far_state",level.getBlockState(FAR).toString());
            if(Boolean.getBoolean("gv2.railwayPlainGapTest")) {
                var plain=new BlockPos(GAP_START+8,Y,Z);
                require(missing==1&&!data.nodes.containsKey(plain.asLong()),"saved-chunk discovery excludes its ordinary rail gap: "+diagnostic);
                require(!RailwayCharging.charged(level,FAR)&&!power(FAR),"saved ordinary rail gap blocks charger across unloaded chunks after restart");
                require(level.getChunkSource().getChunkNow(GAP_CHUNK,Z>>4)==null,"gap palette read does not load the saved middle chunk");
                rail(FAR.east(),RailShape.EAST_WEST);stage=2;age=0;return;
            }
            require(missing==0,"on-demand saved-chunk discovery restored the complete indexed route: "+diagnostic);
            require(power(FAR)&&RailwayCharging.charged(level,FAR),"real far rail remains charged after full server restart with unloaded charger: "+diagnostic);
            var gap=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
            for(int x=GAP_START;x<=GAP_END;x++){
                long packed=BlockPos.asLong(x,Y,Z);var entry=gap.nodes.get(packed);
                require(entry!=null&&entry.charged()&&RailwayCharging.charged(level,new BlockPos(x,Y,Z)),
                        "saved powered rail discovered from unloaded gap chunk at "+x);
            }
            require(level.getChunkSource().getChunkNow(GAP_CHUNK,Z>>4)==null,
                    "saved gap-chunk discovery does not load the middle chunk");
            for(int i=0;i<20;i++)level.neighborChanged(FAR,Blocks.STONE,null);
            require(power(FAR),"neighbor updates after restart cannot cancel saved charge");
            force(START>>4,Z>>4);put(SOURCE,Blocks.AIR.defaultBlockState());next();
        }else if(stage==2) {
            require(!RailwayCharging.charged(level,FAR.east())&&!power(FAR.east()),"new extension cannot inherit charge across a saved unloaded plain rail gap");
            force(GAP_CHUNK,Z>>4);rail(new BlockPos(GAP_START+8,Y,Z),RailShape.EAST_WEST);stage=3;age=0;
        }else if(stage==3) {
            require(RailwayCharging.charged(level,FAR)&&RailwayCharging.charged(level,FAR.east())&&power(FAR.east()),
                    "restoring the distant powered rail recharges the 5000-rail route and extension with source still unloaded");
            require(level.getChunkSource().getChunkNow(START>>4,Z>>4)==null,"restoring the distant gap does not load the charger chunk");
            force(START>>4,Z>>4);put(SOURCE,Blocks.AIR.defaultBlockState());stage=1;age=0;
        }else{
            require(!RailwayCharging.charged(level,FAR)&&!power(FAR),"source removal depowers real endpoint across 5000 indexed rails");
            finish(null);
        }
    }
    private void checkMigration() {
        var oldEntries=List.of(new RailwayCharging.Entry(BlockPos.asLong(0,Y,0),0,true),
                new RailwayCharging.Entry(BlockPos.asLong(1,Y,0),11,true),
                new RailwayCharging.Entry(BlockPos.asLong(2,Y,0),2,true),
                new RailwayCharging.Entry(BlockPos.asLong(3,Y,0),2,true),
                new RailwayCharging.Entry(BlockPos.asLong(4,Y,0),8,true));
        var raw=RailwayCharging.Entry.CODEC.listOf().encodeStart(NbtOps.INSTANCE,oldEntries).getOrThrow();
        var legacy=RailwayCharging.Data.CODEC.parse(NbtOps.INSTANCE,raw).getOrThrow();
        var chunks=legacy.migratePoweredRails();
        require(chunks.size()==1&&legacy.nodes.size()==2,"legacy shape-only graph invalidates all ambiguous rails for bounded palette reindex");
        require(legacy.nodes.values().stream().allMatch(entry->entry.kind()==0||entry.kind()==11),"legacy migration retains charger and native solid relay identities");
        legacy.nodes.put(BlockPos.asLong(2,Y,0),new RailwayCharging.Entry(BlockPos.asLong(2,Y,0),2,true));
        var encoded=RailwayCharging.Data.CODEC.encodeStart(NbtOps.INSTANCE,legacy).getOrThrow();
        require(encoded instanceof net.minecraft.nbt.CompoundTag tag&&tag.getIntOr("version",0)==2,"verified powered-only graph writes explicit schema version 2");
        var current=RailwayCharging.Data.CODEC.parse(NbtOps.INSTANCE,encoded).getOrThrow();
        require(current.migratePoweredRails().size()==1&&current.nodes.size()==3,"interrupted legacy palette reindex survives restart with verified powered nodes intact");
        current.pendingReindexChunks.clear();
        require(current.migratePoweredRails().isEmpty()&&current.nodes.size()==3,"completed powered-only migration never reindexes again on a later restart");
    }
    private boolean power(BlockPos pos){return level.getBlockState(pos).getValue(PoweredRailBlock.POWERED);}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);if(checks.size()<140||!message.startsWith("long fixture index"))checks.add(message);}
    private void restoreShort(){for(var entry:saved.entrySet())level.setBlock(entry.getKey(),entry.getValue(),2);saved.clear();}
    private void validateLongFixture(){
        var data=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
        for(int x=START;x<=END+1;x++){
            var pos=new BlockPos(x,Y,Z);
            var indexed=data.nodes.get(pos.asLong());
            if(indexed!=null && !(x==START?indexed.kind()==0:indexed.kind()>0&&indexed.kind()<11))
                throw new AssertionError("unrecognized metadata in reserved railway fixture at "+pos);
            if(x!=START&&!physical(x))continue;
            var chunk=level.getChunkSource().getChunkNow(x>>4,Z>>4);
            if(chunk==null)continue;
            var state=chunk.getBlockState(pos);var support=chunk.getBlockState(pos.below());
            boolean recognized=state.isAir() || (x==START?state.is(Content.RAILWAY_CHARGER):
                    state.is(Blocks.POWERED_RAIL)||state.is(Blocks.RAIL)||state.is(Blocks.ACTIVATOR_RAIL)||state.is(Blocks.DETECTOR_RAIL));
            if(!recognized || !support.isAir()&&!support.is(Blocks.STONE)
                    ||chunk.getBlockEntity(pos)!=null||chunk.getBlockEntity(pos.below())!=null)
                throw new AssertionError("unrecognized blocks in reserved railway fixture at "+pos+": "+state+" / "+support);
        }
    }
    private void cleanupLong(){
        if(!run.equals("prepare")){force(START>>4,Z>>4);force(END>>4,Z>>4);force(GAP_CHUNK,Z>>4);}
        validateLongFixture();
        var data=level.getDataStorage().computeIfAbsent(RailwayCharging.Data.TYPE);
        for(int x=START+1;x<=END+1;x++)if(physical(x)){
            var pos=new BlockPos(x,Y,Z);if(level.getChunkSource().getChunkNow(x>>4,Z>>4)!=null){level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);level.setBlock(pos.below(),Blocks.AIR.defaultBlockState(),2);}
        }
        if(level.getChunkSource().getChunkNow(START>>4,Z>>4)!=null)level.setBlock(SOURCE,Blocks.AIR.defaultBlockState(),2);
        for(int x=START;x<=END+1;x++)data.nodes.remove(BlockPos.asLong(x,Y,Z));data.setDirty();
    }
    private static boolean physical(int x){return (x>>4)<=(START>>4)+2||(x>>4)>=(END>>4)-2||Math.abs((x>>4)-GAP_CHUNK)<=2;}
    private void finish(Throwable failure){
        if(done)return;done=true;
        try{
            if(!keepLong){restoreShort();cleanupLong();}
            for(var entry:forced.entrySet())level.setChunkForced(ChunkPos.getX(entry.getKey()),ChunkPos.getZ(entry.getKey()),entry.getValue());
            Files.writeString(report,new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","phase",run,"checks",checks,"saved_route_length",5000,"unloaded_middle_is_saved_topology_fixture",true,"diagnostic",diagnostic,"error",failure==null?"":failure.toString())));
        }catch(Exception error){throw new RuntimeException(error);}
    }
}
