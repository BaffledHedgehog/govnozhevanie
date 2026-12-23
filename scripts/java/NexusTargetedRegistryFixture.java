package dev.govnoshevanie2;

import com.google.gson.Gson;
import dev.govnoshevanie2.probe.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Real connections and ordinary inventory packets; never calls an artificial catch-up hook. */
public final class NexusTargetedRegistryFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.targetedWork"));
    private static final String IDLE="GV2RegIdle",ENTER="GV2RegEnter";
    private final List<String> checks=new ArrayList<>();
    private final Map<String,Integer> joins=new HashMap<>();
    private final Map<String,List<ItemStack>> inventory=new HashMap<>();
    private final Map<String,UUID> connections=new HashMap<>();
    private MinecraftServer server;private NexusWorlds manager;private NexusProfile profile;private NexusWorlds.World world;
    private ItemStack gift;private String enchantment;private int stage,age,wait,enterJoins,idleJoins;private boolean finished;
    private ServerPlayer idle,entrant;private ServerPlayer initialIdle;
    public void onInitialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,current)->joins.merge(handler.player.getGameProfile().name(),1,Integer::sum));
        ServerTickEvents.END_SERVER_TICK.register(current->{if(finished)return;server=current;try{
            if(++age>9000)throw new AssertionError("two-client registry fixture timeout stage="+stage);
            for(String role:List.of("bystander","entrant"))if(Files.exists(WORK.resolve(role+"-fail.txt")))throw new AssertionError(Files.readString(WORK.resolve(role+"-fail.txt")));
            idle=find(IDLE);entrant=find(ENTER);
            if(idle!=null)idle.setPermanentlyInvulnerable(true);if(entrant!=null)entrant.setPermanentlyInvulnerable(true);
            tick();
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}});
    }
    private ServerPlayer find(String name){return server.getPlayerList().getPlayers().stream().filter(player->player.getGameProfile().name().equals(name)).findFirst().orElse(null);}
    private void tick()throws Exception{
        switch(stage){
            case 0->{if(idle==null||entrant==null)return;
                manager=NexusRuntimeProbeAccess.nexus$servers().get(server);if(manager==null)return;
                var level=server.overworld();level.getChunk(0,0);level.setChunkForced(0,0,true);
                level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,false,server);
                for(int z=2;z<=8;z++)for(int x=2;x<=8;x++)level.setBlock(new BlockPos(x,190,z),Blocks.STONE.defaultBlockState(),2);
                level.setBlock(new BlockPos(4,190,4),Blocks.GOLD_BLOCK.defaultBlockState(),2);
                setup(idle,4.5);setup(entrant,6.5);capture(IDLE,idle);capture(ENTER,entrant);
                NexusRegistryPacketChecks.run(level,checks);
                initialIdle=idle;phase("baseline");stage=1;
            }
            case 1->{if(!both("baseline"))return;
                requireConnected();idleJoins=joins.get(IDLE);enterJoins=joins.get(ENTER);
                profile=NexusProfile.create(871553,0x32524547434f484fL,871553,0);
                world=new NexusWorlds.World(profile,new com.google.gson.JsonArray(),new NexusWorlds.Endpoint(Level.OVERWORLD,new BlockPos(4,190,4)));
                var access=(NexusRuntimeProbeAccess)(Object)manager;access.nexus$worlds().put(profile.id(),world);
                var opened=access.nexus$open(world);
                opened.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,false,server);
                dev.govnoshevanie2.async.AsyncMapLootPreservationChecks.targets(opened,checks);
                gift=makeGift();phase("enter");((NexusTargetedRegistryAccess)(Object)manager).nexus$travel(entrant,world);stage=2;
            }
            case 2->{if(entrant==null||entrant.level().dimension()!=profile.dimension())return;
                require(idle==initialIdle&&joins.get(IDLE)==idleJoins,"creating/entering a new Nexus never replaces or rejoins idle ServerPlayer");
                require(joins.get(ENTER)>enterJoins,"entrant alone completed native registry reconfiguration");
                conserved(IDLE,idle);conserved(ENTER,entrant);phase("inside");stage=3;
            }
            case 3->{if(!both("inside"))return;
                requireConnected();require(idle==initialIdle&&joins.get(IDLE)==idleJoins,"idle bystander remained in existing play state while entrant settled in Nexus");
                enterJoins=joins.get(ENTER);idleJoins=joins.get(IDLE);
                // Native inventory change must discover unknown registry references itself.
                phase("catchup");idle.getInventory().setItem(5,gift.copy());capture(IDLE,idle);
                // Both child orders in one native bundle: a safe chat before the
                // registry-dependent item and another chat after it must each replay once.
                idle.connection.send(new net.minecraft.network.protocol.game.ClientboundBundlePacket(List.of(
                        new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(net.minecraft.network.chat.Component.literal("gv2-registry-chat-before"), false),
                        new net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket(5, gift.copy()),
                        new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(net.minecraft.network.chat.Component.literal("gv2-registry-chat-after"), false))));
                idle.inventoryMenu.broadcastFullState();stage=4;
            }
            case 4->{if(!both("catchup"))return;
                requireConnected();require(joins.get(IDLE)>idleJoins,"stale bystander completed its own safe catch-up after receiving new-world gear");
                require(joins.get(ENTER)==enterJoins,"bystander catch-up did not reconfigure already-current entrant");
                conserved(IDLE,idle);conserved(ENTER,entrant);
                require(ItemStack.matches(gift,idle.getInventory().getItem(5)),"new-world enchanted gear conserved after client inventory click roundtrip");
                phase("exit");NexusWorlds.returnToParent(entrant.level(),entrant);stage=5;
            }
            case 5->{if(entrant==null||entrant.level().dimension()!=Level.OVERWORLD)return;
                if(++wait<40)return;
                phase("returned");stage=6;
            }
            case 6->{if(!both("returned"))return;
                requireConnected();require(joins.get(ENTER)==enterJoins,"return to known Overworld did not require a second entrant registry reconfiguration");
                conserved(IDLE,idle);conserved(ENTER,entrant);finish("");
            }
        }
    }
    private void setup(ServerPlayer player,double x){
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);player.setPermanentlyInvulnerable(true);player.getInventory().clearContent();
        player.getInventory().setItem(2,new ItemStack(Items.DIAMOND,7));player.getInventory().setItem(3,new ItemStack(Items.GOLD_INGOT,3));
        player.teleportTo(server.overworld(),x,191,4.5,Set.of(),0,0,false);player.inventoryMenu.broadcastFullState();
    }
    private ItemStack makeGift(){
        var registry=server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        for(var item:List.of(Items.DIAMOND_CHESTPLATE,Items.DIAMOND_HELMET,Items.DIAMOND_LEGGINGS,Items.DIAMOND_BOOTS,Items.DIAMOND_SWORD,Items.BOW,Items.CROSSBOW,Items.DIAMOND_PICKAXE,Items.TRIDENT,Items.SHIELD,Items.FISHING_ROD,Items.SHEARS,Items.FLINT_AND_STEEL)){
            var stack=item.getDefaultInstance();
            var holder=registry.listElements().filter(value->value.key().identifier().getPath().startsWith(profile.key("enchantment/").getPath())&&value.value().isSupportedItem(stack)).findFirst();
            if(holder.isEmpty())continue;enchantment=holder.get().key().identifier().toString();
            var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);enchants.set(holder.get(),1);stack.set(DataComponents.ENCHANTMENTS,enchants.toImmutable());
            NexusArtifacts.refreshLegacy(stack,server);return stack;
        }
        throw new AssertionError("new world supplied no supported generated gear enchantment");
    }
    private void capture(String name,ServerPlayer player){var rows=new ArrayList<ItemStack>();for(int i=0;i<player.getInventory().getContainerSize();i++)rows.add(player.getInventory().getItem(i).copy());inventory.put(name,rows);}
    private void conserved(String name,ServerPlayer player){var expected=inventory.get(name);for(int i=0;i<expected.size();i++)require(ItemStack.matches(expected.get(i),player.getInventory().getItem(i)),name+" inventory slot "+i+" conserved");require(player.containerMenu.getCarried().isEmpty(),name+" cursor empty");}
    private boolean both(String phase){return Files.exists(WORK.resolve("bystander-"+phase+"-done"))&&Files.exists(WORK.resolve("entrant-"+phase+"-done"));}
    private void requireConnected(){require(idle!=null&&entrant!=null&&idle.connection.isAcceptingMessages()&&entrant.connection.isAcceptingMessages(),"both real clients remain connected");}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);if(!checks.contains(message))checks.add(message);}
    private void phase(String name)throws Exception{var data=new LinkedHashMap<String,Object>();data.put("phase",name);if(profile!=null)data.put("dimension",profile.dimension().identifier().toString());if(enchantment!=null)data.put("enchantment",enchantment);var temp=WORK.resolve("phase.tmp");Files.writeString(temp,new Gson().toJson(data));Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);}
    private void finish(String error){finished=true;try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"error",error,"joins",joins)));}catch(Exception failure){throw new RuntimeException(failure);}}
}
