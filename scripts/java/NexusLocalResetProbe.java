package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.*;
import java.util.*;

/** Agent-only post-reset inventory decoding, without logging any player in. */
public final class NexusLocalResetProbe implements ModInitializer {
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        String error="";int players=0,stacks=0,generated=0;
        try(var files=Files.list(server.getWorldPath(LevelResource.PLAYER_DATA_DIR))){
            var ops=server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            for(var path:files.filter(p->p.getFileName().toString().endsWith(".dat")).toList()){
                var data=NbtIo.readCompressed(path,NbtAccounter.create(16*1024*1024));players++;
                if(data.getStringOr("Dimension","").startsWith("govnoshevanie2:nexus/"))throw new AssertionError("player remains in a retired Nexus");
                for(String key:List.of("Inventory","EnderItems"))for(var entry:data.getListOrEmpty(key)){
                    var stack=ItemStack.CODEC.parse(ops,entry).getOrThrow();stacks++;
                    for(var holder:stack.getEnchantments().keySet())if(holder.unwrapKey().orElseThrow().identifier().getPath().startsWith("nexus/"))generated++;
                    var stored=stack.get(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS);
                    if(stored!=null)for(var holder:stored.keySet())if(holder.unwrapKey().orElseThrow().identifier().getPath().startsWith("nexus/"))generated++;
                }
            }
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        try{Files.writeString(Path.of(System.getProperty("gv2.localResetReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","error",error,"players",players,"decoded_stacks",stacks,"resolved_generated_enchantments",generated)));}
        catch(Exception failure){throw new RuntimeException(failure);}
    });}
}
