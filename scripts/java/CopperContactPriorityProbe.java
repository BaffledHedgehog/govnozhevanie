package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Live allocation: two contacts starve a real conveyor continuously, wax/items do not. */
public final class CopperContactPriorityProbe implements ModInitializer {
    private static final BlockPos HEART=new BlockPos(40,80,40),WIRE=HEART.east(),CONVEYOR=WIRE.east(),ROD=CONVEYOR.east();
    private ServerLevel level;private Cow first,second;private ItemEntity item;
    private int ticks,phase,age;private boolean done;private final List<String> checks=new ArrayList<>();
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();level.setChunkForced(2,2,true);});
        ServerTickEvents.START_LEVEL_TICK.register(world->{if(world!=level||done)return;
            if(phase>0){
                var rod=Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,Direction.WEST)
                        .setValue(BlockStateProperties.POWERED,true);
                if(!level.getBlockState(ROD).equals(rod))level.setBlock(ROD,rod,3);
            }
            // Centers lie outside the whole network's Z bounds; only their boxes touch
            // the wire's north/south faces, without contacting the heart or conveyor.
            if(first!=null){double y=phase==3?90:80.4;first.setPos(41.5,y,39.6);second.setPos(41.5,y,41.4);
                first.setDeltaMovement(Vec3.ZERO);second.setDeltaMovement(Vec3.ZERO);}
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done)return;try{
            if(++ticks>400)throw new AssertionError("priority probe timeout phase="+phase);
            if(ticks<50)return;
            if(phase==0){level.setBlock(HEART,Content.MECHANISM_HEART.defaultBlockState(),3);
                level.setBlock(WIRE,Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState(),3);
                level.setBlock(CONVEYOR,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST),3);
                phase=1;return;}
            var c=CopperNetworks.get(level).members.get(WIRE.asLong());
            if(c==null||c.dirty)return;
            if(phase==1){first=cow(41.5,39.6);second=cow(41.5,41.4);
                item=new ItemEntity(level,42.5,81,40.5,new ItemStack(Items.DIRT));item.setNoGravity(true);item.setDeltaMovement(Vec3.ZERO);level.addFreshEntity(item);
                phase=2;age=0;return;}
            age++;
            if(phase==2){
                require(Math.abs(item.getDeltaMovement().x)<1e-9,"touching creatures suppress the conveyor on powered tick "+age);
                if(age==9){double damage=CopperNetworks.contactDamage(1000)/2;
                    require(Math.abs((1000-first.getHealth())-damage)<.01&&Math.abs((1000-second.getHealth())-damage)<.01,
                            "two creatures split the complete pre-machine damage budget equally");
                    phase=3;age=0;}
            }else if(phase==3&&age==2){
                require(item.getDeltaMovement().x>0,"item contact does not divert power and the conveyor resumes");
                level.setBlock(WIRE,Blocks.CHISELED_COPPER.waxed().unaffected().defaultBlockState(),3);
                phase=4;age=0;
            }else if(phase==4&&age==15){
                double damage=CopperNetworks.contactDamage(1000)/2;
                require(Math.abs((1000-first.getHealth())-damage)<.01&&Math.abs((1000-second.getHealth())-damage)<.01,"waxed contacts do not shock or divert energy");
                require(CopperNetworks.voltage(level,WIRE)>=999,"waxed contacts leave the network energy available");
                finish(null);
            }
        }catch(Throwable error){finish(error);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped before priority checks finished"));});
    }
    private Cow cow(double x,double z){var cow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);cow.setNoAi(true);cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);cow.setHealth(1000);cow.setPos(x,81,z);level.addFreshEntity(cow);return cow;}
    private void require(boolean ok,String text){if(!ok)throw new AssertionError(text);checks.add(text);}
    private void finish(Throwable error){if(done)return;done=true;if(error!=null)error.printStackTrace();
        if(first!=null)first.discard();if(second!=null)second.discard();if(item!=null)item.discard();
        if(level!=null){for(var p:List.of(HEART,WIRE,CONVEYOR,ROD))level.setBlock(p,Blocks.AIR.defaultBlockState(),3);level.setChunkForced(2,2,false);}
        try{var out=new LinkedHashMap<String,Object>();out.put("status",error==null?"PASS":"FAIL");out.put("checks",checks);if(error!=null)out.put("error",error.toString());
            Files.writeString(Path.of(System.getProperty("gv2.beamWork"),"copper-contact-priority.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(out));
        }catch(Exception ex){throw new RuntimeException(ex);}
    }
}
