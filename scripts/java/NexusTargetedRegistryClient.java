package dev.govnoshevanie2.registryprobe;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;

/** Two independent native clients, instrumented at applied play packets, with no OS input. */
public final class NexusTargetedRegistryClient implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.targetedWork"));
    private static final String ROLE=System.getProperty("gv2.targetedRole");
    public static int configurations,respawns,forgotWatched,centers,watchX,watchZ;
    public static int chatBefore,chatAfter;
    private final List<String> checks=new ArrayList<>();
    private final Map<String,Object> metrics=new LinkedHashMap<>();
    private final Set<String> completed=new HashSet<>();
    private String phase="";private int age,ticks,step,delay;private boolean finished,online;
    private Snapshot baseline,inside,afterCatchup;private ItemStack gift=ItemStack.EMPTY;
    private record Snapshot(Object player,Object level,Object chunk,int configs,int respawns,int forgotten,int centers,int x,int z){}
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft client){if(finished)return;try{
        if(++age>9000)throw new AssertionError("two-client timeout "+ROLE+" "+phase);
        if(Files.exists(WORK.resolve("abort.txt")))throw new AssertionError(Files.readString(WORK.resolve("abort.txt")));
        var result=read("server-result.json");if(result!=null){require(result.get("passed").getAsBoolean(),"server conservation failed: "+result);finish(client,"");return;}
        if(client.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen)throw new AssertionError("unexpected disconnect "+ROLE+" "+phase);
        var data=read("phase.json");if(data!=null&&!data.get("phase").getAsString().equals(phase)){phase=data.get("phase").getAsString();ticks=0;step=0;delay=0;}
        boolean idle=ROLE.equals("bystander");
        if(idle&&baseline!=null&&Set.of("enter","inside").contains(phase))stable(client,baseline,"idle during entrant publication/travel");
        if(!idle&&inside!=null&&phase.equals("catchup"))stable(client,inside,"entrant during bystander catch-up");
        if(client.player==null||client.level==null||client.gui.overlay()!=null)return;
        if(!online){Files.writeString(WORK.resolve(ROLE+"-online"),"ready");online=true;}
        if(data==null||completed.contains(phase))return;
        if(++ticks<40)return;
        switch(phase){
            case "baseline"->{
                if(client.player.getY()<190||client.player.getY()>193||!client.level.hasChunkAt(new net.minecraft.core.BlockPos(4,190,4)))return;
                require(client.level.getBlockState(new net.minecraft.core.BlockPos(4,190,4)).is(net.minecraft.world.level.block.Blocks.GOLD_BLOCK),"baseline marker loaded from actual native chunk");
                controls(client);baseline=snapshot(client);metrics.put("baseline_configs",configurations);ack();
            }
            case "inside"->{
                if(idle){stable(client,baseline,"idle stayed in original player/world/chunk");}
                else{
                    if(!client.level.dimension().identifier().toString().equals(data.get("dimension").getAsString()))return;
                    require(configurations>baseline.configs(),"entrant completed native CONFIGURATION before entering new Nexus");inside=snapshot(client);
                }
                controls(client);metrics.put("inside_configs",configurations);ack();
            }
            case "catchup"->{
                if(!idle){stable(client,inside,"already-current entrant unaffected by another client catch-up");ack();return;}
                if(configurations<=baseline.configs())return;
                require(client.level.dimension()==net.minecraft.world.level.Level.OVERWORLD,"bystander catch-up keeps its existing Overworld destination");
                var stack=client.player.getInventory().getItem(5);
                controls(client);
                if(step==0){
                    if(stack.isEmpty())return;
                    var enchants=stack.get(DataComponents.ENCHANTMENTS);
                    require(enchants!=null&&enchants.entrySet().stream().anyMatch(entry->entry.getKey().unwrapKey().orElseThrow().identifier().toString().equals(data.get("enchantment").getAsString())&&entry.getIntValue()==1),"stale bystander decodes the new generated enchantment after targeted catch-up");
                    require(stack.getCount()==1,"new-world gear received exactly once");gift=stack.copy();client.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player));step++;delay=5;return;
                }
                if(delay-->0)return;
                var menu=client.player.containerMenu;
                switch(step){
                    case 1->click(client,41);
                    case 2->{require(ItemStack.matches(gift,menu.getCarried()),"native inventory click picks up exact new-world gear");click(client,9);}
                    case 3->{require(ItemStack.matches(gift,menu.getSlot(9).getItem())&&menu.getCarried().isEmpty(),"native click stores exact gear without phantom cursor");click(client,9);}
                    case 4->{require(ItemStack.matches(gift,menu.getCarried()),"native click retrieves exact new-world gear");click(client,41);}
                    default->{require(ItemStack.matches(gift,client.player.getInventory().getItem(5))&&menu.getSlot(9).getItem().isEmpty()&&menu.getCarried().isEmpty(),"native click roundtrip conserves gear count/components");require(chatBefore==1&&chatAfter==1,"native bundle chats before and after unsafe item replay exactly once");client.player.closeContainer();afterCatchup=snapshot(client);metrics.put("catchup_configs",configurations);metrics.put("bundle_chat_before",chatBefore);metrics.put("bundle_chat_after",chatAfter);ack();return;}
                }
                step++;delay=5;
            }
            case "returned"->{
                if(client.level.dimension()!=net.minecraft.world.level.Level.OVERWORLD)return;
                controls(client);
                if(idle){require(configurations==afterCatchup.configs(),"other player's exit does not reconfigure bystander");require(ItemStack.matches(gift,client.player.getInventory().getItem(5)),"bystander still owns exact gift after entrant exit");}
                else require(configurations==inside.configs(),"exit to already-known Overworld does not reconfigure entrant again");
                metrics.put("final_configs",configurations);ack();
            }
        }
    }catch(Throwable failure){failure.printStackTrace();finish(client,failure.toString());}}
    private Snapshot snapshot(Minecraft client){watchX=client.player.blockPosition().getX()>>4;watchZ=client.player.blockPosition().getZ()>>4;
        require(client.level.hasChunkAt(client.player.blockPosition()),"watched native player chunk is loaded");
        return new Snapshot(client.player,client.level,client.level.getChunk(watchX,watchZ),configurations,respawns,forgotWatched,centers,watchX,watchZ);
    }
    private void stable(Minecraft client,Snapshot saved,String label){
        require(configurations==saved.configs()&&respawns==saved.respawns(),label+": no config or respawn packets");
        require(client.player==saved.player()&&client.level==saved.level(),label+": same LocalPlayer and ClientLevel objects");
        require(forgotWatched==saved.forgotten()&&centers==saved.centers()&&client.level.getChunk(saved.x(),saved.z())==saved.chunk(),label+": native center chunk object retained without forget/cache reset");
    }
    private void controls(Minecraft client){require(client.player.getInventory().getItem(2).is(Items.DIAMOND)&&client.player.getInventory().getItem(2).getCount()==7
            &&client.player.getInventory().getItem(3).is(Items.GOLD_INGOT)&&client.player.getInventory().getItem(3).getCount()==3,"native control inventory counts remain seven diamonds and three gold ingots");}
    private void click(Minecraft client,int slot){client.gameMode.handleContainerInput(client.player.containerMenu.containerId,slot,0,ContainerInput.PICKUP,client.player);}
    private JsonObject read(String name)throws Exception{try{var path=WORK.resolve(name);if(!Files.exists(path))return null;return JsonParser.parseString(Files.readString(path)).getAsJsonObject();}catch(NoSuchFileException|AccessDeniedException|JsonParseException race){return null;}}
    private void ack()throws Exception{completed.add(phase);Files.writeString(WORK.resolve(ROLE+"-"+phase+"-done"),"ok");}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);if(!checks.contains(message))checks.add(message);}
    private void finish(Minecraft client,String error){finished=true;try{if(!error.isEmpty())Files.writeString(WORK.resolve(ROLE+"-fail.txt"),error);Files.writeString(WORK.resolve(ROLE+"-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"role",ROLE,"checks",checks,"metrics",metrics,"error",error,"phase",phase)));}catch(Exception failure){failure.printStackTrace();}client.stop();}
}
