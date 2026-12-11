package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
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
    int ticks,phase,phaseTick,firstMenu;
    double before,after;
    boolean done,paidLabelWatchStarted;
    int paidLabelStableTicks;
    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private void tick(Minecraft mc) {
        if(done)return;
        if(++ticks>800){failures.add("timeout phase="+phase);finish(mc);return;}
        var server=mc.getCurrentServer();if(server!=null)server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.overlay()!=null)return;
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
                if(menu.getCost()!=39){paidLabelWatchStarted=false;paidLabelStableTicks=0;return;}
                if(!paidLabelWatchStarted){
                    dev.govnoshevanie2.probe.AnvilLabelState.clearTooExpensiveRendered();
                    paidLabelWatchStarted=true;
                    paidLabelStableTicks=0;
                    return;
                }
                if(++paidLabelStableTicks<5)return;
                before=points(mc);checks.put("points_before",before);
                check("over_40_full_operation_has_safe_client_cost",menu.getCost()==39);
                check("too_expensive_label_threshold_not_triggered",menu.getCost()<40);
                check("too_expensive_label_not_rendered",
                        !dev.govnoshevanie2.probe.AnvilLabelState.tooExpensiveRendered());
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
                check("full_actual_cost_of_3333_points_charged",Math.abs(before-after-3333)<.01);
                mc.gameMode.handleContainerInput(menu.containerId,3,0,ContainerInput.PICKUP,mc.player);next();
            } else if(phase==7 && phaseTick>=20) {
                check("result_taken_once",swords(mc,menu)==1);
                check("rename_points_unchanged_after_high_cost",Math.abs(points(mc)-after)<.01);
                finish(mc);
            }
        } catch(Throwable e){failures.add(e.toString());finish(mc);}
    }
    private void next(){phase++;phaseTick=0;}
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
    private void finish(Minecraft mc){
        done=true;checks.put("status",failures.isEmpty()?"PASS":"FAIL");checks.put("failures",failures);checks.put("ticks",ticks);
        try{Files.writeString(mc.gameDirectory.toPath().resolve("anvil-client.json"),new Gson().toJson(checks));}catch(Exception e){e.printStackTrace();}
        System.out.println("GV2_ANVIL_CLIENT "+checks);mc.stop();
    }
}
