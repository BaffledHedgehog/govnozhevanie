package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.probe.mixin.SunAirProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native AIR interaction and Sun-light mob/sensor regressions. */
public final class AirSunProbe implements ModInitializer {
    private static final BlockPos CHEST = new BlockPos(10, 200, 10);
    private static final BlockPos SUN = new BlockPos(4, 80, 4);
    private static final BlockPos SUN_ROOF = SUN.above();
    private static final BlockPos TARGET = new BlockPos(4, 75, 4);
    private static final BlockPos LAMP = new BlockPos(90, 75, 4);
    private static final BlockPos LAMP_TARGET = new BlockPos(91, 75, 4);
    private static final BlockPos CAVE_SUN = new BlockPos(13, 80, 5);
    private static final BlockPos CAVE_TARGET = new BlockPos(13, 74, 5);
    private static final BlockPos MOON = new BlockPos(4, 75, 5);
    private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
    private final Set<Long> forced = new HashSet<>();
    private final List<String> checks = new ArrayList<>();
    private final List<net.minecraft.world.entity.Mob> mobs = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer player;
    private net.minecraft.world.entity.monster.zombie.Zombie exposed, lampLit, roofed;
    private long oldClockTime;
    private int oldViewDistance, oldSimulationDistance;
    private int ticks, stage;
    private boolean done, lampControlNeeded, viewDistanceChanged;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld(); oldClockTime = level.getOverworldClockTime();
            for (int cx : new int[]{0, 5}) {
                long key = net.minecraft.world.level.ChunkPos.pack(cx, 0);
                if (!level.getForceLoadedChunks().contains(key)) { forced.add(key); level.setChunkForced(cx, 0, true); }
                level.getChunk(cx, 0);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (level == null || done) return;
            try { tick(); } catch (Throwable failure) { finish(failure); }
        });
        ServerTickEvents.START_LEVEL_TICK.register(tickingLevel -> {
            // Renewal is the probe's normal completed lamp-payment hook;
            // State.power still performs the real powered-state/light tick.
            if (tickingLevel == level && lampControlNeeded) ElectricLamps.paid(tickingLevel, LAMP);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("AIR/Sun probe stopped before completion at stage " + stage));
        });
    }

    private void tick() throws Exception {
        if (++ticks > 500) {
            var state = level == null ? null : ElectricLamps.state(level);
            BlockPos exposedEye = exposed == null ? null
                    : BlockPos.containing(exposed.getX(), exposed.getEyeY(), exposed.getZ());
            String snapshot = state == null ? "state=unavailable" : "completedJobs=" + state.completedJobs
                    + ",sourceEpoch=" + state.sourceEpoch + ",dirty=" + state.dirty
                    + ",builderPresent=" + (state.builder != null)
                    + ",future=" + (state.future == null ? "null" : "done=" + state.future.isDone())
                    + ",lampSources=" + state.sources.size() + ",sunSources=" + state.sunPositions.size()
                    + ",moonSources=" + state.moonPositions.size() + ",loadedChunks=" + state.loaded.size()
                    + ",exposedEye=" + exposedEye + ",sunAtEye=" + (exposedEye != null && ElectricLamps.directSunlight(level, exposedEye))
                    + ",lampPowered=" + (level != null && level.getBlockState(LAMP).is(Content.ELECTRIC_LAMP)
                    && level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED))
                    + ",lampExtended=" + (level == null ? -1 : ElectricLamps.extended(level, LAMP_TARGET))
                    + ",lampRawBrightness=" + (level == null ? -1 : level.getLightEngine().getRawBrightness(LAMP_TARGET, 15))
                    + ",nativeLampBrightness=" + (level == null ? -1 : level.getLightEngine()
                    .getLayerListener(net.minecraft.world.level.LightLayer.BLOCK).getLightValue(LAMP_TARGET));
            throw new AssertionError("AIR/Sun timeout stage=" + stage + " " + snapshot);
        }
        if (ticks == 20) { setup(); return; }
        if (stage == 1) {
            BlockPos exposedEye = BlockPos.containing(exposed.getX(), exposed.getEyeY(), exposed.getZ());
            if (!ElectricLamps.directSunlight(level, exposedEye)) return;
            if (ElectricLamps.extended(level, LAMP_TARGET) <= 0
                    || level.getLightEngine().getRawBrightness(LAMP_TARGET, 15) <= 0) return;
            require(true, "Sun component reaches an undead eye below a roofed underground source");
            require(level.getLightEngine().getLayerListener(net.minecraft.world.level.LightLayer.SKY)
                            .getLightValue(exposedEye) < 15,
                    "exposure test has no native stored skylight; Sun overlay is not saved into native light");
            require(!level.isBrightOutside(), "Sun avoidance regression is running at native midnight");
            require(new net.minecraft.world.entity.ai.goal.RestrictSunGoal(exposed).canUse(),
                    "native RestrictSunGoal activates from Sun-component light at night underground");
            lampControlNeeded = false;
            require(!ElectricLamps.directSunlight(level, BlockPos.containing(lampLit.getX(), lampLit.getEyeY(), lampLit.getZ())),
                    "electric-lamp light is excluded from Sun exposure");
            require(ElectricLamps.extended(level, LAMP_TARGET) > 0,
                    "paid electric-lamp field contributes visible light at night");
            boolean lampBurn = false;
            for (int i = 0; i < 256 && !lampBurn; i++) lampBurn = sunBurn(lampLit);
            require(!lampBurn, "ordinary electric-lamp light does not activate undead Sun burning");
            require(!ElectricLamps.directSunlight(level, BlockPos.containing(roofed.getX(), roofed.getEyeY(), roofed.getZ())),
                    "a sealed opaque roof blocks the Sun component");
            boolean burned = false;
            for (int i = 0; i < 256 && !burned; i++) burned = sunBurn(exposed);
            require(burned, "native Mob.isSunBurnTick burns undead from Sun light at night underground");

            var helmetMob = new net.minecraft.world.entity.monster.zombie.Zombie(net.minecraft.world.entity.EntityTypes.ZOMBIE, level);
            helmetMob.setNoAi(true); helmetMob.setPos(4.5, 75, 4.5); level.addFreshEntity(helmetMob); mobs.add(helmetMob);
            var helmet = new ItemStack(Items.DIAMOND_HELMET);
            helmetMob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, helmet);
            for (int i = 0; i < 512; i++) burnUndead(helmetMob);
            require(!helmetMob.isOnFire() && helmet.getDamageValue() > 0,
                    "native helmet protection prevents ignition and retains its durability behavior");

            var wetMob = new net.minecraft.world.entity.monster.zombie.Zombie(net.minecraft.world.entity.EntityTypes.ZOMBIE, level);
            wetMob.setNoAi(true); wetMob.setPos(4.5, 75, 4.5); level.addFreshEntity(wetMob); mobs.add(wetMob);
            set(TARGET, Blocks.WATER.defaultBlockState()); set(TARGET.above(), Blocks.WATER.defaultBlockState());
            wetMob.baseTick();
            require(wetMob.isInWaterOrRain(), "wetness control is in native water contact");
            boolean wetBurn = false;
            for (int i = 0; i < 256 && !wetBurn; i++) wetBurn = sunBurn(wetMob);
            require(!wetBurn, "native water protection still suppresses Sun-block burning");
            wetMob.discard(); level.setBlock(TARGET, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(TARGET.above(), Blocks.AIR.defaultBlockState(), 3);

            set(MOON, Content.MOON_BLOCK.defaultBlockState());
            stage = 2; return;
        }
        if (stage == 2) {
            BlockPos exposedEye = BlockPos.containing(exposed.getX(), exposed.getEyeY(), exposed.getZ());
            if (ElectricLamps.directSunlight(level, exposedEye)) return;
            require(true, "Moon component cancels Sun exposure at the undead eye");
            boolean moonBurn = false;
            for (int i = 0; i < 256 && !moonBurn; i++) moonBurn = sunBurn(exposed);
            require(!moonBurn, "Moon cancellation prevents native Sun-block undead burning");
            set(MOON, Blocks.AIR.defaultBlockState());
            stage = 3; return;
        }
        if (stage == 3) {
            if (!ElectricLamps.directSunlight(level, BlockPos.containing(exposed.getX(), exposed.getEyeY(), exposed.getZ()))) return;
            require(!ElectricLamps.directSunlight(level, CAVE_TARGET), "Sun component cannot pass through the sealed cave roof");
            exposed.discard(); lampLit.discard(); roofed.discard();
            setTime("midnight");
            set(TARGET, Blocks.DAYLIGHT_DETECTOR.defaultBlockState());
            stage = 4; return;
        }
        if (stage == 4 && level.getGameTime() % 20 == 0) {
            int power = level.getBlockState(TARGET).getValue(BlockStateProperties.POWER);
            require(power > 0, "native daylight detector responds to Sun-component brightness at night");
            finish(null);
        }
    }

    private void setup() {
        var players = level.getServer().getPlayerList();
        oldViewDistance = players.getViewDistance(); oldSimulationDistance = players.getSimulationDistance();
        players.setViewDistance(2); players.setSimulationDistance(2);
        viewDistanceChanged = true;
        var profile = new GameProfile(UUID.randomUUID(), "GV2AirSunProbe");
        ProbeActors.create(level, profile).discard();
        player = new ServerPlayer(level.getServer(), level,
                profile, ClientInformation.createDefault());
        new ProbePackets(player); player.initInventoryMenu(); player.setGameMode(GameType.SURVIVAL);
        player.setPos(10.5, 200, 10.5);
        players.getPlayers().add(player); level.addNewPlayer(player);

        set(CHEST, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(CHEST);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        var chestIdentity = chest;
        var chestStack = chest.getItem(0);
        var waterPos = CHEST.above(); set(waterPos, Blocks.WATER.defaultBlockState());
        var air = new ItemStack(Content.AIR_BLOCK_ITEM, 4); useOn(air, CHEST, Direction.UP);
        require(level.getBlockState(waterPos).isAir() && air.getCount() == 3,
                "AIR clears adjacent water and consumes one item");
        require(level.getBlockEntity(CHEST) == chestIdentity && chest.getItem(0) == chestStack && chest.getItem(0).getCount() == 5,
                "clearing adjacent fluid preserves host block entity identity and contents");

        var lavaPos = CHEST.east(); set(lavaPos, Blocks.LAVA.defaultBlockState());
        useOn(air, CHEST, Direction.EAST);
        require(level.getBlockState(lavaPos).isAir() && air.getCount() == 2, "AIR clears adjacent lava and consumes one item");

        var clickedWater = CHEST.west(); set(clickedWater, Blocks.WATER.defaultBlockState());
        useOn(air, clickedWater, Direction.NORTH);
        require(level.getBlockState(clickedWater).isAir() && air.getCount() == 1,
                "AIR also clears clicked water directly");

        var waterlogged = new BlockPos(10, 200, 12); set(waterlogged,
                Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        useOn(air, waterlogged, Direction.UP);
        require(!level.getBlockState(waterlogged).getValue(BlockStateProperties.WATERLOGGED) && air.isEmpty()
                        && level.getBlockEntity(CHEST) == chestIdentity && chest.getItem(0).getCount() == 5,
                "AIR unwaterlogs a host block while preserving the neighboring chest and its inventory count");

        var emptyAir = new ItemStack(Content.AIR_BLOCK_ITEM, 2);
        useOn(emptyAir, CHEST, Direction.SOUTH);
        require(emptyAir.getCount() == 1 && level.getBlockState(CHEST).is(Blocks.CHEST)
                        && level.getBlockEntity(CHEST) == chestIdentity && chest.getItem(0).getCount() == 5,
                "empty-space AIR use consumes one item without destroying its clicked host");

        player.setPos(10.5, 210, 20.5); player.setXRot(0); player.setYRot(0);
        var openSpace = new ItemStack(Content.AIR_BLOCK_ITEM, 2); player.getInventory().setItem(0, openSpace);
        BlockPos airAim = BlockPos.containing(player.getEyePosition().add(player.getLookAngle()
                .scale(player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE))));
        InteractionResult openResult = Content.AIR_BLOCK_ITEM.use(level, player, InteractionHand.MAIN_HAND);
        require(openResult.consumesAction() && openSpace.getCount() == 1 && level.getBlockState(airAim).isAir(),
                "right-clicking open air consumes AIR without creating world state");

        set(waterPos, Blocks.WATER.defaultBlockState());
        player.setGameMode(GameType.SPECTATOR); var denied = new ItemStack(Content.AIR_BLOCK_ITEM, 2);
        InteractionResult deniedResult = useOn(denied, CHEST, Direction.UP);
        require(!deniedResult.consumesAction() && denied.getCount() == 2 && !level.getBlockState(waterPos).isAir(),
                "spectator placement permission prevents fluid removal and item consumption");
        // The rejected water is only a permission fixture. Remove it before
        // the Sun field starts so scheduled fluid flow cannot keep invalidating
        // the async terrain snapshot for the full Sun radius.
        set(waterPos, Blocks.AIR.defaultBlockState());
        player.setGameMode(GameType.CREATIVE); var creative = new ItemStack(Content.AIR_BLOCK_ITEM, 2);
        useOn(creative, CHEST, Direction.SOUTH);
        require(creative.getCount() == 2, "creative AIR use does not consume its stack");
        player.setGameMode(GameType.SURVIVAL);

        setTime("midnight");
        set(SUN, Content.SUN_BLOCK.defaultBlockState()); set(SUN_ROOF, Blocks.STONE.defaultBlockState());
        lampControlNeeded = true;
        set(LAMP, Content.ELECTRIC_LAMP.defaultBlockState());
        // A closed stone shell has no aperture; its center is below the Sun source.
        for (int y = 73; y <= 77; y++) for (int x = 11; x <= 15; x++) for (int z = 3; z <= 7; z++) {
            if (x == 11 || x == 15 || z == 3 || z == 7 || y == 73 || y == 77)
                set(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState());
        }
        // The reused probe world has a surface near Y=79. Clear only the
        // test shafts; the Sun source still sits under an opaque stone roof.
        for (int y = 75; y <= 79; y++) set(new BlockPos(4, y, 4), Blocks.AIR.defaultBlockState());
        for (int y = 75; y <= 77; y++) set(new BlockPos(91, y, 4), Blocks.AIR.defaultBlockState());
        for (int y = 74; y <= 76; y++) set(new BlockPos(13, y, 5), Blocks.AIR.defaultBlockState());
        set(CAVE_SUN, Content.SUN_BLOCK.defaultBlockState());

        exposed = zombieAt(TARGET); lampLit = zombieAt(LAMP_TARGET); roofed = zombieAt(CAVE_TARGET);
        stage = 1;
    }

    private net.minecraft.world.entity.monster.zombie.Zombie zombieAt(BlockPos pos) {
        var zombie = new net.minecraft.world.entity.monster.zombie.Zombie(net.minecraft.world.entity.EntityTypes.ZOMBIE, level);
        zombie.setNoAi(true); zombie.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5); level.addFreshEntity(zombie); mobs.add(zombie); return zombie;
    }
    private InteractionResult useOn(ItemStack stack, BlockPos clicked, Direction face) {
        player.getInventory().setItem(0, stack);
        return Content.AIR_BLOCK_ITEM.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(clicked), face, clicked, false)));
    }
    private static boolean sunBurn(net.minecraft.world.entity.Mob mob) {
        return ((SunAirProbeAccess) mob).gv2$callSunBurn();
    }
    private static void burnUndead(net.minecraft.world.entity.Mob mob) {
        ((SunAirProbeAccess) mob).gv2$burnUndead();
    }
    private void set(BlockPos pos, BlockState state) { original.putIfAbsent(pos, level.getBlockState(pos)); level.setBlock(pos, state, 3); }
    private void setTime(String time) { level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "time set " + time); }
    private void require(boolean valid, String text) {
        if (!valid) throw new AssertionError(text);
        if (!checks.contains(text)) checks.add(text);
    }
    private void finish(Throwable failure) {
        if (done) return; done = true;
        try {
            for (var entry : original.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            for (var mob : mobs) mob.discard();
            if (player != null) {
                level.getServer().getPlayerList().getPlayers().remove(player); player.discard();
            }
            if (viewDistanceChanged) {
                level.getServer().getPlayerList().setViewDistance(oldViewDistance);
                level.getServer().getPlayerList().setSimulationDistance(oldSimulationDistance);
            }
            for (long key : forced) level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(key), net.minecraft.world.level.ChunkPos.getZ(key), false);
            setTime(Long.toString(oldClockTime));
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                    "status", failure == null ? "PASS" : "FAIL", "checks", checks, "error", failure == null ? "" : failure.toString())));
            if (failure != null) failure.printStackTrace();
        } catch (Throwable error) { error.printStackTrace(); }
    }
}
