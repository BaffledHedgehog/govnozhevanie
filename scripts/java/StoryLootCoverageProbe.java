package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.*;

import java.nio.file.*;
import java.util.*;

/** All native village tables plus real menu/break/null-context paths, not direct StoryLoot helper calls. */
public final class StoryLootCoverageProbe implements ModInitializer {
    private static final BlockPos POS=new BlockPos(8,190,8);
    private static final Path OUTPUT=Path.of(System.getProperty("gv2.storyLootOutput","../.tools/story-loot-check/loot-result.json"));
    private final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private ServerLevel level;private MinecraftServer server;private int ticks,serial;private boolean done;
    private java.util.concurrent.CompletableFuture<Void> actorsReady;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();level.setChunkForced(0,0,true);actorsReady=registerActors();});
        ServerTickEvents.END_SERVER_TICK.register(s->{if(s!=server||done||++ticks<40||!actorsReady.isDone()||level.getChunkSource().getChunkNow(0,0)==null)return;done=true;actorsReady.join();run();});
    }
    private void run(){
        var tables=server.getResourceManager().listResources("loot_table/chests/village",id->id.getNamespace().equals("minecraft")&&id.getPath().endsWith(".json")).keySet().stream().map(id->ResourceKey.<LootTable>create(Registries.LOOT_TABLE,id.withPath(id.getPath().substring("loot_table/".length(),id.getPath().length()-5)))).sorted(Comparator.comparing(k->k.identifier().toString())).toList();
        test("all 16 native village loot tables discovered",()->require(tables.size()==16,"actual tables="+tables.size()));
        for(var key:tables){
            test(key.identifier()+" first open guarantees journal without displacing native loot",()->{
                var p=player();var chest=chest(key,42);ChestBlockEntity vanilla=new ChestBlockEntity(POS,Blocks.CHEST.defaultBlockState());vanilla.setLevel(level);vanilla.setLootTable(key,42);vanilla.unpackLootTable(null);
                chest.createMenu(1,p.getInventory(),p);require(books(chest)==1,"missing first book");require(books(chest,Content.ENGINEER_NOTES)==1,"missing first engineer notes");
                for(int slot=0;slot<27;slot++)if(!vanilla.getItem(slot).isEmpty())require(ItemStack.matches(vanilla.getItem(slot),chest.getItem(slot)),"vanilla item displaced at slot "+slot);
                chest.createMenu(2,p.getInventory(),p);require(books(chest)==1,"reopening inserted another book");
            });
            test(key.identifier()+" carried journal suppresses bonus",()->{
                var p=player();p.getInventory().setItem(0,new ItemStack(Content.ALCHEMIST_JOURNAL));var c=chest(key,42);c.createMenu(1,p.getInventory(),p);require(books(c)==0,"bonus despite owned journal");require(books(c,Content.ENGINEER_NOTES)==1,"alchemy ownership incorrectly suppressed engineer notes");
            });
            test(key.identifier()+" engineer notes suppress only their own bonus",()->{var p=player();p.getInventory().setItem(0,new ItemStack(Content.ENGINEER_NOTES));var c=chest(key,42);c.createMenu(1,p.getInventory(),p);require(books(c,Content.ENGINEER_NOTES)==0&&books(c)==1,"journal ownership histories are not independent");});
        }
        if(!tables.isEmpty()){
            var key=tables.getFirst();
            test("null opener, hopper access and block-entity save/reload retain first-reader bonus",()->{
                var p=player();var c=chest(key,21);c.getItem(0);require(books(c)==0,"non-player got a journal");
                var nbt=c.saveWithFullMetadata(level.registryAccess());var reloaded=(ChestBlockEntity)BlockEntity.loadStatic(POS,Blocks.CHEST.defaultBlockState(),nbt,level.registryAccess());reloaded.setLevel(level);reloaded.createMenu(1,p.getInventory(),p);require(books(reloaded)==1&&books(reloaded,Content.ENGINEER_NOTES)==1,"pending bonus lost through null access or save/reload");
            });
            test("each new player gets one guaranteed journal offer from an already-looted village chest",()->{
                var first=player();var second=player();var c=chest(key,333);
                c.createMenu(1,first.getInventory(),first);
                require(books(c)==1&&books(c,Content.ENGINEER_NOTES)==1,"first player missed guaranteed journals");
                var saved=c.saveWithFullMetadata(level.registryAccess());
                var reloaded=(ChestBlockEntity)BlockEntity.loadStatic(POS,Blocks.CHEST.defaultBlockState(),saved,level.registryAccess());
                reloaded.setLevel(level);
                reloaded.createMenu(2,first.getInventory(),first);
                require(books(reloaded)==1&&books(reloaded,Content.ENGINEER_NOTES)==1,"same player received duplicate before pickup");
                reloaded.createMenu(3,second.getInventory(),second);
                require(books(reloaded)==2&&books(reloaded,Content.ENGINEER_NOTES)==2,"new player did not receive independent offers");
                reloaded.createMenu(4,second.getInventory(),second);
                require(books(reloaded)==2&&books(reloaded,Content.ENGINEER_NOTES)==2,"same player was offered twice after reload");
            });
            test("full repeat-open chest retries after space becomes available without dropping",()->{
                var first=player();var second=player();var c=chest(key,334);
                c.createMenu(1,first.getInventory(),first);
                for(int slot=0;slot<27;slot++)c.setItem(slot,new ItemStack(Items.DIRT,64));
                c.createMenu(2,second.getInventory(),second);
                require(droppedBooks()==0&&droppedBooks(Content.ENGINEER_NOTES)==0,"repeat-open bonus dropped from full chest");
                for(int slot=0;slot<2;slot++)c.setItem(slot,ItemStack.EMPTY);
                c.createMenu(3,second.getInventory(),second);
                require(books(c)==1&&books(c,Content.ENGINEER_NOTES)==1,"full chest failure was marked offered before insertion");
                require(droppedBooks()==0&&droppedBooks(Content.ENGINEER_NOTES)==0,"retry bonus dropped items");
            });
            test("double chest halves share per-player offer markers",()->{
                level.setBlock(POS,Blocks.AIR.defaultBlockState(),3);level.setBlock(POS.east(),Blocks.AIR.defaultBlockState(),3);cleanup();
                try{
                    var leftState=Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.NORTH).setValue(ChestBlock.TYPE,ChestType.LEFT);
                    var rightState=Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.NORTH).setValue(ChestBlock.TYPE,ChestType.RIGHT);
                    level.setBlock(POS,leftState,18);level.setBlock(POS.east(),rightState,18);
                    var left=(ChestBlockEntity)level.getBlockEntity(POS);var right=(ChestBlockEntity)level.getBlockEntity(POS.east());
                    left.setLootTable(key,71);right.setLootTable(key,72);
                    var first=player();var second=player();
                    left.unpackLootTable(first);right.unpackLootTable(first);
                    require(books(left)+books(right)==1&&books(left,Content.ENGINEER_NOTES)+books(right,Content.ENGINEER_NOTES)==1,"first player got duplicate offers across halves");
                    left.unpackLootTable(first);right.unpackLootTable(first);
                    require(books(left)+books(right)==1&&books(left,Content.ENGINEER_NOTES)+books(right,Content.ENGINEER_NOTES)==1,"same player got a second half offer");
                    left.unpackLootTable(second);right.unpackLootTable(second);
                    require(books(left)+books(right)==2&&books(left,Content.ENGINEER_NOTES)+books(right,Content.ENGINEER_NOTES)==2,"second player did not get independent offers across halves");
                }finally{
                    level.setBlock(POS,Blocks.AIR.defaultBlockState(),3);level.setBlock(POS.east(),Blocks.AIR.defaultBlockState(),3);cleanup();
                }
            });
            test("already-looted unmarked chest uses native loaded village structure lookup",()->{
                var chunk=(LevelChunk)level.getChunkSource().getChunkNow(POS.getX()>>4,POS.getZ()>>4);
                require(chunk!=null,"probe chest chunk is loaded");
                var oldStarts=new HashMap<>(chunk.getAllStarts());
                var oldReferences=new HashMap<net.minecraft.world.level.levelgen.structure.Structure,it.unimi.dsi.fastutil.longs.LongSet>();
                chunk.getAllReferences().forEach((structure,references)->oldReferences.put(structure,
                        new it.unimi.dsi.fastutil.longs.LongOpenHashSet(references)));
                try{
                    var village=level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                            .getValue(Identifier.withDefaultNamespace("village_plains"));
                    require(village!=null,"native plains village structure is registered");
                    var piece=new ProbePiece(new BoundingBox(POS));
                    var start=new StructureStart(village,new ChunkPos(POS.getX()>>4,POS.getZ()>>4),0,new PiecesContainer(List.of(piece)));
                    require(start.isValid(),"synthetic native village start is valid");
                    var selfReference=new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
                    selfReference.add(new ChunkPos(POS.getX()>>4,POS.getZ()>>4).pack());
                    chunk.setAllStarts(new HashMap<>(Map.of(village,start)));
                    chunk.setAllReferences(new HashMap<>(Map.of(village,selfReference)));
                    require(level.structureManager().getStructureWithPieceAt(POS,net.minecraft.tags.StructureTags.VILLAGE)==start,
                            "native structure manager finds the synthetic start through its chunk reference");

                    level.setBlock(POS,Blocks.AIR.defaultBlockState(),3);cleanup();
                    level.setBlock(POS,Blocks.CHEST.defaultBlockState(),3);
                    var oldChest=(ChestBlockEntity)level.getBlockEntity(POS);var first=player();var second=player();
                    oldChest.createMenu(1,first.getInventory(),first);
                    require(books(oldChest)==1&&books(oldChest,Content.ENGINEER_NOTES)==1,
                            "new player was not offered journals by the old unmarked chest");
                    oldChest.createMenu(2,first.getInventory(),first);
                    require(books(oldChest)==1&&books(oldChest,Content.ENGINEER_NOTES)==1,
                            "cached village classification duplicated the first player's offer");
                    oldChest.createMenu(3,second.getInventory(),second);
                    require(books(oldChest)==2&&books(oldChest,Content.ENGINEER_NOTES)==2,
                            "cached village classification blocked the second player's offer");
                }finally{
                    chunk.setAllStarts(oldStarts);
                    chunk.setAllReferences(oldReferences);
                }
            });
            test("breaking an unopened village chest drops the first journal",()->{
                var p=player();chest(key,11);require(p.gameMode.destroyBlock(POS),"native break refused");require(droppedBooks()==1&&droppedBooks(Content.ENGINEER_NOTES)==1,"no journal in broken chest drops");
            });
            test("full chest keeps all items and emits exactly one independent journal",()->{
                var p=player();var c=chest(key,22);c.getItem(0);for(int slot=0;slot<27;slot++)c.setItem(slot,new ItemStack(Items.DIRT,64));c.createMenu(1,p.getInventory(),p);require(droppedBooks()==1&&droppedBooks(Content.ENGINEER_NOTES)==1,"full chest bonus missing");for(int slot=0;slot<27;slot++)require(c.getItem(slot).is(Items.DIRT)&&c.getItem(slot).getCount()==64,"full chest contents displaced");c.createMenu(2,p.getInventory(),p);require(droppedBooks()==1&&droppedBooks(Content.ENGINEER_NOTES)==1,"full chest repeated payout");
            });
            test("journal on menu cursor suppresses duplicate bonus",()->{
                var p=player();p.containerMenu.setCarried(new ItemStack(Content.ALCHEMIST_JOURNAL));var c=chest(key,77);c.createMenu(1,p.getInventory(),p);require(books(c)==0,"bonus while holding journal on cursor");
            });
            test("found history survives player serialization and absent-book chance is 10 percent",()->{
                var p=player();p.getInventory().setItem(0,new ItemStack(Content.ALCHEMIST_JOURNAL));p.getInventory().setItem(1,new ItemStack(Content.ENGINEER_NOTES));p.getInventory().clearContent();var out=TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());p.saveWithoutId(out);p.load(TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),out.buildResult()));require(StoryLoot.hasFound(p)&&StoryLoot.hasFound(p,Content.ENGINEER_NOTES),"history lost on reload");p.getRandom().setSeed(1234567L);int found=0,engineer=0;for(int i=0;i<256;i++){var c=chest(key,i+100);c.createMenu(1,p.getInventory(),p);found+=books(c);engineer+=books(c,Content.ENGINEER_NOTES);}require(found>=10&&found<=45&&engineer>=10&&engineer<=45,"expected around 26/256 independently, actual "+found+" and "+engineer);
            });
            test("engineer notes use translated red, black, gray and research pages",()->{var pages=Content.ENGINEER_NOTES.getDefaultInstance().get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT).pages();require(pages.size()==3,"missing pages");var first=pages.getFirst().raw();require(first.getSiblings().getFirst().getStyle().getColor().getValue()==0xFF5555,"hint is not red");require(first.getSiblings().get(1).getStyle().getColor().getValue()==0x000000,"continuation is not black");require(pages.get(1).raw().getStyle().getColor().getValue()==0xAAAAAA,"note is not gray");require(first.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents,"book text not translated");require(pages.get(2).raw().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents,"research text not translated");});
        }
        cleanup();level.setBlock(POS,Blocks.AIR.defaultBlockState(),3);
        var data=Map.of("status",failures.isEmpty()?"PASS":"FAIL","tables",tables.stream().map(t->t.identifier().toString()).toList(),"checks",checks,"failures",failures);
        try{Files.createDirectories(OUTPUT.toAbsolutePath().getParent());Files.writeString(OUTPUT,new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(data));}catch(Exception e){e.printStackTrace();}
        System.out.println("GV2_STORY_LOOT_COVERAGE "+new com.google.gson.Gson().toJson(data));
    }
    private ServerPlayer player(){int n=serial++;var p=FakePlayer.get(level,new GameProfile(UUID.nameUUIDFromBytes(("LootCoverage"+n).getBytes()),"LootProbe"+n));p.getInventory().clearContent();p.setGameMode(GameType.SURVIVAL);p.setPos(8.5,190,10.5);p.initInventoryMenu();return p;}
    private ChestBlockEntity chest(ResourceKey<LootTable> key,long seed){level.setBlock(POS,Blocks.AIR.defaultBlockState(),3);cleanup();level.setBlock(POS,Blocks.CHEST.defaultBlockState(),3);var c=(ChestBlockEntity)level.getBlockEntity(POS);c.setLootTable(key,seed);return c;}
    private static int books(net.minecraft.world.Container c){return books(c,Content.ALCHEMIST_JOURNAL);}
    private static int books(net.minecraft.world.Container c,Item item){int n=0;for(int slot=0;slot<c.getContainerSize();slot++){var stack=c.getItem(slot);if(stack.is(item))n+=stack.getCount();}return n;}
    private int droppedBooks(){return droppedBooks(Content.ALCHEMIST_JOURNAL);}
    private int droppedBooks(Item item){return level.getEntitiesOfClass(ItemEntity.class,new AABB(POS).inflate(3)).stream().filter(e->e.getItem().is(item)).mapToInt(e->e.getItem().getCount()).sum();}
    private java.util.concurrent.CompletableFuture<Void> registerActors(){
        var all=new ArrayList<java.util.concurrent.CompletableFuture<Void>>();
        for(int i=0;i<64;i++){var future=new java.util.concurrent.CompletableFuture<Void>();all.add(future);var callback=new kotlin.coroutines.Continuation<kotlin.Unit>(){
            public kotlin.coroutines.CoroutineContext getContext(){return kotlin.coroutines.EmptyCoroutineContext.INSTANCE;}
            public void resumeWith(Object result){try{kotlin.ResultKt.throwOnFailure(result);future.complete(null);}catch(Throwable e){future.completeExceptionally(e);}}};
            Object result=com.github.quiltservertools.ledger.database.DatabaseManager.INSTANCE.logPlayer(UUID.nameUUIDFromBytes(("LootCoverage"+i).getBytes()),"LootProbe"+i,callback);if(result!=kotlin.coroutines.intrinsics.IntrinsicsKt.getCOROUTINE_SUSPENDED())callback.resumeWith(result);
        }
        return java.util.concurrent.CompletableFuture.allOf(all.toArray(java.util.concurrent.CompletableFuture[]::new));
    }
    private void cleanup(){for(var e:level.getEntitiesOfClass(ItemEntity.class,new AABB(POS).inflate(3)))e.discard();}
    private void test(String name,Throwing action){try{action.run();checks.add(name);}catch(Throwable e){failures.add(name+": "+e);e.printStackTrace();}}
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private interface Throwing{void run()throws Exception;}

    private static final class ProbePiece extends StructurePiece {
        ProbePiece(BoundingBox bounds){super(StructurePieceType.JIGSAW,0,bounds);}
        @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,net.minecraft.nbt.CompoundTag tag){}
        @Override public void postProcess(net.minecraft.world.level.WorldGenLevel world,StructureManager structures,
                net.minecraft.world.level.chunk.ChunkGenerator generator,net.minecraft.util.RandomSource random,
                BoundingBox chunkBounds,ChunkPos chunkPos,BlockPos reference){}
    }
}
