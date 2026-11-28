package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import java.nio.file.*;
import java.util.*;

/** Agent-only actual vanilla packet flow for chest journals and inventory-triggered discovery. */
public final class StoryDiscoveryFixture implements ModInitializer {
    private ServerPlayer player;private final Map<String,Boolean> results=new LinkedHashMap<>();private boolean saved;
    private static final List<String> RECIPES=List.of("reacting_spyglass","serenotenous_orb_from_shards","living_drill");
    @Override public void onInitialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            if(!handler.player.getGameProfile().name().startsWith("GV2RenderTest"))return;
            results.clear();saved=false;
            player=handler.player;player.closeContainer();player.getInventory().clearContent();player.setGameMode(GameType.SURVIVAL);
            for(String id:RECIPES){var key=ResourceKey.<Recipe<?>>create(Registries.RECIPE,Govnoshevanie2.id(id));player.level().recipeAccess().byKey(key).ifPresent(r->player.getRecipeBook().removeRecipes(List.of(r),player));var advancement=server.getAdvancements().get(Govnoshevanie2.id("recipes/"+id));for(var criterion:advancement.value().criteria().keySet())player.getAdvancements().revoke(advancement,criterion);}
            results.put("before_items_all_three_locked",RECIPES.stream().noneMatch(this::knows));
            var level=server.overworld();for(int x=5;x<=12;x++)for(int z=5;z<=14;z++)level.setBlock(new BlockPos(x,179,z),Blocks.STONE.defaultBlockState(),3);
            BlockPos pos=new BlockPos(8,180,8);level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);level.setBlock(pos,Blocks.CHEST.defaultBlockState(),3);
            var chest=(ChestBlockEntity)level.getBlockEntity(pos);chest.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,net.minecraft.resources.Identifier.withDefaultNamespace("chests/village/village_plains_house")),42);chest.getItem(0);
            for(Item item:List.of(Content.TRANSFORMING_LENS,Content.SHARD,Content.ORB))for(int slot=0;slot<27;slot++)if(chest.getItem(slot).isEmpty()){chest.setItem(slot,new ItemStack(item));break;}
            player.teleportTo(level,8.5,180,11.5,Set.of(),180,24,true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(player==null||saved)return;
            if(player.containerMenu.getCarried().is(Content.ENGINEER_NOTES)&&!player.getInventory().contains(s->s.is(Content.ENGINEER_NOTES)))results.put("engineer_cursor_acquisition_recorded",StoryLoot.hasFound(player,Content.ENGINEER_NOTES));
            if(player.getInventory().contains(s->s.is(Content.TRANSFORMING_LENS)))results.put("lens_unlocks_scope",knows("reacting_spyglass"));
            if(player.getInventory().contains(s->s.is(Content.SHARD)))results.put("shard_unlocks_orb",knows("serenotenous_orb_from_shards"));
            if(player.getInventory().contains(s->s.is(Content.ORB)))results.put("orb_unlocks_drill",knows("living_drill"));
            if(player.getInventory().contains(s->s.is(Content.ALCHEMIST_JOURNAL)))results.put("alchemy_pickup_recorded",StoryLoot.hasFound(player));
            if(player.getInventory().contains(s->s.is(Content.ENGINEER_NOTES)))results.put("engineer_pickup_recorded",StoryLoot.hasFound(player,Content.ENGINEER_NOTES));
            if(results.size()==7&&results.values().stream().allMatch(Boolean::booleanValue)){saved=true;player.setHealth(17);write("PASS");}
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{if(handler.player==player&&!saved)write("FAIL");});
    }
    private boolean knows(String id){return player.getRecipeBook().contains(ResourceKey.create(Registries.RECIPE,Govnoshevanie2.id(id)));}
    private void write(String status){try{Files.writeString(Path.of("../.tools/story-loot-check/client-server.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",status,"checks",results)));}catch(Exception e){e.printStackTrace();}System.out.println("GV2_STORY_REAL_CLIENT "+status+" "+results);}
}
