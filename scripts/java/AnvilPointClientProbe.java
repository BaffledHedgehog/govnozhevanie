package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Real vanilla menu prediction, regular/shift extraction, inventory reconciliation and XP packets. */
public final class AnvilPointClientProbe implements ClientModInitializer {
    final Map<String,Object> checks=new LinkedHashMap<>();
    final ArrayList<String> failures=new ArrayList<>();
    int ticks,phase,phaseTick,firstMenu,paidMenu;
    double before,after;
    long expectedPrice;
    boolean done,paidLabelWatchStarted;
    int paidLabelStableTicks;
    int armorIndex,armorMenu;
    final String[] armorNames={"helmet","chestplate","leggings","boots"};
    net.minecraft.world.item.ItemStack armorPreview;
    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private void tick(Minecraft mc) {
        if(done)return;
        if(++ticks>1600){failures.add("timeout phase="+phase+",armor="+armorIndex);finish(mc);return;}
        var server=mc.getCurrentServer();if(server!=null)server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.overlay()!=null)return;
        if(phase==13){
            if(++phaseTick<20)return;
            try {
                if(!(mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen)){
                    mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));phaseTick=0;return;
                }
                int count=0;
                for(int i=0;i<mc.player.getInventory().getContainerSize();i++){
                    var stack=mc.player.getInventory().getItem(i);
                    if(armorModel().equals(stack.get(DataComponents.ITEM_MODEL))){count+=stack.getCount();check(armorCheck("inventory_damage"),stack.getDamageValue()==0);}
                }
                check(armorCheck("inventory_exactly_one"),count==1);
                check(armorCheck("inventory_resource"),mc.getResourceManager().getResource(
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("govnoshevanie2","items/advanced_"+armorNames[armorIndex]+".json")).isPresent());
                Screenshot.grab(mc.gameDirectory,"anvil-advanced-"+armorNames[armorIndex]+"-inventory.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                if(++armorIndex==4){
                    Files.writeString(mc.gameDirectory.toPath().resolve("anvil-armor-iron.flag"),"ready");
                    phase=14;phaseTick=0;return;
                }
                requestArmor(mc);phase=10;phaseTick=0;
            }catch(Throwable e){failures.add(e.toString());finish(mc);}
            return;
        }
        if(!(mc.player.containerMenu instanceof AnvilMenu menu))return;
        if(++phaseTick<10)return;
        try {
            if(phase==0 && menu.getSlot(0).hasItem()) {
                firstMenu=menu.containerId;
                ((dev.govnoshevanie2.clientprobe.mixin.AnvilScreenNameProbeAccess) mc.gui.screen())
                        .gv2$name().setValue("Anvil probe");
                next();
            } else if(phase==1 && menu.getSlot(2).hasItem()) {
                check("rename_client_level_zero",mc.player.experienceLevel==0);
                check("no_native_level_cost",menu.getCost()==0);
                Screenshot.grab(mc.gameDirectory,"anvil-free.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                mc.gameMode.handleContainerInput(menu.containerId,2,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==2 && menu.getCarried().is(Items.IRON_SWORD)) {
                check("free_rename_authoritative_cursor",menu.getCarried().get(DataComponents.CUSTOM_NAME).getString().equals("Anvil probe"));
                check("rename_consumed_no_experience",mc.player.experienceLevel==0&&mc.player.experienceProgress==0);
                mc.gameMode.handleContainerInput(menu.containerId,2,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==3) {
                check("repeated_pickup_no_duplicate",swords(mc,menu)==1);
                mc.gameMode.handleContainerInput(menu.containerId,3,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==4 && menu.getCarried().isEmpty()) {
                dev.govnoshevanie2.probe.AnvilLabelState.clearTooExpensiveRendered();
                Files.writeString(mc.gameDirectory.toPath().resolve("anvil-paid.flag"),"ready");next();
            } else if(phase==5 && menu.containerId!=firstMenu && menu.getSlot(2).hasItem() && mc.player.experienceLevel==100) {
                if(menu.getCost()<=39){paidLabelWatchStarted=false;paidLabelStableTicks=0;return;}
                if(!paidLabelWatchStarted){
                    dev.govnoshevanie2.probe.AnvilLabelState.clearTooExpensiveRendered();
                    paidLabelWatchStarted=true;
                    paidLabelStableTicks=0;
                    return;
                }
                if(++paidLabelStableTicks<5)return;
                paidMenu=menu.containerId;
                before=points(mc);checks.put("points_before",before);
                check("true_native_cost_synchronized",menu.getCost()>39);
                expectedPrice=previewPrice(menu);
                checks.put("preview_price_points",expectedPrice);
                check("exact_point_price_in_preview_tooltip",expectedPrice>0);
                check("high_cost_label_uses_resource_translation",
                        priceLabel(dev.govnoshevanie2.probe.AnvilLabelState.expensiveLabel()));
                Screenshot.grab(mc.gameDirectory,"anvil-paid.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                var screen=(dev.govnoshevanie2.clientprobe.mixin.AnvilScreenProbeAccess)mc.gui.screen();
                var resultSlot=menu.getSlot(2);
                boolean clicked=mc.gui.screen().mouseClicked(new net.minecraft.client.input.MouseButtonEvent(
                        screen.gv2$leftPos()+resultSlot.x+8,screen.gv2$topPos()+resultSlot.y+8,
                        new net.minecraft.client.input.MouseButtonInfo(
                                com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT,0)),false);
                check("native_anvil_screen_accepted_result_click",clicked);
                next();
            } else if(phase==6 && menu.getCarried().is(Items.IRON_SWORD) && phaseTick>=30) {
                after=points(mc);checks.put("points_after",after);
                check("high_cost_pickup_consumed_inputs",!menu.getSlot(0).hasItem()&&!menu.getSlot(1).hasItem());
                check("full_actual_cost_charged",Math.abs(before-after-expectedPrice)<.01);
                mc.gameMode.handleContainerInput(menu.containerId,3,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==7 && phaseTick>=20) {
                check("result_taken_once",swords(mc,menu)==1);
                check("rename_points_unchanged_after_high_cost",Math.abs(points(mc)-after)<.01);
                Files.writeString(mc.gameDirectory.toPath().resolve("anvil-unaffordable.flag"),"ready");next();
            } else if(phase==8 && menu.containerId!=paidMenu && menu.getSlot(0).hasItem()
                    && menu.getSlot(1).hasItem() && mc.player.experienceLevel==130) {
                if(menu.getCost()<=130){paidLabelWatchStarted=false;paidLabelStableTicks=0;return;}
                if(!paidLabelWatchStarted){
                    dev.govnoshevanie2.probe.AnvilLabelState.clearTooExpensiveRendered();
                    paidLabelWatchStarted=true;paidLabelStableTicks=0;return;
                }
                if(++paidLabelStableTicks<5)return;
                expectedPrice=previewPrice(menu);
                before=points(mc);
                var helmetOutput=menu.getSlot(2).getItem();
                check("helmet_cost_uses_true_native_levels",menu.getCost()>130);
                checks.put("helmet_preview_has_result",!helmetOutput.isEmpty());
                checks.put("helmet_preview_item",helmetOutput.toString());
                checks.put("helmet_preview_price_points",expectedPrice);
                check("helmet_preview_contains_exact_price_line",expectedPrice>0);
                check("helmet_preview_shows_exact_absolute_points",expectedPrice>before);
                check("helmet_expensive_label_translation_applied",
                        priceLabel(dev.govnoshevanie2.probe.AnvilLabelState.expensiveLabel()));
                check("client_result_slot_blocks_unaffordable_take",!menu.getSlot(2).mayPickup(mc.player));
                Screenshot.grab(mc.gameDirectory,"anvil-unaffordable.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                mc.gameMode.handleContainerInput(menu.containerId,2,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==9 && phaseTick>=30) {
                after=points(mc);
                check("unaffordable_helmet_click_did_not_subtract_xp",Math.abs(before-after)<.01);
                check("unaffordable_helmet_click_kept_preview_and_inputs",menu.getCarried().isEmpty()
                        &&menu.getSlot(2).hasItem()&&menu.getSlot(0).getItem().getCount()==1
                        &&menu.getSlot(1).getItem().getCount()==1);
                requestArmor(mc);next();
            } else if(phase==10 && menu.containerId!=armorMenu && menu.getSlot(0).hasItem() && menu.getSlot(1).hasItem()) {
                armorMenu=menu.containerId;
                var input=menu.getSlot(0).getItem();var material=menu.getSlot(1).getItem();
                check(armorCheck("input_model"),armorModel().equals(input.get(DataComponents.ITEM_MODEL)));
                check(armorCheck("repair_material"),material.is(Items.IRON_INGOT)&&input.get(DataComponents.REPAIRABLE).isValidRepairItem(material));
                var predicted=new AnvilMenu(0,mc.player.getInventory(),net.minecraft.world.inventory.ContainerLevelAccess.NULL);
                predicted.getSlot(0).set(input.copy());predicted.getSlot(1).set(material.copy());predicted.createResult();
                check(armorCheck("vanilla_prediction"),predicted.getSlot(2).hasItem()&&predicted.getSlot(2).getItem().getDamageValue()==0);
                check(armorCheck("visible_preview"),menu.getSlot(2).hasItem()&&menu.getSlot(2).getItem().getDamageValue()==0);
                armorPreview=menu.getSlot(2).getItem().copy();
                check(armorCheck("preview_model"),armorModel().equals(armorPreview.get(DataComponents.ITEM_MODEL)));
                before=points(mc);expectedPrice=previewPrice(menu);
                check(armorCheck("price"),expectedPrice>0);
                Screenshot.grab(mc.gameDirectory,"anvil-advanced-"+armorNames[armorIndex]+"-preview.png",mc.gameRenderer.mainRenderTarget(),1,c->{});
                mc.gameMode.handleContainerInput(menu.containerId,2,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==11 && phaseTick>=30) {
                check(armorCheck("pickup"),armorModel().equals(menu.getCarried().get(DataComponents.ITEM_MODEL))&&menu.getCarried().getDamageValue()==0);
                check(armorCheck("inputs_consumed"),!menu.getSlot(0).hasItem()&&!menu.getSlot(1).hasItem()&&!menu.getSlot(2).hasItem());
                check(armorCheck("xp_once"),Math.abs(before-points(mc)-expectedPrice)<.01);
                mc.gameMode.handleContainerInput(menu.containerId,3,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==12 && phaseTick>=20) {
                check(armorCheck("cursor_cleared"),menu.getCarried().isEmpty());
                mc.player.closeContainer();next();
            } else if(phase==14 && menu.containerId!=armorMenu && menu.getSlot(0).hasItem() && menu.getSlot(1).hasItem() && phaseTick>=40) {
                check("advanced_armor_real_iron_no_stable_ghost",!menu.getSlot(2).hasItem()&&menu.getCost()==0);
                before=points(mc);
                mc.gameMode.handleContainerInput(menu.containerId,2,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==15 && phaseTick>=30) {
                check("advanced_armor_real_iron_no_pickup",menu.getCarried().isEmpty()&&!menu.getSlot(2).hasItem());
                check("advanced_armor_real_iron_inputs_preserved",menu.getSlot(0).hasItem()&&menu.getSlot(1).getItem().getCount()==2);
                check("advanced_armor_real_iron_no_xp_charge",Math.abs(points(mc)-before)<.01);
                finish(mc);
            }
        } catch(Throwable e){failures.add(e.toString());finish(mc);}
    }
    private void next(){phase++;phaseTick=0;}
    private String armorCheck(String suffix){return "advanced_"+armorNames[armorIndex]+"_"+suffix;}
    private net.minecraft.resources.Identifier armorModel(){return net.minecraft.resources.Identifier.fromNamespaceAndPath("govnoshevanie2","advanced_"+armorNames[armorIndex]);}
    private void requestArmor(Minecraft mc)throws Exception{Files.writeString(mc.gameDirectory.toPath().resolve("anvil-armor-"+armorIndex+".flag"),"ready");}
    private void check(String name,boolean pass){checks.put(name,pass);if(!pass)failures.add(name);}
    private static int swords(Minecraft mc,AnvilMenu menu){
        int n=menu.getCarried().is(Items.IRON_SWORD)?menu.getCarried().getCount():0;
        for(int i=0;i<mc.player.getInventory().getContainerSize();i++){
            var stack=mc.player.getInventory().getItem(i);if(stack.is(Items.IRON_SWORD))n+=stack.getCount();
        }
        return n;
    }
    private static double points(Minecraft mc){
        long l=mc.player.experienceLevel;
        long base=l<=15?l*l+6*l:l<=30?(5*l*l-81*l+720)/2:(9*l*l-325*l+4440)/2;
        return base+(double)mc.player.experienceProgress*mc.player.getXpNeededForNextLevel();
    }
    private static long previewPrice(AnvilMenu menu){
        var lore=menu.getSlot(2).getItem().get(DataComponents.LORE);
        if(lore==null)return -1;
        for(var line:lore.lines()) {
            long price=priceFromComponent(line);
            if(price>=0)return price;
        }
        return -1;
    }
    private static long priceFromComponent(net.minecraft.network.chat.Component component){
        if(component.getContents() instanceof TranslatableContents translated
                &&translated.getKey().equals("text.govnoshevanie2.anvil.xp_cost")
                &&translated.getArgs().length==1&&translated.getArgs()[0] instanceof Number value)
            return value.longValue();
        for(var sibling:component.getSiblings()) {
            long price=priceFromComponent(sibling);
            if(price>=0)return price;
        }
        if(component.getContents() instanceof TranslatableContents translated)for(var arg:translated.getArgs())
            if(arg instanceof net.minecraft.network.chat.Component nested) {
                long price=priceFromComponent(nested);
                if(price>=0)return price;
            }
        return -1;
    }
    private static boolean priceLabel(String text){
        return "Price in tooltip".equals(text)||"Цена - в подсказке".equals(text);
    }
    private void finish(Minecraft mc){
        done=true;checks.put("status",failures.isEmpty()?"PASS":"FAIL");checks.put("failures",failures);checks.put("ticks",ticks);
        try{Files.writeString(mc.gameDirectory.toPath().resolve("anvil-client.json"),new Gson().toJson(checks));}catch(Exception e){e.printStackTrace();}
        System.out.println("GV2_ANVIL_CLIENT "+checks);mc.stop();
    }
}
