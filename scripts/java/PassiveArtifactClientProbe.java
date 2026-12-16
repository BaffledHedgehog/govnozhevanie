import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import java.nio.file.*;
import java.util.*;

/** Compiled against vanilla plus Fabric lifecycle only: no production mod classes. */
public final class PassiveArtifactClientProbe implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.artifactWork"));
    private static final int[] USABLE={1,2,3,4,5,6,10,11,12,13,14,15};
    private final List<String> checks=new ArrayList<>(),captures=new ArrayList<>();
    private int age,ticks,step,firstMenu=-1;private String phase="";private boolean finished,pending,ready;
    private ItemStack anvilPreview;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft client){if(finished)return;try{
        if(++age>4800)throw new AssertionError("client timeout phase="+phase+" screen="+client.gui.screen());
        if(Files.exists(WORK.resolve("abort.txt")))throw new AssertionError(Files.readString(WORK.resolve("abort.txt")));
        if(client.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen)throw new AssertionError("native client disconnected");
        if(client.getCurrentServer()!=null)client.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(client.player==null||client.level==null||client.gui.overlay()!=null)return;
        if(!ready){if(client.gui.screen()!=null)return;Files.writeString(WORK.resolve("client-ready"),"ready");ready=true;}
        var path=WORK.resolve("phase.json");if(!Files.exists(path))return;
        JsonObject data;try{data=JsonParser.parseString(Files.readString(path)).getAsJsonObject();}catch(NoSuchFileException|AccessDeniedException race){return;}
        String next=data.get("phase").getAsString();if(!next.equals(phase)){phase=next;ticks=0;step=0;pending=false;}
        if(phase.equals("done")){finish(client,"");return;}
        if(++ticks<20||pending)return;
        if(phase.equals("open")){
            if(step==0){if(client.gui.screen()!=null)return;client.gameMode.useItem(client.player,InteractionHand.MAIN_HAND);step++;ticks=0;return;}
            if(!(client.player.containerMenu instanceof ChestMenu menu))return;
            require(menu.getRowCount()==2,"native GENERIC_9x2 menu decoded");firstMenu=menu.containerId;ack();return;
        }
        if(phase.equals("reopen")){
            if(step==0){client.player.closeContainer();client.player.getInventory().setSelectedSlot(1);step++;ticks=0;return;}
            if(step==1){client.gameMode.useItem(client.player,InteractionHand.MAIN_HAND);step++;ticks=0;return;}
            if(!(client.player.containerMenu instanceof ChestMenu menu)||menu.containerId==firstMenu)return;
            require(usableArtifacts(menu)==12,"second bag received the same twelve stacks");ack();return;
        }
        if(phase.equals("anvil_preview")){
            if(!(client.player.containerMenu instanceof AnvilMenu menu)||!menu.getSlot(2).hasItem())return;
            var stack=menu.getSlot(2).getItem();require(artifact(stack),"native anvil result decodes custom artifact model");
            require(stack.getDamageValue()==data.get("expected_damage").getAsInt(),"native anvil preview transmits updated progress components");
            require(loreNumberMatches(stack,0,"artifact.value",15),"native anvil preview value lore is fifteen");
            require(loreNumberMatches(stack,1,"artifact.level",data.get("expected_level").getAsLong()),"native anvil preview level matches server progression");
            require(stack.get(DataComponents.LORE).lines().size()==9,"native anvil preview shows four substats plus progression and XP");
            require(menu.getCost()==1&&client.player.experienceLevel>=1,"native anvil cost permits result pickup");
            if(step==0){anvilPreview=stack.copy();client.gui.setScreen(new HoverAnvilScreen(menu,client.player.getInventory()));step++;ticks=0;return;}
            pending=true;String name="passive-artifact-sodium-anvil-preview.png";
            Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{try{captures.add(name);ack();}catch(Throwable failure){fail(client,failure);}}));return;
        }
        if(phase.equals("anvil_take")){
            if(!(client.player.containerMenu instanceof AnvilMenu menu))return;
            if(step==0){click(client,2,ContainerInput.PICKUP);step++;ticks=0;return;}
            if(step==1){
                var cursor=menu.getCarried();require(artifact(cursor)&&cursor.getCount()==1,"native anvil result reconciles to one artifact on cursor");
                require(cursor.getDamageValue()==anvilPreview.getDamageValue(),"native predicted pickup preserves preview progress");
                require(menu.getSlot(0).getItem().isEmpty()&&menu.getSlot(1).getItem().isEmpty()&&menu.getSlot(2).getItem().isEmpty(),"native client sees anvil inputs and output consumed");
                var lore=cursor.get(DataComponents.LORE).lines();var previewLore=anvilPreview.get(DataComponents.LORE).lines();
                require(lore.size()+1==previewLore.size(),"native cursor omits preview-only XP tooltip line");
                for(int i=0;i<lore.size();i++)require(lore.get(i).getString().equals(previewLore.get(i).getString()),"native cursor retains preview value, level and bonus lore "+i);
                double expected=data.get("xp_before").getAsDouble()-data.get("xp_price").getAsLong();
                require(Math.abs(points(client)-expected)<.01,"native client XP packet charges intended point price");
                click(client,2,ContainerInput.PICKUP);step++;ticks=0;return;
            }
            require(artifact(menu.getCarried())&&menu.getCarried().getCount()==1&&menu.getSlot(2).getItem().isEmpty(),"repeated native output click cannot duplicate artifact");
            require(Math.abs(points(client)-(data.get("xp_before").getAsDouble()-data.get("xp_price").getAsLong()))<.01,"repeated output click charges no additional XP");ack();return;
        }
        if(!(client.player.containerMenu instanceof ChestMenu menu)||!(client.gui.screen() instanceof ContainerScreen))return;
        switch(phase){
            case "fill" -> {
                if(step<12){click(client,18+step,ContainerInput.QUICK_MOVE);step++;ticks=14;return;}
                require(usableArtifacts(menu)==12,"twelve native quick moves reached the client");ack();
            }
            case "full" -> {
                int[] slots={30,31,32,0};
                if(step<slots.length){click(client,slots[step],step==3?ContainerInput.PICKUP:ContainerInput.QUICK_MOVE);step++;ticks=8;return;}
                require(usableArtifacts(menu)==12&&menu.getCarried().isEmpty(),"overflow/wrong items/separator reconciled without cursor duplication");ack();
            }
            case "retrieve" -> {
                if(step==0){click(client,1,ContainerInput.PICKUP);step++;ticks=0;return;}
                if(step==1){require(artifact(menu.getCarried()),"retrieved artifact decoded on native cursor");click(client,33,ContainerInput.PICKUP);step++;ticks=0;return;}
                require(menu.getSlot(1).getItem().isEmpty()&&artifact(menu.getSlot(33).getItem()),"native retrieval reconciled in inventory");ack();
            }
            case "wrong_empty" -> {
                int[] slots={31,32};if(step<2){click(client,slots[step++],ContainerInput.QUICK_MOVE);ticks=0;return;}
                require(menu.getSlot(1).getItem().isEmpty()&&menu.getSlot(31).hasItem()&&menu.getSlot(32).hasItem(),"empty bag slot rejects dirt and an unmarked artifact");ack();
            }
            case "insert" -> {
                if(step++==0){click(client,33,ContainerInput.QUICK_MOVE);ticks=0;return;}
                require(usableArtifacts(menu)==12&&menu.getSlot(33).getItem().isEmpty(),"reinsertion consumed its source stack");ack();
            }
            case "capture" -> {
                var stack=menu.getSlot(1).getItem();require(artifact(stack),"custom artifact item model decoded over native protocol");
                require(stack.getDamageValue()>0&&stack.getDamageValue()<stack.getMaxDamage(),"native durability components carry partial upgrade progress");
                require(stack.isBarVisible()&&stack.getBarWidth()>0&&stack.getBarWidth()<13,"native client displays a partial progress bar");
                require(stack.get(DataComponents.LORE)!=null&&stack.get(DataComponents.LORE).lines().size()>=5,"translated artifact value, level and bonuses received");
                require(stack.get(DataComponents.LORE).lines().size()==8,"level-eight artifact displays all four substats in the native bag tooltip");
                for(String model:List.of("nexus_artifact","artifact_bag"))require(client.getResourceManager().getResource(Identifier.fromNamespaceAndPath("govnoshevanie2","items/"+model+".json")).isPresent(),"downloaded item definition "+model);
                for(var context:List.of(ItemDisplayContext.GUI,ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,ItemDisplayContext.GROUND)){
                    var render=new ItemStackRenderState();client.getItemModelResolver().updateForLiving(render,stack,context,client.player);require(!render.isEmpty(),"artifact resolved render state in "+context);
                }
                if(step==0){client.gui.setScreen(new HoverBagScreen(menu,client.player.getInventory()));step++;ticks=0;return;}
                pending=true;String name="passive-artifact-sodium-bag-upgrade.png";
                Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{try{captures.add(name);ack();}catch(Throwable failure){fail(client,failure);}}));
            }
        }
    }catch(Throwable failure){fail(client,failure);}}
    /** Native chest renderer and tooltip; only its logical hover coordinates are fixed. No OS input. */
    private static final class HoverBagScreen extends ContainerScreen {
        HoverBagScreen(ChestMenu menu,net.minecraft.world.entity.player.Inventory inventory){super(menu,inventory,Component.translatable("text.govnoshevanie2.artifact_bag.title"));}
        @Override public void extractRenderState(GuiGraphicsExtractor graphics,int mouseX,int mouseY,float partialTick){super.extractRenderState(graphics,leftPos+34,topPos+26,partialTick);}
    }
    private static final class HoverAnvilScreen extends AnvilScreen {
        HoverAnvilScreen(AnvilMenu menu,net.minecraft.world.entity.player.Inventory inventory){super(menu,inventory,Component.translatable("container.repair"));}
        @Override public void extractRenderState(GuiGraphicsExtractor graphics,int mouseX,int mouseY,float partialTick){super.extractRenderState(graphics,leftPos+142,topPos+50,partialTick);}
    }
    private static double points(Minecraft client){long level=client.player.experienceLevel;long base=level<=15?level*level+6*level:level<=30?(5*level*level-81*level+720)/2:(9*level*level-325*level+4440)/2;return base+(double)client.player.experienceProgress*client.player.getXpNeededForNextLevel();}
    private static boolean loreNumberMatches(ItemStack stack,int index,String key,long expected){
        var lore=stack.get(DataComponents.LORE);if(lore==null||lore.lines().size()<=index)return false;
        var line=lore.lines().get(index);
        if(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text&&text.getKey().equals(key)&&text.getArgs().length>0){
            var argument=text.getArgs()[0];String value=argument instanceof Component component?component.getString():String.valueOf(argument);
            try{return new java.math.BigDecimal(value).compareTo(java.math.BigDecimal.valueOf(expected))==0;}catch(NumberFormatException ignored){}
        }
        // Polymer may resolve the translation to a literal before sending it.
        // Match the first value before '/', allowing either decimal separator.
        return java.util.regex.Pattern.compile("^(?:[^:]*:\\s*)?"+expected+"(?:[.,]0+)?\\s*/").matcher(line.getString()).find();
    }
    private static boolean artifact(ItemStack stack){return !stack.isEmpty()&&Identifier.fromNamespaceAndPath("govnoshevanie2","nexus_artifact").equals(stack.get(DataComponents.ITEM_MODEL))&&stack.get(DataComponents.LORE)!=null;}
    private static int usableArtifacts(ChestMenu menu){int n=0;for(int slot:USABLE)if(artifact(menu.getSlot(slot).getItem()))n++;return n;}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);if(!checks.contains(message))checks.add(message);}
    private static void click(Minecraft client,int slot,ContainerInput input){client.gameMode.handleContainerInput(client.player.containerMenu.containerId,slot,0,input,client.player);}
    private void ack()throws Exception{Files.writeString(WORK.resolve("command.txt"),phase+"_done");pending=true;}
    private void fail(Minecraft client,Throwable failure){failure.printStackTrace();finish(client,failure.toString());}
    private void finish(Minecraft client,String error){finished=true;try{if(!error.isEmpty())Files.writeString(WORK.resolve("fail.txt"),error);Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"captures",captures,"error",error,"phase",phase)));}catch(Exception failure){failure.printStackTrace();}client.stop();}
}
