package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Temporary server fixture. All bag mutations under test arrive as native client clicks. */
public final class PassiveArtifactVisualFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.artifactWork"));
    private final List<String> checks=new ArrayList<>();
    private ServerPlayer player;private int age,stage;private boolean finished;
    private ItemStack upgraded;
    private ItemStack relicLogExpected,relicWeaponExpected;
    private ItemStack anvilExpected;private double experienceBefore;private long anvilPrice;
    public void onInitialize(){
        eu.pb4.polymer.core.api.item.PolymerItemUtils.CONTEXT_ITEM_CHECK.register((stack,context)->stack.typeHolder().value()==Items.ENCHANTED_BOOK&&stack.getOrDefault(DataComponents.MAX_STACK_SIZE,1)==64);
        ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished)return;
        try{
            if(++age>5400)throw new AssertionError("artifact visual server timeout stage="+stage);
            if(Files.exists(WORK.resolve("fail.txt")))throw new AssertionError(Files.readString(WORK.resolve("fail.txt")));
            player=server.getPlayerList().getPlayers().stream().filter(p->p.getGameProfile().name().equals("GV2ArtClient")).findFirst().orElse(null);
            if(player==null||!Files.exists(WORK.resolve("client-ready")))return;
            switch(stage){
                case 0 -> {
                    player.setGameMode(GameType.SURVIVAL);player.getAbilities().invulnerable=true;player.onUpdateAbilities();
                    player.getInventory().clearContent();
                    player.getInventory().setItem(0,new ItemStack(Content.ARTIFACT_BAG));
                    player.getInventory().setItem(1,new ItemStack(Content.ARTIFACT_BAG));
                    var storage=ArtifactBags.storage(player);storage.inventory.clearContent();
                    upgraded=ArtifactItems.merge(ArtifactItems.create(1,71000),ArtifactItems.create(8.5,72000));
                    require(ArtifactItems.level(upgraded)>0,"fixture contains an upgraded artifact with deterministic bonuses");
                    player.getInventory().setItem(9,upgraded.copy());
                    for(int i=1;i<13;i++)player.getInventory().setItem(9+i,ArtifactItems.create(1+i,71000+i));
                    player.getInventory().setItem(22,new ItemStack(Items.DIRT));
                    player.getInventory().setItem(23,new ItemStack(Content.NEXUS_ARTIFACT));
                    player.getInventory().setSelectedSlot(0);player.inventoryMenu.broadcastChanges();
                    phase("open");stage=1;
                }
                case 1 -> {if(command("open_done")){
                    require(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu,"bundle remains in native player inventory");
                    require(player.containerMenu.slots.size()==46,"native inventory protocol hosts bundle interactions");
                    phase("fill");stage=2;
                }}
                case 2 -> {if(command("fill_done")){
                    require(stored()==12,"all twelve artifact slots accept native bundle clicks");
                    require(inventoryArtifacts()==1,"exactly one thirteenth artifact remains in inventory");
                    phase("full");stage=3;
                }}
                case 3 -> {if(command("full_done")){
                    require(stored()==12&&inventoryArtifacts()==1,"full bag rejects overflow without duplication");
                    require(player.getInventory().getItem(22).is(Items.DIRT),"dirt rejected through native bundle click");
                    require(player.getInventory().getItem(23).is(Content.NEXUS_ARTIFACT)&&!ArtifactItems.isArtifact(player.getInventory().getItem(23)),"unmarked artifact rejected");
                    require(player.containerMenu.getCarried().is(Content.ARTIFACT_BAG),"native bag remains on cursor after rejected insertion");
                    phase("retrieve");stage=4;
                }}
                case 4 -> {if(command("retrieve_done")){
                    require(stored()==11&&inventoryArtifacts()==2,"native retrieval removes one owner-storage stack");
                    require(ArtifactItems.isArtifact(player.getInventory().getItem(24)),"native retrieved artifact remains valid");
                    phase("wrong_empty");stage=5;
                }}
                case 5 -> {if(command("wrong_empty_done")){
                    require(stored()==11&&player.getInventory().getItem(22).is(Items.DIRT),"wrong item rejected even while storage has room");
                    require(!ArtifactItems.isArtifact(player.getInventory().getItem(23)),"unmarked item remains outside storage");
                    phase("insert");stage=6;
                }}
                case 6 -> {if(command("insert_done")){
                    require(stored()==12&&inventoryArtifacts()==1,"native reinsertion restores twelve slots exactly once");
                    require(player.getInventory().getItem(24).isEmpty(),"reinserted source inventory slot consumed");
                    phase("reopen");stage=7;
                }}
                case 7 -> {if(command("reopen_done")){
                    require(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu,"second physical bag opens same owner storage");
                    require(player.containerMenu.getCarried().is(Content.ARTIFACT_BAG),"second physical bag picked up through client packet");
                    require(stored()==12&&inventoryArtifacts()==1,"second-bag reopen preserves contents without duplication");
                    require(ArtifactBags.storage(player).items().stream().anyMatch(item->ItemStack.isSameItemSameComponents(item,upgraded)),"upgraded bonuses, level and progress survive reopen");
                    phase("capture");stage=8;
                }}
                case 8 -> {if(command("capture_done")){phase("scroll");stage=21;}}
                case 21 -> {
                    // Rebuild context projections without changing inventory contents.
                    var storage=ArtifactBags.storage(player);storage.projection=null;ArtifactBags.contents(player);
                    if(command("scroll_done")){
                    var selection=com.google.gson.JsonParser.parseString(Files.readString(WORK.resolve("scroll-selection.json"))).getAsJsonObject();
                    require(selection.get("first").getAsInt()!=selection.get("second").getAsInt(),"two real client wheel events select distinct rows");
                    require(ArtifactBags.contents(player).getSelectedItemIndex()==selection.get("second").getAsInt(),"native select-bundle packets persist the same owner row as the client");
                    require(stored()==12&&inventoryArtifacts()==1&&player.containerMenu.getCarried().isEmpty(),"client scrolling cannot duplicate, remove or carry stored artifacts");
                    player.closeContainer();player.giveExperiencePoints(1000);
                    player.openMenu(new SimpleMenuProvider((id,inventory,p)->new AnvilMenu(id,inventory,ContainerLevelAccess.NULL),Component.translatable("container.repair")));
                    var menu=(AnvilMenu)player.containerMenu;
                    var target=ArtifactItems.create(1,73000);
                    for(long seed=73001;ArtifactItems.substatCount(target)!=2&&seed<74000;seed++)target=ArtifactItems.create(1,seed);
                    require(ArtifactItems.substatCount(target)==2,"anvil recipient starts with two substats");
                    var donor=ArtifactItems.create(14,74000);
                    anvilExpected=ArtifactItems.merge(target,donor);
                    require(ArtifactItems.substatCount(anvilExpected)==4,"native anvil upgrade reveals two new substats across milestones");
                    menu.getSlot(0).set(target);menu.getSlot(1).set(donor);menu.broadcastChanges();
                    experienceBefore=AnvilExperience.available(player);anvilPrice=((AnvilExperience.Menu)menu).experiencePrice();
                    require(anvilPrice==AnvilExperience.pointsAtLevel(1),"artifact merge uses the existing native one-level point price");
                    require(ArtifactItems.value(menu.getSlot(2).getItem())==15,"actual anvil preview adds target one and donor fourteen");
                    phase("anvil_preview");stage=9;
                }}
                case 9 -> {if(command("anvil_preview_done")){
                    require(player.containerMenu instanceof AnvilMenu,"native anvil preview remained open during framebuffer capture");
                    phase("anvil_take");stage=10;
                }}
                case 10 -> {if(command("anvil_take_done")){
                    var menu=(AnvilMenu)player.containerMenu;
                    require(menu.getSlot(0).getItem().isEmpty()&&menu.getSlot(1).getItem().isEmpty()&&menu.getSlot(2).getItem().isEmpty(),"native anvil pickup consumes both inputs and its result exactly once");
                    require(ArtifactItems.value(menu.getCarried())==15&&menu.getCarried().getCount()==1,"native authoritative cursor carries one value-fifteen artifact");
                    require(ItemStack.isSameItemSameComponents(menu.getCarried(),anvilExpected),"pickup preserves exact expected native artifact components and removes preview-only XP lore");
                    require(Math.abs(experienceBefore-AnvilExperience.available(player)-anvilPrice)<.01,"native anvil pickup charges intended XP points once");
                    menu.setCarried(ItemStack.EMPTY);player.closeContainer();player.getInventory().clearContent();
                    player.getInventory().setItem(0,new ItemStack(Items.BUNDLE));player.getInventory().setItem(1,new ItemStack(Items.BUNDLE));
                    relicLogExpected=new ItemStack(Items.OAK_LOG,64);NexusArtifacts.applyArtifact(relicLogExpected,new NexusArtifacts.Stats(0,0,0,0,0));
                    relicWeaponExpected=new ItemStack(Items.DIAMOND_SWORD);relicWeaponExpected.setDamageValue(781);NexusArtifacts.applyArtifact(relicWeaponExpected,new NexusArtifacts.Stats(0,0,0,0,0));
                    player.getInventory().setItem(9,relicLogExpected.copy());player.getInventory().setItem(10,relicWeaponExpected.copy());
                    player.getInventory().setItem(11,relicWeaponExpected.copy());
                    player.inventoryMenu.broadcastFullState();phase("relic_insert");stage=11;
                }}
                case 11 -> {if(command("relic_insert_done")){
                    require(player.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu,"ordinary bundle relic clicks remain in native inventory");
                    for(int i=0;i<2;i++){
                        var bag=player.getInventory().getItem(i);var contents=bag.get(DataComponents.BUNDLE_CONTENTS);
                        require(bag.is(Items.BUNDLE)&&contents!=null&&contents.itemCopies().mapToInt(ItemStack::getCount).sum()==(i==0?64:1),"native server accepts correct material/equipment bundle capacity "+i);
                        var nested=contents.items().getFirst().create();var expected=i==0?relicLogExpected:relicWeaponExpected;
                        require(nested.getCount()==expected.getCount()&&ItemStack.isSameItemSameComponents(nested,expected),"native nested relic row retains all original components/wear "+i);
                    }
                    require(player.getInventory().getItem(9).isEmpty()&&player.getInventory().getItem(10).isEmpty(),"native relic insert consumes both source stacks");
                    require(relicTotal()==66&&player.getInventory().getItem(11).getCount()==1&&player.containerMenu.getCarried().isEmpty(),"real client inserts conserve 66 relics including unmerged equipment");
                    phase("relic_retrieve");stage=12;
                }}
                case 12 -> {if(command("relic_retrieve_done")){
                    require(player.getInventory().getItem(0).get(DataComponents.BUNDLE_CONTENTS).isEmpty()&&player.getInventory().getItem(1).get(DataComponents.BUNDLE_CONTENTS).isEmpty(),"both native ordinary bundles are empty after extraction");
                    var log=player.getInventory().getItem(9);var weapon=player.getInventory().getItem(10);
                    require(log.getCount()==64&&ItemStack.isSameItemSameComponents(log,relicLogExpected),"real native bundle extraction restores 64 nondamageable relics unchanged");
                    require(weapon.getCount()==1&&ItemStack.isSameItemSameComponents(weapon,relicWeaponExpected)&&weapon.getDamageValue()==781,"native bundle extraction restores singleton equipment with wear");
                    require(relicTotal()==66&&player.containerMenu.getCarried().isEmpty(),"real client extracts conserve 66 relics with empty cursor");
                    player.getInventory().clearContent();
                    player.getInventory().setItem(9,ArtifactItems.create(6.2,89191));
                    var relic=new ItemStack(Items.DIAMOND_SWORD);relic.setDamageValue(781);
                    relic.set(Content.NEXUS_ABILITY,new NexusAbility("hurt_projectile",NexusAbility.Conditions.ALWAYS,
                            List.of(new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.SELF_FEET,0,0,0,0),
                                    new NexusAbility.TargetSpec(NexusAbility.Target.SELF,NexusAbility.Filter.PLAYER),
                                    new NexusAbility.ActionSpec(NexusAbility.Kind.SHIELD,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),
                                            new NexusAbility.Parameters(0,200,0,1)))),40));
                    NexusArtifacts.applyArtifact(relic,new NexusArtifacts.Stats(0,0,0,0,1));
                    player.getInventory().setItem(10,relic);player.inventoryMenu.broadcastFullState();
                    phase("tooltip_artifact");stage=13;
                }}
                case 13 -> {if(command("tooltip_artifact_done")){phase("tooltip_relic");stage=14;}}
                case 14 -> {if(command("tooltip_relic_done")){
                    var position=new NexusAbility.PositionSpec(NexusAbility.Position.SELF_FEET,0,0,0,12);
                    var target=new NexusAbility.TargetSpec(NexusAbility.Target.NEAREST,NexusAbility.Filter.HOSTILE);
                    var effects=List.of(new NexusAbility.Effect(position,target,new NexusAbility.ActionSpec(NexusAbility.Kind.DAMAGE,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new NexusAbility.Parameters(6,200,0,1))),
                            new NexusAbility.Effect(position,target,new NexusAbility.ActionSpec(NexusAbility.Kind.MOB_EFFECT,net.minecraft.resources.Identifier.withDefaultNamespace("slowness"),new NexusAbility.Parameters(1,200,0,1))));
                    var relic=new ItemStack(Items.DIAMOND_AXE);relic.set(Content.NEXUS_ABILITY,new NexusAbility("attack_entity",new NexusAbility.Conditions(.5,0,1,0,NexusAbility.Flag.ANY),effects,40));
                    NexusArtifacts.applyArtifact(relic,new NexusArtifacts.Stats(0,0,0,0,1));player.getInventory().setItem(10,relic);player.inventoryMenu.broadcastFullState();
                    phase("tooltip_relic_multi");stage=15;
                }}
                case 15 -> {if(command("tooltip_relic_multi_done")){
                    var effect=new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.SELF_FEET,0,0,0,0),new NexusAbility.TargetSpec(NexusAbility.Target.SELF,NexusAbility.Filter.PLAYER),
                            new NexusAbility.ActionSpec(NexusAbility.Kind.ATTR_ADD,net.minecraft.resources.Identifier.withDefaultNamespace("max_health"),new NexusAbility.Parameters(4,200,0,1)));
                    var relic=new ItemStack(Items.STICK);relic.set(Content.NEXUS_ABILITY,new NexusAbility("tick_held",new NexusAbility.Conditions(.25,0,1,0,NexusAbility.Flag.ANY),List.of(effect),100));
                    NexusArtifacts.applyArtifact(relic,new NexusArtifacts.Stats(0,0,0,0,1));player.getInventory().setItem(10,relic);player.inventoryMenu.broadcastFullState();
                    phase("tooltip_relic_periodic");stage=16;
                }}
                case 16 -> {if(command("tooltip_relic_periodic_done")){
                    var book=new ItemStack(Items.ENCHANTED_BOOK,6);book.set(DataComponents.MAX_STACK_SIZE,64);
                    var enchants=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
                    enchants.set(server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING),1);
                    book.set(DataComponents.STORED_ENCHANTMENTS,enchants.toImmutable());
                    var publication=NexusRegistries.begin(server);publication.edit(net.minecraft.core.registries.Registries.ENCHANTMENT);publication.finish();
                    player.getInventory().setItem(10,book);player.inventoryMenu.broadcastFullState();phase("tooltip_legacy_book");stage=17;
                }}
                case 17 -> {if(command("tooltip_legacy_book_done")){
                    var effect=new NexusAbility.Effect(new NexusAbility.PositionSpec(NexusAbility.Position.HIT_POINT,-.3437,0,-.04293,12),
                            new NexusAbility.TargetSpec(NexusAbility.Target.BLOCK,NexusAbility.Filter.ANY),
                            new NexusAbility.ActionSpec(NexusAbility.Kind.BREAK_BLOCK,net.minecraft.resources.Identifier.withDefaultNamespace("stone"),new NexusAbility.Parameters(1,1,0,1)));
                    var relic=new ItemStack(Items.AMETHYST_SHARD);relic.set(Content.NEXUS_ABILITY,new NexusAbility("drop",
                            new NexusAbility.Conditions(.9917,.1011,1,0,NexusAbility.Flag.ANY),List.of(effect),1));
                    NexusArtifacts.applyArtifact(relic,new NexusArtifacts.Stats(0,0,0,0,NexusArtifactQuality.utilityFromQuality(7.899)));
                    player.getInventory().setItem(10,relic);player.inventoryMenu.broadcastFullState();phase("tooltip_relic_redesign");stage=18;
                }}
                case 18 -> {if(command("tooltip_relic_redesign_done")){
                    var zero=ArtifactItems.create(64,77000);
                    var twenty=ArtifactItems.merge(zero,ArtifactItems.create(1280,77001));
                    require(ArtifactItems.level(zero)==0&&ArtifactItems.level(twenty)==20,"compact tooltip comparison uses the same sealed artifact at levels zero and twenty");
                    player.getInventory().setItem(9,zero);player.getInventory().setItem(10,twenty);
                    player.inventoryMenu.broadcastFullState();phase("tooltip_artifact_zero");stage=19;
                }}
                case 19 -> {if(command("tooltip_artifact_zero_done")){phase("tooltip_artifact_twenty");stage=20;}}
                case 20 -> {if(command("tooltip_artifact_twenty_done")){
                    var high=ArtifactItems.create(39600,77002);
                    CustomData.update(DataComponents.CUSTOM_DATA,high,root->{
                        var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();
                        tag.putInt("value_curve_version",0);tag.putInt("substats",4);
                        String[] ids={"protection","attack_speed","multishot","arthropod_damage","movement_speed"};
                        double[] bases={5.731,1.961,1.651,2.957,.5922};
                        boolean[] relative={false,true,false,true,true};
                        for(int i=0;i<5;i++){tag.putString("stat_"+i,ids[i]);tag.putDouble("base_"+i,bases[i]);tag.putBoolean("relative_"+i,relative[i]);}
                        root.put("gv2_passive_artifact",tag);
                    });
                    ArtifactItems.refresh(high);player.getInventory().setItem(10,high);player.inventoryMenu.broadcastFullState();
                    phase("tooltip_artifact_high");stage=22;
                }}
                case 22 -> {if(command("tooltip_artifact_high_done")){phase("done");finish("");}}
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
    });}
    private int relicTotal(){int total=0;for(int i=0;i<player.getInventory().getContainerSize();i++){var stack=player.getInventory().getItem(i);if(NexusArtifacts.isArtifact(stack))total+=stack.getCount();else{var contents=stack.get(DataComponents.BUNDLE_CONTENTS);if(contents!=null)total+=contents.itemCopies().filter(NexusArtifacts::isArtifact).mapToInt(ItemStack::getCount).sum();}}var cursor=player.containerMenu.getCarried();if(NexusArtifacts.isArtifact(cursor))total+=cursor.getCount();return total;}
    private int stored(){int n=0;for(int i=0;i<12;i++){var stack=ArtifactBags.storage(player).inventory.getItem(i);if(!stack.isEmpty()){if(!ArtifactItems.isArtifact(stack)||stack.getCount()!=1)throw new AssertionError("invalid storage stack "+i);n++;}}return n;}
    private int inventoryArtifacts(){int n=0;for(int i=0;i<player.getInventory().getContainerSize();i++){var stack=player.getInventory().getItem(i);if(ArtifactItems.isArtifact(stack))n+=stack.getCount();}return n;}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void phase(String name)throws Exception{var data=new LinkedHashMap<String,Object>();data.put("phase",name);if(relicWeaponExpected!=null){data.put("relic_damage",relicWeaponExpected.getDamageValue());data.put("relic_max_damage",relicWeaponExpected.getMaxDamage());}if(anvilExpected!=null){data.put("expected_damage",anvilExpected.getDamageValue());data.put("expected_level",ArtifactItems.level(anvilExpected));data.put("xp_before",experienceBefore);data.put("xp_price",anvilPrice);}var temp=WORK.resolve("phase.tmp");Files.writeString(temp,new Gson().toJson(data));Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);}
    private boolean command(String expected)throws Exception{var path=WORK.resolve("command.txt");if(!Files.exists(path)||!Files.readString(path).equals(expected))return false;Files.delete(path);return true;}
    private void finish(String error){finished=true;try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"error",error,"upgraded_level",upgraded==null?-1:ArtifactItems.level(upgraded))));}catch(Exception failure){throw new RuntimeException(failure);}}
}
