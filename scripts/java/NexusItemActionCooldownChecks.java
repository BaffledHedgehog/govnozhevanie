package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import java.util.*;
import net.fabricmc.fabric.api.event.player.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;

/** Pinned legacy binding292 vs generated0.49688977s: actual callbacks and native cooldown clock. */
public final class NexusItemActionCooldownChecks {
    private NexusItemActionCooldownChecks(){}
    public static void run(MinecraftServer server,List<String> checks){
        var level=server.overworld();level.getChunk(0,0);
        var action=Govnoshevanie2.id("nexus/cooldown_check/item_action/use");
        var attack=Govnoshevanie2.id("nexus/cooldown_check/item_action/attack");
        var missing=Govnoshevanie2.id("nexus/cooldown_check/item_action/missing");
        var program=Govnoshevanie2.id("nexus/cooldown_check/program/heal");
        var unknown=Govnoshevanie2.id("nexus/cooldown_check/program/missing");
        var definitions=NexusJson.array(
                NexusItemActions.savedDefinition(action,program,NexusItemActions.Trigger.USE,292),
                NexusItemActions.savedDefinition(attack,program,NexusItemActions.Trigger.ATTACK,292),
                NexusItemActions.savedDefinition(missing,unknown,NexusItemActions.Trigger.USE,292));
        NexusPrograms.install(server,program,new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("heal",6,40)),1));
        NexusItemActions.restore(server,definitions);
        var actor=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2ActionClock"));actor.setPos(.5,160,.5);
        var target=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);require(target!=null,"native legacy action target");target.setPos(2.5,160,.5);
        try{
            var group=Govnoshevanie2.id("legacy_action_cooldown_check");
            var fast=fresh(stack(action,program,"use"));fast.set(DataComponents.USE_COOLDOWN,new UseCooldown(.49688977003097534F,Optional.of(group)));
            require(NexusItemActions.cooldownTicks(fast,server)==9,"reported generated fractional cooldown must use native9 ticks, not saved292");
            exercise(actor,target,fast,9,false);
            var ops=level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var restored=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,fast).getOrThrow()).getOrThrow();
            NexusItemActions.restore(server,definitions.deepCopy());
            require(NexusItemActions.cooldownTicks(restored,server)==9&&actor.getCooldowns().getCooldownGroup(restored).equals(group),"native item NBT and binding reinstall preserve item override and native cooldown group");
            exercise(actor,target,restored,9,false);

            var slow=fresh(stack(action,program,"use"));slow.set(DataComponents.USE_COOLDOWN,new UseCooldown(20));exercise(actor,target,slow,400,false);
            var fallback=stack(action,program,"use");require(NexusItemActions.cooldownTicks(fallback,server)==292,"component-free saved legacy item must preserve binding cooldown292");exercise(actor,target,fallback,292,false);
            var legacy=stack(action,program,"use");legacy.set(DataComponents.USE_COOLDOWN,new UseCooldown(.49688977003097534F));NexusArtifacts.applyArtifact(legacy,new NexusArtifacts.Stats(1,0,0,0,1));
            require(NexusItemActions.cooldownTicks(legacy,server)==292,"reported existing relic must retain actual292-tick binding despite misleading fractional item component");exercise(actor,target,legacy,292,false);
            var minimum=fresh(stack(action,program,"use"));minimum.set(DataComponents.USE_COOLDOWN,new UseCooldown(Float.MIN_VALUE));exercise(actor,target,minimum,1,false);
            var attackStack=fresh(stack(attack,program,"attack"));attackStack.set(DataComponents.USE_COOLDOWN,new UseCooldown(.49688977003097534F));exercise(actor,target,attackStack,9,true);
            var inactive=fresh(stack(missing,unknown,"use"));inactive.set(DataComponents.USE_COOLDOWN,new UseCooldown(.49688977003097534F));
            actor.getCooldowns().removeCooldown(actor.getCooldowns().getCooldownGroup(inactive));actor.setItemInHand(InteractionHand.MAIN_HAND,inactive);actor.setHealth(2);
            UseItemCallback.EVENT.invoker().interact(actor,level,InteractionHand.MAIN_HAND);
            require(actor.getHealth()==2&&!actor.getCooldowns().isOnCooldown(inactive),"missing program must remain inert without consuming generated cooldown");

            double quality=NexusArtifacts.appraisedQuality(fast,server);
            require(quality>=600.0/9-.001,"legacy heal6 per9 ticks must appraise actual throughput, quality="+quality);
            var slower=fast.copy();slower.set(DataComponents.USE_COOLDOWN,new UseCooldown(20));
            require(NexusArtifacts.appraisedQuality(slower,server)<quality,"slower generated action cooldown must lower actual legacy healing appraisal");
            require(NexusArtifacts.appraisedQuality(legacy,server)<quality,"existing legacy cadence is priced as292 ticks instead of newly activating old fractional override");
            lore(fast,server,9);lore(fallback,server,292);lore(legacy,server,292);
            checks.add("Legacy item actions: actual USE/ATTACK callbacks honor generated9/400 ticks, preserve saved292 fallback, min-one-tick interval, cooldown groups and native NBT; missing program remains inert");
            checks.add("Legacy item action cadence: new marker opts into native9 ticks; existing relic with same fractional component preserves actual292 ticks; appraisal and wire lore share resolved cadence");
        }finally{actor.getInventory().clearContent();actor.discard();target.discard();}
    }
    private static void exercise(ServerPlayer actor,Entity target,ItemStack stack,int ticks,boolean attack){
        var cooldowns=actor.getCooldowns();var group=cooldowns.getCooldownGroup(stack);cooldowns.removeCooldown(group);
        actor.setItemInHand(InteractionHand.MAIN_HAND,stack);actor.setHealth(2);
        require(invoke(actor,target,attack)==InteractionResult.PASS&&actor.getHealth()==8,"native action callback must execute heal and preserve PASS interaction priority");
        require(cooldowns.isOnCooldown(stack),"successful action starts generated/resolved native cooldown");
        actor.setHealth(2);invoke(actor,target,attack);require(actor.getHealth()==2,"immediate repeated legacy action must be blocked");
        for(int i=1;i<ticks;i++)cooldowns.tick();
        require(cooldowns.isOnCooldown(stack),"native cooldown must remain active until resolved final tick "+ticks);
        invoke(actor,target,attack);require(actor.getHealth()==2,"legacy action cannot reactivate one tick before resolved expiry");
        cooldowns.tick();require(!cooldowns.isOnCooldown(stack),"native cooldown expires exactly at resolved tick "+ticks);
        invoke(actor,target,attack);require(actor.getHealth()==8,"native action reactivates at resolved expiry instead of hidden saved292-tick delay");cooldowns.removeCooldown(group);
    }
    private static InteractionResult invoke(ServerPlayer actor,Entity target,boolean attack){return attack?
            AttackEntityCallback.EVENT.invoker().interact(actor,actor.level(),InteractionHand.MAIN_HAND,target,null):
            UseItemCallback.EVENT.invoker().interact(actor,actor.level(),InteractionHand.MAIN_HAND);}
    private static ItemStack stack(Identifier id,Identifier program,String trigger){
        var stack=Items.AMETHYST_SHARD.getDefaultInstance();CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{var marker=new net.minecraft.nbt.CompoundTag();
            marker.putString("id",id.toString());marker.putString("program",program.toString());marker.putString("trigger",trigger);root.put("gv2_nexus_item_action",marker);});return stack;
    }
    private static ItemStack fresh(ItemStack stack){
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{var marker=root.getCompoundOrEmpty("gv2_nexus_artifact").copy();marker.putBoolean("action_cooldown_from_item",true);root.put("gv2_nexus_artifact",marker);});return stack;
    }
    private static void lore(ItemStack stack,MinecraftServer server,int ticks){
        var client=stack.copy();NexusArtifacts.refreshClientLore(stack,client,server);
        require(client.getOrDefault(DataComponents.LORE,ItemLore.EMPTY).lines().stream().anyMatch(line->cooldown(line,NexusRelicLore.n(ticks/20.0))),"wire lore must show exact resolved action cooldown "+ticks+" ticks");
    }
    private static boolean cooldown(Component line,String expected){
        if(line.getContents() instanceof TranslatableContents tr){
            if(tr.getKey().equals(NexusRelicLore.PREFIX+"cooldown")&&tr.getArgs().length>0&&expected.equals(String.valueOf(tr.getArgs()[0])))return true;
            for(var argument:tr.getArgs())if(argument instanceof Component component&&cooldown(component,expected))return true;
        }
        return line.getSiblings().stream().anyMatch(sibling->cooldown(sibling,expected));
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
