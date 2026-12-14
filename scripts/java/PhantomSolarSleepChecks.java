package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Native bed use, spawn updates and the solar-to-real-night boundary. */
final class PhantomSolarSleepChecks {
    static List<String> run(ServerLevel level) {
        var checks = new ArrayList<String>();
        var clock = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK)
                .getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
        long oldTime = level.getDefaultClockTime(), day = Math.floorDiv(oldTime, 24000) * 24000;
        boolean oldRain = level.isRaining(), oldThunder = level.isThundering();
        var weather = level.getWeatherData();
        float oldRainLevel = level.getRainLevel(1), oldThunderLevel = level.getThunderLevel(1);
        int oldRainTime = weather.getRainTime(), oldThunderTime = weather.getThunderTime(), oldClearTime = weather.getClearWeatherTime();
        var rules = level.getGameRules();
        boolean oldAdvance = rules.get(net.minecraft.world.level.gamerules.GameRules.ADVANCE_TIME);
        int oldSleepPercent = rules.get(net.minecraft.world.level.gamerules.GameRules.PLAYERS_SLEEPING_PERCENTAGE);
        var original = new LinkedHashMap<BlockPos, BlockState>();
        var actor = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "GV2SolarSleep"), ClientInformation.createDefault());
        var packets = new ProbePackets(actor);
        var foot = new BlockPos(8, 270, 8); var head = foot.south();
        var bed = (BedBlock) net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                net.minecraft.resources.Identifier.withDefaultNamespace("red_bed"));
        try {
            for (var pos : List.of(foot.below(), head.below(), foot, head, foot.above(), head.above(), foot.above(2), head.above(2))) {
                original.put(pos, level.getBlockState(pos));
                level.setBlock(pos, pos.getY() == foot.getY()-1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
            }
            level.setBlock(foot, bed.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.FOOT), 2);
            level.setBlock(head, bed.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.HEAD), 2);
            actor.initInventoryMenu(); actor.setPos(8.5, 270, 7.5);
            for (var mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) for (boolean thunder : new boolean[]{false, true}) {
                actor.setGameMode(mode);
                weather.setRaining(thunder); weather.setThundering(thunder);
                level.setRainLevel(thunder ? 1 : 0); level.setThunderLevel(thunder ? 1 : 0);
                time(level, clock, day+6000);
                require(PhantomMining.solarNight(level), "Sun remains broken during artificial-night sleep checks", checks);
                actor.setRespawnPosition(null, false); packets.sent.clear();
                use(level, actor, foot);
                require(!actor.isSleeping(), "Artificial night cannot start sleep in "+mode+" thunder="+thunder, checks);
                require(actor.getRespawnConfig()!=null && actor.getRespawnConfig().respawnData().pos().equals(head)
                        && actor.getRespawnConfig().respawnData().dimension().equals(level.dimension()),
                        "Denied solar-night sleep still saves the native bed spawn", checks);
                require(packets.sent.stream().anyMatch(p -> p instanceof ClientboundSystemChatPacket chat
                        && chat.content().equals(Component.translatable("message.govnoshevanie2.not_tired"))),
                        "Native bed use sends the translated not-tired message", checks);
                require(level.getDefaultClockTime()==day+6000, "Denied sleep never advances the real clock", checks);
            }
            actor.setGameMode(GameType.SURVIVAL);
            rules.set(net.minecraft.world.level.gamerules.GameRules.ADVANCE_TIME, true, level.getServer());
            rules.set(net.minecraft.world.level.gamerules.GameRules.PLAYERS_SLEEPING_PERCENTAGE, 100, level.getServer());
            level.addNewPlayer(actor);
            require(actor.startSleeping(head), "Native sleeper can be prepared before the Sun breaks", checks);
            ((dev.govnoshevanie2.probe.mixin.SolarSleepProbeAccess)actor).gv2$deepSleepTicks(110);
            level.updateSleepingPlayerList();
            require(actor.isSleepingLongEnough(), "Existing sleeper satisfies native deep-sleep duration", checks);
            long before = level.getDefaultClockTime();
            level.tick(() -> true);
            require(level.getDefaultClockTime()-before < 20 && PhantomMining.solarNight(level),
                    "An already-deep sleeper cannot advance an artificial night through native world ticking", checks);
            require(actor.isSleeping(), "Artificial-night tick does not execute native overnight wakeup", checks);
            actor.stopSleepInBed(true, false);
            actor.setGameMode(GameType.SURVIVAL); weather.setRaining(false); weather.setThundering(false);
            level.setRainLevel(0); level.setThunderLevel(0);
            time(level, clock, day+11999); use(level, actor, foot);
            require(!actor.isSleeping(), "Last artificial-night tick still blocks sleep", checks);
            time(level, clock, day+12000); use(level, actor, foot);
            require(!PhantomMining.solarNight(level), "Artificial night ends at the ordinary-night boundary", checks);
            require(actor.isSleeping(), "Ordinary night allows native bed sleep while the Sun is still hidden; nativeDark="
                    +level.isDarkOutside()+", skyDarken="+level.getSkyDarken(), checks);
            actor.stopSleepInBed(true, false);
        } finally {
            if (actor.isSleeping()) actor.stopSleepInBed(true, false);
            actor.discard();
            var entries = new ArrayList<>(original.entrySet());
            for (int i=entries.size()-1;i>=0;i--) level.setBlock(entries.get(i).getKey(), entries.get(i).getValue(), 2);
            weather.setClearWeatherTime(oldClearTime); weather.setRainTime(oldRainTime); weather.setThunderTime(oldThunderTime);
            weather.setRaining(oldRain); weather.setThundering(oldThunder);
            level.setRainLevel(oldRainLevel); level.setThunderLevel(oldThunderLevel);
            rules.set(net.minecraft.world.level.gamerules.GameRules.ADVANCE_TIME, oldAdvance, level.getServer());
            rules.set(net.minecraft.world.level.gamerules.GameRules.PLAYERS_SLEEPING_PERCENTAGE, oldSleepPercent, level.getServer());
            time(level, clock, oldTime);
        }
        return checks;
    }
    private static void use(ServerLevel level, ServerPlayer player, BlockPos foot) {
        level.getBlockState(foot).useWithoutItem(level, player,
                new BlockHitResult(Vec3.atCenterOf(foot), Direction.UP, foot, false));
    }
    private static void time(ServerLevel level, net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock, long time) {
        level.clockManager().setTotalTicks(clock, time);
        level.environmentAttributes().invalidateTickCache(); level.updateSkyBrightness();
    }
    private static void require(boolean valid, String message, List<String> checks) {
        if (!valid) throw new AssertionError(message);
        checks.add(message);
    }
}
