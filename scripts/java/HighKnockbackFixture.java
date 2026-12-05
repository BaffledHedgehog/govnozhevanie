package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Isolated native sword knockback fixture for a vanilla client. */
public final class HighKnockbackFixture implements ModInitializer {
    private static final String NAME = "GV2HighKB";
    private final Path work = Path.of(System.getProperty("gv2.highKbWork", ".tools/ronin-check/high-knockback")).toAbsolutePath().normalize();
    private MinecraftServer server; private ServerLevel level; private ServerPlayer player, attacker;
    private Vec3 oldPos, oldVel; private ItemStack oldHand = ItemStack.EMPTY; private float oldYaw, oldPitch, oldHealth;
    private boolean oldInvuln, oldNoGravity, ready, done; private GameType oldGameType; private int age, stage = -1, settle;
    private final List<ItemStack> oldInventory = new ArrayList<>();
    private final List<Map<String,Object>> results = new ArrayList<>();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> { server=s; level=s.overworld(); try {
            Files.createDirectories(work);
            for (String n : List.of("server-ready.json","fixture-ready.json","client-ready.json","client-stage.json","server-result.json","client-result.json","client-failed")) Files.deleteIfExists(work.resolve(n));
            Files.writeString(work.resolve("server-ready.json"), "{}");
        } catch (Exception e) { throw new RuntimeException(e); }});
        ServerMessageEvents.CHAT_MESSAGE.register((m,p,b) -> { if (p.getGameProfile().name().equals(NAME) && m.signedContent().equals("gv2_highkb_ready")) ready=true; });
        ServerTickEvents.END_SERVER_TICK.register(s -> { if (done || s!=server) return; try {
            if (++age > 3600) throw new IllegalStateException("fixture timeout");
            if (Files.exists(work.resolve("client-failed"))) throw new IllegalStateException(Files.readString(work.resolve("client-failed")));
            if (!ready) return;
            if (player==null) player=server.getPlayerList().getPlayerByName(NAME);
            if (player==null) return;
            if (attacker==null) { setup(); return; }
            int requested = readStage();
            if (stage < 0 && requested >= 0) { stage=0; armRound(); return; }
            if (stage >= 0 && stage < 3 && !Files.exists(work.resolve("fixture-ready.json")) && fileStage("client-armed.json",stage)) { startRound(new int[]{0,2,1000}[stage]); return; }
            if (stage >= 0 && stage < 3 && !Files.exists(work.resolve("server-round-"+stage+".json")) && Files.exists(work.resolve("client-observed-"+stage+".json"))) {
                double dx=player.getX()-roundX, dy=player.getY()-roundY, dz=player.getZ()-roundZ;
                Map<String,Object> r=results.get(stage); r.put("acceptedDistance",Math.sqrt(dx*dx+dy*dy+dz*dz));
                r.put("serverVelocity",player.getDeltaMovement().length()); player.setDeltaMovement(Vec3.ZERO);
                Files.writeString(work.resolve("server-round-"+stage+".json"), "{\"captured\":true}");
                if (stage==2) finish(); else { stage++; armRound(); }
            }
        } catch (Throwable e) { System.err.println("[high-knockback-fixture] "+e); finish(); }});
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!done) finish(); });
    }
    private double roundX,roundY,roundZ;
    private void setup() throws Exception {
        oldPos=player.position(); oldVel=player.getDeltaMovement(); oldYaw=player.getYRot(); oldPitch=player.getXRot(); oldHealth=player.getHealth(); oldGameType=player.gameMode.getGameModeForPlayer(); oldNoGravity=player.isNoGravity();
        oldInvuln=player.getAbilities().invulnerable; oldHand=player.getItemInHand(InteractionHand.MAIN_HAND).copy();
        for(int i=0;i<player.getInventory().getContainerSize();i++)oldInventory.add(player.getInventory().getItem(i).copy());
        player.setGameMode(GameType.SURVIVAL); player.getAbilities().invulnerable=false; player.onUpdateAbilities(); player.setNoGravity(true); player.teleportTo(level,oldPos.x,300,oldPos.z,Set.of(),oldYaw,oldPitch,false); player.setDeltaMovement(Vec3.ZERO);
        attacker=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"HighKBActor"));
        attacker.setPos(oldPos.x,300,oldPos.z-2);
    }
    private int readStage() { try { return JsonParser.parseString(Files.readString(work.resolve("client-stage.json"))).getAsJsonObject().get("stage").getAsInt(); } catch(Exception e) { return -1; } }
    private boolean fileStage(String file,int wanted){try{return JsonParser.parseString(Files.readString(work.resolve(file))).getAsJsonObject().get("stage").getAsInt()==wanted;}catch(Exception e){return false;}}
    private void resetPlayer() { player.resetCurrentImpulseContext(); player.setHealth(player.getMaxHealth()); player.teleportTo(level,oldPos.x,300,oldPos.z,Set.of(),oldYaw,oldPitch,false); player.setDeltaMovement(Vec3.ZERO); }
    private void armRound() throws Exception { resetPlayer(); Files.deleteIfExists(work.resolve("fixture-ready.json")); Files.deleteIfExists(work.resolve("client-armed.json")); Files.deleteIfExists(work.resolve("client-observed-"+stage+".json")); Files.deleteIfExists(work.resolve("server-round-"+stage+".json")); Files.writeString(work.resolve("arm-stage.json"),"{\"stage\":"+stage+"}"); }
    private void startRound(int knockback) throws Exception {
        Files.deleteIfExists(work.resolve("client-observed-"+stage+".json")); Files.deleteIfExists(work.resolve("server-round-"+stage+".json"));
        ItemStack sword=new ItemStack(Items.NETHERITE_SWORD);
        if(knockback>0) sword.enchant(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.KNOCKBACK),knockback);
        MobGearEnchantments.markCrafted(sword);
        attacker.setItemInHand(InteractionHand.MAIN_HAND,sword); attacker.resetAttackStrengthTicker(); attacker.setPos(player.getX(),player.getY(),player.getZ()-2); attacker.setYRot(0);
        roundX=player.getX(); roundY=player.getY(); roundZ=player.getZ(); float before=player.getHealth(); attacker.attack(player);
        results.add(new LinkedHashMap<>(Map.of("level",knockback)));
        results.get(stage).put("damage",before-player.getHealth());
        results.get(stage).put("impulseGrace",player.isInPostImpulseGraceTime());
        Files.writeString(work.resolve("fixture-ready.json"),"{\"stage\":"+stage+"}");
    }
    private void finish() {
        if(done)return; done=true;
        try {
            if(player!=null&&oldPos!=null){player.teleportTo(level,oldPos.x,oldPos.y,oldPos.z,Set.of(),oldYaw,oldPitch,false);player.setDeltaMovement(oldVel);player.setGameMode(oldGameType);player.setNoGravity(oldNoGravity);player.setHealth(Math.min(oldHealth,player.getMaxHealth()));player.getAbilities().invulnerable=oldInvuln;player.onUpdateAbilities();for(int i=0;i<oldInventory.size();i++)player.getInventory().setItem(i,oldInventory.get(i));player.inventoryMenu.broadcastFullState();}
            if(attacker!=null)attacker.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            double baseline=number(0,"acceptedDistance"),normal=number(1,"acceptedDistance"),high=number(2,"acceptedDistance");
            boolean pass=results.size()==3&&normal>baseline*1.10&&high>normal*10.0&&high>100.0;
            Map<String,Object> report=new LinkedHashMap<>();report.put("status",pass?"PASS":"FAIL");report.put("criteria","level2 > baseline*1.10; level1000 > level2*10; level1000 > 100 blocks");report.put("rounds",results);
            Files.writeString(work.resolve("server-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));
        }catch(Exception e){System.err.println("[high-knockback-fixture] cleanup "+e);}
    }
    private double number(int i,String key){try{return ((Number)results.get(i).get(key)).doubleValue();}catch(Exception e){return 0;}}
}
