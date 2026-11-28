package dev.govnoshevanie2;

import com.github.quiltservertools.ledger.actionutils.ActionSearchParams;
import com.github.quiltservertools.ledger.api.LedgerApiImpl;
import com.github.quiltservertools.ledger.actions.ActionType;
import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Dev-only Ledger rollback verification. Compile only into the disposable probe mod. */
public final class LedgerRollbackChecks {
    private static final BlockPos MINER_ORE = new BlockPos(-604, 100, 489);
    private static final BlockPos MINER_CORE = new BlockPos(-601, 101, 492);
    private static final BlockPos SUSPENSION_ORE = new BlockPos(-603, -64, 489);
    private static final BlockPos SUSPENSION_CLICK = SUSPENSION_ORE.above();
    private static final BlockPos BALL_ORE = new BlockPos(-602, 100, 489);
    private LedgerRollbackChecks() {}

    public static void run(MinecraftServer server, ServerLevel level, GameProfile actor,
                           Consumer<String> passed, Consumer<String> failed, Runnable finished) {
        Session session = new Session(server, level, actor, passed, failed, finished);
        session.start();
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final GameProfile actor;
        private final Consumer<String> passed;
        private final Consumer<String> failed;
        private final Runnable finished;
        private final List<Case> cases = new ArrayList<>(3);
        private MechanismMiner.State minerState;
        private int waitTicks;
        private int searchAttempts;
        private int caseIndex;
        private boolean waitingForMiner;
        private boolean rollbackInFlight;
        private boolean completed;
        private long nextSearchTick;

        private Session(MinecraftServer server, ServerLevel level, GameProfile actor,
                        Consumer<String> passed, Consumer<String> failed, Runnable finished) {
            this.server = server;
            this.level = level;
            this.actor = actor;
            this.passed = passed;
            this.failed = failed;
            this.finished = finished;
        }

        private void start() {
            try {
                for (BlockPos pos : List.of(MINER_ORE, MINER_CORE, SUSPENSION_ORE, SUSPENSION_CLICK, BALL_ORE)) {
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                        throw new IllegalStateException("rollback fixture chunk is not loaded: " + pos);
                    if (!level.getBlockState(pos).isAir())
                        throw new IllegalStateException("rollback fixture position is occupied: " + pos);
                }
                placeNaturalOre(MINER_ORE);
                level.setBlock(MINER_CORE, Content.MINER_CORE.defaultBlockState(), 3);
                cases.add(new Case("miner_core", MINER_ORE, Instant.now().minusSeconds(1)));
                minerState = MechanismMiner.State.owned(actor);
                waitingForMiner = true;
                ServerTickEvents.END_SERVER_TICK.register(this::tick);
            } catch (Throwable error) {
                failed.accept("Ledger rollback probe setup failed: " + error);
                complete();
            }
        }

        private void tick(MinecraftServer tickingServer) {
            if (tickingServer != server || completed) return;
            try {
                if (waitingForMiner) {
                    MechanismMiner.work(level, MINER_CORE, minerState, List.of());
                    if (level.getBlockState(MINER_ORE).isAir()) {
                        waitingForMiner = false;
                        beginRemainingMechanics();
                    } else if (++waitTicks > 100) {
                        waitingForMiner = false;
                        failed.accept("miner did not break its custom ore within 100 work ticks");
                        complete();
                    }
                    return;
                }
                if (rollbackInFlight) return;
                if (level.getGameTime() < nextSearchTick) return;
                if (caseIndex < cases.size()) {
                    rollbackInFlight = true;
                    rollback(cases.get(caseIndex++));
                    return;
                }
                complete();
            } catch (Throwable error) {
                failed.accept("Ledger rollback probe failed: " + error);
                complete();
            }
        }

        private void beginRemainingMechanics() {
            placeNaturalOre(SUSPENSION_ORE);
            FakePlayer player = FakePlayer.get(level, actor);
            player.getAbilities().instabuild = false;
            ItemStack suspension = new ItemStack(Content.DRILLING_SUSPENSION);
            player.setItemInHand(InteractionHand.MAIN_HAND, suspension);
            cases.add(new Case("drilling_suspension", SUSPENSION_ORE, Instant.now().minusSeconds(1)));
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(SUSPENSION_CLICK), Direction.UP,
                    SUSPENSION_CLICK, false);
            Content.DRILLING_SUSPENSION.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
            if (!level.getBlockState(SUSPENSION_ORE).isAir())
                throw new IllegalStateException("drilling suspension did not break its custom ore");

            placeNaturalOre(BALL_ORE);
            cases.add(new Case("obscene_ball", BALL_ORE, Instant.now().minusSeconds(1)));
            net.minecraft.world.entity.item.ItemEntity ball = new net.minecraft.world.entity.item.ItemEntity(level,
                    BALL_ORE.getX() + .5, BALL_ORE.getY() + .5, BALL_ORE.getZ() + .5,
                    new ItemStack(Content.OBSCENE_BALL));
            ball.setThrower(player);
            level.addFreshEntity(ball);
            ObsceneBallItem.handleImpact(ball, new Vec3(0, -1.2, 0), new Vec3(0, -1.2, 0));
            ball.discard();
            if (!level.getBlockState(BALL_ORE).isAir())
                throw new IllegalStateException("obscene ball impact did not break its custom ore");
        }

        private void placeNaturalOre(BlockPos pos) {
            level.setBlock(pos, Content.ORE.defaultBlockState(), 3);
            OreOrigins.markNatural(level, pos);
            if (!OreOrigins.isNatural(level, pos, level.getBlockState(pos)))
                throw new IllegalStateException("fixture custom ore was not marked natural: " + pos);
        }

        private void rollback(Case testCase) {
            ActionSearchParams params = new ActionSearchParams(
                    new BoundingBox(testCase.pos.getX()-1,testCase.pos.getY()-1,testCase.pos.getZ()-1,
                            testCase.pos.getX()+1,testCase.pos.getY()+1,testCase.pos.getZ()+1), null, testCase.after, false,
                    Set.of(com.github.quiltservertools.ledger.utility.Negatable.allow("block-break")), Set.of(), Set.of(), Set.of(), Set.of());
            LedgerApiImpl.INSTANCE.searchActions(params, 1).thenCompose(results -> {
                ActionType match = results.getActions().stream()
                        .filter(action -> action.getPos().equals(testCase.pos))
                        .findFirst().orElse(null);
                if (match == null) return CompletableFuture.completedFuture(null);
                return LedgerApiImpl.INSTANCE.rollbackActions(params).thenCompose(rolledBack -> {
                    if (rolledBack.stream().noneMatch(action -> action.getId() == match.getId()))
                        throw new IllegalStateException("Ledger did not roll back matching action " + match.getId());
                    // Ledger's database API selects/marks the actions; its command then applies them on the server.
                    var applied = new CompletableFuture<ActionType>();
                    server.execute(() -> {
                        try {
                            for (var action : rolledBack) if (!action.rollback(server))
                                throw new IllegalStateException("Ledger action rejected rollback " + action.getId());
                            applied.complete(match);
                        } catch(Throwable error) { applied.completeExceptionally(error); }
                    });
                    return applied;
                });
            }).whenComplete((action, error) -> server.execute(() -> {
                if (error != null) {
                    failed.accept("Ledger " + testCase.name + " search/rollback failed: " + error);
                } else if (action == null && ++searchAttempts <= 40) {
                    // Ledger batches its asynchronous database queue; do not exhaust retries before its flush.
                    nextSearchTick = level.getGameTime() + 20;
                    rollbackInFlight = false;
                    caseIndex--;
                    return;
                } else {
                    if (action == null) {
                        failed.accept("Ledger search found no " + testCase.name + " action after 40 retries");
                    } else {
                        searchAttempts = 0;
                        boolean restored = level.getBlockState(testCase.pos).is(Content.ORE);
                        boolean natural = OreOrigins.isNatural(level, testCase.pos, level.getBlockState(testCase.pos));
                        boolean attributed = action.getSourceProfile()!=null && actor.id().equals(action.getSourceProfile().id());
                        if (restored && natural && attributed) {
                            passed.accept("Ledger restored custom natural ore from " + testCase.name
                                    + " action " + action.getId() + " attributed to its player");
                        } else {
                            failed.accept("Ledger rollback for " + testCase.name + " action " + action.getId()
                                    + " restoredBlock=" + restored + " restoredNaturalProvenance=" + natural + " playerAttribution=" + attributed);
                        }
                    }
                }
                rollbackInFlight = false;
                if (caseIndex >= cases.size()) {
                    complete();
                }
            }));
        }

        private void complete() {
            if (completed) return;
            completed = true;
            finished.run();
        }
    }

    private record Case(String name, BlockPos pos, Instant after) {}
}
