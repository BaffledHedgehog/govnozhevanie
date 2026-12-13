package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Console-only native enchantment, fortune-drop, and steel ignition fixture. */
public final class PhantomEnchantProbe implements ModInitializer {
    private ServerLevel level;
    private ServerPlayer player;
    private boolean forced, done;
    private int age;
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final BlockPos fireBase = new BlockPos(12, 220, 8);
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> saved = new LinkedHashMap<>();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                level = server.overworld();
                long key = net.minecraft.world.level.ChunkPos.pack(0, 0);
                forced = !level.getForceLoadedChunks().contains(key);
                if (forced) level.setChunkForced(0, 0, true);
                level.getChunk(0, 0);
                player = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2PhantomEnchant"));
                player.setPos(8.5, 220, 8.5);
                player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            } catch (Throwable error) {
                failures.add(error.getClass().getSimpleName() + ": " + error.getMessage());
                finish();
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done || ++age!=40)return;
            try{run();}catch(Throwable error){error.printStackTrace();failures.add(error.toString());finish();}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) {
                failures.add("server stopped before probe completion");
                finish();
            }
        });
    }

    private void run() {
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var pickaxe = new ItemStack(Content.PHANTOM_PICKAXE);
        var efficiency = enchantments.getOrThrow(Enchantments.EFFICIENCY);
        var fortune = enchantments.getOrThrow(Enchantments.FORTUNE);
        var silk = enchantments.getOrThrow(Enchantments.SILK_TOUCH);
        var mending = enchantments.getOrThrow(Enchantments.MENDING);
        var unbreaking = enchantments.getOrThrow(Enchantments.UNBREAKING);
        require(pickaxe.getMaxDamage() == 67, "phantom pickaxe retains its native 67 durability");
        for (var entry : List.of(Map.entry(efficiency, 5), Map.entry(fortune, 3), Map.entry(silk, 1),
                Map.entry(mending, 1), Map.entry(unbreaking, 3))) {
            require(entry.getKey().value().isSupportedItem(pickaxe),
                    "phantom pickaxe supports native " + entry.getKey().unwrapKey().orElseThrow().identifier());
            require(entry.getKey().value().getMaxLevel() == entry.getValue(),
                    "native max level for " + entry.getKey().unwrapKey().orElseThrow().identifier());
        }

        player.setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
        int base = PhantomMining.MINE_TICKS;
        require(PhantomEnchantments.duration(player, base) == 15,
                "unenchanted mining duration keeps the 15-tick base");
        pickaxe.enchant(efficiency, 1);
        require(PhantomEnchantments.duration(player, base) == 8,
                "Efficiency I applies wooden-pickaxe-equivalent mining speed");
        pickaxe.enchant(efficiency, 5);
        require(PhantomEnchantments.duration(player, base) == 2
                        && PhantomEnchantments.duration(player, 60) == 5,
                "Efficiency V scales both ordinary and Sun/Moon mining durations with a one-tick floor");

        pickaxe.remove(DataComponents.ENCHANTMENTS);
        pickaxe.enchant(silk, 1);
        require(PhantomEnchantments.dropCount(player) == 1,
                "Silk Touch leaves the common phantom drop at one item");
        pickaxe.remove(DataComponents.ENCHANTMENTS);
        pickaxe.enchant(fortune, 3);
        var template = new ItemStack(Content.DAY_SKY_BLOCK_ITEM);
        template.set(DataComponents.MAX_STACK_SIZE, 1);
        int total = 0;
        for (int i = 0; i < 48; i++) {
            if (!PhantomEnchantments.drop(player, new Vec3(8.5, 220, 8.5), template))
                throw new IllegalStateException("Fortune drop helper rejected a legal stack");
        }
        var drops = level.getEntitiesOfClass(ItemEntity.class,
                new AABB(7, 219, 7, 10, 222, 10), entity -> entity.getItem().is(Content.DAY_SKY_BLOCK_ITEM));
        for (var drop : drops) {
            require(drop.getItem().getCount() <= drop.getItem().getMaxStackSize(),
                    "Fortune drop stack respects the item stack limit");
            total += drop.getItem().getCount();
        }
        require(total >= 48 && total <= 192 && drops.size() == total,
                "Fortune III common sky drops split into legal one-item stacks");
        drops.forEach(ItemEntity::discard);

        int plainWear = 0, protectedWear = 0;
        var plain = new ItemStack(Content.PHANTOM_PICKAXE);
        var protectedTool = new ItemStack(Content.PHANTOM_PICKAXE);
        protectedTool.enchant(unbreaking, 3);
        for (int i = 0; i < 512; i++) {
            plainWear += EnchantmentHelper.processDurabilityChange(level, plain, 1);
            protectedWear += EnchantmentHelper.processDurabilityChange(level, protectedTool, 1);
        }
        require(plainWear == 512 && protectedWear < plainWear,
                "Unbreaking III reduces native phantom-pickaxe durability wear over 512 trials");

        checkSteelIgniter();
        finish();
    }

    private void checkSteelIgniter() {
        var igniter = new ItemStack(Content.STEEL_FLINT_AND_STEEL);
        require(Content.STEEL_FLINT_AND_STEEL instanceof FlintAndSteelItem
                        && igniter.has(DataComponents.UNBREAKABLE),
                "steel igniter is native flint and steel with the Unbreakable component");
        var vanillaBehavior = net.minecraft.world.level.block.DispenserBlock.DISPENSER_REGISTRY.get(Items.FLINT_AND_STEEL);
        var steelBehavior = net.minecraft.world.level.block.DispenserBlock.DISPENSER_REGISTRY.get(Content.STEEL_FLINT_AND_STEEL);
        require(vanillaBehavior != null && steelBehavior == vanillaBehavior,
                "dispenser registry reuses native flint-and-steel behavior");

        BlockPos fire = fireBase.above();
        saved.put(fireBase, level.getBlockState(fireBase));
        saved.put(fire, level.getBlockState(fire));
        level.setBlock(fireBase, Blocks.NETHERRACK.defaultBlockState(), 3);
        level.setBlock(fire, Blocks.AIR.defaultBlockState(), 3);
        player.setItemInHand(InteractionHand.MAIN_HAND, igniter);
        var hit = new BlockHitResult(Vec3.atCenterOf(fireBase), Direction.UP, fireBase, false);
        var result = Content.STEEL_FLINT_AND_STEEL.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        require(result.consumesAction() && level.getBlockState(fire).is(Blocks.FIRE),
                "steel igniter uses native FlintAndSteelItem ignition");
        require(igniter.getDamageValue() == 0 && igniter.has(DataComponents.UNBREAKABLE),
                "native ignition leaves the steel tool unbreakable");
    }

    private void finish() {
        if (done) return;
        done = true;
        if (level != null) {
            for (var entry : saved.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            for (var drop : level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(7, 219, 7, 10, 222, 10), entity -> entity.getItem().is(Content.DAY_SKY_BLOCK_ITEM)))
                drop.discard();
            if (forced) level.setChunkForced(0, 0, false);
        }
        if (player != null) player.discard();
        try {
            var report = Map.of("status", failures.isEmpty() ? "PASS" : "FAIL",
                    "checks", checks, "failures", failures);
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception error) { throw new RuntimeException(error); }
    }

    private void require(boolean passed, String message) {
        checks.add((passed ? "PASS " : "FAIL ") + message);
        if (!passed) failures.add(message);
    }
}
