package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.level.storage.loot.LootTable;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Restarts the dedicated Nexus visual world, never the gameplay world. */
public final class NexusPersistenceProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private int stage,age;private boolean finished;private CompletableFuture<?> future;
    private JsonObject saved;private int migrationAge,surfaceWait;
    private final BlockPos partial=new BlockPos(16,120,16),active=new BlockPos(16,160,16);
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(finished)return;
        try{
            if(++age>4800)throw new AssertionError("persistence/reload timeout stage="+stage);
            if(stage==0){
                saved=JsonParser.parseString(Files.readString(server.getWorldPath(LevelResource.ROOT).resolve("gv2_nexus/chains.json"))).getAsJsonObject();
                try(var files=Files.list(server.getWorldPath(LevelResource.PLAYER_DATA_DIR))){
                    var playerFile=files.filter(path->path.getFileName().toString().endsWith(".dat")).findFirst().orElseThrow();
                    var playerData=net.minecraft.nbt.NbtIo.readCompressed(playerFile,net.minecraft.nbt.NbtAccounter.create(4*1024*1024));
                    if(!playerData.getListOrEmpty("Inventory").toString().contains("govnoshevanie2:nexus/1/enchantment/"))throw new AssertionError("Generated enchanted book missing from saved player inventory");
                    checks.add("real client inventory on disk retains its first-world generated enchanted book after returning to Overworld");
                }
                if(saved.getAsJsonArray("worlds").size()!=2||saved.getAsJsonArray("routes").size()!=2)throw new AssertionError("visual chain missing");
                var loads=new ArrayList<CompletableFuture<?>>();
                for(var entry:saved.getAsJsonArray("worlds")){
                    var j=entry.getAsJsonObject();var profile=NexusProfile.read(j.getAsJsonObject("profile"));
                    var level=(NexusServerLevel)NexusWorlds.restoreLevel(server,profile.dimension());
                    if(level==null||level.getSeed()!=profile.seed())throw new AssertionError("dimension not restored with original seed");
                    var source=(NexusBiomeSource)level.getChunkSource().getGenerator().getBiomeSource();
                    if(!source.atlas.equals(NexusCompiler.savedAtlas(j.getAsJsonArray("definitions"))))throw new AssertionError("saved biome atlas changed on restart");
                    if(profile.terrain()==NexusProfile.Terrain.PROCEDURAL){
                        if(!source.terrain.orElseThrow().equals(NexusCompiler.savedTerrain(j.getAsJsonArray("definitions")).orElseThrow()))throw new AssertionError("saved procedural terrain changed on restart");
                        if(!j.has("arrival_pos"))throw new AssertionError("actual surface landing not saved");
                        checks.add("restored exact procedural terrain spec and saved surface landing");
                    }
                    var before=net.minecraft.world.clock.ClockState.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,j.get("clock")).getOrThrow();
                    if(level.nexusClockState().totalTicks()<before.totalTicks())throw new AssertionError("clock went backwards");
                    checks.add("restored "+profile.dimension().identifier()+" seed, independent clock and compiled definitions");
                }
                for(var entry:saved.getAsJsonArray("routes")){
                    var j=entry.getAsJsonObject();var endpoint=NexusWorlds.Endpoint.read(j.getAsJsonObject("source"));var level=server.getLevel(endpoint.dimension());
                    for(int z=(endpoint.center().getZ()-2)>>4;z<=(endpoint.center().getZ()+2)>>4;z++)for(int x=(endpoint.center().getX()-2)>>4;x<=(endpoint.center().getX()+2)>>4;x++){
                        var chunk=new ChunkPos(x,z);level.getChunkSource().updateChunkForced(chunk,true);loads.add(level.getChunkSource().getChunkFuture(x,z,ChunkStatus.FULL,true));
                    }
                }
                future=CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));stage=1;return;
            }
            if(future!=null){if(!future.isDone())return;future.join();future=null;}
            if(stage==1){
                if(++surfaceWait<5)return;
                for(var entry:saved.getAsJsonArray("routes")){
                    var j=entry.getAsJsonObject();var endpoint=NexusWorlds.Endpoint.read(j.getAsJsonObject("source"));var level=server.getLevel(endpoint.dimension());
                    if(!NexusWorlds.hasRoute(level,endpoint.center())||!NexusPortals.isOpen(level,endpoint.center()))throw new AssertionError("portal route/aperture lost after restart");
                    if(eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.get(level,endpoint.center())==null)throw new AssertionError("portal shader surface not restored");
                    checks.add("portal "+endpoint.dimension().identifier()+" keeps its saved target "+j.get("target"));
                    checks.add("chunk loading restores the portal material display after restart");
                }
                assertLoot(server);prepareBook(server);assertBook(server);future=server.reloadResources(server.getPackRepository().getSelectedIds());stage=2;return;
            }
            if(stage==2){
                assertLoot(server);checks.add("datapack reload retains generated loot and live native loot tables");
                assertBook(server);checks.add("generated enchanted book retains its level through NBT in all world contexts after real datapack reload");
                for(var e:saved.getAsJsonArray("routes")){
                    var endpoint=NexusWorlds.Endpoint.read(e.getAsJsonObject().getAsJsonObject("source"));var level=server.getLevel(endpoint.dimension());
                    for(int z=(endpoint.center().getZ()-2)>>4;z<=(endpoint.center().getZ()+2)>>4;z++)for(int x=(endpoint.center().getX()-2)>>4;x<=(endpoint.center().getX()+2)>>4;x++)level.getChunkSource().updateChunkForced(new ChunkPos(x,z),false);
                }
                var loads=new ArrayList<CompletableFuture<?>>();var ow=server.overworld();
                for(int z=0;z<=1;z++)for(int x=0;x<=1;x++){var c=new ChunkPos(x,z);ow.getChunkSource().updateChunkForced(c,true);loads.add(ow.getChunkSource().getChunkFuture(x,z,ChunkStatus.FULL,true));}
                future=CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));stage=3;return;
            }
            if(stage==3){
                ring(server.overworld(),partial,false);ring(server.overworld(),active,true);
                for(int z=0;z<=1;z++)for(int x=0;x<=1;x++)net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(server.overworld(),server.overworld().getChunk(x,z),false);
                stage=4;return;
            }
            if(stage==4&&++migrationAge>30){
                for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++){
                    var a=partial.relative(direction,2).relative(direction.getClockWise(),side);
                    var b=active.relative(direction,2).relative(direction.getClockWise(),side);
                    if(server.overworld().getBlockState(a).getValue(EndPortalFrameBlock.HAS_EYE))throw new AssertionError("old incomplete cross-chunk ring retains vanilla eye");
                    if(!server.overworld().getBlockState(b).getValue(EndPortalFrameBlock.HAS_EYE))throw new AssertionError("active old End portal lost its eye");
                }
                checks.add("old incomplete cross-chunk End ring loses eyes; active old End ring is preserved");
                for(int z=0;z<=1;z++)for(int x=0;x<=1;x++)server.overworld().getChunkSource().updateChunkForced(new ChunkPos(x,z),false);
                finish("");
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
    });}
    private void assertLoot(MinecraftServer server){
        for(var e:saved.getAsJsonArray("worlds")){
            var profile=NexusProfile.read(e.getAsJsonObject().getAsJsonObject("profile"));
            for(int i=0;i<8;i++)for(var prefix:List.of("loot/","loot/entity/"))if(server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,profile.key(prefix+i)))==LootTable.EMPTY)throw new AssertionError("generated loot lost: "+profile.key(prefix+i));
        }
        if(server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,Identifier.withDefaultNamespace("chests/simple_dungeon")))==LootTable.EMPTY)throw new AssertionError("native loot missing");
    }
    private net.minecraft.world.item.ItemStack savedBook;
    private ResourceKey<net.minecraft.world.item.enchantment.Enchantment> savedEnchantment;
    private void prepareBook(MinecraftServer server){
        savedEnchantment=ResourceKey.create(Registries.ENCHANTMENT,Govnoshevanie2.id("nexus/1/enchantment/0"));
        savedBook=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ENCHANTED_BOOK);
        var enchantments=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        enchantments.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(savedEnchantment),7);
        savedBook.set(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,enchantments.toImmutable());
    }
    private void assertBook(MinecraftServer server){
        for(var level:server.getAllLevels()){
            var access=level.registryAccess();var ops=access.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            var encoded=net.minecraft.world.item.ItemStack.CODEC.encodeStart(ops,savedBook).getOrThrow();
            var restored=net.minecraft.world.item.ItemStack.CODEC.parse(ops,encoded).getOrThrow();
            if(restored.get(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS).getLevel(access.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(savedEnchantment))!=7)
                throw new AssertionError("Generated book changed after registry reload in "+level.dimension().identifier());
        }
    }
    private void ring(net.minecraft.server.level.ServerLevel level,BlockPos center,boolean open){
        for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++)level.setBlock(center.relative(direction,2).relative(direction.getClockWise(),side),Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE,true).setValue(EndPortalFrameBlock.FACING,direction.getOpposite()),3);
        for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++)level.setBlock(center.offset(x,0,z),(open?Blocks.END_PORTAL:Blocks.AIR).defaultBlockState(),3);
    }
    private void finish(String error){finished=true;try{Files.writeString(Path.of(System.getProperty("gv2.nexusReport")),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"error",error)));}catch(Exception e){throw new RuntimeException(e);}}
}
