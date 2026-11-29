package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import com.mojang.authlib.GameProfile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Native use contract probe. It runs after the named disposable test client joins. */
public final class ResonatorWaveProbe implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.beamWork"));
    private static final List<String> checks=new ArrayList<>();
    private ServerPlayer gate,actor;
    private int ticks,phase;
    private boolean done;

    @Override public void onInitialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            if(handler.player.getGameProfile().name().equals("GV2BloomTest"))gate=handler.player;
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||gate==null||gate.isRemoved())return;
            try{
                if(actor==null){
                    actor=ProbeActors.create(gate.level(),new GameProfile(UUID.randomUUID(),"ResonatorWaveProbe"));
                    actor.setGameMode(GameType.SURVIVAL);actor.setPos(gate.position());actor.setYRot(gate.getYRot());actor.setXRot(gate.getXRot());
                    actor.getInventory().clearContent();actor.initInventoryMenu();
                    var lore=Content.RESONATOR.getDefaultInstance().get(DataComponents.LORE).lines();
                    require(lore.size()>=2,"resonator description has separate lore lines");
                    for(var line:lore)require(line.getStyle().getColor()!=null&&line.getStyle().getColor().equals(Content.description("unused").getStyle().getColor())
                            &&!line.getStyle().isItalic(),"resonator lore uses shared description style without italics");
                    var main=new ItemStack(Content.RESONATOR);actor.setItemInHand(InteractionHand.MAIN_HAND,main);
                    require(main.getMaxDamage()==52,"resonator maximum durability is 52");
                    require(Resonance.use(actor,InteractionHand.MAIN_HAND).consumesAction(),"main-hand use starts a pulse");
                    require(main.getDamageValue()==1,"accepted main-hand pulse costs one durability");
                    require(actor.getCooldowns().isOnCooldown(main),"accepted pulse starts the cooldown");
                    Resonance.use(actor,InteractionHand.MAIN_HAND);
                    require(main.getDamageValue()==1,"cooldown-blocked repeat costs no durability");
                    phase=1;ticks=0;return;
                }
                actor.getCooldowns().tick();ticks++;
                if(phase==1&&ticks>=101){
                    var main=actor.getMainHandItem().copy();var offhand=new ItemStack(Content.RESONATOR);
                    actor.setItemInHand(InteractionHand.MAIN_HAND,main);actor.setItemInHand(InteractionHand.OFF_HAND,offhand);
                    Resonance.use(actor,InteractionHand.OFF_HAND);
                    require(offhand.getDamageValue()==1,"offhand use consumes offhand durability");
                    require(actor.getMainHandItem().getDamageValue()==1,"offhand use preserves main-hand durability");
                    phase=2;ticks=0;return;
                }
                if(phase==2&&ticks>=101){
                    var last=new ItemStack(Content.RESONATOR);last.setDamageValue(51);
                    actor.setItemInHand(InteractionHand.MAIN_HAND,last);
                    Resonance.use(actor,InteractionHand.MAIN_HAND);
                    require(actor.getMainHandItem().isEmpty(),"last durability point breaks the resonator");
                    require(actor.getCooldowns().isOnCooldown(new ItemStack(Content.RESONATOR)),
                            "last-charge use still starts a pulse and cooldown after breaking the stack");
                    phase=3;ticks=0;return;
                }
                if(phase==3&&ticks>=121){
                    finish();
                }
            }catch(Throwable failure){fail(failure);}
        });
    }

    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);checks.add(message);}
    private void finish() throws Exception {done=true;write("PASS",null);cleanup();}
    private void fail(Throwable failure){done=true;try{write("FAIL",failure.toString());}catch(Exception e){failure.addSuppressed(e);}failure.printStackTrace();cleanup();}
    private void write(String status,String error) throws Exception {
        var json=new com.google.gson.JsonObject();json.addProperty("status",status);
        json.add("checks",new com.google.gson.Gson().toJsonTree(checks));if(error!=null)json.addProperty("error",error);
        Files.writeString(WORK.resolve("resonator-wave-server.json"),json.toString(),StandardCharsets.UTF_8);
        System.out.println("GV2_RESONATOR_WAVE " + json);
    }
    private void cleanup(){if(actor!=null){actor.discard();actor=null;}}
}
