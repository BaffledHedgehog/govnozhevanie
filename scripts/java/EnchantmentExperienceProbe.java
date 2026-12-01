package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ChunkPos;

import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native menu probe; run only on a disposable check world. */
public final class EnchantmentExperienceProbe implements ModInitializer {
    private static final List<Map<String, Object>> CHECKS = new ArrayList<>();
    private static final List<String> ERRORS = new ArrayList<>();
    private int ticks;
    private boolean done;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++ticks < 40) return;
            done = true;
            try {
                run(server, server.overworld());
            } catch (Throwable failure) {
                failure.printStackTrace();
                ERRORS.add(failure.getClass().getSimpleName() + ": " + failure.getMessage());
            } finally {
                writeResult();
                server.halt(false);
            }
        });
    }

    private static void run(MinecraftServer server, ServerLevel level) {
        BlockPos tablePos = new BlockPos(0, 220, 0);
        level.getChunk(tablePos.getX() >> 4, tablePos.getZ() >> 4);
        BlockState original = level.getBlockState(tablePos);
        if (!original.isAir() || level.getBlockEntity(tablePos) != null) {
            throw new IllegalStateException("probe cell must be empty and have no block entity");
        }
        long chunkKey = ChunkPos.pack(tablePos);
        boolean wasForceLoaded = level.getForceLoadedChunks().contains(chunkKey);
        boolean changedCell = false;
        try {
            changedCell = true;
            level.setBlockAndUpdate(tablePos, net.minecraft.world.level.block.Blocks.ENCHANTING_TABLE.defaultBlockState());
            testCase(level, tablePos, 30, 2, 30);
            testCase(level, tablePos, 60, 2, 30);
            testCase(level, tablePos, 15, 1, 15);
            testCase(level, tablePos, 60, 1, 15);
            creative(level, tablePos);
        } finally {
            if (changedCell && level.hasChunkAt(tablePos)) level.setBlock(tablePos, original, 3);
            check("probe_cell_restored", level.getBlockState(tablePos).equals(original)
                            && level.getBlockEntity(tablePos) == null,
                    "test cell restored to its original empty state");
            check("force_load_preserved", level.getForceLoadedChunks().contains(chunkKey) == wasForceLoaded,
                    "test did not change the chunk force-load state");
        }
    }

    private static void testCase(ServerLevel level, BlockPos pos, int playerLevel, int offer, int requiredLevel) {
        ServerPlayer player = fake(level, "EnchantXp" + playerLevel + "_" + requiredLevel);
        setXp(player, requiredLevel - 1);
        EnchantmentMenu menu = new EnchantmentMenu(0, player.getInventory(), ContainerLevelAccess.create(level, pos));
        menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
        menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, 3));
        menu.costs[offer] = requiredLevel;

        int beforeLapis = menu.getSlot(1).getItem().getCount();
        check("minimum_level_gate_" + playerLevel + "_" + requiredLevel,
                !menu.clickMenuButton(player, offer), "offer rejects player one level below requirement");
        check("failed_level_keeps_lapis_" + playerLevel + "_" + requiredLevel,
                menu.getSlot(1).getItem().getCount() == beforeLapis, "failed level gate leaves lapis unchanged");
        setXp(player, playerLevel);
        long beforePoints = AnvilExperience.pointsAtLevel(playerLevel);
        int beforeSeed = menu.getEnchantmentSeed();
        int beforeStat = player.getStats().getValue(Stats.CUSTOM.get(Stats.ENCHANT_ITEM));
        long price = AnvilExperience.pointsAtLevel(requiredLevel)
                - AnvilExperience.pointsAtLevel(Math.max(0, requiredLevel - (offer + 1)));
        boolean enchanted = menu.clickMenuButton(player, offer);
        check("native_enchant_" + playerLevel + "_" + requiredLevel, enchanted,
                "native menu accepts the offer at level " + playerLevel);
        if (!enchanted) throw new IllegalStateException("native enchant action failed at level " + playerLevel);
        check("enchantment_applied_" + playerLevel + "_" + requiredLevel,
                menu.getSlot(0).getItem().has(net.minecraft.core.component.DataComponents.ENCHANTMENTS),
                "native enchantment is present");
        check("lapis_charge_" + playerLevel + "_" + requiredLevel,
                menu.getSlot(1).getItem().getCount() == 3 - offer - 1, "native lapis charge is unchanged");
        check("xp_point_price_" + playerLevel + "_" + requiredLevel,
                Math.abs(AnvilExperience.available(player) - (beforePoints - price)) < .001,
                "native offer charges " + price + " points (native XP progress float tolerance)");
        check("seed_advanced_" + playerLevel + "_" + requiredLevel,
                menu.getEnchantmentSeed() != beforeSeed, "native enchantment seed advances");
        check("stat_awarded_" + playerLevel + "_" + requiredLevel,
                player.getStats().getValue(Stats.CUSTOM.get(Stats.ENCHANT_ITEM)) == beforeStat + 1,
                "native enchantment statistic increments");
    }

    private static void creative(ServerLevel level, BlockPos pos) {
        ServerPlayer player = fake(level, "EnchantXpCreative");
        player.setGameMode(GameType.CREATIVE);
        setXp(player, 30);
        EnchantmentMenu menu = new EnchantmentMenu(0, player.getInventory(), ContainerLevelAccess.create(level, pos));
        menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
        menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, 3));
        menu.costs[2] = 30;
        boolean enchanted = menu.clickMenuButton(player, 2);
        check("creative_enchant", enchanted, "creative native enchant action succeeds");
        check("creative_xp_unchanged", AnvilExperience.available(player) == AnvilExperience.pointsAtLevel(30),
                "creative XP remains unchanged");
    }

    private static ServerPlayer fake(ServerLevel level, String name) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name),
                net.minecraft.server.level.ClientInformation.createDefault());
        player.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void setXp(ServerPlayer player, int level) {
        player.experienceLevel = level;
        player.experienceProgress = 0;
        player.totalExperience = (int) AnvilExperience.pointsAtLevel(level);
        player.giveExperiencePoints(0);
    }

    private static void check(String name, boolean passed, String detail) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("passed", passed);
        result.put("detail", detail);
        CHECKS.add(result);
        System.out.println("GV2_ENCHANTMENT_EXPERIENCE_CHECK " + name + " " + (passed ? "PASS " : "FAIL ") + detail);
    }

    private static void writeResult() {
        boolean passed = ERRORS.isEmpty() && CHECKS.stream().noneMatch(check -> Boolean.FALSE.equals(check.get("passed")));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", passed ? "PASS" : "FAIL");
        result.put("checks", CHECKS);
        result.put("errors", ERRORS);
        String json = new GsonBuilder().setPrettyPrinting().create().toJson(result);
        try {
            Path output = Path.of(System.getProperty("gv2.beamWork", "."), "enchantment-experience.json")
                    .toAbsolutePath().normalize();
            if (output.getParent() != null) Files.createDirectories(output.getParent());
            Files.writeString(output, json + System.lineSeparator(), StandardCharsets.UTF_8);
            System.out.println("GV2_ENCHANTMENT_EXPERIENCE_PROBE " + json.replace('\n', ' '));
        } catch (Exception failure) {
            failure.printStackTrace();
            System.err.println("GV2_ENCHANTMENT_EXPERIENCE_PROBE_RESULT_WRITE_FAILED " + failure);
        }
    }

}
