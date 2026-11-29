package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.npc.villager.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Disposable, bounded native checks. No player command or production-mod entrypoint. */
public final class MachineToolsProbe implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.machineWork"));
    private static final BlockPos HEART=new BlockPos(8,80,8),ROD=HEART.west(),FIRST=HEART.east(),SECOND=new BlockPos(10008,80,8),BELT=SECOND.east();
    private final ArrayList<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private MinecraftServer server;private ServerLevel level;private int ticks,phase,phaseTick;private boolean complete;
    private Cow wandTarget;private ItemEntity protectedItem,turnItem,verticalItem,remoteItem;private ServerPlayer caster,viewer;
    private final ArrayList<Entity> entities=new ArrayList<>();
    private final ArrayList<CrimsonCircle> manualCircles=new ArrayList<>();
    private int viewerTicks;private boolean clientPrepared,damageTested;
    private Cow clientTarget;private int clientMode;private float damageFive,damageEfficiency;private boolean secondDamage;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)level.setChunkForced(x,z,true);
            if(Integer.getInteger("gv2.portal.phase",1)==1)level.setChunkForced(625,0,true);
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"time set day");
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"gamerule minecraft:spawn_mobs false");
        });
        ServerTickEvents.END_SERVER_TICK.register(s->tick());
        ServerPlayConnectionEvents.JOIN.register((handler,sender,s)->{if(handler.player.getGameProfile().name().equals("GV2MachinesTest")){viewer=handler.player;viewerTicks=0;clientPrepared=false;damageTested=false;secondDamage=false;clientMode=0;}});
        ServerPlayConnectionEvents.DISCONNECT.register((handler,s)->{if(viewer==handler.player)s.execute(()->{viewer=null;clientPrepared=false;});});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{
            for(var entity:entities)if(!entity.isRemoved())entity.discard();manualCircles.forEach(CrimsonCircle::close);
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)level.setChunkForced(x,z,false);level.setChunkForced(625,0,false);
            level.setChunkForced(0,11,false);
        });
    }
    private void tick(){
        if(server==null)return;if(Files.exists(WORK.resolve("stop.flag"))){server.halt(false);return;}
        ticks++;
        if(!complete){
            try{
                if(++phaseTick>600)throw new IllegalStateException("timeout phase "+phase);
                if(phase==0&&ticks>60&&ready()){
                    if(Integer.getInteger("gv2.portal.phase",1)==2){phase=5;phaseTick=0;}
                    else{basic();wand();network();phase=1;phaseTick=0;}
                }else if(phase==1&&phaseTick>=35){
                    require(Math.abs(wandTarget.getHealth()-86)<.01,"wand delayed attacks bypass hurt cooldown: two seven-damage hits");
                    wandTarget.discard();
                    var network=CopperNetworks.get(level);var a=network.members.get(FIRST.asLong());var b=network.members.get(SECOND.asLong());
                    if(a==null||a!=b||a.dirty||a.hearts!=1||a.voltage!=999)return;
                    require(level.getChunkSource().getChunkNow(312,0)==null,"long exchange loads endpoints without loading its midpoint");
                    require(a.voltage==999,"one heart supplies the remote one-point conveyor in the same component");
                    require(remoteItem.getX()>BELT.getX()+1.3,"paid remote conveyor moves its item through native physics");
                    phase=2;phaseTick=0;motion();
                }else if(phase==2&&phaseTick>=8){
                    require(protectedItem.isAlive(),"charged copper never destroys item entities");
                    require(turnItem.getX()<25.0&&turnItem.getZ()<20.0,"native item motion turns without horizontal overshoot");
                    require(verticalItem.getY()>81,"vertical conveyor raises a touching native item");
                    var sign=level.getBlockEntity(new BlockPos(8,81,8));
                    require(sign instanceof SignBlockEntity&&((SignBlockEntity)sign).getText(SignTextSlot.FRONT).hasGlowingText(),"voltmeter writes native glowing sign text");
                    require(Block.getDrops(level.getBlockState(sign.getBlockPos()),level,sign.getBlockPos(),sign).stream().anyMatch(stack->stack.is(Content.VOLTMETERS.get("oak"))),"voltmeter preserves its item and wood in native drops");
                    phase=3;phaseTick=0;
                }else if(phase==3&&phaseTick>=25){
                    var network=CopperNetworks.get(level);var component=network.members.get(FIRST.asLong());
                    require(protectedItem.isAlive(),"item survives multiple electrical contact periods");
                    if(component==null||component.dirty)return;
                    report("PASS");
                }else if(phase==5){
                    var network=CopperNetworks.get(level);var a=network.members.get(FIRST.asLong());var b=network.members.get(SECOND.asLong());
                    if(a==null||a!=b||a.dirty)return;
                    require(a.hearts==1,"remote links and one-heart circuit survive actual server restart");
                    require(a.voltage==999,"remote conveyor consumes one point after restart");
                    require(level.getChunkSource().getChunkNow(312,0)==null,"restart restores endpoint tickets without loading intervening chunks");
                    basic();wand();network();phase=1;phaseTick=0;
                }
            }catch(Throwable failure){failure.printStackTrace();failures.add(failure.toString());report("FAIL");}
        }
        // A controlled constant source; native rods otherwise have their own expiry ticks.
        if(level.getBlockState(ROD).getBlock() instanceof LightningRodBlock&&!level.getBlockState(ROD).getValue(BlockStateProperties.POWERED))level.setBlock(ROD,level.getBlockState(ROD).setValue(BlockStateProperties.POWERED,true),3);
        if(viewer!=null&&viewer.connection.hasClientLoaded())client();
    }
    private boolean ready(){return level.getChunkSource().getChunkNow(0,0)!=null&&level.getChunkSource().getChunkNow(625,0)!=null;}
    private void basic(){
        var player=fake("MachinesNative");var stack=new ItemStack(Content.BLOOD_WAND);var ench=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        for(var key:List.of(Enchantments.POWER,Enchantments.UNBREAKING,Enchantments.FLAME,Enchantments.LOOTING,Enchantments.EFFICIENCY,Enchantments.MENDING,Enchantments.VANISHING_CURSE,Enchantments.KNOCKBACK))
            require(ench.getOrThrow(key).value().isSupportedItem(stack),"wand accepts native "+key.identifier());
        require(!ench.getOrThrow(Enchantments.INFINITY).value().isSupportedItem(stack),"wand does not accidentally accept Infinity");
        stack.enchant(ench.getOrThrow(Enchantments.MENDING),1);stack.setDamageValue(3);player.getInventory().setSelectedItem(stack);
        require(MendingExperience.repair(player,1)==0&&stack.getDamageValue()==3,"one XP is credited without fractional durability loss");
        require(MendingExperience.repair(player,1)==0&&stack.getDamageValue()==2,"second one-point XP repairs exactly one durability");
        require(MendingExperience.repair(player,5)==1&&stack.getDamageValue()==0,"mending costs two XP per durability and returns unused XP");
        var history=new VoltageHistory();for(int i=0;i<150;i++)history.add(i);
        require(history.min()==50&&history.max()==149&&Math.abs(history.average()-99.5)<1e-8,"voltmeter retains exactly the last hundred ticks");
        packager(player);books(player);loot(player);
    }
    private void packager(ServerPlayer player){
        var pos=new BlockPos(20,80,20);level.setBlock(pos,Blocks.CHEST.defaultBlockState(),3);player.setPos(20.5,80,18.5);
        var chest=(ChestBlockEntity)level.getBlockEntity(pos);var diamond=new ItemStack(Items.DIAMOND,37);diamond.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("probe payload"));chest.setItem(8,diamond);
        var carrier=new ItemStack(Content.PACKAGER);player.getInventory().setSelectedItem(carrier);
        var context=new UseOnContext(player,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));
        Content.PACKAGER.useOn(context);require(chest.isEmpty()&&carrier.has(DataComponents.CONTAINER),"packager stores native container contents and clears the source");
        var ops=level.registryAccess().createSerializationContext(NbtOps.INSTANCE);var saved=ItemStack.CODEC.encodeStart(ops,carrier).getOrThrow();
        carrier=ItemStack.CODEC.parse(ops,saved).getOrThrow();player.getInventory().setSelectedItem(carrier);
        context=new UseOnContext(player,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false));
        Content.PACKAGER.useOn(context);require(chest.getItem(8).getCount()==37&&ItemStack.isSameItemSameComponents(chest.getItem(8),diamond)&&!carrier.has(DataComponents.CONTAINER),"packager save/load preserves slots, counts and components without duplicates");
        Content.PACKAGER.useOn(context);Content.PACKAGER.useOn(context);require(chest.getItem(8).getCount()==37&&!carrier.has(DataComponents.CONTAINER),"repeated pack/unpack keeps exact item ownership");
        chest.setItem(0,new ItemStack(Content.PACKAGER));Content.PACKAGER.useOn(context);require(!carrier.has(DataComponents.CONTAINER)&&!chest.isEmpty(),"packager rejects nested packagers transactionally");
        level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
    }
    private void books(ServerPlayer player){
        level.getRandom().setSeed(42);var found=new HashSet<String>();
        for(int i=0;i<96;i++){
            var villager=new Villager(EntityTypes.VILLAGER,level);villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(),VillagerProfession.TOOLSMITH));
            StoryTrades.prepare(villager,player);int count=0;
            for(var offer:villager.getOffers())if(offer.getResult().is(Items.KNOWLEDGE_BOOK)){
                count++;var recipes=offer.getResult().get(DataComponents.RECIPES);for(var recipe:recipes)found.add(recipe.identifier().getPath());
                require(offer.getBaseCostA().getCount()>=2&&offer.getBaseCostA().getCount()<=16,"smith recipe price stays between two and sixteen copper");
            }
            require(count==3,"each smith keeps exactly three bonus recipe books");
        }
        require(found.containsAll(List.of("mechanical_conveyor","laser_exchanger","oak_voltmeter","pale_oak_voltmeter","cartographic_scanner")),"smith pool includes all new device books and voltmeter woods");
        var chestPos=new BlockPos(22,80,20);level.setBlock(chestPos,Blocks.CHEST.defaultBlockState(),3);var chest=(ChestBlockEntity)level.getBlockEntity(chestPos);
        chest.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,net.minecraft.resources.Identifier.withDefaultNamespace("chests/village/village_plains_house")),123L);chest.unpackLootTable(player);
        require(chest.hasAnyMatching(s->s.is(Content.NECROMANCER_NOTES)),"village chest includes the new necromancer journal for a fresh player");
        var next=fake("MachinesFresh");chest.unpackLootTable(next);require(chest.countItem(Content.NECROMANCER_NOTES)==2,"another player receives their journal in an already looted village chest");
        level.setBlock(chestPos,Blocks.AIR.defaultBlockState(),3);
    }
    private void loot(ServerPlayer player){
        for(var old:level.getEntitiesOfClass(ItemEntity.class,new AABB(-3,79,13,3,84,19)))old.discard();
        var boss=EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);var tag=new net.minecraft.nbt.CompoundTag();CrimsonWitherSkeleton.prepareSummon(tag);
        boss.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),tag));boss.setNoAi(true);boss.setPos(0,80,16);level.addFreshEntity(boss);entities.add(boss);
        require(boss.getExperienceReward(level,player)==500,"crimson skeleton awards five hundred native experience points");
        player.getInventory().setSelectedItem(ItemStack.EMPTY);boss.hurtServer(level,level.damageSources().playerAttack(player),1000);
        var amounts=new HashMap<Item,Integer>();for(var entity:level.getEntitiesOfClass(ItemEntity.class,new AABB(-3,79,13,3,84,19)))amounts.merge(entity.getItem().getItem(),entity.getItem().getCount(),Integer::sum);
        require(amounts.getOrDefault(Items.WITHER_SKELETON_SKULL,0)==1&&amounts.getOrDefault(Content.CRIMSON_HEART,0)==1,"crimson loot guarantees one skull and one material heart");
        int coal=amounts.getOrDefault(Items.COAL,0),bones=amounts.getOrDefault(Items.BONE,0);
        require(coal>=32&&coal<=64&&bones>=8&&bones<=16,"crimson native loot yields coal and bone ranges");
    }
    private void wand(){
        caster=fake("MachinesCaster");caster.setPos(.5,80,.5);caster.setYRot(0);caster.setXRot(5);
        var wand=new ItemStack(Content.BLOOD_WAND);caster.getInventory().setSelectedItem(wand);Content.BLOOD_WAND.use(level,caster,InteractionHand.MAIN_HAND);
        wandTarget=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);wandTarget.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);wandTarget.setHealth(100);wandTarget.setNoAi(true);wandTarget.setPos(.5,80,8.5);level.addFreshEntity(wandTarget);entities.add(wandTarget);
        Content.BLOOD_WAND.onUseTick(level,caster,wand,72000-19);require(wand.getDamageValue()==0,"wand waits the full first second");
        Content.BLOOD_WAND.onUseTick(level,caster,wand,72000-20);require(wand.getDamageValue()==3,"wand spends one durability on each of three circles");
        Content.BLOOD_WAND.onUseTick(level,caster,wand,72000-21);require(wand.getDamageValue()==3,"wand does not attack on the intervening tick");
        Content.BLOOD_WAND.onUseTick(level,caster,wand,72000-22);require(wand.getDamageValue()==6,"wand repeats its line after two ticks");
        require(BloodWandItem.incomingMultiplier(caster)==5,"active wand multiplies incoming damage by five");
        wand.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY),5);
        require(BloodWandItem.incomingMultiplier(caster)==2.5f,"Efficiency five lowers the vulnerability multiplier to 2.5");
        caster.stopUsingItem();require(BloodWandItem.incomingMultiplier(caster)==1,"releasing the wand immediately removes vulnerability");
    }
    private void network(){
        level.setBlock(HEART,Content.MECHANISM_HEART.defaultBlockState(),3);
        level.setBlock(ROD,Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST).setValue(BlockStateProperties.POWERED,true),3);
        level.setBlock(FIRST,Content.LASER_EXCHANGER.defaultBlockState(),3);level.setBlock(SECOND,Content.LASER_EXCHANGER.defaultBlockState(),3);
        level.setBlock(BELT,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST),3);
        if(LaserExchangers.peer(level,FIRST.asLong())!=SECOND.asLong())LaserExchangers.connect(level,FIRST,SECOND);
        remoteItem=new ItemEntity(level,BELT.getX()+.5,81,BELT.getZ()+.5,new ItemStack(Items.COBBLESTONE));level.addFreshEntity(remoteItem);entities.add(remoteItem);
        protectedItem=new ItemEntity(level,8.5,81,8.5,new ItemStack(Items.DIAMOND));level.addFreshEntity(protectedItem);entities.add(protectedItem);
        var signPos=HEART.above();var meter=new ItemStack(Content.VOLTMETERS.get("oak"));var placer=fake("MeterPlacer");placer.setPos(8.5,81,6.5);placer.getInventory().setSelectedItem(meter);
        meter.useOn(new UseOnContext(placer,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(HEART).add(0,.5,0),Direction.UP,HEART,false)));
    }
    private void motion(){
        var first=new BlockPos(20,80,20);var second=first.east();var up=first.east(2);
        level.setBlock(first,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST),3);
        level.setBlock(second,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.NORTH),3);
        level.setBlock(up,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.UP),3);
        turnItem=new ItemEntity(level,20.5,81,20.5,new ItemStack(Items.COBBLESTONE));verticalItem=new ItemEntity(level,22.5,80.5,19.9,new ItemStack(Items.COBBLESTONE));
        level.addFreshEntity(turnItem);level.addFreshEntity(verticalItem);entities.add(turnItem);entities.add(verticalItem);
        // Exercise native entity movement using exactly the same paid device operation.
        ServerTickEvents.END_LEVEL_TICK.register(l->{if(l!=level||complete||phase!=2)return;Conveyors.work(level,first,level.getBlockState(first));Conveyors.work(level,second,level.getBlockState(second));Conveyors.work(level,up,level.getBlockState(up));});
    }
    private ServerPlayer fake(String name){var p=ProbeActors.create(level,new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)),name));p.connection=new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(p);p.setGameMode(GameType.SURVIVAL);return p;}
    private void require(boolean condition,String description){if(!condition)throw new AssertionError(description);if(!checks.contains(description))checks.add(description);}
    private void report(String status){complete=true;try{Files.writeString(WORK.resolve(Integer.getInteger("gv2.portal.phase",1)==1?"native-tools-phase1.json":"native-tools-restart.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",status,"checks",checks,"failures",failures)));}catch(Exception e){throw new RuntimeException(e);}System.out.println("GV2_MACHINE_TOOLS "+status+" "+checks+" "+failures);}
    private void client(){
        if(++viewerTicks==30){
            viewer.setGameMode(GameType.SURVIVAL);viewer.teleportTo(level,.5,80,.5,Set.of(),0,5,true);viewer.setHealth(20);viewer.getInventory().clearContent();
            viewer.getInventory().setItem(0,new ItemStack(Content.BLOOD_WAND));viewer.getInventory().setItem(1,new ItemStack(Content.RESONATOR));
            viewer.getInventory().setSelectedSlot(0);viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(0));
            clientTarget=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);clientTarget.setNoAi(true);clientTarget.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);clientTarget.setHealth(1000);clientTarget.setPos(.5,80,8.5);level.addFreshEntity(clientTarget);entities.add(clientTarget);
            clientPrepared=true;clientMode=0;
        }
        if(!clientPrepared)return;
        if(clientMode==0&&clientTarget!=null){clientTarget.setPos(.5,80,8.5);clientTarget.setDeltaMovement(Vec3.ZERO);}
        if(clientMode==0&&viewer.isUsingItem()&&viewer.getUseItem().is(Content.BLOOD_WAND)){
            if(!damageTested&&viewerTicks>150){float before=viewer.getHealth();viewer.hurtServer(level,level.damageSources().generic(),1);damageFive=before-viewer.getHealth();damageTested=true;
                viewer.getUseItem().enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY),5);
            }else if(damageTested&&!secondDamage&&viewerTicks>180){float before=viewer.getHealth();viewer.hurtServer(level,level.damageSources().generic(),1);damageEfficiency=before-viewer.getHealth();secondDamage=true;
                try{Files.writeString(WORK.resolve("client-server.json"),new GsonBuilder().create().toJson(Map.of("held_use",true,"damage_x5",damageFive,"damage_efficiency5",damageEfficiency,"status",Math.abs(damageFive-5)<.01&&Math.abs(damageEfficiency-2.5)<.01?"PASS":"FAIL")));}catch(Exception e){throw new RuntimeException(e);}
            }
        }
        if(clientMode==0&&Files.exists(WORK.resolve("client-resonator.flag"))){
            clientMode=1;if(clientTarget!=null)clientTarget.discard();
            level.setChunkForced(0,11,true);
            level.setBlock(new BlockPos(0,81,20),Blocks.IRON_ORE.defaultBlockState(),3);
            level.setBlock(new BlockPos(0,81,180),Blocks.GOLD_BLOCK.defaultBlockState(),3);
            for(int x=-4;x<=4;x++)for(int y=80;y<=84;y++)level.setBlock(new BlockPos(x,y,10),Blocks.STONE.defaultBlockState(),3);
            viewer.teleportTo(level,.5,80,.5,Set.of(),0,0,true);
            try{Files.writeString(WORK.resolve("client-resonator-ready.flag"),"ready");}catch(Exception e){throw new RuntimeException(e);}
        }
        if(clientMode==1&&Files.exists(WORK.resolve("client-beam.flag"))){
            clientMode=2;viewer.teleportTo(level,5000.5,80,2.5,Set.of(),0,12,true);
            for(int y=80;y<83;y++)level.setBlock(new BlockPos(5000,y,5),Blocks.STONE.defaultBlockState(),3);
            try{Files.writeString(WORK.resolve("client-beam-ready.flag"),"ready");}catch(Exception e){throw new RuntimeException(e);}
        }
    }
}
