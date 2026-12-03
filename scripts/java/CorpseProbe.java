package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.*;

import java.nio.file.*;
import java.util.*;

/** Agent-only integration probe: actual native death/drop pipeline and durable corpse recovery. */
public final class CorpseProbe implements ModInitializer {
    private static final Path WORK=Path.of("../.tools/corpse-check");
    private static final BlockPos GROUND=new BlockPos(8,180,8);
    private static final GameProfile PROFILE=new GameProfile(UUID.nameUUIDFromBytes("CorpseProbeOwner".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"CorpseProbeOwner");
    private final List<String> checks=new ArrayList<>(), failures=new ArrayList<>();
    private MinecraftServer server;private ServerLevel level;private int ticks;private boolean done;
    private ServerPlayer player;
    private ServerPlayer roofWaiting;
    @Override public void onInitialize(){
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler,sender,s)->{
            if(handler.player.getGameProfile().name().equals("GV2RenderTest"))
                handler.player.teleportTo(s.overworld(),8.5,180,12.5,Set.of(),180,18,true);
        });
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();level.setChunkForced(0,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(s->{
            if(s!=server || done)return;
            if(++ticks<40 || level.getChunkSource().getChunkNow(0,0)==null)return;
            if(Integer.getInteger("gv2.corpse.phase",1)==4){
                if(roofWaiting==null){var n=server.getLevel(Level.NETHER);roofWaiting=FakePlayer.get(n,new GameProfile(UUID.nameUUIDFromBytes("RoofAsync".getBytes()),"RoofAsync"));roofWaiting.setPos(512.5,130,512.5);require(n.getChunkSource().getChunkNow(32,32)==null,"async rescue begins in an unloaded Nether chunk");}
                NetherRoofSafety.check(roofWaiting);
                if(roofWaiting.getY()>=128 && ticks<1000)return;
                try{require(roofWaiting.getY()<128&&SafeLanding.isSafe(roofWaiting.level(),roofWaiting.blockPosition()),"temporary loading ticket finds a safe floor in previously unloaded chunk");require(!net.minecraft.core.registries.BuiltInRegistries.TICKET_TYPE.getValue(Govnoshevanie2.id("nether_roof_rescue")).persist(),"rescue tickets cannot persist across a crash or restart");
                    var cross=new CorpseStore.Entry(UUID.randomUUID(),new UUID(0,0),"CrossDimVoid",Level.NETHER.identifier(),roofWaiting.position(),System.currentTimeMillis(),0,List.of(new ItemStack(Items.DIAMOND,2)),Mannequin.DEFAULT_PROFILE,Optional.of(GlobalPos.of(Level.OVERWORLD,GROUND)));PlayerCorpses.database().create(cross);CorpseRecovery.add(cross);PlayerCorpses.recoverHandle(cross.id(),roofWaiting.level());var body=(Mannequin)roofWaiting.level().getEntity(cross.id());body.setPos(body.getX(),-1000,body.getZ());body.checkBelowWorld();require(level.getEntity(cross.id()) instanceof Mannequin moved&&!moved.isRemoved()&&moved.position().distanceToSqr(Vec3.atBottomCenterOf(GROUND))<1,"falling corpse survives native cross-dimension void rescue");
                    var collector=FakePlayer.get(level,new GameProfile(UUID.nameUUIDFromBytes("CrossCollector".getBytes()),"CrossCollector"));collector.setHealth(20);collector.setPos(Vec3.atBottomCenterOf(GROUND));require(PlayerCorpses.collect(collector,(Mannequin)level.getEntity(cross.id())),"cross-dimension rescued corpse retains one claimable inventory");for(var drop:items())drop.discard();
                }catch(Throwable e){e.printStackTrace();failures.add(e.toString());}
            }
            done=true;
            try{int phase=Integer.getInteger("gv2.corpse.phase",1);if(phase==2)phaseTwo();else if(phase==1)phaseOne();}
            catch(Throwable e){e.printStackTrace();failures.add(e.toString());}
            try{Files.writeString(WORK.resolve("phase"+Integer.getInteger("gv2.corpse.phase",1)+".json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures)));}catch(Exception e){e.printStackTrace();}
            System.out.println("GV2_CORPSE_PROBE "+(failures.isEmpty()?"PASS":"FAIL")+" "+checks+" "+failures);
        });
    }
    private void phaseOne()throws Exception{
        level.setBlock(GROUND.below(),Blocks.STONE.defaultBlockState(),3);
        level.setBlock(GROUND,Blocks.AIR.defaultBlockState(),3);level.setBlock(GROUND.above(),Blocks.AIR.defaultBlockState(),3);
        player=FakePlayer.get(level,PROFILE);player.setGameMode(GameType.SURVIVAL);player.setHealth(20);player.setPos(Vec3.atBottomCenterOf(GROUND));player.setOnGround(true);
        PlayerCorpses.rememberGround(player);require(PlayerCorpses.lastGround(player).orElseThrow().pos().equals(GROUND),"last onGround remembered");
        var saved=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());player.saveWithoutId(saved);NbtIo.writeCompressed(saved.buildResult(),WORK.resolve("ground-player.dat"));
        // A second instance reproduces the save/reload path used across logout/restart.
        player.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),saved.buildResult()));
        require(PlayerCorpses.lastGround(player).orElseThrow().pos().equals(GROUND),"ground attachment survives player NBT reload");
        player.getInventory().clearContent();player.getInventory().setItem(0,new ItemStack(Items.DIAMOND,17));player.getInventory().setItem(40,new ItemStack(Items.ENDER_PEARL,9));
        player.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.DIAMOND_SWORD));
        player.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));
        player.setItemSlot(EquipmentSlot.FEET,new ItemStack(Items.DIAMOND_BOOTS));
        player.setItemSlot(EquipmentSlot.LEGS,new ItemStack(Items.DIAMOND_LEGGINGS));
        player.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.DIAMOND_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.DIAMOND_HELMET));
        player.containerMenu.setCarried(new ItemStack(Items.EMERALD,3));player.inventoryMenu.slots.get(1).set(new ItemStack(Items.GOLD_INGOT,5));
        player.giveExperiencePoints(150);int expectedXp=player.getExperienceReward(level,null);
        Map<Item,Integer> expected=Map.of(Items.DIAMOND,17,Items.ENDER_PEARL,9,Items.DIAMOND_SWORD,1,Items.SHIELD,1,
                Items.DIAMOND_BOOTS,1,Items.DIAMOND_LEGGINGS,1,Items.DIAMOND_CHESTPLATE,1,Items.DIAMOND_HELMET,1,
                Items.EMERALD,3,Items.GOLD_INGOT,5);
        player.setHealth(0);player.die(level.damageSources().generic());
        var entries=PlayerCorpses.database().listForOwner(PROFILE.id());require(entries.size()==1,"exactly one record from real player death");
        UUID id=entries.getFirst().id();var entry=PlayerCorpses.database().get(id).orElseThrow();
        require(count(entry.items()).equals(expected),"inventory, armor, offhand, cursor and crafting contents captured once");
        List<EquipmentSlot> visualSlots=List.of(EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND,EquipmentSlot.FEET,
                EquipmentSlot.LEGS,EquipmentSlot.CHEST,EquipmentSlot.HEAD);
        require(entry.visuals().size()==visualSlots.size()
                        && entry.visuals().get(0).is(Items.DIAMOND_SWORD)&&entry.visuals().get(1).is(Items.SHIELD)
                        && entry.visuals().get(2).is(Items.DIAMOND_BOOTS)&&entry.visuals().get(3).is(Items.DIAMOND_LEGGINGS)
                        && entry.visuals().get(4).is(Items.DIAMOND_CHESTPLATE)&&entry.visuals().get(5).is(Items.DIAMOND_HELMET),
                "durable visual snapshot preserves main hand, offhand and all four armor slots");
        require(entry.experience()==expectedXp && expectedXp>0,"vanilla death XP captured without immediate orb payout");
        require(player.getInventory().isEmpty() && player.containerMenu.getCarried().isEmpty(),"dead player has no duplicate inventory or cursor");
        require(items().isEmpty() && orbs().isEmpty(),"death produced no loose items or XP");
        Mannequin corpse=(Mannequin)level.getEntity(id);require(corpse!=null && corpse.isPermanentlyInvulnerable(),"native invulnerable mannequin spawned");
        require(visualSlots.stream().allMatch(slot -> ItemStack.isSameItemSameComponents(
                        corpse.getItemBySlot(slot), entry.visuals().get(visualSlots.indexOf(slot)))),
                "mannequin wears and holds only copies of the saved visual snapshot");
        require(!corpse.hurtServer(level,level.damageSources().fellOutOfWorld(),1000),"void damage cannot hurt corpse");
        corpse.kill(level);require(!corpse.isRemoved()&&items().isEmpty(),"kill cannot remove corpse or drop its visual copies");
        // Forced movement below the kill plane must return to the persistent ground, never vanish.
        corpse.setPos(100000,-1000,100000);corpse.checkBelowWorld();
        require(!corpse.isRemoved() && corpse.position().distanceToSqr(Vec3.atBottomCenterOf(GROUND))<1,"corpse below world rescued to remembered safe ground");
        player.setHealth(20);player.setPos(corpse.position());
        require(PlayerCorpses.collect(player,corpse),"first interaction claims corpse");
        require(!PlayerCorpses.collect(player,corpse),"second interaction cannot claim it again");
        require(count(items().stream().map(ItemEntity::getItem).toList()).equals(expected),"single native scatter contains exact captured quantities");
        require(orbs().stream().mapToInt(ExperienceOrb::getValue).sum()==expectedXp,"exact vanilla XP paid once");
        require(PlayerCorpses.database().get(id).isEmpty(),"collected corpse content removed from database");
        for(var e:items())e.discard();for(var e:orbs())e.discard();
        Mannequin stale=EntityTypes.MANNEQUIN.create(level,EntitySpawnReason.TRIGGERED);stale.setUUID(id);stale.addTag(PlayerCorpses.TAG);stale.setPos(player.position());level.addFreshEntity(stale);require(stale.isRemoved(),"stale chunk copy with consumed ID discarded");
        var kept=FakePlayer.get(level,new GameProfile(UUID.nameUUIDFromBytes("KeptCorpse".getBytes()),"KeptCorpse"));kept.setHealth(20);kept.getInventory().clearContent();kept.getInventory().setItem(0,new ItemStack(Items.DIAMOND,11));kept.setPos(player.position());level.getGameRules().set(GameRules.KEEP_INVENTORY,true,server);kept.setHealth(0);kept.die(level.damageSources().generic());level.getGameRules().set(GameRules.KEEP_INVENTORY,false,server);require(kept.getInventory().getItem(0).getCount()==11&&PlayerCorpses.database().list().isEmpty(),"keepInventory retains items without creating a duplicate corpse");
        // A new player death in the remote End void reuses the Overworld ground instead of searching islands.
        ServerLevel end=server.getLevel(Level.END);var voidPlayer=FakePlayer.get(end,new GameProfile(UUID.nameUUIDFromBytes("VoidCorpse".getBytes()),"VoidCorpse"));
        voidPlayer.load(TagValueInput.create(ProblemReporter.DISCARDING,end.registryAccess(),saved.buildResult()));
        voidPlayer.setHealth(20);voidPlayer.getInventory().clearContent();voidPlayer.getInventory().setItem(0,new ItemStack(Items.DIAMOND,7));
        voidPlayer.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));voidPlayer.setPos(200000,-1000,200000);voidPlayer.setHealth(0);voidPlayer.die(end.damageSources().fellOutOfWorld());
        var remain=PlayerCorpses.database().list();require(remain.size()==1,"void death persists one corpse");
        var pending=PlayerCorpses.database().get(remain.getFirst().id()).orElseThrow();require(pending.dimension().equals(Level.OVERWORLD.identifier()) && pending.position().distanceToSqr(Vec3.atBottomCenterOf(GROUND))<1,"far End void death goes directly to last ground across dimensions");
        Files.writeString(WORK.resolve("pending-id.txt"),pending.id().toString());
        var freshStore=new CorpseStore(server.getWorldPath(LevelResource.ROOT).resolve("govnoshevanie2/corpses"),level.registryAccess());
        require(freshStore.get(pending.id()).orElseThrow().items().stream().anyMatch(stack->stack.is(Items.DIAMOND)&&stack.getCount()==7)
                        &&freshStore.get(pending.id()).orElseThrow().items().stream().anyMatch(stack->stack.is(Items.SHIELD)),
                "new DB instance reads pending loot from disk");
        testRoof();
    }
    private void phaseTwo()throws Exception{
        UUID id=UUID.fromString(Files.readString(WORK.resolve("pending-id.txt")));var e=PlayerCorpses.database().get(id).orElseThrow();
        require(e.items().size()==2&&e.items().stream().anyMatch(stack->stack.is(Items.DIAMOND)&&stack.getCount()==7)
                        &&e.items().stream().anyMatch(stack->stack.is(Items.SHIELD)),"uncollected loot survives full process restart");
        require(level.getEntity(id) instanceof Mannequin,"missing mannequin handle automatically recovered from DB after restart");
        Mannequin recovered=(Mannequin)level.getEntity(id);
        require(recovered.getItemBySlot(EquipmentSlot.OFFHAND).is(Items.SHIELD),
                "recovered mannequin reapplies its saved equipment visual after restart");
        player=FakePlayer.get(level,PROFILE);player.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),NbtIo.readCompressed(WORK.resolve("ground-player.dat"),NbtAccounter.unlimitedHeap())));require(PlayerCorpses.lastGround(player).orElseThrow().pos().equals(GROUND),"last ground survives full process restart");
        var source=server.createCommandSourceStack().withEntity(player).withLevel(level).withPosition(player.position());
        require(server.getCommands().getDispatcher().execute("corpse locate "+id,source)==1,"operator locate works for unloaded/offline owner");
        player.setHealth(20);player.setPos(12,180,12);require(server.getCommands().getDispatcher().execute("corpse bring "+id,source)==1,"operator brings corpse from durable DB");
        Mannequin corpse=(Mannequin)level.getEntity(id);require(corpse!=null&&corpse.position().distanceToSqr(player.position())<1,"brought corpse actually reaches operator");
        require(PlayerCorpses.collect(player,corpse),"persisted corpse can be collected once after restart");require(!PlayerCorpses.collect(player,corpse),"repeated collection after restart cannot duplicate");
        for(var item:items())item.discard();for(var orb:orbs())orb.discard();level.setChunkForced(0,0,false);
        for(int x=7;x<=9;x++)for(int z=7;z<=13;z++)level.setBlock(new BlockPos(x,179,z),Blocks.STONE.defaultBlockState(),3);
        var fixture=new CorpseStore.Entry(UUID.randomUUID(),new UUID(0,0),"ClientFixture",Level.OVERWORLD.identifier(),Vec3.atBottomCenterOf(GROUND),System.currentTimeMillis(),3,List.of(new ItemStack(Items.DIAMOND,8)),Mannequin.DEFAULT_PROFILE,Optional.of(GlobalPos.of(Level.OVERWORLD,GROUND)));
        PlayerCorpses.database().create(fixture);CorpseRecovery.add(fixture);PlayerCorpses.recoverHandle(fixture.id(),level);
    }
    private void testRoof()throws Exception{
        ServerLevel nether=server.getLevel(Level.NETHER);nether.getChunk(0,0);
        int x=7,z=7;
        for(int y=1;y<=126;y++)nether.setBlock(new BlockPos(x,y,z),Blocks.NETHERRACK.defaultBlockState(),2);
        nether.setBlock(new BlockPos(x,99,z),Blocks.STONE.defaultBlockState(),2);nether.setBlock(new BlockPos(x,100,z),Blocks.AIR.defaultBlockState(),2);nether.setBlock(new BlockPos(x,101,z),Blocks.AIR.defaultBlockState(),2);
        var p=FakePlayer.get(nether,new GameProfile(UUID.nameUUIDFromBytes("RoofCorpseProbe".getBytes()),"RoofCorpseProbe"));p.setPos(x+.5,130,z+.5);NetherRoofSafety.check(p);require(p.getY()==100,"roof rescue chooses highest valid floor in same column");
        nether.setBlock(new BlockPos(x,100,z),Blocks.LAVA.defaultBlockState(),2);require(!SafeLanding.isSafe(nether,new BlockPos(x,100,z)),"lava feet are never safe");nether.setBlock(new BlockPos(x,100,z),Blocks.AIR.defaultBlockState(),2);nether.setBlock(new BlockPos(x,101,z),Blocks.STONE.defaultBlockState(),2);require(!SafeLanding.isSafe(nether,new BlockPos(x,100,z)),"one air block is insufficient");
        p.setPos(x+.5,130,z+.5);for(int i=0;i<8 && p.getY()>=128;i++)NetherRoofSafety.check(p);require(p.getY()<128&&SafeLanding.isSafe(nether,p.blockPosition())&&(p.blockPosition().getX()!=x||p.blockPosition().getZ()!=z),"blocked column uses a nearby safe floor instead of roof or lava");
    }
    private List<ItemEntity> items(){return level.getEntitiesOfClass(ItemEntity.class,new AABB(0,170,0,16,200,16));}
    private List<ExperienceOrb> orbs(){return level.getEntitiesOfClass(ExperienceOrb.class,new AABB(0,170,0,16,200,16));}
    private static Map<Item,Integer> count(List<ItemStack> list){Map<Item,Integer> r=new HashMap<>();for(var s:list)r.merge(s.getItem(),s.getCount(),Integer::sum);return r;}
    private void require(boolean ok,String check){if(!ok)throw new AssertionError(check);checks.add(check);}
}
