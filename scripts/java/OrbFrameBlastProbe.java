package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.UUID;

/** Native blast controls for collectible balls and marked item frames; no player-facing commands. */
public final class OrbFrameBlastProbe implements ModInitializer {
    private static final BlockPos SITE = new BlockPos(1531, 240, 1531);
    private static final BlockPos FRAME = new BlockPos(1523, 248, 1525);
    private static final AABB AREA = new AABB(1519, 234, 1519, 1537, 254, 1537);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final List<Entity> owned = new ArrayList<>();
    private final HashSet<UUID> initialItems = new HashSet<>();
    private ServerLevel level;
    private ItemFrame frame, ordinary;
    private net.minecraft.world.level.ServerExplosion sampleBlast;
    private int age;
    private boolean forced, done, initialized;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> level = server.overworld());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null || ++age < 20) return;
            try {
                if (!initialized) { setup(); initialized = true; return; }
                if (age < 23) return;
                checkFrames();
                checkWater();
                checkOriginBias();
                checkHopperPocket();
                finish(null);
            } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("orb/frame blast probe stopped before completion"));
        });
    }

    private void setup() {
        long chunk = ChunkPos.pack(SITE.getX() >> 4, SITE.getZ() >> 4);
        forced = !level.getForceLoadedChunks().contains(chunk);
        if (forced) level.setChunkForced(SITE.getX() >> 4, SITE.getZ() >> 4, true);
        level.getChunk(SITE.getX() >> 4, SITE.getZ() >> 4);
        for (var item : level.getEntities((Entity)null, AREA, e -> e instanceof ItemEntity)) initialItems.add(item.getUUID());
        for (int x = 1520; x <= 1535; x++) for (int y = 237; y <= 250; y++) for (int z = 1520; z <= 1535; z++) {
            var pos = new BlockPos(x, y, z);
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new AssertionError("blast fixture requires empty private sky at " + pos);
            originals.put(pos, level.getBlockState(pos));
        }
        level.setBlock(FRAME, Blocks.OBSIDIAN.defaultBlockState(), 2);
        level.setBlock(FRAME.east(3), Blocks.OBSIDIAN.defaultBlockState(), 2);
        frame = new ItemFrame(level, FRAME.north(), Direction.NORTH);
        ordinary = new ItemFrame(level, FRAME.east(3).north(), Direction.NORTH);
        UnloadingFrames.mark(frame);
        frame.setItem(new ItemStack(Items.DIAMOND)); ordinary.setItem(new ItemStack(Items.DIAMOND));
        owned.add(frame); owned.add(ordinary);
        level.addFreshEntity(frame); level.addFreshEntity(ordinary);
    }

    private void checkFrames() {
        check(frame.survives() && ordinary.survives(), "both native frames have solid valid supports");
        sampleBlast=new net.minecraft.world.level.ServerExplosion(level,null,null,null,Vec3.atCenterOf(FRAME),3,false,net.minecraft.world.level.Explosion.BlockInteraction.DESTROY);
        check(frame.ignoreExplosion(sampleBlast) && !ordinary.ignoreExplosion(sampleBlast),
                "only the unloading frame opts out of all explosion interaction");
        var source = level.damageSources().explosion(null, null);
        check(!frame.hurtServer(level, source, 100) && frame.isAlive() && frame.getItem().is(Items.DIAMOND),
                "direct explosion damage neither kills the unloading frame nor removes its filter");
        var before = frame.position();
        level.explode(null, FRAME.getX() + 2, FRAME.getY() + .5, FRAME.getZ() - 2, 3, Level.ExplosionInteraction.TNT);
        check(frame.isAlive() && frame.getItem().is(Items.DIAMOND) && frame.position().equals(before)
                        && frame.getDeltaMovement().lengthSqr() == 0,
                "native explosion preserves unloading frame, filter and stationary position");
        check(!ordinary.isAlive(), "the same native explosion still destroys an ordinary item frame");
        for (int tick = 0; tick < 110 && frame.isAlive(); tick++) frame.tick();
        check(frame.isAlive(), "unloading frame survives delayed native attachment ticks after the blast");

        var saved = TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess());
        frame.saveWithoutId(saved);
        var restored = new ItemFrame(level, FRAME.north(), Direction.NORTH);
        restored.load(TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
        check(UnloadingFrames.isUnloading(restored) && restored.ignoreExplosion(sampleBlast),
                "native NBT roundtrip retains unloading variant and explosion immunity");
        restored.discard();
        frame.hurtServer(level, level.damageSources().generic(), 1);
        check(frame.isAlive() && frame.getItem().isEmpty(), "ordinary non-explosion hit can still remove the filter");
        frame.hurtServer(level, level.damageSources().generic(), 1);
        check(!frame.isAlive(), "ordinary non-explosion hit can still break the unloading frame");
    }

    private void checkWater() {
        // All water layouts are restored before the world advances a tick, so no fluid escapes the fixture.
        scenario("dry", false, false, false, false);
        scenario("submerged", true, false, false, true);
        scenario("water edge with center in air", true, true, false, true);
        scenario("waterlogged slab edge", false, true, true, true);
        scenario("above shallow flowing water", true, true, false, false);
    }

    private void scenario(String label, boolean water, boolean edge, boolean waterlogged, boolean protectedTerrain) {
        var changed = new ArrayList<BlockPos>();
        for (int x = SITE.getX() - 2; x <= SITE.getX() + 2; x++)
            for (int z = SITE.getZ() - 2; z <= SITE.getZ() + 2; z++) {
                var pos = new BlockPos(x, SITE.getY() - 1, z);
                changed.add(pos); level.setBlock(pos, Blocks.DIRT.defaultBlockState(), 2);
            }
        if (water) {
            var state = Blocks.WATER.defaultBlockState();
            if (label.equals("above shallow flowing water")) state = state.setValue(BlockStateProperties.LEVEL, 7);
            changed.add(SITE); level.setBlock(SITE, state, 2);
        } else if (waterlogged) {
            changed.add(SITE); level.setBlock(SITE,
                    Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), 2);
        }
        double x = SITE.getX() + (edge ? 1.09 : .5);
        double y = SITE.getY() + (label.equals("above shallow flowing water") ? .8 : waterlogged ? .65 : .1);
        var ball = new ItemEntity(level, x, y, SITE.getZ() + .5, new ItemStack(Content.OBSCENE_BALL));
        ball.setDeltaMovement(0, -.5, 0);
        try {
            ObsceneBallItem.handleImpact(ball, new Vec3(0, -.5, 0), new Vec3(0, -1, 0));
            long broken = changed.stream().filter(pos -> pos.getY() == SITE.getY() - 1)
                    .filter(pos -> !level.getBlockState(pos).is(Blocks.DIRT)).count();
            check(protectedTerrain ? broken == 0 : broken > 0,
                    label + (protectedTerrain ? " protects every dirt block" : " retains terrain destruction") + " (broken=" + broken + ")");
            check(ball.getDeltaMovement().y >= .35 && ball.isAlive(), label + " keeps the collectible ball bounce");
        } finally {
            ball.discard();
            for (var pos : changed) level.setBlock(pos, originals.get(pos), 2);
        }
    }

    private void check(boolean pass, String label) { (pass ? checks : failures).add(label); }

    private void checkHopperPocket() {
        var pos = SITE.below();
        for (boolean wet : new boolean[]{true, false}) {
            level.setBlock(pos, Blocks.HOPPER.defaultBlockState(), 2);
            level.setBlock(SITE, wet ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
            var ball = new ItemEntity(level, SITE.getX()+.5, SITE.getY()-.3125, SITE.getZ()+.5, new ItemStack(Content.OBSCENE_BALL));
            try {
                ObsceneBallItem.handleImpact(ball, new Vec3(0,-.4,0),new Vec3(0,-1,0),ball.position());
                check(level.getBlockState(pos).is(Blocks.HOPPER) == wet,
                        wet ? "dry hopper pocket below water retains water shielding after slow entry"
                                : "dry hopper without water above remains destructible by the ball");
            } finally {
                ball.discard();level.setBlock(pos,originals.get(pos),2);level.setBlock(SITE,originals.get(SITE),2);
            }
        }
    }

    private void checkOriginBias() {
        var ball = new ItemEntity(level, 1532, 240, 1532, new ItemStack(Content.OBSCENE_BALL));
        try {
            var incoming = new Vec3(1531.8, 240, 1531.8);
            var point = ObsceneBallItem.explosionCenter(ball, incoming);
            check(point.x < 1532 && point.z < 1532,
                    "corner collision moves the blast back into the incoming cell on both horizontal axes");
            var body = ball.position().add(0, ball.getBbHeight() * .5, 0);
            check(Math.abs(body.x-point.x) <= .150001 && Math.abs(body.y-point.y) <= .150001
                            && Math.abs(body.z-point.z) <= .150001,
                    "blast origin displacement is capped at 0.15 block per axis");
            check(point.equals(ObsceneBallItem.explosionCenter(ball, incoming)),
                    "blast origin is deterministic instead of randomly crossing grid boundaries");
            ball.setPos(-.01, 240, -.01);
            var negative = ObsceneBallItem.explosionCenter(ball, new Vec3(-.2, 240, -.2));
            check(negative.x < -.01 && negative.z < -.01,
                    "negative-coordinate incoming cells use floor coordinates for the origin bias");
            ball.setPos(1531.5, 240.95, 1531.5);
            var surface = ObsceneBallItem.explosionCenter(ball, ball.position());
            check(surface.y < 241,
                    "vertical boundary bias uses the incoming entity cell even when its center is above that cell");
        } finally { ball.discard(); }
    }

    private void finish(Throwable failure) {
        if (done) return; done = true;
        if (failure != null) failure.printStackTrace();
        if (level != null) {
            for (var entity : owned) entity.discard();
            for (var pos : originals.keySet()) if (!level.getBlockState(pos).equals(originals.get(pos)))
                level.setBlock(pos, originals.get(pos), 2);
            for (var entity : level.getEntities((Entity)null, AREA, e -> e instanceof ItemEntity))
                if (!initialItems.contains(entity.getUUID())) entity.discard();
            if (forced) level.setChunkForced(SITE.getX() >> 4, SITE.getZ() >> 4, false);
        }
        try {
            var report = new LinkedHashMap<String, Object>();
            report.put("status", failure == null && failures.isEmpty() ? "PASS" : "FAIL");
            report.put("checks", checks); report.put("failures", failures);
            if (failure != null) report.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        } catch (Exception problem) { throw new RuntimeException(problem); }
    }
}
