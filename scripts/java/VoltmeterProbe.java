package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Native placement of every meter wood, editor packets, loaded legacy repair and sign controls. */
public final class VoltmeterProbe implements ModInitializer {
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<SignBlockEntity> meters = new ArrayList<>();
    private final List<ChunkPos> forced = new ArrayList<>();
    private int ticks, checks;
    private ServerLevel level;
    private ServerPlayer actor;
    private ProbePackets packets;
    private boolean finished;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (finished || ++ticks < 80) return;
            try {
                if (ticks == 80) {
                    level = server.overworld();
                    for (int x = 2; x <= 4; x++) {
                        if (level.setChunkForced(x, 2, true)) forced.add(new ChunkPos(x, 2));
                        level.getChunk(x, 2);
                    }
                    actor = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "GV2MeterProbe"),
                            ClientInformation.createDefault());
                    packets = new ProbePackets(actor);actor.initInventoryMenu();actor.setGameMode(GameType.SURVIVAL);
                    for (int i = 0; i < Voltmeters.WOODS.size(); i++) {
                        var wood = Voltmeters.WOODS.get(i);var item = Content.VOLTMETERS.get(wood);
                        var wire = PolymerItemUtils.getPolymerItemStack(new ItemStack(item), PacketContext.get(), level.registryAccess());
                        require(wire.is(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                                Identifier.withDefaultNamespace(wood + "_sign"))), "native wood backing " + wood);
                        require(Govnoshevanie2.id(wood + "_voltmeter").equals(wire.get(DataComponents.ITEM_MODEL)), "layered model " + wood);
                        var key = net.minecraft.resources.ResourceKey.<net.minecraft.world.item.crafting.Recipe<?>>create(
                                net.minecraft.core.registries.Registries.RECIPE, Govnoshevanie2.id(wood + "_voltmeter"));
                        var recipe = (net.minecraft.world.item.crafting.CraftingRecipe) server.getRecipeManager().byKey(key).orElseThrow().value();
                        var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 1, List.of(new ItemStack(Items.COPPER_INGOT),
                                new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(wood + "_sign"))),
                                new ItemStack(Items.IRON_INGOT)));
                        require(recipe.matches(input, level) && recipe.assemble(input).is(item), "native wood recipe " + wood);
                        require(StoryRecipeMigration.bookRecipes("voltmeter").contains(key), "knowledge book unlocks wood " + wood);
                        for (var face : List.of(Direction.UP, Direction.NORTH)) {
                            var support = new BlockPos(40 + i * 2, 90, face == Direction.UP ? 40 : 44);
                            var sign = place(support, face, item);
                            require(sign.isWaxed() && sign.getPlayerWhoMayEdit() == null, "locked before editor can open " + wood + face);
                            require(packets.sent.stream().noneMatch(ClientboundOpenSignEditorPacket.class::isInstance), "no editor packet " + wood + face);
                            require((sign.getBlockState().getBlock() instanceof WallSignBlock) == (face == Direction.NORTH), "native sign placement face");
                            meters.add(sign);
                        }
                    }
                    // Native signs still open their editor. This specifically exercises the regression path.
                    place(new BlockPos(40, 90, 47), Direction.UP, Items.OAK_SIGN);
                    require(packets.sent.stream().anyMatch(ClientboundOpenSignEditorPacket.class::isInstance), "ordinary sign still opens editor");
                } else if (ticks == 83) {
                    for (var sign : meters) {
                        require(sign.getText(SignTextSlot.FRONT).hasGlowingText()
                                && !sign.getText(SignTextSlot.FRONT).equals(SignText.EMPTY), "native live meter output");
                        require(Block.getDrops(sign.getBlockState(), level, sign.getBlockPos(), sign).stream()
                                .anyMatch(stack -> Content.VOLTMETERS.containsValue(stack.getItem())), "custom wood item drop");
                        var state = sign.getBlockState();packets.sent.clear();
                        state.useWithoutItem(level, actor, new BlockHitResult(Vec3.atCenterOf(sign.getBlockPos()), Direction.NORTH, sign.getBlockPos(), false));
                        require(packets.sent.stream().noneMatch(ClientboundOpenSignEditorPacket.class::isInstance), "interaction cannot edit meter");
                    }
                    // Old instruments were persisted without wax after vanilla applied item components.
                    var legacy = meters.getFirst();legacy.setWaxed(false);legacy.setAllowedPlayerEditor(actor.getUUID());
                    ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(level, level.getChunkAt(legacy.getBlockPos()), false);
                    require(!legacy.isWaxed() && actor.getUUID().equals(legacy.getPlayerWhoMayEdit()),
                            "chunk-load callback records meters without mutating block entities");
                } else if (ticks == 85) {
                    var legacy = meters.getFirst();
                    require(legacy.isWaxed() && legacy.getPlayerWhoMayEdit() == null,
                            "next loaded-level tick repairs old meter protection");
                    finish(server, null);
                }
            } catch (Throwable error) { error.printStackTrace();finish(server, error); }
        });
    }
    private SignBlockEntity place(BlockPos support, Direction face, Item item) {
        put(support, Blocks.STONE.defaultBlockState());var target = support.relative(face);
        originals.putIfAbsent(target, level.getBlockState(target));level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
        actor.setPos(support.getX() + .5, support.getY() + (face == Direction.UP ? 2 : 0), support.getZ() - 2);
        actor.setYRot(0);actor.setXRot(face == Direction.UP ? 80 : 0);
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, 2));packets.sent.clear();
        var context = new BlockPlaceContext(new UseOnContext(actor, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(support).relative(face, .5), face, support, false)));
        require(((BlockItem) item).place(context).consumesAction(), "native placement succeeds");
        require(actor.getMainHandItem().getCount() == 1, "native placement consumes one item");
        return (SignBlockEntity) level.getBlockEntity(target);
    }
    private void put(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos, level.getBlockState(pos));level.setBlock(pos, state, 3);
    }
    private void require(boolean result, String message) { if (!result) throw new AssertionError(message);checks++; }
    private void finish(net.minecraft.server.MinecraftServer server, Throwable error) {
        finished = true;
        if (actor != null) actor.getInventory().clearContent();
        for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        for (var chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
        try { Files.writeString(Path.of(System.getProperty("gv2.meterResult")), "{\"pass\":" + (error == null) + ",\"checks\":" + checks + "}"); }
        catch (java.io.IOException failure) { throw new RuntimeException(failure); }
        System.out.println("GV2_VOLTMETER_PROBE " + (error == null ? "PASS " + checks : "FAIL " + error));
        server.halt(false);
    }
}
