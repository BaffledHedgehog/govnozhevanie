package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.nio.file.*;
import java.util.*;

/** Real player recipe/progress packet fixture, with native state restored afterwards. */
public final class RecipeCatalogFixture implements ModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private ServerPlayer player;
    private ServerRecipeBook.Packed originalBook;
    private final Map<AdvancementHolder,Set<String>> originalProgress=new LinkedHashMap<>();
    private ItemStack originalSlot;
    private static final int PROBE_SLOT = 8;
    private final List<String> checks=new ArrayList<>();
    private int age,stage;
    private boolean cleaned;
    private ResourceKey<Recipe<?>> key(String name){return ResourceKey.create(Registries.RECIPE,Govnoshevanie2.id(name));}
    private AdvancementHolder advancement(String name){return player.level().getServer().getAdvancements().get(Govnoshevanie2.id("recipe_catalog/"+name));}
    private boolean done(String name){return player.getAdvancements().getOrStartProgress(advancement(name)).isDone();}
    private List<ResourceKey<Recipe<?>>> family(String name) {
        var criterion=advancement(name).value().criteria().get("learned");
        var trigger=(net.minecraft.advancements.triggers.RecipeUnlockedTrigger.TriggerInstance)criterion.triggerInstance();
        return trigger.recipes().stream().flatMap(holder->holder.unwrapKey().stream()).toList();
    }
    private void resetFamily(String name) {
        for(var recipe:family(name))player.getRecipeBook().remove(recipe);
        player.getAdvancements().revoke(advancement(name),"learned");
    }
    public void onInitialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(player==null)player=server.getPlayerList().getPlayerByName("GV2BloomCheck");
            if(player==null)return;
            if(Files.exists(work.resolve("render-client-done"))){cleanup();Files.writeString(work.resolve("render-cleaned"),"restored");return;}
            if(!Files.exists(work.resolve("catalog-client-ready")))return;
            if(stage==0){
                originalBook=player.getRecipeBook().pack();
                for(var holder:server.getAdvancements().getAllAdvancements())if(holder.id().getNamespace().equals(Govnoshevanie2.ID)&&holder.id().getPath().startsWith("recipe_catalog/")&&!holder.id().getPath().endsWith("/root"))
                    {var completed=new HashSet<String>();player.getAdvancements().getOrStartProgress(holder).getCompletedCriteria().forEach(completed::add);originalProgress.put(holder,completed);}
                require(originalProgress.size()>90,"recipe families, materials, machine products and preserved aliases loaded");
                for(var alias:List.of("fimoz_dyed","serenotenous_ore_blasting","serenotenous_ore_smelting","serenotenous_orb_from_shards","steel_ingot_from_block"))
                    require(advancement(alias).value().display().isEmpty(),"compatibility alias has no duplicate visible node: "+alias);
                for(var edge:List.of(new String[]{"drop_fimoz","drop_ronin_katana"},new String[]{"living_serenotenous_crystal","material_serenotenous_shard"},
                        new String[]{"packager","root"},new String[]{"book_engineer_notes","root"},new String[]{"book_necromancer_notes","root"},
                        new String[]{"book_alchemist_journal","root"},new String[]{"mechanism_heart","book_engineer_notes"},
                        new String[]{"drop_crimson_heart","book_necromancer_notes"},new String[]{"drop_transforming_lens","book_alchemist_journal"},
                        new String[]{"book_lost_engineer_journal","resonator"},new String[]{"silicon_smelter","book_lost_engineer_journal"},
                        new String[]{"shoe_covers","mechanism_heart"},new String[]{"drop_eternal_source","drop_distorted_eye"},
                        new String[]{"nexus_key","drop_eternal_source"},new String[]{"cartographer_bag","root"},new String[]{"steel_ingot","steel_furnace"},new String[]{"steel_sword","steel_ingot"},
                        new String[]{"living_drill","living_serenotenous_crystal"},new String[]{"drop_phantom_ender_pearl","root"},
                        new String[]{"processor_simple_chip","microprocessor_factory"},new String[]{"processor_medium_board","microprocessor_factory"},
                        new String[]{"processor_excellent_microcircuit","microprocessor_factory"},new String[]{"processor_instant_mainframe","microprocessor_factory"},
                        new String[]{"tracking_bug","processor_simple_chip"},new String[]{"surveillance_camera","processor_medium_board"},
                        new String[]{"advanced_helmet","processor_excellent_microcircuit"},new String[]{"dimensional_vulnerability_sensor","processor_instant_mainframe"}))
                    require(advancement(edge[0]).value().parent().orElseThrow().equals(advancement(edge[1]).id()),"progression parent "+edge[0]+" -> "+edge[1]);
                require(originalProgress.keySet().stream().noneMatch(h->h.value().parent().filter(advancement("packager").id()::equals).isPresent()),"packager has no children");
                var root=advancement("root");require(root!=null&&root.value().parent().isEmpty(),"catalogue root has no parent and creates its own tab");
                for(var holder:originalProgress.keySet())require(holder.value().rewards().recipes().isEmpty(),"catalogue grants no recipes: "+holder.id());
                require(family("pencil").size()==32&&family("voltmeter").size()==13,"pencil and voltmeter families cover every recipe variant");
                require(advancement("red_pencil")==null&&advancement("oak_voltmeter")==null,"old per-color and per-wood entries are absent");
                checkRails();
                resetFamily("pencil");resetFamily("voltmeter");
                player.getRecipeBook().add(key("red_pencil_dyed"));player.getRecipeBook().add(key("warped_voltmeter"));
                originalSlot=player.getInventory().getItem(PROBE_SLOT).copy();
                player.getInventory().setItem(PROBE_SLOT,new ItemStack(Content.TRANSFORMING_LENS));
                player.getAdvancements().revoke(advancement("drop_transforming_lens"),"obtained");
                player.getAdvancements().revoke(advancement("drop_phantom_ender_pearl"),"obtained");
                for(var name:List.of("silicon_smelter","microprocessor_factory")){player.getRecipeBook().remove(key(name));player.getAdvancements().revoke(advancement(name),"learned");}
                player.getRecipeBook().add(key("mechanism_heart"));player.getAdvancements().revoke(advancement("mechanism_heart"),"learned");
                RecipeCatalog.queue(player);stage=1;age=0;return;
            }
            if(stage==1&&++age>=10){
                require(done("mechanism_heart"),"login backfill recognizes a recipe known before catalogue existed");
                require(done("pencil")&&done("voltmeter"),"one previously known alternative completes each grouped family");
                require(done("drop_transforming_lens"),"existing custom loot in inventory is backfilled on login");
                require(!done("silicon_smelter")&&!done("microprocessor_factory"),"visibility never completes unknown recipe entries");
                require(!player.getRecipeBook().contains(key("microprocessor_factory")),"showing entries does not unlock unknown recipes");
                Files.writeString(work.resolve("catalog-state.json"),new Gson().toJson(Map.of("phase",0,"count",originalProgress.keySet().stream().filter(h->h.value().display().isPresent()).count())));stage=2;
            }
            if(stage==2&&Files.exists(work.resolve("catalog-learn"))){
                resetFamily("pencil");resetFamily("voltmeter");
                player.getRecipeBook().addRecipes(List.of(player.level().recipeAccess().byKey(key("blue_pencil")).orElseThrow(),player.level().recipeAccess().byKey(key("crimson_voltmeter")).orElseThrow()),player);
                require(done("pencil")&&done("voltmeter"),"native future recipe unlock accepts any one family member");
                player.getInventory().setItem(PROBE_SLOT,new ItemStack(Content.PHANTOM_ENDER_PEARL));
                player.inventoryMenu.broadcastChanges();
                require(done("drop_phantom_ender_pearl"),"native inventory change awards the phantom pearl discovery");
                for(var item:List.of("simple_chip","medium_board","excellent_microcircuit","instant_mainframe","silicon_ball")) {
                    var value=net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Govnoshevanie2.id(item));
                    player.getAdvancements().revoke(advancement("processor_"+item),"obtained");
                    player.getInventory().setItem(PROBE_SLOT,new ItemStack(value));player.inventoryMenu.broadcastChanges();
                    require(done("processor_"+item),"native inventory change awards machine material: "+item);
                }
                var recipe=player.level().recipeAccess().byKey(key("silicon_smelter")).orElseThrow();
                player.getRecipeBook().addRecipes(List.of(recipe),player);
                require(done("silicon_smelter"),"native future recipe unlock completes catalogue entry immediately");
                checkNativeInventoryAlternatives();
                // The desired item is already carried, while a different slot's event fires.
                player.getInventory().setItem(PROBE_SLOT,new ItemStack(Content.CRIMSON_HEART));
                for(var criterion:advancement("drop_crimson_heart").value().criteria().keySet())
                    player.getAdvancements().revoke(advancement("drop_crimson_heart"),criterion);
                net.minecraft.advancements.triggers.CriteriaTriggers.INVENTORY_CHANGED.trigger(
                        player,player.getInventory(),new ItemStack(Items.DIRT));
                stage=3;age=0;
            }
            if(stage==3&&++age>=10){
                require(done("drop_crimson_heart"),"unrelated-slot native event backfills an already carried Crimson Heart");
                Files.writeString(work.resolve("catalog-state.json"),new Gson().toJson(Map.of("phase",1,"count",originalProgress.keySet().stream().filter(h->h.value().display().isPresent()).count())));stage=4;
            }
        }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("server-result.json"),new Gson().toJson(Map.of("error",failure.toString())));}catch(Exception ignored){}}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
    }
    private void checkNativeInventoryAlternatives() {
        for(var holder:originalProgress.keySet()) {
            var display=holder.value().display();
            if(display.isEmpty()||holder.id().getPath().endsWith("/nexus_first_entry"))continue;
            var criterion=holder.value().criteria().values().stream()
                    .filter(c->c.triggerInstance() instanceof net.minecraft.advancements.triggers.InventoryChangeTrigger.TriggerInstance)
                    .findFirst().orElseThrow(()->new AssertionError("missing inventory alternative: "+holder.id()));
            var inventory=(net.minecraft.advancements.triggers.InventoryChangeTrigger.TriggerInstance)criterion.triggerInstance();
            var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
                    .filter(value->inventory.items().stream().allMatch(predicate->predicate.test(new ItemStack(value))))
                    .findFirst().orElseThrow();
            for(var key:holder.value().criteria().keySet())player.getAdvancements().revoke(holder,key);
            player.getInventory().setItem(PROBE_SLOT,new ItemStack(item));
            player.inventoryMenu.broadcastChanges();
            require(player.getAdvancements().getOrStartProgress(holder).isDone(),
                    "native inventory event awards catalogue item without requiring its recipe: "+holder.id());
        }
    }
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void checkRails() {
        for(String name:List.of("powered_rail","detector_rail","activator_rail")) {
            var border=name.equals("powered_rail")?Items.GOLD_INGOT:Items.IRON_INGOT;
            var middle=name.equals("powered_rail")?Items.STICK:name.equals("detector_rail")?Items.STONE_PRESSURE_PLATE:Items.REDSTONE_TORCH;
            var top=name.equals("activator_rail")?new ItemStack(Items.STICK):ItemStack.EMPTY;
            var bottom=name.equals("activator_rail")?Items.STICK:Items.REDSTONE;
            var input=CraftingInput.of(3,3,List.of(new ItemStack(border),top,new ItemStack(border),new ItemStack(border),new ItemStack(middle),new ItemStack(border),new ItemStack(border),new ItemStack(bottom),new ItemStack(border)));
            var id=ResourceKey.<Recipe<?>>create(Registries.RECIPE,net.minecraft.resources.Identifier.parse("minecraft:"+name));
            var recipe=(ShapedRecipe)player.level().recipeAccess().byKey(id).orElseThrow().value();
            require(recipe.matches(input,player.level())&&recipe.assemble(input).getCount()==16,"native vanilla "+name+" recipe retains its ingredients and produces 16");
        }
    }
    private void cleanup(){
        if(cleaned||originalBook==null)return;cleaned=true;
        player.getRecipeBook().loadUntrusted(originalBook,key->player.level().recipeAccess().byKey(key).isPresent());player.getRecipeBook().sendInitialRecipeBook(player);
        if(originalSlot!=null)player.getInventory().setItem(PROBE_SLOT,originalSlot);
        for(var entry:originalProgress.entrySet())for(String criterion:entry.getKey().value().criteria().keySet()) {
            if(entry.getValue().contains(criterion))player.getAdvancements().award(entry.getKey(),criterion);
            else player.getAdvancements().revoke(entry.getKey(),criterion);
        }
        try{Files.writeString(work.resolve("catalog-server-checks.json"),new Gson().toJson(checks));}catch(Exception failure){throw new RuntimeException(failure);}
    }
}
