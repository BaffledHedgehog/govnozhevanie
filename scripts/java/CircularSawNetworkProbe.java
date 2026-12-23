package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.Container;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Disposable native integration check for the circular saw and its copper supply. */
public final class CircularSawNetworkProbe implements ModInitializer {
    private static final BlockPos HEART = new BlockPos(264, 150, 264);
    private static final Path RESULT = System.getProperty("gv2.edgeReport")!=null?Path.of(System.getProperty("gv2.edgeReport"))
            :Path.of(System.getProperty("gv2.beamWork"), "circular-saw-network.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private final ChunkPos chunk = new ChunkPos(HEART.getX() >> 4, HEART.getZ() >> 4);
        private LongOpenHashSet oldTickets;
        private CopperNetworks.Network network;
        private boolean forcedBefore, written, done, treePlaced;
        private int ticks, stableTicks, renewedPulses;

        Session(MinecraftServer server) { this.server = server; this.level = server.overworld(); }

        void start() {
            forcedBefore = level.getForceLoadedChunks().contains(chunk.pack());
            if (!forcedBefore) level.setChunkForced(16, 16, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) fail("server stopped before probe finished");
            });
            System.out.println("GV2_CIRCULAR_SAW_NETWORK waiting chunk=16,16");
        }

        private void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            try {
                if (++ticks > 500){
                    var component=network==null?null:network.members.get(HEART.asLong());
                    throw new IllegalStateException("timeout waiting for native network/tree work; stable="+stableTicks+", tree="+treePlaced+", renewed_pulses="+renewedPulses
                            +", component="+(component==null?"missing":"dirty="+component.dirty+", hearts="+component.hearts+", rods="+component.rods+", voltage="+component.voltage));
                }
                if (level.getChunkSource().getChunkNow(16, 16) == null) return;
                if (!written) { prepare(); return; }
                var rodPos=saw().east(2);var rodState=level.getBlockState(rodPos);
                if(!rodState.getValue(BlockStateProperties.POWERED)){
                    // A real rod pulse lasts eight ticks. The network stability
                    // observation and tree job span multiple genuine pulses.
                    ((net.minecraft.world.level.block.LightningRodBlock)rodState.getBlock()).onLightningStrike(rodState,level,rodPos);
                    renewedPulses++;return;
                }
                var component = network.members.get(HEART.asLong());
                if (component == null || component.dirty || component.hearts != 1 || component.rods != 1
                        || network.members.get(saw().asLong()) != component) return;
                require(component.containers.stream().anyMatch(port -> port.pos().equals(chest()))
                                && component.containers.stream().anyMatch(port -> port.pos().equals(barrel())),
                        "both native output containers attach to the live saw network");
                if (!treePlaced && stableTicks++ < 10) return;
                if (!treePlaced) {
                    require(CopperNetworks.voltage(level, saw()) == 995, "native powered lightning rod leaves 995 after idle saw price 5");
                    var attachment = BlockBoundAttachment.get(level, saw());
                    require(attachment != null && attachment.holder() instanceof CircularSawBlock.Blade
                            , "registered saw placement creates Polymer Blade attachment");
                    treePlaced = true;
                    level.setBlock(tree().below(), Blocks.DIRT.defaultBlockState(), 3);
                    level.setBlock(tree(), Blocks.OAK_LOG.defaultBlockState(), 3);
                    checks.add("fixture-log-planted-after-idle-voltage-check");
                    stableTicks = 0;
                    return;
                }
                if (level.getBlockState(tree()).is(Blocks.OAK_LOG)) {
                    var state = network.data.saws.get(saw().asLong());
                    if (state != null && state.energy(level, saw()) == 50)
                        require(CopperNetworks.voltage(level, saw()) == 950, "native network charges 50 for productive saw work");
                    return;
                }
                require(level.getBlockState(tree()).isAir() || level.getBlockState(tree()).is(Blocks.OAK_SAPLING),
                        "powered saw completed native log harvesting");
                require(count((net.minecraft.world.Container) level.getBlockEntity(chest()), Items.OAK_LOG) > 0,
                        "native saw drops were captured by connected copper chest");
                checkSharedHarvestPriority();
                checkSawCopperOnly();
                finish();
            } catch (Throwable error) { fail(error.getClass().getSimpleName() + ": " + error.getMessage()); }
        }

        private void prepare() {
            network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks unavailable");
            var sawRecipe = level.recipeAccess().byKey(StoryRecipeMigration.bookRecipes("circular_saw").getFirst())
                    .orElseThrow(() -> new IllegalStateException("native circular_saw recipe missing from recipe manager"));
            require(sawRecipe.value() instanceof net.minecraft.world.item.crafting.ShapedRecipe,
                    "circular saw recipe is a native shaped recipe");
            require(StoryRecipeMigration.isBookGated(sawRecipe.id()),
                    "circular saw recipe participates in gated story book migration");
            oldTickets = new LongOpenHashSet(network.installedTickets);
            List<BlockPos> fixture = new ArrayList<>();
            for (int x = 0; x <= 4; x++) fixture.add(HEART.offset(x, 0, 0));
            fixture.add(HEART.above()); fixture.add(saw().east().below()); fixture.add(saw().north());
            // Separate disposable containers and two native harvest targets.
            fixture.add(chest()); fixture.add(barrel()); fixture.add(priorityTarget()); fixture.add(tree());
            for (BlockPos pos : fixture) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("fixture position unloaded: " + pos);
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null
                        || network.data.nodes.containsKey(pos.asLong()) || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("fixture position occupied/stale: " + pos + "=" + level.getBlockState(pos));
                originals.put(pos.immutable(), level.getBlockState(pos));
            }
            written = true;
            level.setBlock(HEART, Content.MECHANISM_HEART.defaultBlockState(), 3);
            level.setBlock(HEART.east(), Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(saw(), Content.CIRCULAR_SAW.defaultBlockState(), 3);
            level.setBlock(saw().east(), Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(saw().east(2), Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST).setValue(BlockStateProperties.POWERED, true), 3);
            level.setBlock(saw().north(), Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(chest(), Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(barrel(), Blocks.BARREL.defaultBlockState(), 3);
            System.out.println("GV2_CIRCULAR_SAW_NETWORK fixture placed at " + HEART);
        }

        private void checkSharedHarvestPriority() {
            var copper = (net.minecraft.world.Container) level.getBlockEntity(chest());
            var ordinary = (net.minecraft.world.Container) level.getBlockEntity(barrel());
            require(level.getBlockState(chest()).is(BlockTags.COPPER_CHESTS), "native copper chest tag is present");
            var ports = List.of(new MechanismMiner.Port(barrel(), Direction.NORTH),
                    new MechanismMiner.Port(chest(), Direction.SOUTH));
            var sorted = MechanismMiner.orderedContainers(level, saw(), ports);
            require(sorted.getFirst().pos().equals(chest()), "shared miner/saw routing prioritizes copper chest over nearer barrel");
            level.setBlock(priorityTarget(), Blocks.OAK_LOG.defaultBlockState(), 3);
            require(MechanismMiner.harvestOne(level, priorityTarget(), Blocks.OAK_LOG.defaultBlockState(), null,
                    new MechanismMiner.State(), new Vec3(saw().getX() + .5, saw().getY() + .5, saw().getZ() + .5),
                    sorted, new ItemStack(Items.DIAMOND_AXE)), "shared native harvest path removes priority target");
            require(count(copper, Items.OAK_LOG) > 0 && count(ordinary, Items.OAK_LOG) == 0,
                    "shared native drop capture inserts logs into copper chest before barrel");
            var before = network.members.get(saw().asLong()).containers;
            level.setBlock(barrel(), Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState(), 3);
            for (int i = 0; i < 12; i++) network.tick();
            var refreshed = network.members.get(saw().asLong()).containers;
            require(refreshed != before, "replacing an attached ordinary container with copper refreshes cached routing");
            require(MechanismMiner.orderedContainers(level, saw(), refreshed).getFirst().pos().equals(barrel()),
                    "new nearer copper chest takes routing priority after replacement");
            checks.add("shared-harvest-api-copper-chest-priority-verified");
        }

        private int count(net.minecraft.world.Container container, net.minecraft.world.item.Item item) {
            int count = 0;
            for (int i = 0; i < container.getContainerSize(); i++) if (container.getItem(i).is(item)) count += container.getItem(i).getCount();
            return count;
        }

        private void checkSawCopperOnly(){
            var ports=List.of(new MechanismMiner.Port(barrel(),Direction.NORTH),new MechanismMiner.Port(chest(),Direction.SOUTH));
            var target=priorityTarget();var bounds=new AABB(target).inflate(2);
            for(var ordinary:List.of(Blocks.CHEST,Blocks.BARREL,Blocks.HOPPER,Blocks.FURNACE,Blocks.SHULKER_BOX))for(int mode=0;mode<3;mode++){
                for(var pos:List.of(barrel(),chest()))if(level.getBlockEntity(pos) instanceof Container old)old.clearContent();
                level.setBlock(barrel(),ordinary.defaultBlockState(),2);
                if(mode==2)level.setBlock(chest(),Blocks.AIR.defaultBlockState(),2);
                else{
                    level.setBlock(chest(),Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState(),2);
                    var copper=(Container)level.getBlockEntity(chest());
                    if(mode==1)for(int slot=0;slot<copper.getContainerSize();slot++)copper.setItem(slot,new ItemStack(Items.STONE,64));
                }
                level.setBlock(target,Blocks.OAK_LOG.defaultBlockState(),2);
                var previous=new java.util.HashSet<java.util.UUID>();for(var item:level.getEntitiesOfClass(ItemEntity.class,bounds))previous.add(item.getUUID());
                var saved=NexusJson.object("plan",NexusJson.array(target.asLong(),1,net.minecraft.world.level.block.Block.getId(Blocks.OAK_LOG.defaultBlockState())),
                        "seed",target.asLong(),"work_ticks",0,"total_ticks",1);
                var state=CircularSaw.State.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,saved).getOrThrow();
                try{
                    require(state.work(level,saw(),ports,50),"actual saw ready plan performs paid native work");
                    require(!level.getBlockState(target).is(Blocks.OAK_LOG),"actual saw finish removed the native log");
                    require(((Container)level.getBlockEntity(barrel())).isEmpty(),"actual saw never autofills ordinary "+ordinary+" with copper mode="+mode);
                    var drops=level.getEntitiesOfClass(ItemEntity.class,bounds,item->!previous.contains(item.getUUID()));
                    int loose=drops.stream().mapToInt(item->item.getItem().is(Items.OAK_LOG)?item.getItem().getCount():0).sum();
                    int stored=mode==2?0:count((Container)level.getBlockEntity(chest()),Items.OAK_LOG);
                    require(stored+loose==1&&stored==(mode==0?1:0)&&loose==(mode==0?0:1),
                            "actual saw conserves one log: empty copper stores it, full/absent copper drops it without fallback");
                    for(var item:drops)item.discard();
                }finally{state.close(level);}
            }
            checks.add("Actual CircularSaw.State.work/finish: chest/barrel/hopper/furnace/shulker rejected across15 empty/full/absent-copper cases, exact native log conservation");
        }

        private void require(boolean passed, String label) {
            if (!passed) throw new AssertionError(label);
            if (!checks.contains(label)) checks.add(label);
        }
        private void fail(String message) { failures.add(message); System.err.println("GV2_CIRCULAR_SAW_NETWORK_FAIL " + message); finish(); }
        private void finish() {
            if (done) return;
            done = true;
            try {
                if (written) for (var entry : originals.entrySet()) {
                    if (level.getBlockEntity(entry.getKey()) instanceof net.minecraft.world.Container inventory) inventory.clearContent();
                    level.setBlock(entry.getKey(), entry.getValue(), 3);
                }
                network.data.saws.remove(saw().asLong());
                network.data.setDirty();
                for (int i = 0; i < 12; i++) network.tick();
                if (!oldTickets.equals(network.installedTickets)) throw new IllegalStateException("network tickets changed after cleanup");
                if (!forcedBefore && level.getForceLoadedChunks().contains(chunk.pack())) level.setChunkForced(16, 16, false);
                require(level.getBlockState(HEART).isAir() && level.getBlockState(saw()).isAir(), "fixture blocks and saw state removed");
                require(network.members.get(HEART.asLong()) == null && network.members.get(saw().asLong()) == null,
                        "network source and paid machine state absent after cleanup");
                require(!network.data.saws.containsKey(saw().asLong()), "saw payment state discarded after cleanup");
            } catch (Throwable error) { failures.add("cleanup: " + error); }
            JsonObject report = new JsonObject();
            report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.add("checks", new Gson().toJsonTree(checks));
            report.add("failures", new Gson().toJsonTree(failures));
            try { Files.createDirectories(RESULT.getParent()); Files.writeString(RESULT, report.toString()); }
            catch (Exception error) { failures.add("result file: " + error); }
            System.out.println("GV2_CIRCULAR_SAW_NETWORK " + report);
        }

        private BlockPos saw() { return HEART.east(2); }
        private BlockPos chest() { return saw().north(2); }
        private BlockPos barrel() { return saw().south(); }
        private BlockPos priorityTarget() { return HEART.east(5).above(); }
        private BlockPos tree() { return saw().north().east(); }
    }
}
