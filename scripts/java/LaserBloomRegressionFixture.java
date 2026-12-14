package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Isolated real-client fixture. No player-facing diagnostics or gameplay commands. */
public final class LaserBloomRegressionFixture implements ModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final Map<BlockPos,BlockState> original=new LinkedHashMap<>();
    private final List<WorldBeam> beams=new ArrayList<>();
    private ServerPlayer player; private String scene=""; private int ticks,motionAge;
    private final Vec3[] starts={new Vec3(-4,202.5,12),new Vec3(-4,203.2,12),new Vec3(-4,203.9,12),new Vec3(-4,204.6,12),new Vec3(-4,201.1,12),new Vec3(-4096,206,16)};
    private final Vec3[] ends={new Vec3(4,202.5,12),new Vec3(4,203.2,12),new Vec3(4,203.9,12),new Vec3(4,204.6,12),new Vec3(4,201.8,12),new Vec3(4096,206,16)};
    public void onInitialize(){
        eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.addModAssets("gv2_bloom_server");
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(player==null){player=server.getPlayerList().getPlayerByName("GV2BloomCheck");if(player==null)return;}
            if(++ticks>3000)throw new AssertionError("bloom fixture timeout");
            Path request=work.resolve("request.txt");if(!Files.exists(request))return;
            String next=Files.readString(request).trim();
            if(!next.equals(scene)){
                scene=next;motionAge=0;beams.forEach(WorldBeam::close);beams.clear();
                for(var entry:original.entrySet())player.level().setBlock(entry.getKey(),entry.getValue(),3);original.clear();
                player.setGameMode(GameType.CREATIVE);player.getAbilities().flying=true;player.onUpdateAbilities();player.getInventory().clearContent();player.inventoryMenu.broadcastFullState();
                boolean perspectiveScene=Boolean.getBoolean("gv2.linkPerspective")&&scene.startsWith("perspective-");
                boolean sensorScene=Boolean.getBoolean("gv2.sensorBeamMaterial")&&scene.startsWith("sensor-");
                boolean materialScene=(Boolean.getBoolean("gv2.newBeamMaterials")&&scene.startsWith("material-"))||sensorScene;
                double perspectiveDistance=perspectiveScene?Double.parseDouble(scene.substring(scene.lastIndexOf('-')+1)):0;
                double x=scene.equals("seam")?-1500:scene.equals("oblique")||scene.equals("material-oblique")||scene.equals("sensor-oblique")?-7:0,
                        z=perspectiveScene?12-perspectiveDistance:scene.equals("vertical")?10:scene.equals("near")?10.5:scene.equals("far")||scene.equals("material-far")||scene.equals("sensor-far")?-36:
                                scene.equals("material-near")?0:scene.equals("oblique")||scene.equals("material-oblique")||scene.equals("sensor-oblique")?-2:0;
                player.teleportTo(server.overworld(),x,200,z,Set.of(),0,0,false);
                // Keep earlier bounded fixture scenes from obscuring the rays.
                // Skip block entities: only their owners may restore their data.
                for(int bx=-6;bx<=6;bx++)for(int by=198;by<=209;by++)for(int bz=0;bz<=17;bz++){
                    var pos=new BlockPos(bx,by,bz);
                    if(player.level().getBlockEntity(pos)==null&&!player.level().getBlockState(pos).isAir())place(pos,Blocks.AIR.defaultBlockState());
                }
                // Stable dark background makes halo, core gaps and foreign highlights measurable.
                var backdrop=scene.equals("dark")||materialScene||perspectiveScene?net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("black_concrete")):Blocks.DEEPSLATE;
                for(int bx=-9;bx<=9;bx++)for(int by=198;by<=209;by++)place(new BlockPos(bx,by,18),backdrop.defaultBlockState());
                if(materialScene)for(int bx=-9;bx<=9;bx++)for(int by=203;by<=204;by++)place(new BlockPos(bx,by,18),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("light_gray_concrete")).defaultBlockState());
                if(!materialScene&&!perspectiveScene)for(int bx:new int[]{-5,5})for(int by=200;by<=204;by++)place(new BlockPos(bx,by,10),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(bx<0?"red_wool":"cyan_wool")).defaultBlockState());
                if(scene.equals("glass")||scene.equals("covered")||scene.equals("sensor-glass")||scene.equals("sensor-covered"))for(int bx=-2;bx<=2;bx++)for(int by=199;by<=208;by++)place(new BlockPos(bx,by,6),((scene.equals("glass")||scene.equals("sensor-glass"))?Blocks.GLASS:Blocks.DEEPSLATE).defaultBlockState());
                if(sensorScene){
                    String[] models={"dimensional_sensor_laser","laser_link_red","miner_laser"};
                    for(var model:models)beams.add(new WorldBeam(player,Govnoshevanie2.id(model)));
                    place(new BlockPos(-5,201,12),Content.DIMENSIONAL_VULNERABILITY_SENSOR.defaultBlockState());
                }else if(materialScene){
                    var barrel=Content.LINKED_BARREL.defaultBlockState();
                    place(new BlockPos(-2,199,17),barrel.setValue(BarrelBlock.FACING,Direction.NORTH));
                    place(new BlockPos(0,199,17),barrel.setValue(BarrelBlock.FACING,Direction.NORTH).setValue(BarrelBlock.OPEN,true));
                    place(new BlockPos(2,199,17),barrel.setValue(BarrelBlock.FACING,Direction.DOWN));
                    String[] models={"laser_link_red","linked_barrel_laser","phantom_miner_laser"};
                    int[] colors={0xff231e,0x26ff48,0x9848ff};
                    for(int i=0;i<models.length;i++){var beam=new WorldBeam(player,Govnoshevanie2.id(models[i]));beam.style(.34f,colors[i]);beams.add(beam);}
                }else if(perspectiveScene){
                    boolean yellow=scene.startsWith("perspective-yellow-");
                    boolean green=scene.startsWith("perspective-green-");
                    var beam=new WorldBeam(player,Govnoshevanie2.id(green?"linked_barrel_laser":yellow?"laser_link_yellow":"laser_link_red"));
                    beam.style(.34f,green?0x26ff48:yellow?0xffeb24:0xff231e);beams.add(beam);
                }else if(!scene.equals("negative")){
                    String[] models={"laser_link_red","miner_laser","laser_link_yellow","explosion_laser","laser_link_red","laser_link_red"};
                    int[] colors={0xff231e,0x0fe1ff,0xffeb24,0x1b3e68,0xff231e,0xff231e};
                    for(int i=0;i<models.length;i++){
                        if(scene.equals("vertical")&&i!=2||scene.equals("seam")&&i!=5)continue;
                        var beam=new WorldBeam(player,Govnoshevanie2.id(models[i]));beam.style(.34f,colors[i]);beams.add(beam);
                    }
                }
                Files.writeString(work.resolve("ready.txt"),scene);
                if(scene.startsWith("thunder"))WorldDecay.meteorThunder(player.level(),player.position().add(scene.equals("thunder-in")?999:1001,0,0));
            }
            if(scene.equals("sensor-motion")&&++motionAge>35) {
                // Cross X/Y/Z section boundaries repeatedly with a static ray.
                int frame=motionAge-36;
                double dx=(frame%2==0?-20:20),dy=((frame/3)%2==0?-80:80),dz=((frame/5)%2==0?-20:20);
                player.teleportTo(player.level(),16+dx,208+dy,dz,Set.of(),player.getYRot(),player.getXRot(),false);
            }
            for(int i=0;i<beams.size();i++){
                if(scene.equals("vertical"))beams.get(i).update(new Vec3(0,200.5,12),new Vec3(0,207.5,12));
                else if(Boolean.getBoolean("gv2.linkPerspective")&&scene.startsWith("perspective-")){beams.get(i).update(new Vec3(-256,202.5,12),new Vec3(256,202.5,12));}
                else if((Boolean.getBoolean("gv2.newBeamMaterials")&&scene.startsWith("material-"))||(Boolean.getBoolean("gv2.sensorBeamMaterial")&&scene.startsWith("sensor-"))){double y=(scene.startsWith("sensor-")?203.1:201.5)+i*.8;double half=scene.equals("sensor-motion")&&i==0?2048:4;beams.get(i).update(new Vec3(-half,y,12),new Vec3(half,y,12));}
                else {int ray=scene.equals("seam")?5:i;beams.get(i).update(starts[ray],ends[ray]);}
            }
        }catch(Exception e){throw new RuntimeException(e);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{beams.forEach(WorldBeam::close);if(player!=null)for(var entry:original.entrySet())player.level().setBlock(entry.getKey(),entry.getValue(),3);});
    }
    private void place(BlockPos pos,BlockState state){original.putIfAbsent(pos,player.level().getBlockState(pos));player.level().setBlock(pos,state,3);}
}
