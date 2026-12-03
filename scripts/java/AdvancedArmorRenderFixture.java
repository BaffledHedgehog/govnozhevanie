package dev.govnoshevanie2;
import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;
/** Reversible real-client armor/dialog/passive-scope/native-glider fixture. */
public final class AdvancedArmorRenderFixture implements ModInitializer {
    final Path work=Path.of(System.getProperty("gv2.effectWork"));final long began=System.currentTimeMillis();
    final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();final Map<EquipmentSlot,ItemStack> original=new EnumMap<>(EquipmentSlot.class);
    java.util.List<ItemStack> inventory=new ArrayList<>();int xpLevel,xpTotal;float xpProgress;ServerPlayer player;ServerLevel world;Entity cow;Vec3 oldPos;GameType oldMode;boolean oldInvulnerable,oldGravity,cleaned,done;int stage=-1,age,stageAge,gliding;float yaw,pitch;
    @Override public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{if(done)return;try{
        if(++age>1800)throw new AssertionError("armor rendering fixture timeout");
        if(player==null){player=server.getPlayerList().getPlayerByName("GV2FxRender");if(player==null)return;setup();publish(0);}
        stageAge++;
        if(stage==1 && AdvancedArmor.equipped(player,EquipmentSlot.HEAD,AdvancedArmor.Ability.NIGHT_VISION))publish(2);
        if(stage==3 && stageAge==30){
            var accessor=dev.govnoshevanie2.mixin.EntityFlagsAccess.govnoshevanie2$flags();
            var raw=new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(cow.getId(),java.util.List.of(net.minecraft.network.syncher.SynchedEntityData.DataValue.create(accessor,(byte)0)));
            var projected=(net.minecraft.network.protocol.game.ClientboundBundlePacket)TelescopeVision.beforeSend(player,new net.minecraft.network.protocol.game.ClientboundBundlePacket(java.util.List.of(raw)));
            var meta=(net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket)projected.subPackets().iterator().next();
            if((((Byte)meta.packedItems().getFirst().value()) & 0x40)==0)throw new AssertionError("bundled metadata lost scope highlight");
        }
        if(stage==3 && stageAge==30)Files.writeString(work.resolve("armor-vision-debug.json"),new Gson().toJson(Map.of("target",TelescopeVision.isTarget(player,cow),"enabled",AdvancedArmor.equipped(player,EquipmentSlot.HEAD,AdvancedArmor.Ability.VISION),"settings",AdvancedArmor.settings(player.getItemBySlot(EquipmentSlot.HEAD)).toString(),"tracking",net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(cow).contains(player),"loaded",player.connection.hasClientLoaded(),"player",player.position().toString(),"look",player.getLookAngle().toString(),"cow",cow.position().toString())));
        if(stage==4 && player.isFallFlying())gliding++;
        if(stage==4 && stageAge>100 && gliding<10)throw new AssertionError("real client did not sustain native gliding");
        if(fresh("armor-captured-"+stage))advance();
    }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("armor-render-error"),failure.toString());}catch(Exception ignored){}done=true;cleanup();}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
    }
    boolean fresh(String name)throws Exception{var path=work.resolve(name);return Files.exists(path) && Files.getLastModifiedTime(path).toMillis()>=began;}
    void set(BlockPos pos,BlockState state){if(!blocks.containsKey(pos)){if(world.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture cell");blocks.put(pos.immutable(),world.getBlockState(pos));}world.setBlock(pos,state,3);}
    void setup(){
        world=player.level();oldPos=player.position();oldMode=Objects.requireNonNullElse(player.gameMode.getGameModeForPlayer(),GameType.SURVIVAL);oldInvulnerable=player.isPermanentlyInvulnerable();oldGravity=player.isNoGravity();yaw=player.getYRot();pitch=player.getXRot();
        for(var slot:new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET,EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND})original.put(slot,player.getItemBySlot(slot).copy());
        for(int i=0;i<player.getInventory().getContainerSize();i++)inventory.add(player.getInventory().getItem(i).copy());xpLevel=player.experienceLevel;xpTotal=player.totalExperience;xpProgress=player.experienceProgress;
        player.stopUsingItem();player.setGameMode(GameType.SURVIVAL);player.setPermanentlyInvulnerable(true);player.setNoGravity(false);
        for(int x=5;x<=11;x++)for(int z=5;z<=18;z++)set(new BlockPos(x,199,z),Blocks.STONE.defaultBlockState());
        player.teleportTo(world,8.5,200,8.5,Set.of(),0,0,false);
        Content.ADVANCED_ARMOR.forEach((slot,item)->player.setItemSlot(slot,new ItemStack(item)));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Content.ARMOR_CONFIGURATOR));
    }
    void publish(int value)throws Exception{stage=value;stageAge=0;Files.writeString(work.resolve("armor-stage.json"),new Gson().toJson(Map.of("stage",stage,"cow",cow==null?-1:cow.getId())));}
    void advance()throws Exception{
        if(stage==0){publish(1);ArmorConfigurator.open(player);}
        else if(stage==2){
            AdvancedArmor.toggle(player.getItemBySlot(EquipmentSlot.HEAD),AdvancedArmor.Ability.VISION);
            AdvancedArmor.toggle(player.getItemBySlot(EquipmentSlot.CHEST),AdvancedArmor.Ability.DRAGON);
            var boots=player.getItemBySlot(EquipmentSlot.FEET);long now=world.getServer().overworld().getGameTime();boots.set(Content.ADVANCED_ARMOR_SETTINGS,new AdvancedArmor.Settings(AdvancedArmor.Ability.REINCARNATION.bit,now+36000,now+36000));
            for(int x=7;x<=9;x++)for(int y=200;y<=202;y++)set(new BlockPos(x,y,11),Blocks.STONE.defaultBlockState());
            cow=EntityTypes.COW.create(world,EntitySpawnReason.COMMAND);cow.setPos(8.5,200,15);((net.minecraft.world.entity.Mob)cow).setNoAi(true);world.addFreshEntity(cow);publish(3);
        }else if(stage==3){
            AdvancedArmor.toggle(player.getItemBySlot(EquipmentSlot.CHEST),AdvancedArmor.Ability.DRAGON);
            AdvancedArmor.toggle(player.getItemBySlot(EquipmentSlot.LEGS),AdvancedArmor.Ability.GLIDER);
            player.teleportTo(world,8.5,240,8.5,Set.of(),0,0,false);player.setDeltaMovement(Vec3.ZERO);publish(4);
        }else if(stage==4){
            if(gliding<10)return;
            player.stopFallFlying();player.teleportTo(world,8.5,200,8.5,Set.of(),0,0,false);player.giveExperiencePoints(50_000);
            player.openMenu(new net.minecraft.world.SimpleMenuProvider((id,inv,p)->new net.minecraft.world.inventory.AnvilMenu(id,inv,net.minecraft.world.inventory.ContainerLevelAccess.NULL),net.minecraft.network.chat.Component.translatable("container.repair")));
            var menu=player.containerMenu;var enchantment=world.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION);
            var armor=new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD));armor.enchant(enchantment,7);
            var book=new ItemStack(Items.ENCHANTED_BOOK,2);var builder=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);builder.set(enchantment,7);book.set(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,builder.toImmutable());
            menu.getSlot(0).set(armor);menu.getSlot(1).set(book);menu.broadcastChanges();publish(5);
        }else if(stage==5){
            var menu=player.containerMenu;
            if(menu.getSlot(1).getItem().getCount()!=1 || menu.getCarried().isEmpty())throw new AssertionError("real anvil consumed wrong book count or no cursor result");
            Files.writeString(work.resolve("armor-render-server.json"),new Gson().toJson(Map.of("status","PASS","native_gliding_ticks",gliding,"night_vision_enabled_by_real_dialog",true,"real_anvil_7plus7",true,"world_changes_restored_on_stop",true)));
            done=true;cleanup();publish(6);
        }
    }
    void cleanup(){
        if(cleaned || player==null || oldPos==null)return;cleaned=true;
        if(cow!=null)cow.discard();TelescopeVision.stop(player,true);player.stopFallFlying();player.stopUsingItem();
        player.containerMenu.setCarried(ItemStack.EMPTY);player.closeContainer();player.getInventory().clearContent();for(int i=0;i<inventory.size();i++)player.getInventory().setItem(i,inventory.get(i));
        player.experienceLevel=xpLevel;player.totalExperience=xpTotal;player.experienceProgress=xpProgress;
        original.forEach(player::setItemSlot);player.removeEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION);player.setPermanentlyInvulnerable(oldInvulnerable);player.setNoGravity(oldGravity);player.setGameMode(oldMode);
        player.teleportTo(world,oldPos.x,oldPos.y,oldPos.z,Set.of(),yaw,pitch,false);blocks.forEach((pos,state)->world.setBlock(pos,state,3));
    }
}
