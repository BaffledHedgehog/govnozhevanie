package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Console-only native checks for the current item timeout, lore and wand changes. */
public final class LatestMechanicsProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerLevel level;
    private ItemEntity agingBall;
    private net.fabricmc.fabric.api.entity.FakePlayer actor;
    private net.minecraft.world.level.ChunkPos forcedChunk;
    private BlockPos testCenter;
    private BlockPos factory;
    private boolean forcedByProbe;
    private int ticks;
    private int ballCheckedAt = -1;
    private boolean finished;
    private Throwable deferredFailure;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (finished) return;
        if (deferredFailure != null) {
            if (ticks >= 40) finish(server, deferredFailure);
            else ticks++;
            return;
        }
        try {
            ticks++;
            if (ticks == 1) {
                level = server.overworld();
                checkItemLore();
                checkVoltmeters();
                checkEngineerBookUpgrade();
                prepareWorld(server);
                return;
            }
            if (ballCheckedAt < 0) {
                if (agingBall.getAge() == 5999 && ticks < 200) return;
                checkBallAfterNativeTick();
                ballCheckedAt = ticks;
                return;
            }
            if (ticks == ballCheckedAt + 2) {
                require(!agingBall.isRemoved()
                                && agingBall.getItem().is(Content.DRILLING_SUSPENSION)
                                && agingBall.getItem().getCount() == 4,
                        "suspension survives later native entity ticks");
                checkNoMobWandAim();
                return;
            }
            // Let the three real CrimsonCircle instances finish and close their Polymer displays.
            if (ticks >= ballCheckedAt + 40) {
                require(level.getBlockEntity(factory) instanceof SteelFurnaceBlockEntity furnace
                        && furnace.getItem(0).is(net.minecraft.world.item.Items.COAL)
                        && furnace.getItem(0).getCount() > 0, "native hopper feeds the GUI-free steel factory");
                finish(server, null);
            }
        } catch (Throwable error) {
            if (ticks >= 4) deferredFailure = error;
            else finish(server, error);
        }
    }

    private void checkItemLore() {
        var stack = new ItemStack(Content.BLOOD_WAND);
        var lore = stack.get(DataComponents.LORE);
        require(lore != null && !lore.lines().isEmpty(), "default item lore exists");
        TextColor aqua = TextColor.fromLegacyFormat(ChatFormatting.AQUA);
        for (var line : lore.lines()) {
            require(aqua.equals(line.getStyle().getColor()) && !line.getStyle().isItalic(),
                    "default lore is aqua and non-italic");
        }
    }

    private void checkVoltmeters() {
        require(Content.VOLTMETERS.size() == Voltmeters.WOODS.size(), "all voltmeter woods are registered");
        for (String wood : Voltmeters.WOODS) {
            ItemStack stack = new ItemStack(Content.VOLTMETERS.get(wood));
            Component name = stack.get(DataComponents.ITEM_NAME);
            require(name != null && name.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents,
                    "voltmeter item name is translatable: " + wood + " " + name);
            var lore = stack.get(DataComponents.LORE);
            require(lore != null && lore.lines().size() == 2,
                    "voltmeter has both current lore lines: " + wood);
            for (var line : lore.lines()) {
                require(TextColor.fromLegacyFormat(ChatFormatting.AQUA).equals(line.getStyle().getColor())
                                && !line.getStyle().isItalic(),
                        "voltmeter lore style: " + wood);
            }
        }
    }

    private void checkEngineerBookUpgrade() {
        ItemStack oldBook = new ItemStack(Content.ENGINEER_NOTES);
        var oldPage = Component.translatable("story.govnoshevanie2.engineer.before");
        var oldContent = new WrittenBookContent(Filterable.passThrough(""), "", 0,
                List.of(Filterable.passThrough(oldPage)), true);
        oldBook.set(DataComponents.WRITTEN_BOOK_CONTENT, oldContent);
        require(StoryBooks.refresh(oldBook, "engineer"), "existing engineer journal upgrades through the native refresh path");
        var upgraded = oldBook.get(DataComponents.WRITTEN_BOOK_CONTENT);
        var current = Content.ENGINEER_NOTES.getDefaultInstance().get(DataComponents.WRITTEN_BOOK_CONTENT);
        require(upgraded.equals(current) && upgraded.pages().size() == 3,
                "engineer journal receives the current three-page research content");
    }

    private void prepareWorld(MinecraftServer server) {
        BlockPos spawn = level.getLevelData().getRespawnData().pos();
        int chunkX = (spawn.getX() >> 4) + 4;
        int chunkZ = (spawn.getZ() >> 4) + 4;
        forcedChunk = new net.minecraft.world.level.ChunkPos(chunkX, chunkZ);
        // Only undo a force-load this fixture itself added.
        forcedByProbe = level.setChunkForced(chunkX, chunkZ, true);
        level.getChunk(chunkX, chunkZ);
        testCenter = new BlockPos(chunkX * 16 + 8, Math.min(200, level.getMaxY() - 12), chunkZ * 16 + 8);
        for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
            BlockPos pos = testCenter.offset(dx, 0, dz);
            originals.putIfAbsent(pos, level.getBlockState(pos));
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        }

        var profile = new GameProfile(UUID.nameUUIDFromBytes("GV2LatestMechanicsProbe".getBytes()), "GV2LatestProbe");
        actor = ProbeActors.create(level, profile);
        actor.setPos(testCenter.getX() + .5, testCenter.getY() + 5, testCenter.getZ() + .5);
        actor.setYRot(0);
        actor.setXRot(70);

        factory = testCenter.east(5).above();
        for (BlockPos pos : List.of(factory, factory.above())) originals.putIfAbsent(pos, level.getBlockState(pos));
        level.setBlock(factory, Content.STEEL_FURNACE.defaultBlockState(), 3);
        var oldMenu = actor.containerMenu;
        actor.gameMode.useItemOn(actor, level, ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(factory), net.minecraft.core.Direction.NORTH, factory, false));
        require(actor.containerMenu == oldMenu, "right-click steel factory opens no menu");
        level.setBlock(factory.above(), Blocks.HOPPER.defaultBlockState(), 3);
        ((net.minecraft.world.level.block.entity.HopperBlockEntity) level.getBlockEntity(factory.above()))
                .setItem(0, new ItemStack(net.minecraft.world.item.Items.COAL, 16));

        agingBall = new ItemEntity(level, testCenter.getX() + 5.5, testCenter.getY() + 8,
                testCenter.getZ() + .5, new ItemStack(Content.OBSCENE_BALL, 4));
        agingBall.makeFakeItem(); // Native fixture state: age 5999 and never pickup.
        require(agingBall.getAge() == 5999, "native ItemEntity age fixture starts at 5999");
        require(level.addFreshEntity(agingBall), "native age-test item entity joins the world");
    }

    private void checkBallAfterNativeTick() {
        require(!agingBall.isRemoved(), "timed-out ball was not discarded");
        require(agingBall.getItem().is(Content.DRILLING_SUSPENSION)
                        && agingBall.getItem().getCount() == 4,
                "ball becomes suspension in-place and preserves its stack count: " + agingBall.getItem() + " age=" + agingBall.getAge());
        require(agingBall.getAge() == Short.MIN_VALUE,
                "suspension uses the native unlimited-lifetime sentinel");
        require(agingBall.fireImmune(), "suspension item entity is fire immune");
        require(!agingBall.hurtServer(level, level.damageSources().generic(), 10),
                "suspension item entity rejects native server damage");
        require(!agingBall.hurtClient(level.damageSources().generic()),
                "suspension item entity rejects native client damage");
        require(agingBall.ignoreExplosion(null), "suspension item entity ignores explosions");
    }

    private void checkNoMobWandAim() {
        Vec3 aim = LoadedRay.aim(actor);
        require(level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,
                        new AABB(aim, aim).inflate(5), mob -> mob.isAlive()).isEmpty(),
                "wand fixture aim point has no nearby mobs");
        require(AttackSurface.find(level, aim) != null, "wand fixture aim resolves to real loaded ground");
        ItemStack wand = new ItemStack(Content.BLOOD_WAND);
        actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, wand);
        ((BloodWandItem) Content.BLOOD_WAND).onUseTick(level, actor, wand,
                ((BloodWandItem) Content.BLOOD_WAND).getUseDuration(wand, actor) - 20);
        require(wand.getDamageValue() == 3,
                "empty mob query still creates all three ground-aim circles");
    }

    private void require(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
        checks.add(name);
    }

    private void finish(MinecraftServer server, Throwable error) {
        if (finished) return;
        finished = true;
        if (actor != null) actor.getInventory().clearContent();
        if (actor != null) actor.discard();
        if (agingBall != null && !agingBall.isRemoved()) agingBall.discard();
        if (level != null) for (var entry : originals.entrySet())
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (level != null && forcedChunk != null && forcedByProbe)
            level.setChunkForced(forcedChunk.x(), forcedChunk.z(), false);
        if (error == null) {
            System.out.println("GV2_LATEST_MECHANICS_PROBE PASS " + checks.size());
        } else {
            error.printStackTrace();
            System.out.println("GV2_LATEST_MECHANICS_PROBE FAIL checks=" + checks.size() + " error=" + error);
        }
        try {
            var report = new com.google.gson.JsonObject();
            report.addProperty("status", error == null ? "PASS" : "FAIL");
            report.addProperty("checks", checks.size());
            if (error != null) report.addProperty("error", error.toString());
            java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("gv2.latestResult")), report.toString());
        } catch (Exception outputFailure) { throw new RuntimeException(outputFailure); }
        server.halt(false);
    }
}
