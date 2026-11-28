package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;
import java.nio.file.Files;
import java.util.*;

/** Opens a real village chest, moves the journals/ingredients and reads both engineer pages. */
public final class StoryDiscoveryClientProbe implements ClientModInitializer {
    private int ticks,joined=-1,phase,at;private boolean cursor,book1,book2,tab;private int moved,ping;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(c->{
        if(c.player==null||c.level==null){if(++ticks>1800)finish(c,false,"join timeout");return;}
        if(joined<0)joined=ticks;int age=++ticks-joined;
        if(age>900){finish(c,false,"phase timeout "+phase);return;}
        if(age<140)return;
        c.player.setYRot(180);c.player.setXRot(24);
        if(phase==0){if(c.gui.screen() instanceof AbstractContainerScreen<?> screen){phase=1;at=age;}else if(age%20==0)c.gameMode.useItemOn(c.player,InteractionHand.MAIN_HAND,new BlockHitResult(new Vec3(8.5,180.5,8.5),Direction.UP,new BlockPos(8,180,8),false));return;}
        if(phase==1 && c.gui.screen() instanceof AbstractContainerScreen<?> screen && age-at>10){
            int slot=-1;for(int i=0;i<27;i++)if(engineer(screen.getMenu().slots.get(i).getItem())){slot=i;break;}
            if(slot>=0){click(c,screen,slot,ContainerInput.PICKUP);phase=2;at=age;}return;
        }
        if(phase==2 && c.gui.screen() instanceof AbstractContainerScreen<?> screen && age-at>15){
            cursor=engineer(screen.getMenu().getCarried());if(!cursor){finish(c,false,"engineer missing on cursor");return;}
            for(int i=27;i<screen.getMenu().slots.size();i++)if(screen.getMenu().slots.get(i).getItem().isEmpty()){click(c,screen,i,ContainerInput.PICKUP);break;}
            phase=3;at=age;return;
        }
        if(phase==3 && c.gui.screen() instanceof AbstractContainerScreen<?> screen && age-at>10){
            for(int i=0;i<27;i++){var stack=screen.getMenu().slots.get(i).getItem();var model=stack.get(DataComponents.ITEM_MODEL);if(stack.get(DataComponents.WRITTEN_BOOK_CONTENT)!=null || model!=null && model.getNamespace().equals("govnoshevanie2")&&List.of("transforming_lens","serenotenous_shard","serenotenous_orb").contains(model.getPath())){click(c,screen,i,ContainerInput.QUICK_MOVE);moved++;at=age;return;}}
            c.player.closeContainer();phase=4;at=age;return;
        }
        if(phase==4 && age-at>30){int slot=-1;for(int i=0;i<9;i++)if(engineer(c.player.getInventory().getItem(i)))slot=i;
            if(slot<0){for(int i=9;i<c.player.getInventory().getContainerSize();i++)if(engineer(c.player.getInventory().getItem(i))){c.gameMode.handleContainerInput(c.player.inventoryMenu.containerId,i,0,ContainerInput.SWAP,c.player);at=age;return;}finish(c,false,"engineer not in inventory");return;}
            c.player.getInventory().setSelectedSlot(slot);c.gameMode.useItem(c.player,InteractionHand.MAIN_HAND);phase=5;at=age;return;
        }
        if(phase==5 && c.gui.screen() instanceof BookViewScreen screen && age-at>20){capture(c,"engineer-notes-page1.png");book1=true;screen.setPage(1);phase=6;at=age;return;}
        if(phase==6 && c.gui.screen() instanceof BookViewScreen && age-at>20){capture(c,"engineer-notes-page2.png");book2=true;phase=7;at=age;return;}
        if(phase==7 && age-at>20){c.gui.setScreen(null);c.options.keyPlayerList.setDown(true);phase=8;at=age;return;}
        if(phase==8 && age-at>30){var objective=c.level.getScoreboard().getDisplayObjective(net.minecraft.world.scores.DisplaySlot.LIST);var score=objective==null?null:c.level.getScoreboard().getPlayerScoreInfo(c.player,objective);var info=c.getConnection().getPlayerInfo(c.player.getUUID());tab=score!=null&&score.numberFormat() instanceof net.minecraft.network.chat.numbers.FixedFormat f&&f.value().getString().codePoints().anyMatch(cp->cp>=0xE000&&cp<=0xE004)&&f.value().getString().codePoints().anyMatch(cp->cp>=0xE100&&cp<=0xE109)&&(info.getTabListDisplayName()==null||info.getTabListDisplayName().getString().equals(c.player.getGameProfile().name()));ping=score==null?-1:score.value();capture(c,"tab-health-ping-tps.png");phase=9;at=age;return;}
        if(phase==9 && age-at>20)finish(c,cursor&&book1&&book2&&moved==4&&tab,"completed");
    });}
    private static void click(Minecraft c,AbstractContainerScreen<?> s,int slot,ContainerInput type){c.gameMode.handleContainerInput(s.getMenu().containerId,slot,0,type,c.player);}
    private static boolean engineer(ItemStack stack){var book=stack.get(DataComponents.WRITTEN_BOOK_CONTENT);if(book==null||book.pages().isEmpty())return false;var page=book.pages().getFirst().raw();return page.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t&&t.getKey().equals("story.govnoshevanie2.engineer.before")||page.getString().startsWith("\u041a\u0443\u0437\u043d\u0435\u0446");}
    private static void capture(Minecraft c,String name){Screenshot.grab(c.gameDirectory,name,c.gameRenderer.mainRenderTarget(),1,result->{});}
    private void finish(Minecraft c,boolean passed,String reason){c.options.keyPlayerList.setDown(false);try{Files.writeString(c.gameDirectory.toPath().resolve("story-discovery-client.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",passed?"PASS":"FAIL","reason",reason,"engineer_on_cursor",cursor,"first_page",book1,"second_page",book2,"other_journal_and_ingredients_moved",moved,"tab_hearts_numeric_ping_and_plain_name",tab,"tab_ping",ping)));}catch(Exception e){e.printStackTrace();}c.stop();}
}
