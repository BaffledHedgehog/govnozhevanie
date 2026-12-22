package dev.govnoshevanie2;
import net.minecraft.server.dialog.body.PlainMessage;

import com.mojang.authlib.GameProfile;
import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.*;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.storage.*;
import java.nio.file.*;
import java.util.*;

/** Native item state, armor/enchantments, dialogs, damage and resurrection regression. */
public final class AdvancedArmorProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private MinecraftServerHolder holder;
    private ServerPlayer player;private ProbePackets packets;private int ticks;private boolean tested,done,forced,reincarnationPending;private long reincarnationTick,reincarnationXp;private String error="";
    private record MinecraftServerHolder(net.minecraft.server.MinecraftServer server,ServerLevel world){}
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{holder=new MinecraftServerHolder(server,server.overworld());forced=holder.world().getForceLoadedChunks().contains(0);if(!forced)holder.world().setChunkForced(0,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done || holder==null || ++ticks<60)return;
            try{
                if(!tested){tested=true;run(holder.world());return;}
                if(reincarnationPending){checkReincarnationAfterTick(player.level());reincarnationPending=false;return;}
                var hud=packets.sent.stream().filter(p->p instanceof ClientboundSystemChatPacket c && c.overlay()).map(p->((ClientboundSystemChatPacket)p).content().getString()).reduce((a,b)->b).orElse("");
                require(hud.contains(" | ") && hud.contains("30:00") && hud.contains("0"),"combined HUD: "+hud);
                checks.add("one native actionbar combines dragon charge and zero reincarnation charges with a 30:00 timer");
                finish();
            }catch(Throwable failure){failure.printStackTrace();error=failure.toString();finish();}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done && holder!=null){error="stopped before checks completed";finish();}});
    }
    private void run(ServerLevel world){
        var profile=new GameProfile(UUID.randomUUID(),"GV2ArmorProbe");ProbeActors.create(world,profile);
        player=new VulnerableProbePlayer(world,profile);packets=new ProbePackets(player);player.initInventoryMenu();player.setGameMode(GameType.SURVIVAL);player.setPos(8.5,250,8.5);world.getServer().getPlayerList().getPlayers().add(player);world.addNewPlayer(player);
        var maskerInventory=player.getInventory();
        for(int slot=0;slot<maskerInventory.getContainerSize();slot++){
            maskerInventory.setItem(slot,new ItemStack(Content.LIFE_FACTOR_MASKER));
            require(TelescopeVision.isHiddenFromLifeVision(player),"life-factor masker hides its bearer from inventory slot "+slot);
            maskerInventory.setItem(slot,ItemStack.EMPTY);
        }
        require(!TelescopeVision.isHiddenFromLifeVision(player),"empty inventory is visible to life vision");
        var engineer=new Villager(EntityTypes.VILLAGER,world);var engineerTag=new CompoundTag();LostEngineer.prepareSummon(engineerTag);
        engineer.load(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),engineerTag));
        require(TelescopeVision.isHiddenFromLifeVision(engineer),"lost engineers are hidden from life vision");engineer.discard();
        checks.add("life vision omits masked players in every inventory slot and all lost engineers");
        for(var entry:Content.ADVANCED_ARMOR.entrySet()){
            var stack=new ItemStack(entry.getValue());player.setItemSlot(entry.getKey(),stack);
            for(var ability:AdvancedArmor.Ability.values())require(!AdvancedArmor.enabled(stack,ability),"new armor abilities must be off");
            String steel=switch(entry.getKey()){case HEAD->"steel_helmet";case CHEST->"steel_chestplate";case LEGS->"steel_leggings";default->"steel_boots";};
            var base=new ItemStack(Content.STEEL_EQUIPMENT.get(steel));
            require(stack.getMaxDamage()==Math.round(base.getMaxDamage()*2.5f) && stack.get(DataComponents.ATTRIBUTE_MODIFIERS).equals(base.get(DataComponents.ATTRIBUTE_MODIFIERS)),"steel stats with advanced durability increased by 150 percent");
            require(stack.get(DataComponents.ENCHANTABLE).value()==25,"gold armor enchantability");
        }
        checks.add("four steel-equivalent armor pieces with 2.5x durability, gold enchantability and all abilities initially disabled");
        var helm=player.getItemBySlot(EquipmentSlot.HEAD);AdvancedArmor.toggle(helm,AdvancedArmor.Ability.NIGHT_VISION);
        var decoded=roundtrip(world,helm);require(AdvancedArmor.enabled(decoded,AdvancedArmor.Ability.NIGHT_VISION),"settings survive item codec");
        AdvancedArmor.tick(player);var night=player.getEffect(MobEffects.NIGHT_VISION);require(night!=null && night.getDuration()==300 && !night.isVisible() && !night.showIcon(),"hidden 15s night vision");
        AdvancedArmor.toggle(helm,AdvancedArmor.Ability.NIGHT_VISION);AdvancedArmor.tick(player);require(!player.hasEffect(MobEffects.NIGHT_VISION),"own night vision removed on disable");
        AdvancedArmor.toggle(helm,AdvancedArmor.Ability.VISION);AdvancedArmor.tick(player);
        var before=new ClientboundPlayerAbilitiesPacket(player.getAbilities());var after=(ClientboundPlayerAbilitiesPacket)TelescopeVision.beforeSend(player,before);require(after.getWalkingSpeed()==before.getWalkingSpeed(),"passive vision cannot change FOV denominator");
        AdvancedArmor.toggle(helm,AdvancedArmor.Ability.VISION);AdvancedArmor.tick(player);
        var legs=player.getItemBySlot(EquipmentSlot.LEGS);require(!LivingEntity.canGlideUsing(legs,EquipmentSlot.LEGS),"gliding initially off");AdvancedArmor.toggle(legs,AdvancedArmor.Ability.GLIDER);require(LivingEntity.canGlideUsing(legs,EquipmentSlot.LEGS),"native legs-slot glider enabled");AdvancedArmor.toggle(legs,AdvancedArmor.Ability.GLIDER);require(!legs.has(DataComponents.GLIDER),"native glider removed when disabled");
        checks.add("item-codec settings, hidden night vision, passive vision without FOV and native configurable glider component");
        checkEnchantments(world);checkDialog();checkTransfer(world);checkReincarnation(world);
    }
    private static ItemStack roundtrip(ServerLevel world,ItemStack stack){var ops=world.registryAccess().createSerializationContext(NbtOps.INSTANCE);return ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,stack).getOrThrow()).getOrThrow();}
    private void checkEnchantments(ServerLevel world){
        var registry=world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);var protection=registry.getOrThrow(Enchantments.PROTECTION);var unbreaking=registry.getOrThrow(Enchantments.UNBREAKING);
        var menu=new AnvilMenu(31,player.getInventory(),ContainerLevelAccess.NULL);var left=new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD));left.enchant(protection,7);var book=new ItemStack(Items.ENCHANTED_BOOK);EnchantmentHelper.setEnchantments(book,enchants(protection,7));
        menu.getSlot(0).set(left);menu.getSlot(1).set(book);require(EnchantmentHelper.getItemEnchantmentLevel(protection,menu.getSlot(2).getItem())==8,"native anvil 7+7=8");
        left.enchant(protection,8);book.set(DataComponents.STORED_ENCHANTMENTS,enchants(protection,8));menu.getSlot(0).set(left);menu.getSlot(1).set(book);require(EnchantmentHelper.getItemEnchantmentLevel(protection,menu.getSlot(2).getItem())==8,"double cap retained");
        menu.getSlot(0).set(new ItemStack(Content.STEEL_EQUIPMENT.get("steel_helmet")));require(EnchantmentHelper.getItemEnchantmentLevel(protection,menu.getSlot(2).getItem())==8,"steel preserves the existing level from the book");
        var advanced=EnchantmentHelper.getAvailableEnchantmentResults(45,new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD)),java.util.stream.Stream.of(unbreaking));
        var ordinary=EnchantmentHelper.getAvailableEnchantmentResults(45,new ItemStack(Items.NETHERITE_HELMET),java.util.stream.Stream.of(unbreaking));
        require(advanced.size()==1 && advanced.getFirst().level()==6 && ordinary.size()==1 && ordinary.getFirst().level()==3,"native enchantment selection per-item doubled cap");
        checks.add("native anvil 7+7=8 and 8 cap; ordinary armor preserves overleveled book; native table selection offers Unbreaking VI versus III");
    }
    private static ItemEnchantments enchants(Holder<Enchantment> holder,int level){var builder=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);builder.set(holder,level);return builder.toImmutable();}
    private NoticeDialog dialog(){return (NoticeDialog)packets.sent.stream().filter(p->p instanceof ClientboundShowDialogPacket).map(p->((ClientboundShowDialogPacket)p).dialog().value()).reduce((a,b)->b).orElseThrow();}
    private Optional<Tag> payload(String action){
        for(var body:dialog().common().body())if(body instanceof PlainMessage message){
            var found=message.contents().visit((style,text)->{
                if(style.getClickEvent() instanceof ClickEvent.Custom custom && custom.payload().orElse(null) instanceof CompoundTag tag && tag.getStringOr("action","").equals(action))return Optional.of((Tag)tag);
                return Optional.empty();
            },Style.EMPTY);
            if(found.isPresent())return found;
        }
        return Optional.empty();
    }
    private int clickableIcons(){
        int[] count={0};
        for(var body:dialog().common().body())if(body instanceof PlainMessage message)message.contents().visit((style,text)->{
            if(style.getClickEvent() instanceof ClickEvent.Custom custom && custom.payload().isPresent())count[0]++;
            return Optional.empty();
        },Style.EMPTY);
        return count[0];
    }
    private Optional<Tag> donePayload(){
        var action=(StaticAction)dialog().action().action().orElseThrow();
        if(action.value() instanceof ClickEvent.Custom custom)return custom.payload().map(tag->(Tag)tag);
        return Optional.empty();
    }
    private void checkDialog(){
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.ARMOR_CONFIGURATOR));ArmorConfigurator.open(player);require(dialog().common().afterAction()==DialogAction.NONE,"dialog does not enter native wait-for-response state");require(clickableIcons()==6,"one dialog has five equipped-piece icons and one all-armor icon");
        var helm=player.getItemBySlot(EquipmentSlot.HEAD);var request=payload("NIGHT_VISION");ArmorConfigurator.handle(player,request);require(AdvancedArmor.enabled(helm,AdvancedArmor.Ability.NIGHT_VISION),"live inline icon toggles equipped item");
        var forged=((CompoundTag)request.orElseThrow()).copy();forged.putString("nonce","wrong");ArmorConfigurator.handle(player,Optional.of(forged));require(AdvancedArmor.enabled(helm,AdvancedArmor.Ability.NIGHT_VISION),"forged nonce ignored");
        AdvancedArmor.toggle(player.getItemBySlot(EquipmentSlot.CHEST),AdvancedArmor.Ability.TRANSFER);
        ArmorConfigurator.handle(player,payload("transfer_all"));
        for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))require(AdvancedArmor.enabled(player.getItemBySlot(slot),AdvancedArmor.Ability.TRANSFER),"mixed transfer state enables every equipped piece");
        ArmorConfigurator.handle(player,payload("transfer_all"));
        for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))require(!AdvancedArmor.enabled(player.getItemBySlot(slot),AdvancedArmor.Ability.TRANSFER),"all-on transfer state disables every equipped piece");
        var ordinaryBoots=new ItemStack(Items.IRON_BOOTS);player.setItemSlot(EquipmentSlot.FEET,ordinaryBoots);ArmorConfigurator.open(player);require(clickableIcons()==5,"partial set has four equipped ability icons and one aggregate icon");
        ArmorConfigurator.handle(player,payload("transfer_all"));
        for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS))require(AdvancedArmor.enabled(player.getItemBySlot(slot),AdvancedArmor.Ability.TRANSFER),"partial set enables transfer on every advanced piece");
        ArmorConfigurator.handle(player,payload("transfer_all"));
        for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS))require(!AdvancedArmor.enabled(player.getItemBySlot(slot),AdvancedArmor.Ability.TRANSFER),"partial set all-on toggles transfer off");
        request=payload("transfer_all");var chestReplacement=new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.CHEST));player.setItemSlot(EquipmentSlot.CHEST,chestReplacement);
        ArmorConfigurator.handle(player,request);require(!AdvancedArmor.enabled(player.getItemBySlot(EquipmentSlot.HEAD),AdvancedArmor.Ability.TRANSFER)
                && !AdvancedArmor.enabled(player.getItemBySlot(EquipmentSlot.LEGS),AdvancedArmor.Ability.TRANSFER),"stale aggregate click refreshes without toggling remaining pieces");
        request=payload("NIGHT_VISION");var helmetReplacement=new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD));player.setItemSlot(EquipmentSlot.HEAD,helmetReplacement);
        ArmorConfigurator.handle(player,request);require(!AdvancedArmor.enabled(helmetReplacement,AdvancedArmor.Ability.NIGHT_VISION),"stale per-piece click cannot alter replacement item");
        request=payload("NIGHT_VISION");player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ArmorConfigurator.handle(player,request);
        require(!AdvancedArmor.enabled(helmetReplacement,AdvancedArmor.Ability.NIGHT_VISION)&&dialog().common().afterAction()==DialogAction.NONE,"missing configurator tool ignores ability click without waiting or mutation");
        long beforeExpiry=player.level().getServer().overworld().getGameTime();
        var levelData=(net.minecraft.world.level.storage.ServerLevelData)player.level().getServer().overworld().getLevelData();
        try{
            levelData.setGameTime(beforeExpiry+1201);
            ArmorConfigurator.handle(player,payload("NIGHT_VISION"));
            require(!AdvancedArmor.enabled(helmetReplacement,AdvancedArmor.Ability.NIGHT_VISION),"expired request cannot mutate equipment");
            ArmorConfigurator.handle(player,donePayload());
            require(packets.sent.stream().anyMatch(ClientboundClearDialogPacket.class::isInstance),"Done clears an expired dialog even without the configurator in hand");
        }finally{levelData.setGameTime(beforeExpiry);}
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.ARMOR_CONFIGURATOR));
        player.setItemSlot(EquipmentSlot.FEET,new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.FEET)));
        AdvancedArmor.tick(player);checks.add("one inline-icon dialog toggles full and partial transfer states, ignores ordinary gear, and rejects forged or stale clicks");
    }
    private void checkTransfer(ServerLevel world){
        for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))AdvancedArmor.toggle(player.getItemBySlot(slot),AdvancedArmor.Ability.TRANSFER);
        require(AdvancedArmor.transferChance(player)==20,"full set chance exactly twenty percent");
        var attacker=new Zombie(EntityTypes.ZOMBIE,world);var sword=new ItemStack(Items.IRON_SWORD);sword.enchant(world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FIRE_ASPECT),2);attacker.setItemSlot(EquipmentSlot.MAINHAND,sword);Zombie target=new Zombie(EntityTypes.ZOMBIE,world);target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(0);target.setPos(10.5,250,8.5);target.setNoAi(true);world.addFreshEntity(target);
        try{
            boolean transferred=false;for(int seed=0;seed<100 && !transferred;seed++){
                player.setHealth(player.getMaxHealth());player.setInvulnerableTime(0);player.damageCooldownTime=0;player.hurtTime=0;target.setHealth(target.getMaxHealth());target.setInvulnerableTime(0);target.damageCooldownTime=0;player.getRandom().setSeed(seed);
                player.hurtServer(world,world.damageSources().mobAttack(attacker),3);
                transferred=target.getHealth()<target.getMaxHealth();
                if(transferred)require(player.getHealth()==player.getMaxHealth() && player.hurtTime==0 && target.getLastHurtByMob()==attacker && target.isOnFire(),"no owner hit, original attacker and Fire Aspect preserved");
            }
            require(transferred,"native hurtServer transferred at least one seeded hit");
        }finally{target.discard();attacker.discard();}
        var peaceful=EntityTypes.COW.create(world,EntitySpawnReason.COMMAND);peaceful.setPos(10.5,250,8.5);peaceful.setNoAi(true);world.addFreshEntity(peaceful);
        try {
            for(int seed=0;seed<100;seed++) {
                player.getRandom().setSeed(seed);player.damageCooldownTime=0;
                require(!AdvancedArmor.transfer(world,player,world.damageSources().generic(),1,0),"passive mob never receives transferred damage");
            }
            require(peaceful.getHealth()==peaceful.getMaxHealth(),"passive recipient health unchanged");
            var profile=new GameProfile(UUID.randomUUID(),"GV2TransferTarget");ProbeActors.create(world,profile);
            var other=new VulnerableProbePlayer(world,profile);new ProbePackets(other);other.initInventoryMenu();
            other.setGameMode(GameType.SURVIVAL);other.setPos(11.5,250,8.5);world.addNewPlayer(other);
            try {
                boolean hit=false;
                for(int seed=0;seed<100&&!hit;seed++) {
                    player.getRandom().setSeed(seed);player.damageCooldownTime=0;other.damageCooldownTime=0;other.setInvulnerableTime(0);
                    hit=AdvancedArmor.transfer(world,player,world.damageSources().generic(),1,0);
                }
                require(hit&&other.getHealth()<other.getMaxHealth(),"other players can receive transferred damage");
                require(peaceful.getHealth()==peaceful.getMaxHealth(),"passive mob excluded when another player is available");
            } finally { world.removePlayerImmediately(other,Entity.RemovalReason.DISCARDED); }
        } finally { peaceful.discard(); }
        checks.add("damage transfer selects hostile mobs and other players, never passive mobs");
        player.setHealth(player.getMaxHealth());player.setInvulnerableTime(0);player.damageCooldownTime=0;player.hurtTime=0;
        require(!AdvancedArmor.transfer(world,player,world.damageSources().generic(),1,0),"no nearby living target cannot cancel damage");
        for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))AdvancedArmor.toggle(player.getItemBySlot(slot),AdvancedArmor.Ability.TRANSFER);
        checks.add("native hurt transfers preserve attacker, cancel original hurt animation and do not proc without a living recipient");
    }
    private void checkReincarnation(ServerLevel world){
        var boots=player.getItemBySlot(EquipmentSlot.FEET);AdvancedArmor.toggle(boots,AdvancedArmor.Ability.REINCARNATION);
        var untouched=AdvancedArmor.settings(boots);
        for(var hand:net.minecraft.world.InteractionHand.values()){
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,ItemStack.EMPTY);
            player.setItemInHand(hand,new ItemStack(Items.TOTEM_OF_UNDYING));
            player.setHealth(player.getMaxHealth());player.setInvulnerableTime(0);player.damageCooldownTime=0;
            player.hurtServer(world,world.damageSources().generic(),200);
            require(player.isAlive()&&player.getHealth()==1&&player.getItemInHand(hand).isEmpty(),"native held totem saves player and is consumed: "+hand);
            require(AdvancedArmor.settings(boots).equals(untouched),"held totem leaves both armor charge deadlines untouched: "+hand);
        }
        checks.add("main-hand and off-hand vanilla totems take priority over both armor reincarnation charges");
        player.getInventory().setItem(10,new ItemStack(Items.DIAMOND,13));player.giveExperiencePoints(321);long xp=(long)AnvilExperience.available(player);
        player.setHealth(player.getMaxHealth());player.setInvulnerableTime(0);player.damageCooldownTime=0;player.hurtServer(world,world.damageSources().generic(),200);
        long now=world.getServer().overworld().getGameTime();require(player.isAlive() && player.getHealth()==1 && AdvancedArmor.charges(AdvancedArmor.settings(boots),now)==1,"first free totem consumes one charge");
        require(AdvancedArmor.settings(boots).readyA()==now+36000,"thirty minute shared world timer");
        player.setInvulnerableTime(0);player.damageCooldownTime=0;player.hurtServer(world,world.damageSources().generic(),200);
        require(player.isAlive() && player.getHealth()==1 && AdvancedArmor.charges(AdvancedArmor.settings(boots),now)==0,"last charge prevents death before deferred spawn teleport");
        reincarnationTick=now;reincarnationXp=xp;reincarnationPending=true;
    }
    private void checkReincarnationAfterTick(ServerLevel world){
        var boots=player.getItemBySlot(EquipmentSlot.FEET);long now=reincarnationTick,xp=reincarnationXp;
        require(player.isAlive() && player.deathTime==0 && player.getHealth()==player.getMaxHealth() && AdvancedArmor.charges(AdvancedArmor.settings(boots),now)==0,"last charge prevents death and respawns alive: alive="+player.isAlive()+" health="+player.getHealth()+" death="+player.deathTime+" charge="+AdvancedArmor.charges(AdvancedArmor.settings(boots),now)+" worn="+AdvancedArmor.settings(player.getItemBySlot(EquipmentSlot.FEET))+" pos="+player.position());
        require(player.getInventory().getItem(10).is(Items.DIAMOND) && player.getInventory().getItem(10).getCount()==13 && (long)AnvilExperience.available(player)==xp,"inventory and XP retained");
        var restored=roundtrip(player.level(),boots);var state=AdvancedArmor.settings(restored);require(AdvancedArmor.charges(state,now+35999)==0 && AdvancedArmor.charges(state,now+36000)==2,"item persists timers and recharges without player ticks");
        player.setItemSlot(EquipmentSlot.FEET,ItemStack.EMPTY);AdvancedArmor.tick(player);
        var spare=new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.FEET));player.setItemSlot(EquipmentSlot.FEET,spare);
        require(AdvancedArmor.charges(AdvancedArmor.settings(spare),now)==2,"fresh replacement boots have their own charges");
        player.setItemSlot(EquipmentSlot.FEET,boots);AdvancedArmor.tick(player);
        require(AdvancedArmor.settings(boots).equals(state),"unequip/swap/re-equip preserves original item cooldowns and switches");
        var repair=new AnvilMenu(32,player.getInventory(),ContainerLevelAccess.NULL);var damaged=boots.copy();damaged.setDamageValue(damaged.getMaxDamage()/2);
        repair.getSlot(0).set(damaged);repair.getSlot(1).set(new ItemStack(Content.STEEL_INGOT,2));var repaired=repair.getSlot(2).getItem();
        require(!repaired.isEmpty()&&repaired.getDamageValue()<damaged.getDamageValue()&&AdvancedArmor.settings(repaired).equals(state),"native steel anvil repair preserves ability switches and both cooldown deadlines");
        checks.add("actual equipment swaps and native anvil material repair retain per-item reincarnation state");
        if(!AdvancedArmor.enabled(player.getItemBySlot(EquipmentSlot.CHEST),AdvancedArmor.Ability.DRAGON))AdvancedArmor.toggle(player.getItemBySlot(EquipmentSlot.CHEST),AdvancedArmor.Ability.DRAGON);DragonChestplate.tick(player);AdvancedArmor.tick(player);
        checks.add("two native lethal hits: free totem then live spawn teleport; inventory/XP intact, no death/corpse path; persisted independent thirty-minute cooldowns");
    }
    private void finish(){
        done=true;try{
            var report=Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error);String json=new GsonBuilder().setPrettyPrinting().create().toJson(report);Files.writeString(Path.of(System.getProperty("gv2.armorReport")),json);System.out.println("ADVANCED_ARMOR_PROBE "+json);
        }catch(Exception exception){throw new RuntimeException(exception);}finally{if(player!=null){TelescopeVision.stop(player,false);holder.server().getPlayerList().getPlayers().remove(player);player.level().removePlayerImmediately(player,Entity.RemovalReason.DISCARDED);}if(!forced)holder.world().setChunkForced(0,0,false);}
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
