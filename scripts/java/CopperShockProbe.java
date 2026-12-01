package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Two-process check of restored, exhausted miners and magnetite contact damage. */
public final class CopperShockProbe implements ModInitializer {
    private static final BlockPos HEART = new BlockPos(8, -63, 8);
    private static final BlockPos WIRE = HEART.east();
    private static final BlockPos SHOCK_CONTACT = new BlockPos(9, -63, 7);
    private static final BlockPos CORE = WIRE.east();
    private static final BlockPos MAGNET = HEART.south();
    private static final BlockPos ROD = CORE.east();
    private final List<String> checks = new ArrayList<>();
    private final List<Long> hits = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private ServerLevel level;
    private Cow actor;
    private int ticks, age;
    private long start;
    private float health, phaseHealth;
    private boolean prepared, restore, verified;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld(); restore = Files.exists(Path.of("shock-seeded.json"));
            if (!restore) level.setChunkForced(0, 0, true);
        });
        ServerTickEvents.START_LEVEL_TICK.register(world -> {
            if (world != level || !prepared || !restore || actor == null) return;
            long now = level.getGameTime();
            if (age < 55 && now % 10 == 1) CopperNetworks.get(level).pulse(MAGNET);
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (level == null) return;
        try {
            if (++ticks > 1200) throw new AssertionError("fixture timeout");
            if (level.getChunkSource().getChunkNow(0, 0) == null) return;
            var network = CopperNetworks.get(level);
            if (!prepared) {
                if (!restore) {
                    level.setBlock(HEART, Content.MECHANISM_HEART.defaultBlockState(), 3);
                    level.setBlock(WIRE, Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState(), 3);
                    level.setBlock(SHOCK_CONTACT, Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState(), 3);
                    level.setBlock(CORE, Content.MINER_CORE.defaultBlockState(), 3);
                    level.setBlock(MAGNET, Blocks.LODESTONE.defaultBlockState(), 3);
                }
                var component = network.members.get(WIRE.asLong());
                if (component == null || component.dirty || component.hearts != 1) return;
                if (restore) {
                    boolean sameRun = Boolean.getBoolean("gv2.test.sameRun");
                    require(network.installedTickets.contains(0L), sameRun ? "native network ticket active" : "native network ticket restored across restart");
                    require(level.getBlockState(WIRE).is(Blocks.CHISELED_COPPER.weathering().unaffected()), sameRun ? "ordinary chiseled copper active" : "ordinary chiseled copper restored");
                    require(level.getBlockState(CORE).is(Content.MINER_CORE), sameRun ? "bedrock miner active" : "exhausted miner restored");
                    actor = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
                    actor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
                    actor.setHealth(1000); actor.setNoAi(true);
                    actor.setPos(WIRE.getX() + .5, WIRE.getY() + 1, WIRE.getZ() + .5);
                    level.addFreshEntity(actor); health = actor.getHealth();
                }
                prepared = true; start = level.getGameTime();
            }
            age = (int)(level.getGameTime() - start);
            if (!restore) {
                if (age < 25) return;
                require(!MechanismMiner.work(level, CORE,
                        network.data.miners.computeIfAbsent(CORE.asLong(), p -> new MechanismMiner.State()), List.of()),
                        "bedrock-only miner performs no work");
                if (Boolean.getBoolean("gv2.test.sameRun")) {
                    restore = true; prepared = false; return;
                }
                Files.writeString(Path.of("shock-seeded.json"), "{}");
                finish(server, "READY"); return;
            }
            if (actor.getHealth() < health) {
                hits.add(level.getGameTime()); health = actor.getHealth();
            }
            if (age == 54) {
                require(hits.size() >= 4, "five-tick pulses between world-clock samples deal repeated contact damage");
                for (int i = 1; i < hits.size(); i++)
                    require(hits.get(i) - hits.get(i - 1) >= 10, "contact hits are at least ten ticks apart");
                require(CopperNetworks.voltage(level, WIRE) == 0 || CopperNetworks.voltage(level, WIRE) == 25,
                        "exhausted miner does not consume magnetite supply");
            }
            if (age == 58) {
                level.setBlock(WIRE, Blocks.CHISELED_COPPER.waxed().unaffected().defaultBlockState(), 3);
                var rod = Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState()
                        .setValue(BlockStateProperties.FACING, Direction.WEST);
                level.setBlock(ROD, rod, 3);
                level.setBlock(ROD, rod.setValue(BlockStateProperties.POWERED, true), 3);
                phaseHealth = actor.getHealth();
            }
            if (age == 80) {
                require(actor.getHealth() == phaseHealth, "waxed chiseled copper remains safe under sustained power");
                require(CopperNetworks.voltage(level, WIRE) == 1000, "idle bedrock miner leaves 1000 points available");
                level.setBlock(WIRE, Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState(), 3);
                phaseHealth = actor.getHealth();
            }
            if (age == 105) {
                require(actor.getHealth() < phaseHealth, "ordinary chiseled copper deals damage under sustained power");
                phaseHealth = actor.getHealth();
                double half = actor.getBbWidth() / 2.0;
                actor.setPos(SHOCK_CONTACT.getX() + 1 + half, SHOCK_CONTACT.getY() + .2,
                        SHOCK_CONTACT.getZ() - half);
            }
            if (age == 130) {
                require(actor.getHealth() == phaseHealth,
                        "powered copper edge-only contact causes no damage");
                double half = actor.getBbWidth() / 2.0;
                actor.setPos(SHOCK_CONTACT.getX() + .5, SHOCK_CONTACT.getY() + .2,
                        SHOCK_CONTACT.getZ() - half);
                phaseHealth = actor.getHealth();
            }
            if (age == 145) {
                require(actor.getHealth() < phaseHealth,
                        "powered copper side-face contact still deals damage");
                level.setBlock(CORE, Blocks.COPPER_GRATE.weathering().unaffected().defaultBlockState(), 3);
                phaseHealth = actor.getHealth();
            }
            if (age == 170) {
                require(CopperNetworks.voltage(level, WIRE) == 1 && CopperNetworks.signal(level, WIRE) == 15,
                        "grate-limited chiseled copper has one point despite full redstone signal");
                require(actor.getHealth() == phaseHealth, "one-point downstream copper does not shock");
                if (Boolean.getBoolean("gv2.test.dispenser")) {
                    DispenserPlacementProbe.verify(level, new BlockPos(2, 100, 2));
                    checks.add("dispenser placement, fallback, door halves, waterlogging, custom block and dropper");
                }
                verified = true;
            }
            if (verified && (!Boolean.getBoolean("gv2.test.dispenser") || Files.exists(Path.of("http-finished")))) {
                finish(server, failures.isEmpty() ? "PASS" : "FAIL");
            }
        } catch (Throwable error) {
            failures.add(error.toString()); finish(server, "FAIL");
        }
    }

    private void require(boolean condition, String message) {
        if (condition) checks.add(message); else failures.add(message);
    }
    private void finish(MinecraftServer server, String status) {
        if (actor != null) actor.discard();
        if (restore) {
            for (var p : List.of(HEART, WIRE, SHOCK_CONTACT, CORE, MAGNET, ROD)) level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            level.setChunkForced(0, 0, false);
            for (int i = 0; i < 16; i++) CopperNetworks.get(level).tick();
        }
        var report = new LinkedHashMap<String, Object>();
        report.put("status", status); report.put("checks", checks); report.put("hit_ticks", hits); report.put("failures", failures);
        try { Files.writeString(Path.of("shock-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        catch (Exception error) { throw new IllegalStateException(error); }
        System.out.println("GV2_COPPER_SHOCK " + status + " " + failures);
        level = null; server.halt(false);
    }
}
