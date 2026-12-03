package dev.govnoshevanie2;
import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import java.nio.file.*;
/** Uses Minecraft-local controls and protocol only; no OS input/focus changes. */
public final class AdvancedArmorClientProbe implements ClientModInitializer {
    final Path work=Path.of(System.getProperty("gv2.effectWork"));int stage=-1,wait,age,menuStep;boolean captured,stopped,anvilClicked;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(client->{if(stopped)return;try{
        if(++age>1600)throw new AssertionError("armor client timeout");if(client.player==null || client.level==null)return;
        Path path=work.resolve("armor-stage.json");if(!Files.exists(path))return;var data=JsonParser.parseString(Files.readString(path)).getAsJsonObject();int next=data.get("stage").getAsInt();
        if(next!=stage){stage=next;wait=0;captured=false;if(stage==0)client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);if(stage>=2 && stage<=4){if(client.gui.screen()!=null)client.gui.screen().onClose();client.options.setCameraType(CameraType.FIRST_PERSON);}}
        wait++;
        if(stage==6){stopped=true;Files.writeString(work.resolve("armor-render-client.json"),"{\"status\":\"PASS\",\"real_dialog_clicks\":true,\"passive_fov_unchanged\":true,\"native_client_gliding\":true}");client.stop();return;}
        if(stage==0 && wait>30 && !captured){
            for(var slot:new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET}){
                String part=switch(slot){case HEAD->"helmet";case CHEST->"chestplate";case LEGS->"leggings";default->"boots";};
                if(!Identifier.fromNamespaceAndPath("govnoshevanie2","advanced_"+part).equals(client.player.getItemBySlot(slot).get(DataComponents.ITEM_MODEL)))throw new AssertionError("missing armor wire model "+part);
            }capture(client,"advanced-armor.png");
        }
        if(stage==1 && client.gui.screen() instanceof DialogScreen<?> && wait>10){
            if(wait==20)Files.writeString(work.resolve("armor-dialog-widgets.txt"),buttons(client.gui.screen()).stream().map(button->button.getMessage().getString()+" / "+button.getMessage().getContents().getClass()).collect(java.util.stream.Collectors.joining("\n")));
            String wanted=menuStep==0?"item.govnoshevanie2.advanced_helmet":"text.govnoshevanie2.armor_configurator.night_vision";
            for(var button:buttons(client.gui.screen()))if((button.getMessage().getContents() instanceof TranslatableContents text && text.getKey().equals(wanted)) || button.getMessage().getString().startsWith(Component.translatable(wanted).getString())){
                if(menuStep==0){Screenshot.grab(client.gameDirectory,"advanced-configurator.png",client.gameRenderer.mainRenderTarget(),1,result->{});}
                button.onPress(new KeyEvent(257,0,0));menuStep++;wait=0;break;
            }
        }
        if(stage==2 && wait>10 && !captured){if(!client.player.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION))throw new AssertionError("dialog toggle did not reach vanilla client");Files.writeString(work.resolve("armor-captured-2"),"ready");captured=true;}
        if(stage==3 && wait>35 && !captured){
            if(Math.abs(client.player.getAbilities().getWalkingSpeed()-.1f)>.0001)throw new AssertionError("passive scope changed FOV denominator");
            var target=client.level.getEntity(data.get("cow").getAsInt());if(target==null || !target.isCurrentlyGlowing())throw new AssertionError("passive helmet highlight absent: target="+target+" camera="+client.player.position()+" look="+client.player.getLookAngle());
            capture(client,"advanced-passive-vision-hud.png");
        }
        if(stage==4 && wait==4){
            if(!client.player.getItemBySlot(EquipmentSlot.LEGS).has(DataComponents.GLIDER))throw new AssertionError("glider component missing on vanilla wire");
            boolean started=client.player.tryToStartFallFlying();Files.writeString(work.resolve("armor-glide-debug.txt"),"started="+started+" grounded="+client.player.onGround()+" pos="+client.player.position()+" nativelegglide="+net.minecraft.world.entity.LivingEntity.canGlideUsing(client.player.getItemBySlot(EquipmentSlot.LEGS),EquipmentSlot.LEGS));
            if(started)client.player.connection.send(new ServerboundPlayerCommandPacket(client.player,ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }
        if(stage==5 && client.player.containerMenu instanceof net.minecraft.world.inventory.AnvilMenu menu && wait>15){
            var enchantment=client.level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION);
            if(!anvilClicked){
                if(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(enchantment,menu.getSlot(2).getItem())!=8)throw new AssertionError("vanilla client anvil output is not Protection VIII");
                client.gameMode.handleContainerInput(menu.containerId,2,0,net.minecraft.world.inventory.ContainerInput.PICKUP,client.player);anvilClicked=true;wait=0;
            }else if(!captured){
                if(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(enchantment,menu.getCarried())!=8)throw new AssertionError("anvil cursor result desynchronized");
                capture(client,"advanced-anvil.png");
            }
        }
        if(stage==4 && wait>6 && client.player.isFallFlying() && !captured)capture(client,"advanced-gliding.png");
    }catch(Throwable failure){failure.printStackTrace();stopped=true;try{Files.writeString(work.resolve("armor-client-error"),failure.toString());}catch(Exception ignored){}client.stop();}});}
    static java.util.List<AbstractButton> buttons(net.minecraft.client.gui.components.events.ContainerEventHandler root){
        var result=new java.util.ArrayList<AbstractButton>();
        for(var child:root.children()){if(child instanceof AbstractButton button)result.add(button);if(child instanceof net.minecraft.client.gui.components.events.ContainerEventHandler nested)result.addAll(buttons(nested));}
        return result;
    }
    void capture(Minecraft client,String name){captured=true;int at=stage;Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,result->{try{Files.writeString(work.resolve("armor-captured-"+at),"ready");}catch(Exception failure){throw new RuntimeException(failure);}});}
}
