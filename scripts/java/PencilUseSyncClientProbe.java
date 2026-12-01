package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.nio.file.*;
import java.util.*;

/** Native client-side use/equip prediction followed by actual server correction, in both hands. */
public final class PencilUseSyncClientProbe implements ClientModInitializer {
    private final Map<String,Object> checks = new LinkedHashMap<>();
    private int ticks, age, index, stage;
    private boolean done, requested;
    private final long started = System.currentTimeMillis();
    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private void tick(Minecraft mc) {
        if (done) return;
        if (++ticks > 2600) { finish(mc, "FAIL", "timeout at " + index + ":" + stage); return; }
        var server = mc.getCurrentServer(); if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null || mc.gui.overlay() != null) return;
        mc.options.keyUse.setDown(false);
        try {
            Path work = mc.gameDirectory.toPath().getParent();
            if (!requested) { mc.player.connection.sendCommand("login gv2-isolated-render"); request(work, false); requested = true; age = 0; }
            Path path = work.resolve("pencil-use-ready.json");
            if (!Files.exists(path) || Files.getLastModifiedTime(path).toMillis() < started) return;
            var spec = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            if (spec.get("case").getAsInt() != index) return;
            var hand = InteractionHand.valueOf(spec.get("hand").getAsString());
            var slot = EquipmentSlot.valueOf(spec.get("slot").getAsString());
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(spec.get("item").getAsString()));
            Item worn = BuiltInRegistries.ITEM.getValue(Identifier.parse(spec.get("worn").getAsString()));
            boolean vanilla = spec.get("vanilla").getAsBoolean();
            if (stage == 0) {
                if (++age < 12 || !mc.player.getItemInHand(hand).is(item)) return;
                mc.gameMode.useItem(mc.player, hand);
                if (index < 4) checks.put("native client predicted armor equip in case " + index, mc.player.getItemBySlot(slot).is(item));
                stage = 1; age = 0;
            } else if (stage == 1 && ++age >= 25) {
                ItemStack held = mc.player.getItemInHand(hand), equipped = mc.player.getItemBySlot(slot);
                if (vanilla) require(held.isEmpty() && equipped.is(item) && count(mc,item)==1, "normal armor still equips on the client");
                else {
                    require(held.is(item) && held.getCount()==spec.get("count").getAsInt(), "client hand restored in case " + index);
                    require(worn==Items.AIR ? equipped.isEmpty() : equipped.is(worn), "no phantom equipment in case " + index);
                    require(count(mc,item)==spec.get("count").getAsInt(), "no duplicate or missing client items in case " + index);
                    var name=held.get(DataComponents.CUSTOM_NAME);
                    require(name!=null && name.getStyle().getColor().getValue()==spec.get("color").getAsInt(), "client name tint synchronized in case " + index);
                    require(!mc.player.isUsingItem(), "client use state cleared in case " + index);
                }
                request(work, true); stage = 2;
            } else if (stage == 2 && spec.get("verified").getAsBoolean()) {
                if (++index == spec.get("total").getAsInt()) { finish(mc,"PASS","native prediction, correction, and server conservation passed"); return; }
                request(work,false); stage=0; age=0;
            }
        } catch (Throwable error) { finish(mc,"FAIL",error.toString()); }
    }
    private int count(Minecraft mc,Item item) { int n=0; for(ItemStack stack:mc.player.getInventory()) if(stack.is(item)) n+=stack.getCount(); return n; }
    private void request(Path work, boolean verify) throws Exception { Files.writeString(work.resolve("pencil-use-request.json"), "{\"case\":"+index+",\"verify\":"+verify+"}"); }
    private void require(boolean passed,String check) { if(!passed) throw new AssertionError(check); checks.put(check,true); }
    private void finish(Minecraft mc,String status,String detail) {
        if(done)return; done=true; mc.options.keyUse.setDown(false);
        checks.put("status",status); checks.put("phase",index); checks.put("detail",detail);
        try { Files.writeString(mc.gameDirectory.toPath().resolve("pencil-use-client.json"),new GsonBuilder().setPrettyPrinting().create().toJson(checks)); }
        catch(Exception error){error.printStackTrace();}
        mc.stop();
    }
}
