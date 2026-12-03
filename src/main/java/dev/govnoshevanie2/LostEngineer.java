package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.entity.*;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.villager.*;
import dev.govnoshevanie2.mixin.EngineerTradeAccess;

/** Native villager progression/restocking and native datapack trade sets, without a job-site dependency. */
public final class LostEngineer {
    private static final AttachmentType<Boolean> MARKER = AttachmentRegistry.createPersistent(Govnoshevanie2.id("lost_engineer"), Codec.BOOL);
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
            PolymerEntityUtils.setPolymerEntity(villager,PRESENTATION);
        });
    }
    public static void addLevel(Villager villager,ServerLevel level) {
        var key=ResourceKey.create(Registries.TRADE_SET,Govnoshevanie2.id("lost_engineer/level_"+villager.getVillagerData().level()));
        ((EngineerTradeAccess)villager).gv2$addTradeSet(level,villager.getOffers(),key);
    }
    public static void tick(Villager villager,ServerLevel level) {
        // Native daily limits, cooldown and demand updates; only the workstation requirement is removed.
        if(villager.tickCount%20==0 && !villager.isTrading() && villager.shouldRestock(level))villager.restock();
    }
}
