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
                require(originalProgress.size()==70,"60 recipe families and ten item discoveries loaded on server");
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
                Files.writeString(work.resolve("catalog-state.json"),new Gson().toJson(Map.of("phase",0,"count",originalProgress.size())));stage=2;
            }
            if(stage==2&&Files.exists(work.resolve("catalog-learn"))){
                resetFamily("pencil");resetFamily("voltmeter");
                player.getRecipeBook().addRecipes(List.of(player.level().recipeAccess().byKey(key("blue_pencil")).orElseThrow(),player.level().recipeAccess().byKey(key("crimson_voltmeter")).orElseThrow()),player);
                require(done("pencil")&&done("voltmeter"),"native future recipe unlock accepts any one family member");
                player.getInventory().setItem(PROBE_SLOT,new ItemStack(Content.PHANTOM_ENDER_PEARL));
                player.inventoryMenu.broadcastChanges();
                require(done("drop_phantom_ender_pearl"),"native inventory change awards the phantom pearl discovery");
                var recipe=player.level().recipeAccess().byKey(key("silicon_smelter")).orElseThrow();
                player.getRecipeBook().addRecipes(List.of(recipe),player);
                require(done("silicon_smelter"),"native future recipe unlock completes catalogue entry immediately");
                Files.writeString(work.resolve("catalog-state.json"),new Gson().toJson(Map.of("phase",1,"count",originalProgress.size())));stage=3;
            }
        }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("server-result.json"),new Gson().toJson(Map.of("error",failure.toString())));}catch(Exception ignored){}}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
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
