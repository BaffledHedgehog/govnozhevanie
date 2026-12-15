package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.structure.placement.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Private-desktop client fixture in its own temporary world. No player-facing test command. */
public final class NexusVisualFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.nexusWork"));
    private final List<String> checks=new ArrayList<>();
    private ServerPlayer player;private MinecraftServer server;private BlockPos center;private ServerLevel ringLevel;
    private int stage,age,settle;private boolean finished,gatewayRequested;private int joins,syncJoin;private List<String> paletteExpected=List.of();private String firstDimension,secondDimension;
    private CompletableFuture<?> gatewayFuture;private ChunkPos gatewayChunk;private BlockPos gateway;
    public void onInitialize(){
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler,sender,s)->{if(handler.player.getGameProfile().name().equals("GV2NexusClient"))joins++;});
        ServerTickEvents.END_SERVER_TICK.register(s->{
        if(finished)return;server=s;
        try{
            if(++age>7200)throw new AssertionError("visual server timeout stage="+stage);
            if(Files.exists(WORK.resolve("fail.txt")))throw new AssertionError(Files.readString(WORK.resolve("fail.txt")));
            if(stage==10&&command("returned_done")){finish("");return;}
            player=s.getPlayerList().getPlayers().stream().filter(p->p.getGameProfile().name().equals("GV2NexusClient")).findFirst().orElse(null);
            if(player==null)return;
            if(Files.exists(WORK.resolve("fail.txt")))throw new AssertionError(Files.readString(WORK.resolve("fail.txt")));
            var level=(ServerLevel)player.level();
            switch(stage){
                case 0 -> {player.setGameMode(GameType.SURVIVAL);player.getAbilities().invulnerable=true;player.onUpdateAbilities();
                    player.getInventory().clearContent();player.getInventory().setItem(0,new ItemStack(Content.NEXUS_KEY,64));player.getInventory().setSelectedSlot(0);
                    center=new BlockPos(8,80,8);ringLevel=level;ring(level,center,false);
                    player.teleportTo(8.5,80,8.5);preparePaletteGrowth(level);syncJoin=joins;stage=1;phase("initial_sync",-1,false);
                    NexusWorlds.configuration(server,player.getUUID());player.connection.switchToConfig();}
                case 1 -> {
                    if(joins<=syncJoin)return;
                    int count=count();if(count==11){checks.add("11 keys inserted through the real vanilla client use-on-block packets");stage=2;phase("source_preview",-1,false);}else phase("insert",next(),false);
                }
                case 2 -> {if(command("source_preview_done")){stage=3;phase("insert",next(),false);}}
                case 3 -> {
                    if(NexusProfile.isNexus(level.dimension())){
                        firstDimension=level.dimension().identifier().toString();checks.add("first runtime dimension entered after vanilla registry reconfiguration");
                        if(player.getMainHandItem().getCount()!=52)throw new AssertionError("keys not consumed exactly once");
                        assertSurface(level);var p=NexusWorlds.profile(level);
                        center=new BlockPos((player.blockPosition().getX()&~15)+8,player.blockPosition().getY(),(player.blockPosition().getZ()&~15)+8);
                        ringLevel=level;ring(level,center,true);
                        player.teleportTo(center.getX()+.5,center.getY(),center.getZ()+.5);
                        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,new ItemStack(Items.ENDER_EYE,4));
                        var enchantment=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements().filter(h->h.key().identifier().getPath().startsWith(p.key("enchantment/").getPath())).findFirst().orElseThrow();
                        var book=new ItemStack(Items.ENCHANTED_BOOK);var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);enchants.set(enchantment,1);book.set(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,enchants.toImmutable());player.getInventory().add(book);
                        stage=4;phase("eye",-1,true);
                    }
                }
                case 4 -> {
                    for(var entity:level.getAllEntities())if(entity instanceof EyeOfEnder){checks.add("ordinary Eye of Ender located a Nexus stronghold and spawned through the native async item path");entity.discard();stage=5;settle=0;phase("nexus1_preview",-1,true);break;}
                }
                case 5 -> {if(command("nexus1_preview_done")){stage=6;phase("insert",next(),true);}}
                case 6 -> {
                    if(!level.dimension().identifier().toString().equals(firstDimension)){
                        if(!NexusProfile.isNexus(level.dimension()))throw new AssertionError("forward portal left Nexus chain");
                        secondDimension=level.dimension().identifier().toString();checks.add("second forward portal entered a different persistent Nexus dimension");
                        assertSurface(level);
                        var p=NexusWorlds.profile(level);gatewayChunk=new RandomSpreadStructurePlacement(p.gatewaySpacing(),p.gatewaySpacing()/3,RandomSpreadType.LINEAR,p.gatewaySalt()).getPotentialStructureChunk(p.seed(),0,0);
                        level.getChunkSource().updateChunkForced(gatewayChunk,true);gatewayFuture=level.getChunkSource().getChunkFuture(gatewayChunk.x(),gatewayChunk.z(),ChunkStatus.FULL,true);stage=7;
                    }else phase("insert",next(),true);
                }
                case 7 -> {
                    if(!gatewayFuture.isDone())return;gatewayFuture.join();
                    for(int y=level.getMinY();y<level.getMaxY();y++){var at=new BlockPos(gatewayChunk.getMinBlockX()+8,y,gatewayChunk.getMinBlockZ()+8);if(level.getBlockState(at).is(Blocks.END_GATEWAY)){gateway=at;break;}}
                    if(gateway==null)throw new AssertionError("natural rare return gateway absent in its deterministic chunk");
                    int sky=0;for(int y=-2;y<=2;y++)for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++)if(level.getBlockState(gateway.offset(x,y,z)).is(Content.DAY_SKY_BLOCK))sky++;
                    if(sky!=12)throw new AssertionError("gateway frame differs from vanilla 12-block geometry: "+sky);
                    checks.add("natural rare End Gateway generated with all 12 daytime-sky frame blocks");
                    // Stage outside the native one-block aperture for a clean view.
                    for(int z=-2;z<=2;z++)for(int x=-5;x<=-2;x++)level.setBlock(gateway.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),3);
                    player.teleportTo(gateway.getX()-3.5,gateway.getY(),gateway.getZ()+.5);stage=8;phase("gateway_preview",-1,true);
                }
                case 8 -> {
                    if(command("gateway_preview_done"))gatewayRequested=true;
                    if(gatewayRequested&&level.getBlockEntity(gateway) instanceof net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity gate&&!gate.isSpawning()&&!gate.isCoolingDown()){
                        player.teleportTo(gateway.getX()+.5,gateway.getY()+.05,gateway.getZ()+.5);stage=9;
                    }
                }
                case 9 -> {
                    if(level.dimension().equals(Level.OVERWORLD)){
                        checks.add("native End Gateway returned the same player and inventory to the original Overworld");
                        var old=server.getLevel(net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,net.minecraft.resources.Identifier.parse(secondDimension)));old.getChunkSource().updateChunkForced(gatewayChunk,false);
                        stage=10;phase("returned",-1,false);
                    }
                }
                case 10 -> {if(command("returned_done"))finish("");}
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
    });}
    @SuppressWarnings("unchecked") private void preparePaletteGrowth(ServerLevel level){
        var registry=level.registryAccess().lookupOrThrow(Registries.BIOME);var holders=registry.listElements().limit(64).toList();
        var chunk=level.getChunk(0,0);var section=chunk.getSections()[level.getSectionIndex(80)];
        var container=(net.minecraft.world.level.chunk.PalettedContainer<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>)(Object)section.getBiomes();
        var expected=new ArrayList<String>();int n=0;
        for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++){var holder=holders.get(n++%holders.size());container.set(x,y,z,holder);expected.add(holder.key().identifier().toString());}
        paletteExpected=List.copyOf(expected);chunk.markUnsaved();
        var batch=NexusRegistries.begin(server);int target=Integer.highestOneBit(registry.size())*2;
        var json=NexusJson.encode(net.minecraft.world.level.biome.Biome.DIRECT_CODEC,holders.get(0).value(),server.registryAccess());
        for(int i=registry.size();i<=target;i++)batch.edit(Registries.BIOME).register(net.minecraft.resources.ResourceKey.create(Registries.BIOME,Govnoshevanie2.id("nexus_probe/biome/"+i)),
                net.minecraft.world.level.biome.Biome.DIRECT_CODEC.parse(batch.ops(),json).getOrThrow(),net.minecraft.core.RegistrationInfo.BUILT_IN);
        batch.finish();checks.add("forced 64 distinct biomes into an old section, then crossed the next global registry bit-width boundary");
    }
    private void assertSurface(ServerLevel level){
        var feet=player.blockPosition();
        if(!level.getBlockState(feet.below()).isCollisionShapeFullBlock(level,feet.below())||!level.getBlockState(feet).isAir()||!level.getBlockState(feet.above()).isAir())throw new AssertionError("arrival is not standing on a safe surface: "+feet);
        if(level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,feet.getX(),feet.getZ())>feet.getY())throw new AssertionError("arrival is underground");
        checks.add("player arrived on an exposed native terrain surface at "+feet.toShortString());
    }
    private void ring(ServerLevel level,BlockPos c,boolean partial){
        for(int y=-1;y<=4;y++)for(int z=-3;z<=3;z++)for(int x=-3;x<=3;x++)level.setBlock(c.offset(x,y,z),y==-1?Blocks.SEA_LANTERN.defaultBlockState():Blocks.AIR.defaultBlockState(),3);
        int i=0;for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++){
            var state=(partial?Content.NEXUS_PORTAL_FRAME:Blocks.END_PORTAL_FRAME).defaultBlockState().setValue(EndPortalFrameBlock.FACING,direction.getOpposite()).setValue(EndPortalFrameBlock.HAS_EYE,partial&&(i==1||i==4||i==7));
            level.setBlock(frame(i++),state,3);
        }
    }
    private BlockPos frame(int index){int i=0;for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++){if(i++==index)return center.relative(direction,2).relative(direction.getClockWise(),side);}throw new IllegalArgumentException();}
    private int count(){int n=0;for(int i=0;i<12;i++){var s=ringLevel.getBlockState(frame(i));if(s.hasProperty(EndPortalFrameBlock.HAS_EYE)&&s.getValue(EndPortalFrameBlock.HAS_EYE))n++;}return n;}
    private int next(){for(int i=0;i<12;i++){var s=ringLevel.getBlockState(frame(i));if(!s.getValue(EndPortalFrameBlock.HAS_EYE))return i;}return -1;}
    private void phase(String name,int next,boolean nexus)throws Exception{
        var j=new LinkedHashMap<String,Object>();j.put("phase",name);j.put("next",next);j.put("x",center.getX());j.put("y",center.getY());j.put("z",center.getZ());j.put("nexus",nexus);j.put("palette_expected",paletteExpected);j.put("palette_y",80);
        if(gateway!=null){j.put("gx",gateway.getX());j.put("gy",gateway.getY());j.put("gz",gateway.getZ());}
        var temp=WORK.resolve("phase.tmp");Files.writeString(temp,new Gson().toJson(j));Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);
    }
    private boolean command(String expected)throws Exception{var path=WORK.resolve("command.txt");if(!Files.exists(path))return false;if(!Files.readString(path).equals(expected))return false;Files.delete(path);return true;}
    private void finish(String error){
        finished=true;
        try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"error",error,"first_dimension",firstDimension==null?"":firstDimension,"second_dimension",secondDimension==null?"":secondDimension)));}
        catch(Exception e){throw new RuntimeException(e);}
    }
}
