package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.brigadier.StringReader;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import java.nio.file.*;
import java.util.*;

/** Registry bounds and a native summoned tower, without attempting an extreme-speed journey. */
public final class ContentSettingsProbe implements ModInitializer {
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        var checks=new ArrayList<String>();String error="";
        net.minecraft.world.entity.monster.Blaze tower=null;
        try{
            var rule=GameRules.MAX_MINECART_SPEED;
            if(rule.argument().parse(new StringReader("100000000"))!=100_000_000)throw new AssertionError("minecart argument bound");
            if(rule.deserialize("100000000").getOrThrow()!=100_000_000)throw new AssertionError("minecart saved-value bound");
            checks.add("native gamerule argument and saved-value codec accept 100000000");
            boolean rejected=false;try{rule.argument().parse(new StringReader("100000001"));}catch(com.mojang.brigadier.exceptions.CommandSyntaxException expected){rejected=true;}
            if(!rejected)throw new AssertionError("minecart upper bound not exact");checks.add("100000001 remains above the requested limit");
            if(rule.defaultValue()!=8)throw new AssertionError("minecart default changed");checks.add("existing/default speed is preserved");
            tower=EntityTypes.BLAZE.create(server.overworld(),EntitySpawnReason.COMMAND);HellTower.markNatural(tower);HellTower.prepareTracking(tower);
            if(tower.getMaxHealth()!=300||tower.getHealth()!=300)throw new AssertionError("Hell Tower health");
            checks.add("new Hell Tower has 300 max and current HP");
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
        finally{if(tower!=null){var state=HellTower.state(tower);if(state!=null)state.close();tower.discard();}}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
    });}
}
