package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only native packet probe for factory work, interruption, and completion audio. */
public final class FactoryAudioProbe implements ModInitializer {
    private Session session;
    private static final Path RESULT = Path.of(System.getProperty("gv2.edgeReport", "../validation/factory-audio.json"));
    private static final BlockPos MACHINE = new BlockPos(10, 250, 10);
    private static final BlockPos OUTPUT = MACHINE.north();
    private static final BlockPos SUPPORT = MACHINE.south();

    @Override public void onInitialize() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> { if(session!=null)session.startLevel(level); });
        ServerTickEvents.END_SERVER_TICK.register(server -> { if(session!=null)session.endLevel(server.overworld()); });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> { session=new Session(server);session.start(); });
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final Set<UUID> initialItems = new HashSet<>();
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private ServerPlayer actor;
        private ProbePackets packets;
        private SteelFurnaceBlockEntity machine;
        private net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate oldTemplate;
        private CompoundTag oldTemplateData;
        private int phase, completionTicks;
        private boolean done, fixtureWritten;

        Session(MinecraftServer server) { this.server = server; this.level = server.overworld(); }

        void start() {
            try {
                prepare();
                ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                    if (stopping == server && !done) fail("server stopped before factory audio probe completed");
                });
                System.out.println("GV2_FACTORY_AUDIO waiting for native level ticks");
            } catch (Throwable error) { fail(error.getClass().getSimpleName() + ": " + error.getMessage()); }
        }

        private void prepare() {
            level.getChunk(MACHINE); level.getChunk(SUPPORT); level.getChunk(OUTPUT);
            for (var pos : List.of(MACHINE, SUPPORT, OUTPUT)) {
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                    throw new IllegalStateException("factory audio fixture position occupied: " + pos);
                originals.put(pos.immutable(), level.getBlockState(pos));
            }
            for (var item : level.getEntitiesOfClass(ItemEntity.class, area())) initialItems.add(item.getUUID());

            var profile = new GameProfile(UUID.randomUUID(), "GV2FactoryAudio");
            actor = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
            packets = new ProbePackets(actor);
            actor.initInventoryMenu();
            actor.setGameMode(GameType.SURVIVAL);
            actor.setNoGravity(true);
            actor.getAbilities().invulnerable = true;
            actor.setPos(MACHINE.getX() + .5, MACHINE.getY() + .5, MACHINE.getZ() + .5);
            if (!level.players().contains(actor)) level.addNewPlayer(actor);
            if (!server.getPlayerList().getPlayers().contains(actor)) server.getPlayerList().getPlayers().add(actor);
            require(level.players().contains(actor), "packet-capture actor is present in native level players");
            require(server.getPlayerList().getPlayers().contains(actor), "packet-capture actor is present for native sound broadcast");

            fixtureWritten = true;
            level.setBlock(MACHINE, Content.SILICON_SMELTER.defaultBlockState(), 3);
            machine = requireMachine();
            machine.setItem(0, new ItemStack(Items.COAL));
            machine.setItem(1, new ItemStack(Items.SAND, 2));
        }

        private void startLevel(ServerLevel tickingLevel) {
            if (done || tickingLevel != level) return;
            try {
                switch (phase) {
                    case 0 -> require(machine.requestedEnergy(300) == 300, "silicon recipe requests 300 energy without advancing");
                    case 1 -> work(300, "silicon recipe advances under 300 energy");
                    case 2 -> { }
                    case 3, 6 -> work(700, "two microprocessor recipes advance under 700 energy");
                    case 4, 5, 8 -> require(machine.requestedEnergy(0) == 0, "zero energy cannot advance the active recipe");
                    case 7 -> {
                        machine.setItem(0, ItemStack.EMPTY);
                        require(machine.requestedEnergy(0) == 0, "removed inputs prevent production during interruption");
                    }
                    case 9 -> {
                        for (int slot = 0; slot < machine.getContainerSize(); slot++) machine.setItem(slot, ItemStack.EMPTY);
                        machine.setItem(0, new ItemStack(Content.SILICON_BALL, 4));
                        machine.setItem(1, new ItemStack(Items.COPPER_NUGGET, 8));
                        machine.setItem(2, new ItemStack(Items.SULFUR));
                        require(machine.requestedEnergy(100) == 100 && machine.work(level), "fresh microprocessor craft starts");
                    }
                    case 10 -> {
                        require(machine.requestedEnergy(100) == 100 && machine.work(level), "microprocessor craft advances");
                        completionTicks++;
                    }
                    case 11 -> { }
                    default -> throw new IllegalStateException("unexpected probe phase " + phase);
                }
            } catch (Throwable error) { fail(error.getClass().getSimpleName() + ": " + error.getMessage()); }
        }

        private void endLevel(ServerLevel tickingLevel) {
            if (done || tickingLevel != level) return;
            try {
                switch (phase) {
                    case 0 -> {
                        require(soundCount(Content.SILICON_FURNACE_LOOP) == 0,
                                "a planned recipe without paid work does not start the silicon loop");
                        checks.add("silicon loop stays silent before actual recipe progress");
                        next(1);
                    }
                    case 1 -> {
                        require(soundCount(Content.SILICON_FURNACE_LOOP) == 1, "paid silicon work starts its loop packet");
                        checks.add("silicon work starts one native loop packet");
                        next(2);
                    }
                    case 2 -> {
                        require(stopCount(Content.SILICON_FURNACE_LOOP) == 1, "silicon loop receives stop packet when work idles");
                        checks.add("silicon idle stops its loop");
                        packets.sent.clear();
                        prepareFactory();
                        next(3);
                    }
                    case 3 -> {
                        require(soundCount(Content.MICROPROCESSOR_FACTORY_LOOP) == 1, "active microprocessor lane starts its loop");
                        require(progress("medium_board") > 0 && progress("simple_chip") > 0,
                                "two microprocessor paid lanes begin");
                        checks.add("two active microprocessor lanes start one shared loop");
                        next(4);
                    }
                    case 4 -> {
                        require(stopCount(Content.MICROPROCESSOR_FACTORY_LOOP) == 1, "microprocessor loop stops on first idle tick");
                        require(progress("medium_board") > 0 && progress("simple_chip") > 0,
                                "one-tick energy gap retains both partial crafts");
                        checks.add("first unpaid tick stops loop while preserving measured paid progress");
                        next(5);
                    }
                    case 5 -> {
                        require(soundCount(Content.MICROPROCESSOR_FACTORY_FAIL) == 1, "energy interruption emits one factory failure cue");
                        require(progress("medium_board") == 0 && progress("simple_chip") == 0,
                                "energy interruption resets both partial crafts");
                        require(machine.getItem(0).getCount() == 12 && machine.getItem(1).getCount() == 8
                                        && machine.getItem(2).getCount() == 2 && machine.getItem(3).getCount() == 2
                                        && machine.getItem(4).getCount() == 3,
                                "energy interruption preserves valid recipe inputs");
                        checks.add("two progressed lanes coalesce to one fail cue on energy loss and keep inputs");
                        next(6);
                    }
                    case 6 -> {
                        require(soundCount(Content.MICROPROCESSOR_FACTORY_LOOP) == 1, "factory loop resumes with paid work");
                        checks.add("factory loop resumes after power returns");
                        next(7);
                    }
                    case 7 -> {
                        require(stopCount(Content.MICROPROCESSOR_FACTORY_LOOP) == 1, "factory loop stops when recipe inputs disappear");
                        next(8);
                    }
                    case 8 -> {
                        require(soundCount(Content.MICROPROCESSOR_FACTORY_FAIL) == 0,
                                "missing recipe inputs suppress the energy-failure cue");
                        require(progress("medium_board") == 0 && progress("simple_chip") == 0 && machine.getItem(0).isEmpty(),
                                "removed-input interruption resets progress without restoring inputs");
                        checks.add("input removal resets partial progress silently");
                        next(9);
                    }
                    case 9 -> {
                        require(soundCount(Content.MICROPROCESSOR_FACTORY_LOOP) == 1, "factory loop resumes for a fresh recipe");
                        checks.add("factory loop resumes for the next paid craft");
                        next(10);
                    }
                    case 10 -> {
                        if (completionTicks < 199) { packets.sent.clear(); return; }
                        require(soundCount(Content.MICROPROCESSOR_FACTORY_FINISH) == 1,
                                "one successful recipe completion emits one finish cue");
                        require(progress("simple_chip") == 0 && machine.getItem(0).isEmpty()
                                        && machine.getItem(1).isEmpty() && machine.getItem(2).isEmpty(),
                                "finished recipe consumes inputs and resets its clock");
                        require(countDrops(Content.SIMPLE_CHIP) == 1, "successful recipe emits exactly one native output");
                        checks.add("successful 200-tick recipe emits one finish cue and one output");
                        next(11);
                    }
                    case 11 -> {
                        require(stopCount(Content.MICROPROCESSOR_FACTORY_LOOP) == 1,
                                "factory loop stops after successful work ends");
                        checks.add("factory loop stops after completion");
                        finish();
                    }
                    default -> throw new IllegalStateException("unexpected probe phase " + phase);
                }
            } catch (Throwable error) { fail(error.getClass().getSimpleName() + ": " + error.getMessage()); }
        }

        private void prepareFactory() {
            machine.clearContent();
            level.setBlock(MACHINE, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(SUPPORT, Blocks.IRON_BLOCK.defaultBlockState(), 3);
            var manager = server.getStructureTemplateManager();
            oldTemplate = manager.get(FactoryStructure.TEMPLATE).orElse(null);
            if (oldTemplate != null) oldTemplateData = oldTemplate.save(new CompoundTag());
            var template = manager.getOrCreate(FactoryStructure.TEMPLATE);
            var data = new CompoundTag();
            var palette = new ListTag();
            palette.add(NbtUtils.writeBlockState(Content.MICROPROCESSOR_FACTORY.defaultBlockState()));
            palette.add(NbtUtils.writeBlockState(Blocks.IRON_BLOCK.defaultBlockState()));
            data.put("palette", palette);
            var blocks = new ListTag();
            blocks.add(templateBlock(0, 0));
            blocks.add(templateBlock(1, 1));
            data.put("blocks", blocks);
            var size = new ListTag(); size.add(IntTag.valueOf(1)); size.add(IntTag.valueOf(1)); size.add(IntTag.valueOf(2));
            data.put("size", size);
            template.load(level.holderLookup(Registries.BLOCK), data);
            level.setBlock(MACHINE, Content.MICROPROCESSOR_FACTORY.defaultBlockState(), 3);
            machine = requireMachine();
            machine.setItem(0, new ItemStack(Content.SILICON_BALL, 12));
            machine.setItem(1, new ItemStack(Items.COPPER_NUGGET, 8));
            machine.setItem(2, new ItemStack(Items.SULFUR, 2));
            machine.setItem(3, new ItemStack(Items.GOLD_INGOT, 2));
            machine.setItem(4, new ItemStack(Items.IRON_INGOT, 3));
            packets.sent.clear();
        }

        private static CompoundTag templateBlock(int z, int state) {
            var block = new CompoundTag();
            var pos = new ListTag(); pos.add(IntTag.valueOf(0)); pos.add(IntTag.valueOf(0)); pos.add(IntTag.valueOf(z));
            block.put("pos", pos); block.putInt("state", state); return block;
        }

        private SteelFurnaceBlockEntity requireMachine() {
            var found = level.getBlockEntity(MACHINE);
            if (!(found instanceof SteelFurnaceBlockEntity furnace)) throw new AssertionError("factory block entity not created");
            return furnace;
        }

        private void work(int energy, String check) {
            int price = machine.requestedEnergy(energy);
            require(price == energy && machine.work(level), check + " (requested=" + price + ")");
        }

        private int progress(String recipePath) {
            var recipes = FactoryRecipes.get("microprocessor_factory");
            for (int lane = 0; lane < recipes.size(); lane++)
                if (recipes.get(lane).id().getPath().equals("factory_recipe/" + recipePath + ".json")) return machine.progress(lane);
            throw new AssertionError("microprocessor recipe missing: " + recipePath);
        }

        private void next(int next) { packets.sent.clear(); phase = next; }
        private long soundCount(SoundEvent event) {
            return packets.sent.stream().filter(ClientboundSoundPacket.class::isInstance)
                    .map(ClientboundSoundPacket.class::cast).filter(packet -> packet.getSound().value().equals(event)).count();
        }
        private long stopCount(SoundEvent event) {
            return packets.sent.stream().filter(ClientboundStopSoundPacket.class::isInstance)
                    .map(ClientboundStopSoundPacket.class::cast)
                    .filter(packet -> event.location().equals(packet.getName()) && packet.getSource() == SoundSource.BLOCKS).count();
        }
        private int countDrops(net.minecraft.world.item.Item item) {
            return level.getEntitiesOfClass(ItemEntity.class, area(), entity -> entity.getItem().is(item))
                    .stream().mapToInt(entity -> entity.getItem().getCount()).sum();
        }
        private AABB area() { return new AABB(MACHINE).inflate(3); }

        private void require(boolean value, String message) { if (!value) throw new AssertionError(message); }

        private void fail(String error) { failures.add(error); finish(); }

        private void finish() {
            if (done) return;
            done = true;
            try {
                if (fixtureWritten) {
                    if (machine != null) machine.clearContent();
                    for (var entity : level.getEntitiesOfClass(ItemEntity.class, area()))
                        if (!initialItems.contains(entity.getUUID())) entity.discard();
                    originals.forEach((pos, state) -> level.setBlock(pos, state, 3));
                }
                if (oldTemplateData != null) {
                    var template = server.getStructureTemplateManager().getOrCreate(FactoryStructure.TEMPLATE);
                    template.load(level.holderLookup(Registries.BLOCK), oldTemplateData);
                } else server.getStructureTemplateManager().remove(FactoryStructure.TEMPLATE);
                if (actor != null) {
                    server.getPlayerList().getPlayers().remove(actor);
                    if (!actor.isRemoved()) level.removePlayerImmediately(actor, Entity.RemovalReason.DISCARDED);
                }
            } catch (Throwable cleanupError) {
                failures.add("cleanup: " + cleanupError.getClass().getSimpleName() + ": " + cleanupError.getMessage());
            }
            try {
                var report = Map.of("status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks,
                        "failures", failures, "error", String.join("; ", failures));
                String json = new GsonBuilder().setPrettyPrinting().create().toJson(report);
                Files.writeString(RESULT, json);
                System.out.println("GV2_FACTORY_AUDIO_PROBE " + json);
            } catch (Exception error) { throw new RuntimeException(error); }
        }
    }
}
