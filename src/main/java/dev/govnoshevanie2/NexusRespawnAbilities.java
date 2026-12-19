package dev.govnoshevanie2;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;

/** Remember programs before drops; never retain or restore the items themselves. */
final class NexusRespawnAbilities {
    private static final AttachmentType<List<NexusAbility>> CANDIDATES=AttachmentRegistry.create(Govnoshevanie2.id("respawn_ability_candidates"));
    private static final AttachmentType<List<NexusAbility>> PENDING=AttachmentRegistry.create(Govnoshevanie2.id("respawn_ability_pending"),
            builder->builder.persistent(NexusAbility.CODEC.listOf()).copyOnDeath());
    private static final ArrayDeque<ServerPlayer> READY=new ArrayDeque<>();
    private NexusRespawnAbilities() {}
    static void initialize(){
        ServerLivingEntityEvents.ALLOW_DEATH.register((actor,source,amount)->{
            if(actor instanceof ServerPlayer player)capture(player);
            return true;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((actor,source)->{if(actor instanceof ServerPlayer player)confirm(player);});
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer,player,alive)->{
            data(oldPlayer).removeAttached(PENDING);
            if(!alive&&data(player).hasAttached(PENDING))READY.add(player);
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            var player=handler.getPlayer();if(player.isAlive()&&data(player).hasAttached(PENDING))READY.add(player);
        });
        // Other respawn callbacks clear old effects. Apply new protection afterwards.
        ServerTickEvents.END_SERVER_TICK.register(server->{while(!READY.isEmpty())apply(READY.removeFirst());});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->READY.clear());
    }
    static void capture(ServerPlayer player){
        var programs=new LinkedHashSet<NexusAbility>();
        for(var slot:EquipmentSlot.values()){
            var stack=player.getItemBySlot(slot);var program=stack.get(Content.NEXUS_ABILITY);
            if(program!=null&&program.trigger().equals("respawn")&&NexusAbilityTriggers.compatible("respawn",stack))programs.add(program);
        }
        if(programs.isEmpty())data(player).removeAttached(CANDIDATES);else data(player).setAttached(CANDIDATES,List.copyOf(programs));
    }
    static void confirm(ServerPlayer player){
        var programs=data(player).removeAttached(CANDIDATES);
        if(programs!=null&&!programs.isEmpty())data(player).setAttached(PENDING,programs);else data(player).removeAttached(PENDING);
    }
    static void apply(ServerPlayer player){
        if(!player.isAlive()||player.isRemoved())return;
        var programs=data(player).removeAttached(PENDING);if(programs==null)return;
        for(var program:programs){
            var carrier=Items.STICK.getDefaultInstance();carrier.set(Content.NEXUS_ABILITY,program);
            NexusAbilityTriggers.fire("respawn",player,null,player.position(),carrier);
        }
    }
    private static AttachmentTarget data(ServerPlayer player){return (AttachmentTarget)player;}
}
