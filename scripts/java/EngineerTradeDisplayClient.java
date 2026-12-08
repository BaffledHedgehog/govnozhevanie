package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads native offers from the vanilla merchant menu and captures its visible costs. */
public final class EngineerTradeDisplayClient implements ClientModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.bloomWork"));
    private int ticks;
    private int authAge;
    private boolean auth;
    private boolean requested;
    private boolean done;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try {
                if (done) return;
                if (++ticks > 1200) throw new AssertionError("client engineer display timeout");
                if (mc.getCurrentServer() != null) {
                    mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
                }
                if (mc.player == null || mc.level == null) return;
                if (!auth) {
                    mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
                    mc.player.connection.sendCommand("login gv2-isolated-render");
                    auth = true;
                    return;
                }
                if (++authAge < 40) return;
                if (!requested) {
                    Files.writeString(work.resolve("request.txt"), "open");
                    requested = true;
                    return;
                }
                if (!(mc.gui.screen() instanceof MerchantScreen)
                        || !(mc.player.containerMenu instanceof MerchantMenu menu)) return;

                var offers = new ArrayList<Map<String, Object>>();
                boolean rabbitStew8 = false;
                boolean beetSoup16 = false;
                for (var offer : menu.getOffers()) {
                    var itemCost = offer.getItemCostA();
                    var base = offer.getBaseCostA();
                    var current = offer.getCostA();
                    var item = itemCost.item().value();
                    int baseCount = base.getCount();
                    int currentCount = current.getCount();
                    int maxStackSize = current.getMaxStackSize();
                    String itemId = BuiltInRegistries.ITEM.getKey(item).toString();
                    offers.add(Map.of("item", itemId, "base_cost_count", baseCount,
                            "item_cost_count", itemCost.count(), "current_cost_count", currentCount,
                            "current_cost_max_stack_size", maxStackSize,
                            "special_price_diff", offer.getSpecialPriceDiff(), "demand", offer.getDemand()));
                    if (item == Items.RABBIT_STEW && baseCount == 8 && currentCount == 8
                            && maxStackSize >= 8 && offer.getSpecialPriceDiff() == 0 && offer.getDemand() == 0) rabbitStew8 = true;
                    if (item == Items.BEETROOT_SOUP && baseCount == 16 && currentCount == 16
                            && maxStackSize >= 16 && offer.getSpecialPriceDiff() == 0 && offer.getDemand() == 0) beetSoup16 = true;
                }
                if (!rabbitStew8 || !beetSoup16) {
                    throw new AssertionError("native merchant menu lost full stew/soup costs: " + offers);
                }
                var result = new LinkedHashMap<String, Object>();
                result.put("status", "PASS");
                result.put("offers", offers);
                result.put("rabbit_stew_8_displayed", rabbitStew8);
                result.put("beetroot_soup_16_displayed", beetSoup16);
                Screenshot.grab(mc.gameDirectory, "engineer-trade-display.png",
                        mc.gameRenderer.mainRenderTarget(), 1, ignored -> { });
                Files.writeString(work.resolve("client-result.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(result));
                done = true;
                mc.stop();
            } catch (Throwable failure) {
                try {
                    Files.writeString(work.resolve("client-result.json"), new GsonBuilder().setPrettyPrinting()
                            .create().toJson(Map.of("status", "FAIL", "error", failure.toString())));
                } catch (Exception ignored) { }
                done = true;
                mc.stop();
            }
        });
    }
}
