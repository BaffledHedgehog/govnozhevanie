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
import java.nio.file.*;
import java.util.*;

/** Real player recipe/progress packet fixture, with native state restored afterwards. */
public final class RecipeCatalogFixture implements ModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private ServerPlayer player;
    private ServerRecipeBook.Packed originalBook;
    private final Map<AdvancementHolder,Boolean> originalProgress=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>();
    private int age,stage;
    private boolean cleaned;
    private ResourceKey<Recipe<?>> key(String name){return ResourceKey.create(Registries.RECIPE,Govnoshevanie2.id(name));}
    private AdvancementHolder advancement(String name){return player.level().getServer().getAdvancements().get(Govnoshevanie2.id("recipe_catalog/"+name));}
    private boolean done(String name){return player.getAdvancements().getOrStartProgress(advancement(name)).isDone();}
    public void onInitialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(player==null)player=server.getPlayerList().getPlayerByName("GV2BloomCheck");
            if(player==null)return;
            if(Files.exists(work.resolve("render-client-done"))){cleanup();Files.writeString(work.resolve("render-cleaned"),"restored");return;}
            if(!Files.exists(work.resolve("catalog-client-ready")))return;
            if(stage==0){
                originalBook=player.getRecipeBook().pack();
                for(var holder:server.getAdvancements().getAllAdvancements())if(holder.id().getNamespace().equals(Govnoshevanie2.ID)&&holder.id().getPath().startsWith("recipe_catalog/")&&!holder.id().getPath().endsWith("/root"))
                    originalProgress.put(holder,player.getAdvancements().getOrStartProgress(holder).isDone());
                require(originalProgress.size()==103,"all 103 recipe entries loaded on server");
                var root=advancement("root");require(root!=null&&root.value().parent().isEmpty(),"catalogue root has no parent and creates its own tab");
                for(var holder:originalProgress.keySet())require(holder.value().rewards().recipes().isEmpty(),"catalogue grants no recipes: "+holder.id());
                for(var name:List.of("silicon_smelter","microprocessor_factory")){player.getRecipeBook().remove(key(name));player.getAdvancements().revoke(advancement(name),"learned");}
                player.getRecipeBook().add(key("mechanism_heart"));player.getAdvancements().revoke(advancement("mechanism_heart"),"learned");
                RecipeCatalog.queue(player);stage=1;age=0;return;
            }
            if(stage==1&&++age>=10){
                require(done("mechanism_heart"),"login backfill recognizes a recipe known before catalogue existed");
                require(!done("silicon_smelter")&&!done("microprocessor_factory"),"visibility never completes unknown recipe entries");
                require(!player.getRecipeBook().contains(key("microprocessor_factory")),"showing entries does not unlock unknown recipes");
                Files.writeString(work.resolve("catalog-state.json"),new Gson().toJson(Map.of("phase",0,"count",originalProgress.size())));stage=2;
            }
            if(stage==2&&Files.exists(work.resolve("catalog-learn"))){
                var recipe=player.level().recipeAccess().byKey(key("silicon_smelter")).orElseThrow();
                player.getRecipeBook().addRecipes(List.of(recipe),player);
                require(done("silicon_smelter"),"native future recipe unlock completes catalogue entry immediately");
                Files.writeString(work.resolve("catalog-state.json"),new Gson().toJson(Map.of("phase",1,"count",originalProgress.size())));stage=3;
            }
        }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("server-result.json"),new Gson().toJson(Map.of("error",failure.toString())));}catch(Exception ignored){}}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
    }
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void cleanup(){
        if(cleaned||originalBook==null)return;cleaned=true;
        player.getRecipeBook().loadUntrusted(originalBook,key->player.level().recipeAccess().byKey(key).isPresent());player.getRecipeBook().sendInitialRecipeBook(player);
        for(var entry:originalProgress.entrySet()){if(entry.getValue())player.getAdvancements().award(entry.getKey(),"learned");else player.getAdvancements().revoke(entry.getKey(),"learned");}
        try{Files.writeString(work.resolve("catalog-server-checks.json"),new Gson().toJson(checks));}catch(Exception failure){throw new RuntimeException(failure);}
    }
}
