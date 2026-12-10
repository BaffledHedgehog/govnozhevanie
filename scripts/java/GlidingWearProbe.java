package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.probe.mixin.GlidingWearProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native glider wear and ordinary armor wear, with reproducible per-roll native random seeds. */
public final class GlidingWearProbe implements ModInitializer {
    private static final int[] LEVELS = {0, 1, 3, 6};
    private static final int SAMPLES = 512;
    private final int[][] wear = new int[4][4];
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer player;
    private ItemStack stack;
    private EquipmentSlot slot;
    private int phase, sample;
    private boolean done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> level = server.overworld());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null) return;
            try {
                if (player == null) {
                    player = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2GliderWear"));
                    player.initInventoryMenu(); player.setGameMode(GameType.SURVIVAL);
                    player.setPos(8.5, 250, 8.5); player.setOnGround(false); begin();
                }
                for (int batch = 0; batch < 64 && !done; batch++) {
                    int kind = phase % 4, enchantLevel = LEVELS[phase / 4];
                    stack.setDamageValue(0);
                    level.getRandom().setSeed(0x632BE59BD9B4E019L * sample + 0x1234ABCDL);
                    player.getRandom().setSeed(0x9E3779B97F4A7C15L * sample + 0xA1B2C3L);
                    if (kind < 2) flightWear(); else stack.hurtAndBreak(1, player, slot);
                    wear[phase / 4][kind] += stack.getDamageValue();
                    if (++sample == SAMPLES) {
                        check(!stack.isEmpty() && (enchantLevel == 0 || net.minecraft.world.item.enchantment.EnchantmentHelper
                                        .getItemEnchantmentLevel(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                                                .getOrThrow(Enchantments.UNBREAKING), stack) == enchantLevel),
                                "phase " + phase + ": native wear preserves item and enchantment components");
                        if (++phase == 16) { verify(); finish(null); } else begin();
                    }
                }
            } catch (Throwable error) { error.printStackTrace(); finish(error); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("stopped before glider durability checks finished"));
        });
    }

    private void begin() {
        sample = 0;
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        player.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
        int kind = phase % 4;
        slot = kind == 0 ? EquipmentSlot.CHEST : EquipmentSlot.LEGS;
        stack = new ItemStack(kind == 0 ? Items.ELYTRA : kind == 3 ? Items.NETHERITE_LEGGINGS
                : Content.ADVANCED_ARMOR.get(EquipmentSlot.LEGS));
        if (kind == 1) AdvancedArmor.toggle(stack, AdvancedArmor.Ability.GLIDER);
        if (LEVELS[phase / 4] > 0) stack.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.UNBREAKING), LEVELS[phase / 4]);
        player.setItemSlot(slot, stack);
    }
    private void flightWear() {
        ((GlidingWearProbeAccess) player).gv2$flightTicks(19);
        ((GlidingWearProbeAccess) player).gv2$updateGliding();
    }
    private void verify() {
        for (int i = 0; i < LEVELS.length; i++) {
            check(wear[i][0] == wear[i][1], "Unbreaking " + LEVELS[i] + ": flight wear matches native elytra: "
                    + wear[i][1] + "/" + SAMPLES + " versus " + wear[i][0]);
            check(wear[i][2] == wear[i][3], "Unbreaking " + LEVELS[i] + ": ordinary armor wear stays vanilla: "
                    + wear[i][2] + "/" + SAMPLES + " versus " + wear[i][3]);
        }
        check(wear[0][0] == SAMPLES && wear[3][0] > 0 && wear[3][0] < SAMPLES / 4,
                "unenchanted flight always wears the item and native level-six elytra reduce wear");
        stack = new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.LEGS)); slot = EquipmentSlot.LEGS;
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY); player.setItemSlot(slot, stack);
        flightWear(); check(stack.getDamageValue() == 0, "disabled glider does not consume flight durability");
        AdvancedArmor.toggle(stack, AdvancedArmor.Ability.GLIDER);
        ((GlidingWearProbeAccess) player).gv2$flightTicks(18);
        ((GlidingWearProbeAccess) player).gv2$updateGliding();
        check(stack.getDamageValue() == 0, "native flight wear cadence is unchanged before tick twenty");
        flightWear(); check(stack.getDamageValue() == 1, "native twentieth flight tick consumes one unenchanted durability");
        stack.setDamageValue(stack.getMaxDamage() - 2); flightWear(); flightWear();
        check(!stack.isEmpty() && stack.getDamageValue() == stack.getMaxDamage() - 1,
                "gliding stops at the last durability point without destroying the armor");
        stack.setDamageValue(0); player.setGameMode(GameType.CREATIVE); flightWear();
        check(stack.getDamageValue() == 0, "creative gliding does not consume durability");
        check(stack.has(DataComponents.GLIDER) && AdvancedArmor.enabled(stack, AdvancedArmor.Ability.GLIDER),
                "glider setting and component remain enabled after wear processing");
    }
    private void check(boolean passed, String message) { (passed ? checks : failures).add(message); }
    private void finish(Throwable error) {
        if (done) return; done = true;
        if (error != null) failures.add(error.toString());
        if (player != null) player.discard();
        var counts = new LinkedHashMap<String, int[]>();
        for (int i = 0; i < LEVELS.length; i++) counts.put(Integer.toString(LEVELS[i]), wear[i]);
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks,
                            "failures", failures, "samples_per_case", SAMPLES,
                            "count_order", "elytra flight, advanced flight, advanced armor wear, vanilla armor wear", "wear", counts)) + "\n");
        } catch (Exception outputError) { throw new RuntimeException(outputError); }
    }
}
