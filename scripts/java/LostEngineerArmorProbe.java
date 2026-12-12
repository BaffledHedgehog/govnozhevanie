package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Native dispenser regression report for vanilla villagers and Lost Engineers. */
public final class LostEngineerArmorProbe implements ModInitializer {
    private static final BlockPos DISPENSER_POS = new BlockPos(8, 260, 8);
    private static final BlockPos TARGET_POS = new BlockPos(9, 260, 8);
    private static final Path REPORT = Path.of(System.getProperty("gv2.edgeReport", ".tools/lost-engineer-armor-report.json"));
    private final List<String> checks = new ArrayList<>();
    private ServerLevel level;
    private Villager engineer, control;
    private net.minecraft.world.level.block.state.BlockState originalBlock;
    private boolean forced, ran;
    private boolean fixturePlaced;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.level = server.overworld();
            var chunk = new ChunkPos(DISPENSER_POS.getX() >> 4, DISPENSER_POS.getZ() >> 4);
            forced = !level.getForceLoadedChunks().contains(chunk.pack());
            if (forced) level.setChunkForced(chunk.x(), chunk.z(), true);
            level.getChunk(DISPENSER_POS);
            level.getChunk(TARGET_POS);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ran || level == null || !level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(DISPENSER_POS.getX() >> 4, DISPENSER_POS.getZ() >> 4))
                    || !level.isPositionEntityTicking(DISPENSER_POS)) return;
            ran = true;
            run();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!ran) {
                if (forced && level != null) level.setChunkForced(DISPENSER_POS.getX() >> 4, DISPENSER_POS.getZ() >> 4, false);
                report("FAIL", "server stopped before fixture became entity-ticking");
            }
        });
    }

    private void run() {
        String error = "";
        try {
            originalBlock = level.getBlockState(DISPENSER_POS);
            require(originalBlock.isAir(), "dispenser fixture position is empty");
            require(level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class,
                    new net.minecraft.world.phys.AABB(7, 259, 7, 12, 262, 10)).isEmpty(), "fixture entity volume is empty");
            var state = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST);
            level.setBlock(DISPENSER_POS, state, 3);
            fixturePlaced = true;
            if (!(level.getBlockEntity(DISPENSER_POS) instanceof DispenserBlockEntity dispenser))
                throw new AssertionError("real dispenser block entity missing");

            control = new Villager(EntityTypes.VILLAGER, level);
            require(control.canPickUpLoot(), "new vanilla villager pickup baseline is true");
            control.setPos(40.5, 260, 8.5);
            level.addFreshEntity(control);

            engineer = new Villager(EntityTypes.VILLAGER, level);
            var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            engineer.saveWithoutId(saved);
            CompoundTag explicitFalse = saved.buildResult();
            explicitFalse.putBoolean("CanPickUpLoot", false);
            LostEngineer.prepareSummon(explicitFalse);
            engineer.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), explicitFalse));
            require(LostEngineer.isEngineer(engineer), "engineer marker loads from summon NBT");
            require(!engineer.canPickUpLoot(), "fixture explicitly disables pickup before entity load");
            engineer.setPos(40.5, 260, 12.5);
            level.addFreshEntity(engineer);
            require(engineer.canPickUpLoot(), "ENTITY_LOAD migrates engineer to vanilla dispenser pickup setting");

            runTarget(dispenser, control, false);
            runTarget(dispenser, engineer, true);
        } catch (Throwable failure) {
            error = failure.toString();
            failure.printStackTrace();
        } finally {
            try {
                if (fixturePlaced) clearDrops();
                if (control != null) control.discard();
                if (engineer != null) engineer.discard();
                if (fixturePlaced && originalBlock != null) {
                    if (level.getBlockEntity(DISPENSER_POS) instanceof DispenserBlockEntity dispenser) dispenser.clearContent();
                    level.setBlock(DISPENSER_POS, originalBlock, 3);
                    clearDrops();
                }
                if (forced) level.setChunkForced(DISPENSER_POS.getX() >> 4, DISPENSER_POS.getZ() >> 4, false);
            } catch (Throwable cleanupFailure) {
                if (error.isEmpty()) error = "cleanup: " + cleanupFailure;
                cleanupFailure.printStackTrace();
            }
        }
        report(error.isEmpty() ? "PASS" : "FAIL", error);
    }

    private void runTarget(DispenserBlockEntity dispenser, Villager target, boolean engineerTarget) {
        target.setPos(TARGET_POS.getX() + .5, TARGET_POS.getY(), TARGET_POS.getZ() + .5);
        Item[] items = {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS};
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        var source = new BlockSource(level, DISPENSER_POS, level.getBlockState(DISPENSER_POS), dispenser);
        for (int i = 0; i < items.length; i++) {
            Item item = items[i]; EquipmentSlot slot = slots[i];
            dispenser.setItem(0, new ItemStack(item));
            DispenserBlock.DISPENSER_REGISTRY.getOrDefault(item, net.minecraft.core.dispenser.EquipmentDispenseItemBehavior.INSTANCE).dispense(source, dispenser.getItem(0));
            require(target.getItemBySlot(slot).is(item), "native dispenser equips " + item + " on " + name(engineerTarget));
            require(dispenser.getItem(0).isEmpty(), "first equip consumes one " + item);
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            target.saveWithoutId(output);
            var restored = new Villager(EntityTypes.VILLAGER, level);
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
            require(restored.getItemBySlot(slot).is(item), "native " + slot + " equipment saves and reloads");
            restored.discard();

            dispenser.setItem(0, new ItemStack(item));
            DispenserBlock.DISPENSER_REGISTRY.getOrDefault(item, net.minecraft.core.dispenser.EquipmentDispenseItemBehavior.INSTANCE).dispense(source, dispenser.getItem(0));
            int dropped = level.getEntitiesOfClass(ItemEntity.class,
                    new net.minecraft.world.phys.AABB(8, 259, 7, 12, 262, 10)).stream()
                    .filter(entity -> entity.getItem().is(item)).mapToInt(entity -> entity.getItem().getCount()).sum();
            require(dispenser.getItem(0).isEmpty() && dropped == 1,
                    "repeat attempt preserves exactly one item (equipped=1,dropped=" + dropped + ")");
            clearDrops();
            checks.add(name(engineerTarget) + " " + slot + ": equip, save/load, retry without duplication");
        }
        target.setPos(engineerTarget ? 40.5 : 40.5, 260, engineerTarget ? 12.5 : 8.5);
    }

    private static String name(boolean engineer) { return engineer ? "engineer" : "villager"; }
    private void clearDrops() {
        if (level == null) return;
        for (var item : level.getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(7, 259, 7, 12, 262, 10))) item.discard();
    }
    private void require(boolean condition, String check) {
        if (!condition) throw new AssertionError(check);
        checks.add(check);
    }
    private void report(String status, String error) {
        try {
            Files.createDirectories(REPORT.toAbsolutePath().getParent());
            var json = new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status", status, "checks", checks, "error", error));
            Files.writeString(REPORT, json);
            System.out.println("LOST_ENGINEER_ARMOR_PROBE " + json);
        } catch (Exception failure) { throw new RuntimeException("cannot write " + REPORT, failure); }
    }
}
