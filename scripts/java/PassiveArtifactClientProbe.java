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
    private final Map<String,List<String>> tooltipText=new LinkedHashMap<>();
    private final Map<String,Map<String,Object>> artifactStyleSnapshots=new LinkedHashMap<>();
    private int age,ticks,step,firstMenu=-1;private String phase="";private boolean finished,pending,ready;
    private ItemStack anvilPreview;
    private ItemStack relicLogWire,relicWeaponWire;
    private int firstScroll=-1,secondScroll=-1;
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
            if(!(client.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen)){client.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player));ticks=0;return;}
            require(client.player.containerMenu instanceof InventoryMenu,"native inventory is bundle GUI host");
            require(client.player.containerMenu.getSlot(36).getItem().is(Items.BUNDLE),"artifact bag projects native bundle carrier");ack();return;
        }
        if(phase.equals("reopen")){
            if(step==0){click(client,36,ContainerInput.PICKUP);step++;ticks=0;return;}
            if(step==1){click(client,37,ContainerInput.PICKUP);step++;ticks=0;return;}
            require(bundleCount(client.player.containerMenu.getCarried())==12,"second physical bundle receives same twelve owner artifacts");ack();return;
        }
        if(phase.equals("anvil_preview")){
            if(!(client.player.containerMenu instanceof AnvilMenu menu)||!menu.getSlot(2).hasItem())return;
            var stack=menu.getSlot(2).getItem();require(artifact(stack),"native anvil result decodes custom artifact model");
            require(stack.getDamageValue()==data.get("expected_damage").getAsInt(),"native anvil preview transmits updated progress components");
            require(loreNumberMatches(stack,0,"artifact.value",15),"native anvil preview value lore is fifteen");
            require(loreNumberMatches(stack,1,"artifact.level",data.get("expected_level").getAsLong()),"native anvil preview level matches server progression");
            checkArtifactStyle(stack);
            require(stack.get(DataComponents.LORE).lines().stream().filter(row->translation(row).equals("artifact.activation")).count()==1
                    &&stack.get(DataComponents.LORE).lines().stream().filter(row->translation(row).equals("text.govnoshevanie2.anvil.xp_cost")).count()==1,
                    "native anvil preview has one bag activation row and one XP price beside compact stat rows");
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
                var persistentPreview=previewLore.stream().filter(row->!(row.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr&&tr.getKey().equals("text.govnoshevanie2.anvil.xp_cost"))).toList();
                require(persistentPreview.size()==lore.size(),"preview-only price is separate from persistent artifact explanations");
                for(int i=0;i<lore.size();i++)require(lore.get(i).getString().equals(persistentPreview.get(i).getString()),"native cursor retains preview value, level and bonus lore "+i);
                double expected=data.get("xp_before").getAsDouble()-data.get("xp_price").getAsLong();
                require(Math.abs(points(client)-expected)<.01,"native client XP packet charges intended point price");
                click(client,2,ContainerInput.PICKUP);step++;ticks=0;return;
            }
            require(artifact(menu.getCarried())&&menu.getCarried().getCount()==1&&menu.getSlot(2).getItem().isEmpty(),"repeated native output click cannot duplicate artifact");
            require(Math.abs(points(client)-(data.get("xp_before").getAsDouble()-data.get("xp_price").getAsLong()))<.01,"repeated output click charges no additional XP");ack();return;
        }
        if(!(client.player.containerMenu instanceof InventoryMenu menu))return;
        switch(phase){
            case "tooltip_artifact", "tooltip_artifact_zero", "tooltip_artifact_twenty", "tooltip_artifact_high", "tooltip_relic", "tooltip_relic_multi", "tooltip_relic_periodic", "tooltip_relic_redesign", "tooltip_legacy_book" -> {
                int column=phase.equals("tooltip_artifact")||phase.equals("tooltip_artifact_zero")?0:1;
                var displayed=menu.getSlot(9+column).getItem();
                var tooltipRows=phase.equals("tooltip_legacy_book")?net.minecraft.client.gui.screens.Screen.getTooltipFromItem(client,displayed):displayed.getOrDefault(DataComponents.LORE,net.minecraft.world.item.component.ItemLore.EMPTY).lines();
                require(tooltipRows.size()>=(phase.equals("tooltip_legacy_book")?2:5),"real client decodes detailed tooltip "+phase);
                var text=tooltipRows.stream().map(Component::getString).toList();tooltipText.put(phase,text);
                if(phase.startsWith("tooltip_artifact"))checkArtifactStyle(displayed);
                if(phase.equals("tooltip_artifact_high")){
                    require(tooltipRows.stream().filter(row->translation(row).equals("artifact.upgrade_bonus")).count()==1
                            &&tooltipRows.stream().filter(row->translation(row).equals("artifact.progress_boosted")).count()==1,
                            "actual high-value tooltip shows donor boost and reduced raw donor requirement");
                    require(text.stream().anyMatch(row->row.contains("24.87"))&&text.stream().anyMatch(row->row.contains("1512")),
                            "actual39600 artifact shows approximately25fold upgrade bonus and1512 donor cost");
                    var snapshot=artifactStyleSnapshots.get(phase);
                    require(((Number)snapshot.get("bonus")).doubleValue()>14&&((Number)snapshot.get("bonus")).doubleValue()<16,
                            "actual migrated high-value protection main bonus is strengthened from5.731 to about15");
                    require(((Number)snapshot.get("bonus_rgb")).intValue()!=0xFF5555,
                            "high initial value does not automatically make a moderate main stat red");
                }
                if(phase.startsWith("tooltip_relic")){
                    var lore=displayed.get(DataComponents.LORE).lines();
                    require(displayed.getHoverName().getStyle().getColor()!=null&&displayed.getHoverName().getStyle().getColor().getValue()==0xFFAA00,"native client relic title is gold");
                    require(lore.getFirst().getStyle().getColor()!=null&&lore.getFirst().getStyle().getColor().getValue()==0xAAAAAA,"native client relic label is gray");
                    require(lore.stream().filter(row->row.getString().startsWith("  \u25cf ")).allMatch(row->row.getStyle().getColor()!=null&&row.getStyle().getColor().getValue()==0x55FF55),"native client effect bullets are green");
                    require(text.stream().noneMatch(row->row.contains("\u0422\u0440\u0438\u0433\u0433\u0435\u0440:")||row.contains("\u0418\u0441\u043f\u043e\u043b\u044c\u0437\u0443\u0439\u0442\u0435 \u0441\u0430\u043c\u0443")),"native client has no trigger label or uninformative use instruction");
                }
                if(phase.equals("tooltip_relic"))require(text.stream().filter(row->row.equals("Получение урона от снаряда:")).count()==1,"real client displays the relic trigger once, preserving native weapon attribute rows");
                if(phase.equals("tooltip_relic_multi"))require(text.stream().filter(row->row.contains("Враждебные мобы")&&row.contains("12")).count()==1&&text.stream().anyMatch(row->row.contains("Замедление 2")&&row.contains("10 с")),"real client retains shared target once and actual potion level/duration");
                if(phase.equals("tooltip_relic_periodic"))require(tooltipRows.stream().filter(row->hasTranslation(row,"item.govnoshevanie2.relic_lore.trigger.periodic_interval")).count()==1
                        &&text.stream().anyMatch(row->!row.startsWith(" ")&&row.endsWith(":")&&row.contains("5 с"))
                        &&text.stream().anyMatch(row->row.contains("+4")&&row.contains("10 с"))
                        &&text.stream().noneMatch(row->row.contains("Проверка раз в секунду")||row.contains("Перезарядка:")),"real client sees one truthful timer interval without a conflicting cooldown and retains timed attribute strength");
                if(phase.equals("tooltip_legacy_book"))require(displayed.is(Items.ENCHANTED_BOOK)&&displayed.getCount()==6&&text.stream().filter(row->row.contains("Починка")).count()==1,"real client sees Mending exactly once on the pre-publication six-book stack");
                if(step==0){client.gui.setScreen(new HoverItemScreen(client.player,column));step++;ticks=0;return;}
                pending=true;String name="readable-"+phase+"-sodium.png";
                Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{try{captures.add(name);ack();}catch(Throwable failure){fail(client,failure);}}));return;
            }
            case "relic_insert" -> {
                if(step==0){
                    if(!(client.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen)){client.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player));ticks=0;return;}
                    relicLogWire=menu.getSlot(9).getItem().copy();relicWeaponWire=menu.getSlot(10).getItem().copy();
                    require(relicLogWire.is(Items.OAK_LOG)&&relicWeaponWire.is(Items.DIAMOND_SWORD)&&relicLogWire.getCount()==64&&relicWeaponWire.getCount()==1,"vanilla client receives 64 material relics and one durable relic");
                    require(relicLogWire.getMaxStackSize()==64&&relicWeaponWire.getMaxStackSize()==1&&relicWeaponWire.has(DataComponents.MAX_DAMAGE),"vanilla client receives native durability with singleton equipment");
                    require(relicWeaponWire.getDamageValue()==data.get("relic_damage").getAsInt()&&relicWeaponWire.getMaxDamage()==data.get("relic_max_damage").getAsInt(),"native damage and max damage match authoritative wear");
                    require(relicWeaponWire.isBarVisible()&&relicWeaponWire.getBarWidth()>0&&relicWeaponWire.getBarWidth()<13,"native damaged relic has a partial durability bar");
                    require(relicWeaponWire.get(DataComponents.LORE).lines().stream().noneMatch(row->row.getString().startsWith("Прочность:")),"durability is absent from custom relic lore");
                }
                if(step==3)require(menu.getSlot(10).getItem().getCount()==1&&menu.getSlot(11).getItem().getCount()==1&&menu.getCarried().isEmpty(),"native clicks cannot merge matching durable relics");
                int[] inputs={10,11,10,36,9,36,10,37};
                if(step<inputs.length){click(client,inputs[step],ContainerInput.PICKUP);step++;ticks=0;return;}
                require(bundleCount(menu.getSlot(36).getItem())==64&&bundleCount(menu.getSlot(37).getItem())==1,"native bundles hold 64 materials or one durable relic");
                require(menu.getSlot(9).getItem().isEmpty()&&menu.getSlot(10).getItem().isEmpty()&&menu.getCarried().isEmpty(),"native client consumes source relic stacks without ghost cursor");
                for(int i=0;i<2;i++){
                    var contents=menu.getSlot(36+i).getItem().get(DataComponents.BUNDLE_CONTENTS);
                    require(contents.weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.ONE),"native client computes exact full relic bundle weight "+i);
                    var row=contents.items().getFirst().create();var expected=i==0?relicLogWire:relicWeaponWire;
                    require(row.getCount()==expected.getCount()&&ItemStack.isSameItemSameComponents(row,expected),"native bundle nested relic preserves item/count/native wear "+i);
                }
                ack();
            }
            case "relic_retrieve" -> {
                int[] slots={37,10,36,9,36};int[] buttons={1,0,0,1,0};
                if(step<slots.length){click(client,slots[step],buttons[step],ContainerInput.PICKUP);step++;ticks=0;return;}
                require(bundleCount(menu.getSlot(36).getItem())==0&&bundleCount(menu.getSlot(37).getItem())==0&&menu.getCarried().isEmpty(),"native client cursor/slot bundle extraction empties both ordinary bundles");
                var log=menu.getSlot(9).getItem();var weapon=menu.getSlot(10).getItem();
                require(log.getCount()==64&&ItemStack.isSameItemSameComponents(log,relicLogWire),"native client extracts all 64 nondamageable relics unchanged");
                require(weapon.getCount()==1&&ItemStack.isSameItemSameComponents(weapon,relicWeaponWire),"native client extracts singleton equipment with native wear");ack();
            }
            case "fill" -> {
                if(step==0){click(client,36,ContainerInput.PICKUP);step++;ticks=0;return;}
                if(step<=12){click(client,8+step,ContainerInput.PICKUP);step++;ticks=0;return;}
                require(bundleCount(menu.getCarried())==12,"native bundle primary clicks inserted twelve artifacts");
                require(bundleCount(menu.getSlot(37).getItem())==12,"other bag projection updates while first is on cursor");ack();
            }
            case "full" -> {
                if(step<3){click(client,21+step,ContainerInput.PICKUP);step++;ticks=0;return;}
                require(bundleCount(menu.getCarried())==12&&menu.getSlot(21).hasItem()&&menu.getSlot(22).hasItem()&&menu.getSlot(23).hasItem(),"full bundle rejects overflow and ordinary items with native cursor reconciliation");ack();
            }
            case "retrieve" -> {
                if(step++==0){click(client,24,1,ContainerInput.PICKUP);ticks=0;return;}
                require(bundleCount(menu.getCarried())==11&&artifact(menu.getSlot(24).getItem()),"secondary click with cursor bundle extracts to empty slot");ack();
            }
            case "wrong_empty" -> {
                if(step<2){click(client,22+step,ContainerInput.PICKUP);step++;ticks=0;return;}
                require(bundleCount(menu.getCarried())==11&&menu.getSlot(22).hasItem()&&menu.getSlot(23).hasItem(),"nonfull native bundle rejects dirt and unmarked artifact");ack();
            }
            case "insert" -> {
                if(step++==0){click(client,24,ContainerInput.PICKUP);ticks=0;return;}
                require(bundleCount(menu.getCarried())==12&&menu.getSlot(24).getItem().isEmpty(),"native bundle reinsertion consumes source exactly once");ack();
            }
            case "capture" -> {
                if(step==0){click(client,37,ContainerInput.PICKUP);step++;ticks=0;return;}
                if(step==1){click(client,36,1,ContainerInput.PICKUP);step++;ticks=0;return;}
                if(step==2){require(artifact(menu.getCarried())&&bundleCount(menu.getSlot(37).getItem())==11,"empty cursor secondary click extracts from fixed shared bundle");click(client,37,ContainerInput.PICKUP);step++;ticks=0;return;}
                require(menu.getCarried().isEmpty(),"artifact cursor primary click inserts into fixed shared bundle");
                var bag=menu.getSlot(36).getItem();require(bag.is(Items.BUNDLE)&&bundleCount(bag)==12,"both physical copies render same native bundle popup");
                var contents=bag.get(DataComponents.BUNDLE_CONTENTS);
                require(contents.weight().getOrThrow().equals(org.apache.commons.lang3.math.Fraction.ONE),"client computes twelve 1/12 weights as full native bundle");
                var colors=new java.util.HashSet<Integer>();
                for(var row:contents.itemCopies().toList()){
                    require(row.getMaxStackSize()==12&&!row.has(DataComponents.MAX_DAMAGE),"native artifact stack weight uses max stack twelve");
                    colors.add(row.get(DataComponents.CUSTOM_MODEL_DATA).colors().getFirst());
                    require(row.get(DataComponents.LORE)!=null&&row.get(DataComponents.LORE).lines().size()>=5,"native popup artifact preserves translated stats");
                }
                require(colors.size()>1,"native bundle projects distinct sealed artifact tints");
                for(String model:List.of("nexus_artifact","artifact_bag"))require(client.getResourceManager().getResource(Identifier.fromNamespaceAndPath("govnoshevanie2","items/"+model+".json")).isPresent(),"downloaded item definition "+model);
                if(step==3){client.gui.setScreen(new HoverBagScreen(client.player));step++;ticks=0;return;}
                pending=true;String name="passive-artifact-sodium-bag-upgrade.png";
                Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{try{captures.add(name);ack();}catch(Throwable failure){fail(client,failure);}}));
            }
            case "scroll" -> {
                require(menu.getCarried().isEmpty()&&bundleCount(menu.getSlot(36).getItem())==12,"scroll fixture retains all twelve owner artifacts with empty cursor");
                if(step==0){client.gui.setScreen(new HoverBagScreen(client.player));step++;ticks=0;return;}
                var screen=(HoverBagScreen)client.gui.screen();
                var bag=menu.getSlot(36).getItem();
                if(step==1){
                    require(screen.mouseScrolled(0,0,0,1),"actual native inventory mouseScrolled accepts hovered artifact bundle");
                    firstScroll=BundleItem.getSelectedItemIndex(bag);require(firstScroll>=0,"first native wheel step selects a bundle row");
                    step++;ticks=0;return;
                }
                if(step==2){
                    require(BundleItem.getSelectedItemIndex(bag)==firstScroll,"native wheel selection survives twenty ticks and server packet echo");
                    require(screen.mouseScrolled(0,0,0,1),"second actual native mouseScrolled accepts hovered artifact bundle");
                    secondScroll=BundleItem.getSelectedItemIndex(bag);
                    require(secondScroll>=0&&secondScroll!=firstScroll,"successive native wheel steps reach different rows instead of resetting to last");
                    Files.writeString(WORK.resolve("scroll-selection.json"),new Gson().toJson(Map.of("first",firstScroll,"second",secondScroll)));
                    step++;ticks=0;return;
                }
                require(BundleItem.getSelectedItemIndex(bag)==secondScroll,"second selection remains stable during native inventory refresh ticks");
                if(ticks<40)return;
                pending=true;String name="passive-artifact-sodium-bag-scroll.png";
                Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{try{captures.add(name);ack();}catch(Throwable failure){fail(client,failure);}}));
            }
        }
    }catch(Throwable failure){fail(client,failure);}}
    private void checkArtifactStyle(ItemStack stack){
        var stats=stack.get(DataComponents.LORE).lines().stream().filter(row->translation(row).equals("artifact.stat_line")).toList();
        require(stats.size()>=3&&stats.size()<=5,"native client receives one compact row for each artifact stat");
        var mainRows=new ArrayList<Component>();var rows=new ArrayList<Map<String,Object>>();
        for(var row:stats){
            var args=((net.minecraft.network.chat.contents.TranslatableContents)row.getContents()).getArgs();
            require(args.length==2&&args[0] instanceof Component&&args[1] instanceof Component,"compact stat row has separate name and numeric components");
            var name=(Component)args[0];var values=(Component)args[1];
            var nameSpans=styledSpans(name);var valueSpans=styledSpans(values);
            require(nameSpans.stream().allMatch(span->((Number)span.get("rgb")).intValue()==0xFFFFFF),"actual decoded artifact stat-name spans are white");
            require(!name.getString().contains("artifact.stat."),"artifact stat name is translated on the real client");
            var numeric=valueSpans.stream().filter(span->span.get("text").toString().chars().anyMatch(Character::isDigit)).toList();
            require(!numeric.isEmpty()&&numeric.stream().allMatch(span->rarity(((Number)span.get("rgb")).intValue())>=0),"actual decoded stat numbers carry a valid rarity color");
            if(name.getString().startsWith("\u2605 "))mainRows.add(row);
            rows.add(Map.of("name",name.getString(),"name_spans",nameSpans,"numeric_spans",numeric,"displayed",row.getString()));
        }
        require(mainRows.size()==1,"exactly one compact artifact stat is marked as the main stat");
        var mainArgs=((net.minecraft.network.chat.contents.TranslatableContents)mainRows.getFirst().getContents()).getArgs();
        var mainName=(Component)mainArgs[0];var mainValue=(Component)mainArgs[1];
        String stat=statKey(mainName);
        require(!stat.isEmpty(),"native client retains the translated main-stat identity");
        var mainNumbers=styledSpans(mainValue).stream().filter(span->span.get("text").toString().chars().anyMatch(Character::isDigit)).toList();
        String displayedValue=mainNumbers.getFirst().get("text").toString();
        double numericValue=Double.parseDouble(displayedValue.replace("%","").replace("+","").replace(" HP",""));
        int color=((Number)mainNumbers.getFirst().get("rgb")).intValue();
        artifactStyleSnapshots.put(phase,Map.of("stat",stat,"bonus",numericValue,"bonus_rgb",color,"rows",rows));
        if(phase.equals("tooltip_artifact_twenty")){
            var zero=artifactStyleSnapshots.get("tooltip_artifact_zero");require(zero!=null,"level-zero tooltip was observed before the level-twenty comparison");
            require(stat.equals(zero.get("stat")),"upgrading preserves the sealed main stat on the actual client");
            double ratio=numericValue/((Number)zero.get("bonus")).doubleValue();
            require(ratio>4&&ratio<6,"actual displayed main bonus grows approximately fivefold from zero to twenty");
            require(rarity(color)>rarity(((Number)zero.get("bonus_rgb")).intValue()),"actual displayed main-bonus rarity color improves at level twenty");
        }
    }
    private static List<Map<String,Object>> styledSpans(Component text){
        var result=new ArrayList<Map<String,Object>>();
        text.visit((style,value)->{
            if(!value.isBlank())result.add(Map.of("text",value,"rgb",style.getColor()==null?-1:style.getColor().getValue()));
            return Optional.<Void>empty();
        },net.minecraft.network.chat.Style.EMPTY);
        return result;
    }
    private static String translation(Component text){return text.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t?t.getKey():"";}
    private static boolean hasTranslation(Component text,String key){
        if(translation(text).equals(key))return true;
        if(text.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tr)
            for(var argument:tr.getArgs())if(argument instanceof Component child&&hasTranslation(child,key))return true;
        return text.getSiblings().stream().anyMatch(child->hasTranslation(child,key));
    }
    private static String statKey(Component text){
        var key=translation(text);if(key.startsWith("artifact.stat."))return key;
        if(text.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t)
            for(var arg:t.getArgs())if(arg instanceof Component child){var found=statKey(child);if(!found.isEmpty())return found;}
        for(var child:text.getSiblings()){var found=statKey(child);if(!found.isEmpty())return found;}
        return "";
    }
    private static int rarity(int rgb){return switch(rgb){case 0xAAAAAA->0;case 0xFFFFFF->1;case 0x55FF55->2;case 0x5555FF->3;case 0xAA00AA->4;case 0xFFAA00->5;case 0xFF5555->6;default->-1;};}
    /** Native bundle popup over a vanilla inventory; fixed logical hover uses no OS input. */
    private static final class HoverBagScreen extends net.minecraft.client.gui.screens.inventory.InventoryScreen {
        HoverBagScreen(net.minecraft.world.entity.player.Player player){super(player);}
        @Override public void extractRenderState(GuiGraphicsExtractor graphics,int mouseX,int mouseY,float partialTick){super.extractRenderState(graphics,leftPos+16,topPos+150,partialTick);}
    }
    private static final class HoverItemScreen extends net.minecraft.client.gui.screens.inventory.InventoryScreen {
        private final int column;
        HoverItemScreen(net.minecraft.world.entity.player.Player player,int column){super(player);this.column=column;}
        @Override public void extractRenderState(GuiGraphicsExtractor graphics,int mouseX,int mouseY,float partialTick){super.extractRenderState(graphics,leftPos+16+column*18,topPos+90,partialTick);}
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
    private static int bundleCount(ItemStack bag){var contents=bag.get(DataComponents.BUNDLE_CONTENTS);return contents==null?0:contents.itemCopies().mapToInt(ItemStack::getCount).sum();}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);if(!checks.contains(message))checks.add(message);}
    private static void click(Minecraft client,int slot,ContainerInput input){click(client,slot,0,input);}
    private static void click(Minecraft client,int slot,int button,ContainerInput input){client.gameMode.handleContainerInput(client.player.containerMenu.containerId,slot,button,input,client.player);}
    private void ack()throws Exception{Files.writeString(WORK.resolve("command.txt"),phase+"_done");pending=true;}
    private void fail(Minecraft client,Throwable failure){failure.printStackTrace();finish(client,failure.toString());}
    private void finish(Minecraft client,String error){finished=true;try{if(!error.isEmpty())Files.writeString(WORK.resolve("fail.txt"),error);Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"captures",captures,"error",error,"phase",phase,"tooltips",tooltipText,"artifact_style_snapshots",artifactStyleSnapshots)));}catch(Exception failure){failure.printStackTrace();}client.stop();}
}
