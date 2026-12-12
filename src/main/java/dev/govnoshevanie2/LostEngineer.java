package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.entity.*;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.villager.*;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.crafting.Recipe;
import dev.govnoshevanie2.mixin.EngineerTradeAccess;
import java.util.HashSet;

/** Native villager progression/restocking and native datapack trade sets, without a job-site dependency. */
public final class LostEngineer {
    private static final AttachmentType<Boolean> MARKER = AttachmentRegistry.createPersistent(Govnoshevanie2.id("lost_engineer"), Codec.BOOL);
    private static final java.util.Set<String> FOOD_PRICED_RECIPES=java.util.Set.of("tracking_bug","surveillance_camera","life_factor_masker",
            "advanced_helmet","advanced_chestplate","advanced_leggings","advanced_boots","armor_configurator","electric_lamp",
            "dimensional_vulnerability_sensor");
    private static final java.util.List<net.minecraft.world.item.Item> PREPARED_FOODS=java.util.List.of(
            Items.COOKED_BEEF,Items.COOKED_PORKCHOP,Items.COOKED_MUTTON,Items.COOKED_CHICKEN,Items.COOKED_RABBIT,
            Items.COOKED_COD,Items.COOKED_SALMON,Items.BAKED_POTATO,Items.BREAD,Items.COOKIE,Items.PUMPKIN_PIE,
            Items.CAKE,Items.DRIED_KELP,Items.MUSHROOM_STEW,Items.RABBIT_STEW,Items.BEETROOT_SOUP);
    private static final PolymerEntity PRESENTATION = new PolymerEntity() {
        @Override public EntityType<?> getPolymerEntityType(PacketContext context) { return EntityTypes.VILLAGER; }
    };
    private LostEngineer() {}
    public static boolean isEngineer(Entity entity) { return entity instanceof Villager && Boolean.TRUE.equals(((AttachmentTarget)entity).getAttached(MARKER)); }
    public static void prepareSummon(CompoundTag data) {
        var attachment=data.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        attachment.putBoolean(MARKER.identifier().toString(),true);data.put(AttachmentTarget.NBT_ATTACHMENT_KEY,attachment);
    }
    public static void initialize() {
        PolymerEntityUtils.registerPolymerEntityConstructor(EntityTypes.VILLAGER, entity -> isEngineer(entity)?PRESENTATION:null);
        ServerEntityEvents.ENTITY_LOAD.register((entity,level)->{
            if(!isEngineer(entity))return;
            Villager villager=(Villager)entity;
            villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(),VillagerProfession.TOOLSMITH));
            if(!villager.hasCustomName())villager.setCustomName(Component.translatable("entity.govnoshevanie2.lost_engineer"));
            villager.setPersistenceRequired();
            // Vanilla's armor dispenser only equips mobs that are allowed to pick up loot.
            // Persistence prevents despawning but does not enable that equipment path.
            villager.setCanPickUpLoot(true);
            PolymerEntityUtils.setPolymerEntity(villager,PRESENTATION);
            reconcileOffers(villager,level);
        });
    }
    public static void addLevel(Villager villager,ServerLevel level) {
        var key=ResourceKey.create(Registries.TRADE_SET,Govnoshevanie2.id("lost_engineer/level_"+villager.getVillagerData().level()));
        var existingBooks=new HashSet<java.util.List<ResourceKey<Recipe<?>>>>();
        for(var offer:villager.getOffers())if(offer.getResult().is(Items.KNOWLEDGE_BOOK)){
            var recipes=offer.getResult().get(DataComponents.RECIPES);if(recipes!=null)existingBooks.add(java.util.List.copyOf(recipes));
        }
        var additions=new MerchantOffers();((EngineerTradeAccess)villager).gv2$addTradeSet(level,additions,key);
        for(var offer:additions){
            if(offer.getResult().is(Items.KNOWLEDGE_BOOK)){
                var recipes=offer.getResult().get(DataComponents.RECIPES);
                if(recipes!=null && !existingBooks.add(java.util.List.copyOf(recipes)))continue;
            }
            villager.getOffers().add(foodPrice(villager,offer,null));
        }
    }
    /** Rebuild definitions from the native trade sets while retaining each offer's used stock. */
    static void reconcileOffers(Villager villager,ServerLevel level) {
        var old=new java.util.ArrayList<>(villager.getOffers());
        var refreshed=new MerchantOffers();
        for(int tier=1;tier<=villager.getVillagerData().level();tier++){
            var additions=new MerchantOffers();var key=ResourceKey.create(Registries.TRADE_SET,Govnoshevanie2.id("lost_engineer/level_"+tier));
            ((EngineerTradeAccess)villager).gv2$addTradeSet(level,additions,key);
            for(var offer:additions){
                int uses=0,demand=0;net.minecraft.world.item.trading.MerchantOffer previousMatch=null;
                for(int index=0;index<old.size();index++){
                    var previous=old.get(index);
                    if(previous.getResult().getItem()!=offer.getResult().getItem()
                            || !java.util.Objects.equals(previous.getResult().get(DataComponents.RECIPES),offer.getResult().get(DataComponents.RECIPES)))continue;
                    uses=previous.getUses();demand=previous.getDemand();previousMatch=previous;old.remove(index);break;
                }
                var priced=foodPrice(villager,offer,previousMatch);
                refreshed.add(dev.govnoshevanie2.mixin.StoryOfferFactory.govnoshevanie2$offer(
                        priced.getItemCostA(),offer.getItemCostB(),offer.getResult().copy(),uses,offer.getMaxUses(),
                        offer.shouldRewardExp(),0,demand,0,offer.getXp()));
            }
        }
        villager.getOffers().clear();villager.getOffers().addAll(refreshed);
    }
    /** Choose once per native offer, retaining that price through reopening, restocks and upgrades. */
    private static net.minecraft.world.item.trading.MerchantOffer foodPrice(Villager villager,
            net.minecraft.world.item.trading.MerchantOffer offer,net.minecraft.world.item.trading.MerchantOffer previous){
        var recipes=offer.getResult().get(DataComponents.RECIPES);
        if(!offer.getResult().is(Items.KNOWLEDGE_BOOK)||recipes==null||recipes.stream().noneMatch(key->
                key.identifier().getNamespace().equals(Govnoshevanie2.ID)&&FOOD_PRICED_RECIPES.contains(key.identifier().getPath())))return offer;
        var cost=previous==null?null:previous.getItemCostA();
        if(cost==null||cost.count()<1||cost.count()>2||!PREPARED_FOODS.contains(cost.item().value())){
            var random=villager.getRandom();cost=new net.minecraft.world.item.trading.ItemCost(
                    PREPARED_FOODS.get(random.nextInt(PREPARED_FOODS.size())),1+random.nextInt(2));
        }
        return dev.govnoshevanie2.mixin.StoryOfferFactory.govnoshevanie2$offer(cost,offer.getItemCostB(),offer.getResult(),
                offer.getUses(),offer.getMaxUses(),offer.shouldRewardExp(),0,offer.getDemand(),0,offer.getXp());
    }
    public static void tick(Villager villager,ServerLevel level) {
        // Native daily limits, cooldown and demand updates; only the workstation requirement is removed.
        if(villager.tickCount%20==0 && !villager.isTrading() && villager.shouldRestock(level))villager.restock();
    }
}
