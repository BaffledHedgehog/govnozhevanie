package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.fixture.ArtifactBagTickAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native player save/load plus the actual bag end-tick callback, without changing worlds. */
public final class ArtifactHealthRefreshProbe implements ModInitializer {
    private final List<String> checks=new ArrayList<>();
    private final List<ServerPlayer> owned=new ArrayList<>();
    private ServerLevel level;
    private GameProfile profile;

    @Override public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        String error="";
        level=server.overworld();profile=new GameProfile(UUID.randomUUID(),"GV2HealthProbe");
        var identity=ProbeActors.create(level,profile);
        try{verify();}catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
        finally{
            for(var player:owned){
                level.getServer().getPlayerList().getPlayers().remove(player);
                ServerPlayConnectionEvents.DISCONNECT.invoker().onPlayDisconnect(player.connection,server);
                player.discard();
            }
            identity.discard();
        }
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(
                Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}
        catch(Exception failure){throw new RuntimeException(failure);}
    });}

    private void verify(){
        var original=player();
        original.getInventory().setItem(0,new ItemStack(Content.ARTIFACT_BAG));
        ArtifactBags.storage(original).inventory.setItem(0,artifact(100));
        bagTick(original);
        close(original.getMaxHealth(),120,"bag supplies native maximum health120");
        original.setHealth(110);
        var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
        original.saveWithoutId(output);
        CompoundTag saved=output.buildResult();
        close(saved.getFloatOr("Health",0),110,"native player NBT saves the actual110 HP");
        ServerPlayConnectionEvents.DISCONNECT.invoker().onPlayDisconnect(original.connection,level.getServer());
        close(original.getHealth(),110,"disconnect bookkeeping does not reduce outgoing HP");

        var loaded=player();
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),saved));
        close(loaded.getHealth(),20,"native loading initially clamps to20 before bag bonuses");
        bagTick(loaded);
        close(loaded.getMaxHealth(),120,"bag maximum is restored after native loading");
        close(loaded.getHealth(),110,"rejoining restores110 saved HP instead of remaining at20");
        loaded.setHealth(95);bagTick(loaded);
        close(loaded.getHealth(),95,"restoration is consumed once and does not undo later damage");
        loaded.getInventory().setItem(0,ItemStack.EMPTY);bagTick(loaded);
        close(loaded.getHealth(),20,"actually removing the bag still caps HP to20");

        var damaged=player();
        damaged.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),saved));
        damaged.damageCooldownTime=0;
        check(damaged.hurtServer(level,level.damageSources().generic(),1),"real native damage is accepted between loading and bonus restoration");
        bagTick(damaged);
        close(damaged.getHealth(),109,"loading restoration retains the intervening1 HP damage");

        var reduced=player();
        ArtifactBags.storage(reduced).inventory.setItem(0,artifact(30));
        reduced.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),saved));
        bagTick(reduced);
        close(reduced.getMaxHealth(),50,"rebalanced artifact applies the lower final maximum50");
        close(reduced.getHealth(),50,"saved HP is bounded by the current final maximum");
        var dead=player();
        var deadTag=saved.copy();deadTag.putFloat("Health",0);
        dead.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),deadTag));
        bagTick(dead);close(dead.getHealth(),0,"loading restoration never resurrects a dead player");
    }

    private ServerPlayer player(){
        var actor=new VulnerableProbePlayer(level,profile);new ProbePackets(actor);
        actor.setGameMode(GameType.SURVIVAL);actor.setPos(.5,250,.5);owned.add(actor);return actor;
    }
    private void bagTick(ServerPlayer player){
        var players=level.getServer().getPlayerList().getPlayers();
        players.add(player);
        try{ArtifactBagTickAccess.tick(level.getServer());}finally{players.remove(player);}
    }
    private static ItemStack artifact(double health){
        var stack=ArtifactItems.create(4,2381);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{
            var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();tag.putInt("substats",2);
            for(int i=0;i<3;i++){
                tag.putString("stat_"+i,i==0?"max_health":i==1?"protection":"regeneration");
                tag.putDouble("base_"+i,i==0?health:0);tag.putBoolean("relative_"+i,false);
            }
            root.put("gv2_passive_artifact",tag);
        });
        ArtifactItems.refresh(stack);return stack;
    }
    private void close(float actual,float expected,String message){check(Math.abs(actual-expected)<.001f,message+" (actual="+actual+", expected="+expected+")");}
    private void check(boolean okay,String message){if(!okay)throw new AssertionError(message);checks.add(message);}
}
