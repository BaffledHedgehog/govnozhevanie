package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.sensorprobe.mixin.NetherRoofSensorProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.util.ProblemReporter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native roof-shaft generation, player traversal, and powered sensor regression. */
public final class NetherRoofSensorProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final IdentityHashMap<ServerLevel, Map<BlockPos, BlockState>> oldBlocks = new IdentityHashMap<>();
    private final IdentityHashMap<ServerLevel, List<Long>> forcedChunks = new IdentityHashMap<>();
    private MinecraftServer server;
    private ServerLevel nether, overworld;
    private LevelChunk roofChunk;
    private BlockPos hole, netherHeart, netherSensor, overHeart, overSensor;
    private CopperNetworks.Component netherCircuit, overCircuit;
    private CopperData.Pulse netherPulse, overPulse;
    private ServerPlayer climber, walker, otherColumn, teleporter, restored;
    private int ticks, stage;
    private boolean done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            try { setup(); } catch (Throwable failure) { finish(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (done || server == null) return;
            try { tick(); } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!done) finish(new AssertionError("Nether roof sensor probe stopped before completion"));
        });
    }

    private void setup() {
        nether = server.getLevel(Level.NETHER);
        overworld = server.overworld();
        if (nether == null) throw new AssertionError("Nether level is unavailable");

        // A fresh bounded 4096-block cell exercises the native CHUNK_GENERATE path.
        long cellX = 24 + Math.floorMod(System.nanoTime(), 64);
        long cellZ = -37;
        hole = NetherRoofHoles.candidate(nether, cellX, cellZ);
        var footprints = LostEngineerHouse.roofFootprints(nether, Math.toIntExact(cellX * 4096),
                Math.toIntExact(cellZ * 4096), Math.toIntExact((cellX + 1) * 4096 - 1),
                Math.toIntExact((cellZ + 1) * 4096 - 1));
        require(footprints.stream().noneMatch(f -> f.contains(hole.getX(), hole.getZ())),
                "deterministic shaft candidate avoids current and legacy engineer-house footprints");
        if (nether.getChunkSource().getChunkNow(hole.getX() >> 4, hole.getZ() >> 4) != null)
            throw new AssertionError("fresh generation fixture chunk was unexpectedly loaded already");
        roofChunk = nether.getChunk(hole.getX() >> 4, hole.getZ() >> 4);
        require(NetherRoofHoles.isHole(nether, hole.getX(), hole.getZ()),
                "native Nether chunk generation applies the five-block shaft");

        // Model a pre-feature chunk whose attachment has not yet been stamped.
        for (int y = 123; y <= 127; y++) roofChunk.setBlockState(new BlockPos(hole.getX(), y, hole.getZ()),
                Blocks.BEDROCK.defaultBlockState(), 3);
        ((AttachmentTarget) roofChunk).removeAttached(NetherRoofSensorProbeAccess.gv2$getProcessed());
        ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(nether, roofChunk, false);
        require(NetherRoofHoles.isHole(nether, hole.getX(), hole.getZ()),
                "native old-chunk load clears all five pre-existing bedrock layers once");
        BlockPos filled = new BlockPos(hole.getX(), 125, hole.getZ());
        roofChunk.setBlockState(filled, Blocks.NETHERRACK.defaultBlockState(), 3);
        ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(nether, roofChunk, false);
        require(!NetherRoofHoles.isHole(nether, hole.getX(), hole.getZ())
                        && roofChunk.getBlockState(filled).is(Blocks.NETHERRACK),
                "a player-filled shaft stays blocked after later chunk-load callbacks");
        roofChunk.setBlockState(filled, Blocks.AIR.defaultBlockState(), 3);
        roofChunk.markUnsaved();
        require(NetherRoofHoles.isHole(nether, hole.getX(), hole.getZ()),
                "restored fixture hole has five live air blocks");

        // Candidate lookup must stay metadata-only even for an ungenerated remote cell.
        long remoteX = 2000, remoteZ = -2000;
        BlockPos remoteCandidate = NetherRoofHoles.candidate(nether, remoteX, remoteZ);
        boolean remoteWasLoaded = nether.getChunkSource().getChunkNow(remoteCandidate.getX() >> 4,
                remoteCandidate.getZ() >> 4) != null;
        BlockPos nearest = NetherRoofHoles.nearest(nether, new BlockPos(remoteCandidate.getX(), 120,
                remoteCandidate.getZ())).orElseThrow(() -> new AssertionError("no in-border roof candidate"));
        require(!remoteWasLoaded && nearest.getX() == remoteCandidate.getX() && nearest.getZ() == remoteCandidate.getZ()
                        && remoteWasLoaded == (nether.getChunkSource().getChunkNow(nearest.getX() >> 4,
                        nearest.getZ() >> 4) != null),
                "nearest roof-target lookup returns the local candidate without loading its chunk");

        // Legitimate access comes from a sampled climb through the actual generated column.
        climber = ProbeActors.create(nether, new GameProfile(UUID.randomUUID(), "GV2RoofClimb"));
        server.getPlayerList().getPlayers().add(climber);
        climber.setPos(hole.getX() + .5, 127.5, hole.getZ() + .5);
        NetherRoofSafety.check(climber);
        climber.setPos(hole.getX() + .5, 128.1, hole.getZ() + .5);
        NetherRoofSafety.check(climber);
        require(climber.getY() >= 128 && NetherRoofAccess.allow(climber),
                "a live 127-to-128 movement through the generated shaft earns roof access");

        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, nether.registryAccess());
        climber.saveWithoutId(saved);
        restored = ProbeActors.create(nether, new GameProfile(UUID.randomUUID(), "GV2RoofSaved"));
        restored.setPos(hole.getX() + .5, 128.1, hole.getZ() + .5);
        restored.load(TagValueInput.create(ProblemReporter.DISCARDING, nether.registryAccess(), saved.buildResult()));
        require(NetherRoofAccess.allow(restored), "legitimate roof access survives native player NBT serialization");
        restored.setPos(hole.getX() + .5, 126.5, hole.getZ() + .5);
        require(!NetherRoofAccess.allow(restored), "descending below the Nether roof clears the earned trip");

        walker = ProbeActors.create(nether, new GameProfile(UUID.randomUUID(), "GV2RoofWalk"));
        walker.setPos(hole.getX() + .5, 128.2, hole.getZ() + .5);
        require(!NetherRoofAccess.allow(walker), "standing on the roof does not grant access");
        walker.setPos(hole.getX() + .5, 129.0, hole.getZ() + .5);
        require(!NetherRoofAccess.allow(walker), "walking on the roof does not grant access");

        otherColumn = ProbeActors.create(nether, new GameProfile(UUID.randomUUID(), "GV2RoofSide"));
        otherColumn.setPos(hole.getX() + 1.5, 127.5, hole.getZ() + .5);
        require(!NetherRoofAccess.allow(otherColumn), "adjacent solid column cannot start a roof trip");
        otherColumn.setPos(hole.getX() + 1.5, 128.1, hole.getZ() + .5);
        require(!NetherRoofAccess.allow(otherColumn), "climbing a neighboring column does not grant roof access");

        teleporter = ProbeActors.create(nether, new GameProfile(UUID.randomUUID(), "GV2RoofTP"));
        teleporter.setPos(hole.getX() + .5, 126.5, hole.getZ() + .5);
        require(!NetherRoofAccess.allow(teleporter), "large-teleport fixture begins without roof access");
        NetherRoofAccess.teleported(teleporter);
        teleporter.setPos(hole.getX() + .5, 140.5, hole.getZ() + .5);
        require(!NetherRoofAccess.allow(teleporter), "large teleport through a hole cannot earn roof access");

        restored.setPos(hole.getX()+.5,124.5,hole.getZ()+.5);
        NetherRoofAccess.allow(restored);
        restored.setPos(hole.getX()+.5,134.5,hole.getZ()+.5);
        require(NetherRoofAccess.allow(restored),"fast continuous flight through the shaft also earns access");

        netherHeart = new BlockPos(hole.getX(), 120, hole.getZ());
        netherSensor = netherHeart.east();
        overHeart = new BlockPos(8, 120, 8);
        overSensor = overHeart.east();
        force(overworld, 0, 0);
        overworld.getChunk(0, 0);
        set(nether, netherHeart, Content.MECHANISM_HEART.defaultBlockState());
        set(nether, netherSensor, Content.DIMENSIONAL_VULNERABILITY_SENSOR.defaultBlockState());
        set(overworld, overHeart, Content.MECHANISM_HEART.defaultBlockState());
        set(overworld, overSensor, Content.DIMENSIONAL_VULNERABILITY_SENSOR.defaultBlockState());
        require(CopperContacts.isInsulated(nether.getBlockState(netherSensor))
                        && !CopperContacts.isRedstoneSource(nether.getBlockState(netherSensor))
                        && CopperNetworks.signal(nether, netherSensor) == -1
                        && !nether.getBlockState(netherSensor).hasBlockEntity()
                        && !nether.getBlockState(netherSensor).isRandomlyTicking(),
                "sensor is insulated, has no redstone output, block entity, or random tick");

        var key = ResourceKey.<net.minecraft.world.item.crafting.Recipe<?>>create(Registries.RECIPE,
                Govnoshevanie2.id("dimensional_vulnerability_sensor"));
        var recipe = (CraftingRecipe) nether.recipeAccess().byKey(key).orElseThrow().value();
        var input = CraftingInput.of(3, 3, List.of(
                new ItemStack(Items.DAYLIGHT_DETECTOR), new ItemStack(Items.DAYLIGHT_DETECTOR), new ItemStack(Items.DAYLIGHT_DETECTOR),
                new ItemStack(Content.SMART_MECHANISMS_ITEM), new ItemStack(Content.INSTANT_MAINFRAME), new ItemStack(Content.SMART_MECHANISMS_ITEM),
                new ItemStack(Content.SMART_MECHANISMS_ITEM), new ItemStack(Content.SMART_MECHANISMS_ITEM), new ItemStack(Content.SMART_MECHANISMS_ITEM)));
        require(recipe.matches(input, nether)
                        && recipe.assemble(input).is(Content.DIMENSIONAL_VULNERABILITY_SENSOR_ITEM)
                        && recipe.assemble(input).getCount() == 1,
                "native crafting recipe assembles one vulnerability sensor from the documented pattern");
        require(StoryRecipeMigration.isBookGated(key)
                        && !StoryRecipeMigration.mayCraft(climber, nether.recipeAccess().byKey(key).orElseThrow()),
                "sensor crafting requires its purchased recipe book");
        var engineer = new net.minecraft.world.entity.npc.villager.Villager(
                net.minecraft.world.entity.EntityTypes.VILLAGER, nether);
        var engineerData = new net.minecraft.nbt.CompoundTag();
        LostEngineer.prepareSummon(engineerData);
        engineer.load(TagValueInput.create(ProblemReporter.DISCARDING, nether.registryAccess(), engineerData));
        for (int tier = 1; tier <= 5; tier++) {
            engineer.setVillagerData(engineer.getVillagerData().withLevel(tier).withProfession(
                    nether.registryAccess(), net.minecraft.world.entity.npc.villager.VillagerProfession.TOOLSMITH));
            LostEngineer.reconcileOffers(engineer, nether);
            var books = engineer.getOffers().stream().filter(offer -> offer.getResult().getOrDefault(
                    net.minecraft.core.component.DataComponents.RECIPES, List.of()).contains(key)).toList();
            require(books.size() == (tier == 5 ? 1 : 0), "sensor recipe is guaranteed exclusively at engineer tier five; tier=" + tier);
        }
        var offer = engineer.getOffers().stream().filter(trade -> trade.getResult().getOrDefault(
                net.minecraft.core.component.DataComponents.RECIPES, List.of()).contains(key)).findFirst().orElseThrow();
        require(offer.getItemCostA().count() >= 1 && offer.getItemCostA().count() <= 2 && offer.getMaxUses() == 12,
                "master sensor recipe retains prepared-food pricing and native daily stock");
        offer.increaseUses();
        var paidFood = offer.getItemCostA();
        LostEngineer.reconcileOffers(engineer, nether);
        var refreshed = engineer.getOffers().stream().filter(trade -> trade.getResult().getOrDefault(
                net.minecraft.core.component.DataComponents.RECIPES, List.of()).contains(key)).findFirst().orElseThrow();
        require(refreshed.getUses() == 1 && refreshed.getItemCostA().equals(paidFood),
                "existing master engineers gain the recipe without resetting stock or rerolling its food price");
        climber.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, refreshed.getResult().copy());
        climber.getMainHandItem().use(nether, climber, net.minecraft.world.InteractionHand.MAIN_HAND);
        require(StoryRecipeMigration.mayCraft(climber, nether.recipeAccess().byKey(key).orElseThrow()),
                "native knowledge-book use teaches the sensor recipe");
        stage = 1;
    }

    private void tick() {
        if (++ticks > 1200) throw new AssertionError("network probe timed out at stage " + stage);
        if (stage == 1) {
            var network = CopperNetworks.get(nether);
            netherCircuit = network == null ? null : network.members.get(netherSensor.asLong());
            var otherNetwork = CopperNetworks.get(overworld);
            overCircuit = otherNetwork == null ? null : otherNetwork.members.get(overSensor.asLong());
            if (!ready(netherCircuit, netherSensor) || !ready(overCircuit, overSensor)) return;
            require(netherCircuit.hearts > 0 && netherCircuit.nodes.contains(netherHeart.asLong()),
                    "Nether sensor is attached to a live native copper-heart circuit");
            require(overCircuit.hearts > 0 && overCircuit.nodes.contains(overHeart.asLong()),
                    "Overworld control sensor is attached to a live native copper-heart circuit");
            feed(nether, netherCircuit, netherHeart, 1487);
            stage = 2;
            return;
        }
        if (stage == 2) {
            if (netherCircuit.voltage != 1487 || DimensionalVulnerabilitySensors.active(nether, netherSensor)) return;
            require(!DimensionalVulnerabilitySensors.active(nether, netherSensor),
                    "1,487 energy cannot reserve a sensor tick and starts no beam");
            feed(nether, netherCircuit, netherHeart, 1488);
            stage = 3;
            return;
        }
        if (stage == 3) {
            if (!DimensionalVulnerabilitySensors.active(nether, netherSensor)) return;
            require(netherCircuit.voltage == 0,
                    "a successful Nether sensor tick reserves and debits exactly 1,488 energy");
            require(NetherRoofHoles.nearest(nether, netherSensor).isPresent(),
                    "paid sensor resolves the nearest natural roof target");
            feed(overworld, overCircuit, overHeart, 1488);
            stage = 4;
            return;
        }
        if (stage == 4) {
            if (overCircuit.voltage != 1488) return;
            require(!DimensionalVulnerabilitySensors.active(overworld, overSensor)
                            && overCircuit.voltage == 1488,
                    "non-Nether sensor stays idle without consuming circuit energy");
            finish(null);
        }
    }

    private boolean ready(CopperNetworks.Component component, BlockPos sensor) {
        return component != null && !component.dirty && component.hearts > 0
                && component.nodes.contains(sensor.asLong()) && component.endpoints.containsKey(sensor.asLong());
    }

    private void feed(ServerLevel level, CopperNetworks.Component component, BlockPos anchor, int power) {
        CopperNetworks.Network network = CopperNetworks.get(level);
        CopperData.Pulse old = level == nether ? netherPulse : overPulse;
        if (old != null) { network.data.pulses.remove(old); component.pulses.remove(old); }
        CopperData.Pulse pulse = new CopperData.Pulse(anchor.asLong(), level.getGameTime() + 100, power);
        network.data.pulses.add(pulse); component.pulses.add(pulse); network.active.add(component); network.data.setDirty();
        if (level == nether) netherPulse = pulse; else overPulse = pulse;
    }

    private void force(ServerLevel level, int x, int z) {
        long packed = ChunkPos.pack(x, z);
        if (!level.getForceLoadedChunks().contains(packed)) {
            level.setChunkForced(x, z, true);
            forcedChunks.computeIfAbsent(level, key -> new ArrayList<>()).add(packed);
        }
    }

    private void set(ServerLevel level, BlockPos pos, BlockState state) {
        oldBlocks.computeIfAbsent(level, key -> new LinkedHashMap<>()).putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void require(boolean valid, String text) {
        if (!valid) throw new AssertionError(text);
        checks.add(text);
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (failure != null) failure.printStackTrace();
        if (netherPulse != null && CopperNetworks.get(nether) != null) {
            var network = CopperNetworks.get(nether);
            network.data.pulses.remove(netherPulse);
            if (netherCircuit != null) netherCircuit.pulses.remove(netherPulse);
            network.data.setDirty();
        }
        if (overPulse != null && CopperNetworks.get(overworld) != null) {
            var network = CopperNetworks.get(overworld);
            network.data.pulses.remove(overPulse);
            if (overCircuit != null) overCircuit.pulses.remove(overPulse);
            network.data.setDirty();
        }
        for (var entry : oldBlocks.entrySet()) for (var block : entry.getValue().entrySet())
            entry.getKey().setBlock(block.getKey(), block.getValue(), 3);
        for (var entry : forcedChunks.entrySet()) for (long chunk : entry.getValue())
            entry.getKey().setChunkForced(ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false);
        for (ServerPlayer player : new ServerPlayer[]{climber, walker, otherColumn, teleporter, restored})
            if (player != null) { server.getPlayerList().getPlayers().remove(player); player.discard(); }
        try {
            var result = new LinkedHashMap<String,Object>();
            result.put("mode", "nether-roof-sensor"); result.put("status", failure == null ? "PASS" : "FAIL");
            result.put("checks", checks); result.put("ticks", ticks);
            if (failure != null) result.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
        } catch (Exception error) { throw new RuntimeException(error); }
    }
}
