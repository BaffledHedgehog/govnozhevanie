package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.DeathProtection;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.equipment.*;
import net.minecraft.world.level.portal.TeleportTransition;
import java.util.*;

/** Item-owned settings and cooldowns. Native armor, gliding, totem effects and damage paths stay authoritative. */
public final class AdvancedArmor {
    public enum Ability {
        NIGHT_VISION(1,EquipmentSlot.HEAD), VISION(2,EquipmentSlot.HEAD), DRAGON(4,EquipmentSlot.CHEST),
        GLIDER(8,EquipmentSlot.LEGS), REINCARNATION(16,EquipmentSlot.FEET), TRANSFER(32,null);
        final int bit;final EquipmentSlot slot;
        Ability(int bit,EquipmentSlot slot){this.bit=bit;this.slot=slot;}
        public boolean supports(EquipmentSlot slot){return this.slot==null || this.slot==slot;}
    }
    public record Settings(int flags,long readyA,long readyB){
        public static final Settings DEFAULT=new Settings(0,0,0);
        public static final Codec<Settings> CODEC=RecordCodecBuilder.create(instance->instance.group(
                Codec.intRange(0,63).optionalFieldOf("flags",0).forGetter(Settings::flags),
                Codec.LONG.optionalFieldOf("ready_a",0L).forGetter(Settings::readyA),
                Codec.LONG.optionalFieldOf("ready_b",0L).forGetter(Settings::readyB)).apply(instance,Settings::new));
    }
    static final int RECHARGE=20*60*30;
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    private static final int[] TRANSFER_CHANCE={3,8,7,2};
    private static final ScopedValue<Boolean> TRANSFERRING=ScopedValue.newInstance();
    private static final ScopedValue<ItemStack> GLIDER_WEAR=ScopedValue.newInstance();
    private static final Map<ServerPlayer,MobEffectInstance> NIGHT_EFFECTS=new WeakHashMap<>();
    private static final Map<ServerPlayer,Hud> HUD=new WeakHashMap<>();
    private static final Map<ServerPlayer,TeleportTransition> PENDING_REINCARNATIONS=new HashMap<>();
    private static final class Hud { int charges=-1;long seconds=-1; }
    private AdvancedArmor(){}
    public static final class Piece extends SimplePolymerItem {
        final EquipmentSlot slot;
        Piece(Properties properties,Item client,EquipmentSlot slot){super(properties,client,true);this.slot=slot;}
    }
    public static Map<EquipmentSlot,Item> registerItems(){
        var material=SteelEquipment.armorMaterial(ArmorMaterials.GOLD.enchantmentValue(),"advanced");
        var result=new EnumMap<EquipmentSlot,Item>(EquipmentSlot.class);
        for(var type:new ArmorType[]{ArmorType.HELMET,ArmorType.CHESTPLATE,ArmorType.LEGGINGS,ArmorType.BOOTS}){
            String name=type.name().toLowerCase(Locale.ROOT);EquipmentSlot slot=switch(type){case HELMET->EquipmentSlot.HEAD;case CHESTPLATE->EquipmentSlot.CHEST;case LEGGINGS->EquipmentSlot.LEGS;default->EquipmentSlot.FEET;};
            Item client=switch(slot){case HEAD->Items.NETHERITE_HELMET;case CHEST->Items.NETHERITE_CHESTPLATE;case LEGS->Items.NETHERITE_LEGGINGS;default->Items.NETHERITE_BOOTS;};
            int durability=Math.round(Math.round(type.getDurability(ArmorMaterials.NETHERITE.durability())*1.3f)*2.5f);
            result.put(slot,Content.item("advanced_"+name,p->new Piece(Content.withDescriptions(
                    SteelEquipment.armor(p,type,material).durability(durability).component(Content.ADVANCED_ARMOR_SETTINGS,Settings.DEFAULT),
                    "item.govnoshevanie2.advanced_armor.description","item.govnoshevanie2.advanced_armor.description.2",
                    "item.govnoshevanie2.steel_armor.description","item.govnoshevanie2.advanced_"+name+".transfer_chance",
                    "item.govnoshevanie2.advanced_armor.description.4"),client,slot)));
        }
        return Map.copyOf(result);
    }
    public static boolean isPiece(ItemStack stack){return stack.getItem() instanceof Piece;}
    /** Scope only native flight wear, leaving ordinary armor damage and its enchantments alone. */
    public static void gliderWear(ItemStack stack, EquipmentSlot slot, Runnable wear) {
        if (slot == EquipmentSlot.LEGS && stack.getItem() instanceof Piece piece && piece.slot == slot)
            ScopedValue.where(GLIDER_WEAR, stack).run(wear);
        else wear.run();
    }
    public static ItemStack gliderUnbreakingTool(ItemStack stack) {
        if (!GLIDER_WEAR.isBound() || GLIDER_WEAR.get() != stack) return stack;
        // Evaluate this enchantment's native data with elytra tags, preserving all
        // components. The real leggings never change item type or armor tags.
        var tool = new ItemStack(Items.ELYTRA, stack.getCount());
        tool.applyComponents(stack.getComponents());
        return tool;
    }
    public static Settings settings(ItemStack stack){return stack.getOrDefault(Content.ADVANCED_ARMOR_SETTINGS,Settings.DEFAULT);}
    public static boolean enabled(ItemStack stack,Ability ability){return stack.getItem() instanceof Piece piece && ability.supports(piece.slot) && (settings(stack).flags()&ability.bit)!=0;}
    public static boolean equipped(LivingEntity entity,EquipmentSlot slot,Ability ability){var stack=entity.getItemBySlot(slot);return stack.getItem() instanceof Piece piece && piece.slot==slot && enabled(stack,ability);}
    public static void toggle(ItemStack stack,Ability ability){
        if(!(stack.getItem() instanceof Piece piece) || !ability.supports(piece.slot))return;
        var old=settings(stack);var value=new Settings(old.flags()^ability.bit,old.readyA(),old.readyB());
        stack.set(Content.ADVANCED_ARMOR_SETTINGS,value);
        if(ability==Ability.GLIDER){if(enabled(stack,Ability.GLIDER))stack.set(DataComponents.GLIDER,net.minecraft.util.Unit.INSTANCE);else stack.remove(DataComponents.GLIDER);}
    }
    public static int enchantLimit(ItemStack stack,Enchantment enchantment){return isPiece(stack)?Math.multiplyExact(enchantment.getMaxLevel(),2):enchantment.getMaxLevel();}
    static void initialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            var player=handler.player;var inventory=player.getInventory();
            for(int i=0;i<inventory.getContainerSize();i++)if(inventory.getItem(i).is(Content.EXCELLENT_MICROCIRCUIT)){
                CriteriaTriggers.INVENTORY_CHANGED.trigger(player,inventory,inventory.getItem(i));break;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(!PENDING_REINCARNATIONS.isEmpty()){
                var pending=Map.copyOf(PENDING_REINCARNATIONS);PENDING_REINCARNATIONS.clear();
                for(var entry:pending.entrySet()){
                    var player=entry.getKey();
                    if(server.getPlayerList().getPlayers().contains(player)&&player.isAlive()){
                        player.teleport(entry.getValue());player.setHealth(player.getMaxHealth());
                    }
                }
            }
            for(var player:server.getPlayerList().getPlayers())tick(player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{NIGHT_EFFECTS.remove(handler.player);HUD.remove(handler.player);PENDING_REINCARNATIONS.remove(handler.player);});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{NIGHT_EFFECTS.clear();HUD.clear();PENDING_REINCARNATIONS.clear();});
    }
    static void tick(ServerPlayer player){
        boolean night=player.isAlive() && equipped(player,EquipmentSlot.HEAD,Ability.NIGHT_VISION);
        if(night){
            var before=player.getEffect(MobEffects.NIGHT_VISION);
            if(before==null || NIGHT_EFFECTS.get(player)==before && before.getDuration()<=260){
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,300,0,false,false,false));
                NIGHT_EFFECTS.put(player,player.getEffect(MobEffects.NIGHT_VISION));
            }
        }else if(!night){
            var owned=NIGHT_EFFECTS.remove(player);var current=player.getEffect(MobEffects.NIGHT_VISION);
            if(owned!=null && current==owned && current.getDuration()<=300 && !current.isVisible() && !current.showIcon())player.removeEffect(MobEffects.NIGHT_VISION);
        }
        TelescopeVision.passive(player,player.isAlive() && equipped(player,EquipmentSlot.HEAD,Ability.VISION));
        var boots=player.getItemBySlot(EquipmentSlot.FEET);
        if(!player.isAlive() || !equipped(player,EquipmentSlot.FEET,Ability.REINCARNATION)){AbilityHud.set(player,AbilityHud.Channel.REINCARNATION,null);HUD.remove(player);return;}
        long now=player.level().getServer().overworld().getGameTime();var state=settings(boots);int charges=charges(state,now);
        long next=Math.min(state.readyA()>now?state.readyA():Long.MAX_VALUE,state.readyB()>now?state.readyB():Long.MAX_VALUE);
        long seconds=next==Long.MAX_VALUE?0:(next-now+19)/20;
        var hud=HUD.computeIfAbsent(player,ignored->new Hud());
        if(hud.charges==charges && hud.seconds==seconds)return;hud.charges=charges;hud.seconds=seconds;
        String timer=(seconds/60<10?"0":"")+(seconds/60)+":"+(seconds%60<10?"0":"")+(seconds%60);
        var text=Component.empty().append(Component.literal("\uE232").withStyle(style->style.withFont(new FontDescription.Resource(Govnoshevanie2.id("tab_hearts"))).withoutShadow()))
                .append((charges==2
                        ? Component.translatable("text.govnoshevanie2.reincarnation.ready_charges",charges)
                        : Component.translatable("text.govnoshevanie2.reincarnation.charges",charges,timer))
                        .withStyle(charges==0?ChatFormatting.RED:ChatFormatting.LIGHT_PURPLE));
        AbilityHud.set(player,AbilityHud.Channel.REINCARNATION,text);
    }
    static int charges(Settings settings,long now){return (settings.readyA()<=now?1:0)+(settings.readyB()<=now?1:0);}
    public static boolean reincarnate(ServerPlayer player){
        if(PENDING_REINCARNATIONS.containsKey(player)){player.setHealth(1);return true;}
        if(!equipped(player,EquipmentSlot.FEET,Ability.REINCARNATION))return false;
        var boots=player.getItemBySlot(EquipmentSlot.FEET);var state=settings(boots);long now=player.level().getServer().overworld().getGameTime();int charges=charges(state,now);
        if(charges==0)return false;
        // Resolve the real bed/anchor/world-spawn route before committing the last charge.
        var spawn=charges==1?player.findRespawnPositionAndUseSpawnBlock(false,TeleportTransition.DO_NOTHING):null;
        boots.set(Content.ADVANCED_ARMOR_SETTINGS,state.readyA()<=now?new Settings(state.flags(),now+RECHARGE,state.readyB()):new Settings(state.flags(),state.readyA(),now+RECHARGE));
        player.setHealth(1);DeathProtection.TOTEM_OF_UNDYING.applyEffects(new ItemStack(Items.TOTEM_OF_UNDYING),player);
        player.resetFallDistance();
        // Native explosions finish iterating their player list before moving
        // the survivor across dimensions at the end of the server tick.
        if(spawn!=null)PENDING_REINCARNATIONS.put(player,spawn);
        player.level().broadcastEntityEvent(player,(byte)35);
        player.containerMenu.broadcastChanges();player.inventoryMenu.broadcastChanges();
        return true;
    }
    static int transferChance(LivingEntity wearer){int chance=0;for(int i=0;i<SLOTS.length;i++)if(equipped(wearer,SLOTS[i],Ability.TRANSFER))chance+=TRANSFER_CHANCE[i];return chance;}
    public static boolean transfer(ServerLevel world,LivingEntity wearer,DamageSource source,float amount,float previousDamage){
        if(TRANSFERRING.isBound() || amount<=0 || !wearer.isAlive())return false;
        int chance=transferChance(wearer);if(chance==0)return false;
        if(wearer.isInvulnerableTo(world,source) || wearer.damageCooldownTime>10 && amount<=previousDamage
                && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_COOLDOWN))return false;
        if(wearer.getRandom().nextInt(100)>=chance)return false;
        var targets=world.getEntitiesOfClass(LivingEntity.class,wearer.getBoundingBox().inflate(10),target->target!=wearer && target.isAlive() && !target.isSpectator()
                && (target instanceof net.minecraft.world.entity.monster.Enemy || target instanceof net.minecraft.world.entity.player.Player)
                && target.distanceToSqr(wearer)<=100);
        if(targets.isEmpty())return false;
        var target=targets.get(wearer.getRandom().nextInt(targets.size()));
        if(!ScopedValue.where(TRANSFERRING,Boolean.TRUE).call(()->{
            if(!target.hurtServer(world,source,amount))return false;
            if(source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK) || source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)
                    || source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK_NO_AGGRO))
                net.minecraft.world.item.enchantment.EnchantmentHelper.doPostAttackEffects(world,target,source);
            return true;
        }))return false;
        for(var entity:new LivingEntity[]{wearer,target}){
            world.playSound(null,entity.blockPosition(),SoundEvents.ENDERMAN_TELEPORT,SoundSource.PLAYERS,1,1);
            entity.gameEvent(net.minecraft.world.level.gameevent.GameEvent.TELEPORT);
            world.sendParticles(ParticleTypes.PORTAL,entity.getX(),entity.getY()+entity.getBbHeight()/2,entity.getZ(),32,entity.getBbWidth()/2,entity.getBbHeight()/2,entity.getBbWidth()/2,.1);
        }
        return true;
    }
}
