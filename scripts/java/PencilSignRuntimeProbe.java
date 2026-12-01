package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Opt-in console-only state and interaction probe. Does not stop the server. */
public final class PencilSignRuntimeProbe implements ModInitializer {
    private static final int PENCIL_RGB = 0x12ABCD;
    private static final String RESULT_PROPERTY = "gv2.pencilSignResult";
    private boolean started;

    @Override public void onInitialize() {
        String output = System.getProperty(RESULT_PROPERTY);
        if (output == null || output.isBlank()) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (started) return;
            started = true;
            server.execute(() -> run(server, Path.of(output)));
        });
    }

    private static void run(MinecraftServer server, Path output) {
        List<String> checks = new ArrayList<>();
        String error = null;
        ServerLevel level = server.overworld();
        ServerPlayerBundle bundle = null;
        List<SavedBlock> savedBlocks = new ArrayList<>();
        List<SavedBlock> savedSigns = new ArrayList<>();
        List<SavedBlock> savedSupports = new ArrayList<>();
        try {
            BlockPos start = level.getRespawnData().pos();
            // Load only the one spawn chunk used by this opt-in probe. Candidate cells
            // and supports stay inside it, so cleanup never reaches other chunks.
            level.getChunk(start);
            bundle = createActor(level);
            List<SignCase> cases = List.of(
                    new SignCase("standing", Blocks.OAK_SIGN.defaultBlockState()
                            .setValue(StandingSignBlock.ROTATION, 5), false),
                    new SignCase("wall", Blocks.OAK_WALL_SIGN.defaultBlockState()
                            .setValue(WallSignBlock.FACING, Direction.NORTH), false),
                    new SignCase("hanging", Blocks.OAK_HANGING_SIGN.defaultBlockState()
                            .setValue(CeilingHangingSignBlock.ROTATION, 7), true),
                    new SignCase("wall_hanging", Blocks.OAK_WALL_HANGING_SIGN.defaultBlockState()
                            .setValue(WallHangingSignBlock.FACING, Direction.EAST), true));

            for (int kind = 0; kind < cases.size(); kind++) {
                SignCase signCase = cases.get(kind);
                BlockPos pos = findEmptyPosition(level, start, signCase.state, savedBlocks);
                BlockPos support = supportPos(pos, signCase.state);
                SavedBlock originalSupport = new SavedBlock(support, level.getBlockState(support));
                savedBlocks.add(originalSupport);
                savedSupports.add(originalSupport);
                level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
                SavedBlock originalSign = new SavedBlock(pos, level.getBlockState(pos));
                savedBlocks.add(originalSign);
                savedSigns.add(originalSign);
                level.setBlock(pos, signCase.state, 3);
                if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
                    throw new AssertionError("missing sign block entity for " + signCase.name);
                }
                sign.setWaxed(true);
                SignText beforeFront = styledText("front", DyeColor.ORANGE);
                SignText beforeBack = styledText("back", DyeColor.PURPLE);
                sign.setText(beforeFront, SignTextSlot.FRONT);
                sign.setText(beforeBack, SignTextSlot.BACK);
                require(sign.isWaxed(), "waxed setup " + signCase.name, checks);

                double degrees = rotationDegrees(signCase.state);
                double scale = signCase.hanging ? 0.0140625 : 0.010416667;
                double lineHeight = sign.getTextLineHeight();
                double width = sign.getMaxTextLineWidth() * scale;
                for (boolean front : new boolean[]{true, false}) {
                    for (int line = 0; line < SignText.LINES; line++) {
                        Vec3[] transform = textTransform(pos, signCase.state, signCase.hanging, degrees, front);
                        Vec3 plane = transform[0];
                        Vec3 normal = transform[1];
                        double lineCenter = (line * lineHeight - 2.0 * lineHeight) * -scale
                                - lineHeight * scale * 0.5;
                        Vec3 hitPoint = plane.add(0, lineCenter, 0).add(normal.scale(0.02));
                        Direction hitFace = normal.x > 0.5 ? Direction.EAST
                                : normal.x < -0.5 ? Direction.WEST
                                : normal.z > 0.5 ? Direction.SOUTH : Direction.NORTH;
                        BlockHitResult hit = new BlockHitResult(hitPoint, hitFace, pos, false);

                        SignText beforeThisSide = sign.getText(front ? SignTextSlot.FRONT : SignTextSlot.BACK);
                        SignText beforeOtherSide = sign.getText(front ? SignTextSlot.BACK : SignTextSlot.FRONT);
                        ItemStack pencil = new ItemStack(Content.PENCILS.get(DyeColor.RED), 3);
                        pencil.set(DataComponents.DYED_COLOR, new DyedItemColor(PENCIL_RGB));
                        InteractionHand hand = (line + (front ? 0 : 1)) % 2 == 0
                                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
                        bundle.actor.getInventory().clearContent();
                        bundle.actor.setItemInHand(hand, pencil);
                        bundle.packets.sent.clear();
                        var result = PencilItem.useHeldPair(bundle.actor, hand, hit);
                        require(result.consumesAction(), "consumed sign click " + signCase.name + "/" + front + "/" + line, checks);
                        require(pencil.getCount() == 3 && bundle.actor.getItemInHand(hand).getCount() == 3,
                                "pencil not consumed " + signCase.name + "/" + front + "/" + line, checks);
                        require(bundle.packets.sent.stream().noneMatch(ClientboundOpenSignEditorPacket.class::isInstance),
                                "no sign editor packet " + signCase.name + "/" + front + "/" + line, checks);

                        SignText afterThisSide = sign.getText(front ? SignTextSlot.FRONT : SignTextSlot.BACK);
                        SignText afterOtherSide = sign.getText(front ? SignTextSlot.BACK : SignTextSlot.FRONT);
                        assertOneLine(beforeThisSide, afterThisSide, line, PENCIL_RGB,
                                signCase.name + "/" + front + "/" + line, checks);
                        require(afterOtherSide.equals(beforeOtherSide), "opposite side unchanged " + signCase.name + "/" + front + "/" + line, checks);
                        require(afterThisSide.getColor() == beforeThisSide.getColor()
                                        && afterThisSide.hasGlowingText() == beforeThisSide.hasGlowingText()
                                        && sign.isWaxed(),
                                "native color/glow/wax state preserved " + signCase.name + "/" + front + "/" + line, checks);
                    }
                }
            }
        } catch (Throwable failure) {
            error = failure.toString();
            failure.printStackTrace();
        } finally {
            // Clear all attached signs before removing any temporary support blocks.
            for (int i = savedSigns.size() - 1; i >= 0; i--) {
                SavedBlock saved = savedSigns.get(i);
                level.setBlock(saved.pos, saved.state, 3);
            }
            for (int i = savedSupports.size() - 1; i >= 0; i--) {
                SavedBlock saved = savedSupports.get(i);
                level.setBlock(saved.pos, saved.state, 3);
            }
            if (bundle != null) bundle.actor.getInventory().clearContent();
            try {
                Files.createDirectories(output.toAbsolutePath().getParent());
                var result = new java.util.LinkedHashMap<String, Object>();
                result.put("status", error == null ? "PASS" : "FAIL");
                result.put("checks", checks);
                result.put("error", error);
                Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
            } catch (Exception outputError) {
                outputError.printStackTrace();
            }
            System.out.println("[PencilSignRuntimeProbe] " + (error == null ? "PASS" : "FAIL")
                    + "; checks=" + checks.size() + "; output=" + output);
        }
    }

    private static ServerPlayerBundle createActor(ServerLevel level) {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "GV2SignProbe");
        var actor = ProbeActors.create(level, profile);
        actor.initInventoryMenu();
        actor.setGameMode(GameType.SURVIVAL);
        BlockPos spawn = level.getRespawnData().pos();
        actor.setPos(spawn.getX() + 0.5, spawn.getY() + 1, spawn.getZ() + 0.5);
        return new ServerPlayerBundle(actor, new ProbePackets(actor));
    }

    private static BlockPos findEmptyPosition(ServerLevel level, BlockPos start, BlockState signState,
                                              List<SavedBlock> selected) {
        int chunkX = start.getX() & ~15;
        int chunkZ = start.getZ() & ~15;
        for (int y = start.getY() + 2; y <= start.getY() + 12; y++) {
            for (int x = 5; x <= 10; x++) {
                for (int z = 5; z <= 10; z++) {
                    BlockPos pos = new BlockPos(chunkX + x, y, chunkZ + z);
                    BlockPos support = supportPos(pos, signState);
                    if (level.getBlockState(pos).isAir() && level.getBlockEntity(pos) == null
                            && level.getBlockState(support).isAir() && level.getBlockEntity(support) == null
                            && selected.stream().noneMatch(saved -> saved.pos.equals(pos) || saved.pos.equals(support))) {
                        return pos;
                    }
                }
            }
        }
        throw new IllegalStateException("No empty loaded probe position near world spawn");
    }

    private static BlockPos supportPos(BlockPos signPos, BlockState signState) {
        if (signState.getBlock() instanceof StandingSignBlock) return signPos.below();
        if (signState.getBlock() instanceof WallSignBlock) return signPos.relative(signState.getValue(WallSignBlock.FACING).getOpposite());
        if (signState.getBlock() instanceof CeilingHangingSignBlock) return signPos.above();
        return signPos.relative(signState.getValue(WallHangingSignBlock.FACING).getOpposite());
    }

    private static SignText styledText(String side, DyeColor globalColor) {
        List<Component> messages = new ArrayList<>();
        List<Component> filteredMessages = new ArrayList<>();
        for (int line = 0; line < SignText.LINES; line++) {
            Component plain = Component.literal(side + "-plain-" + line).withStyle(Style.EMPTY
                    .withColor(DyeColor.LIME.getTextColor()).withBold(line % 2 == 0).withItalic(line % 2 != 0));
            Component filtered = Component.literal(side + "-filtered-" + line).withStyle(Style.EMPTY
                    .withColor(DyeColor.CYAN.getTextColor()).withBold(line % 2 != 0).withItalic(line % 2 == 0));
            messages.add(plain);
            filteredMessages.add(filtered);
        }
        return new SignText(List.copyOf(messages), List.copyOf(filteredMessages), globalColor, true);
    }

    private static void assertOneLine(SignText before, SignText after, int selected, int color,
                                      String label, List<String> checks) {
        List<Component> beforePlain = before.getMessages(false);
        List<Component> beforeFiltered = before.getMessages(true);
        List<Component> afterPlain = after.getMessages(false);
        List<Component> afterFiltered = after.getMessages(true);
        for (int line = 0; line < SignText.LINES; line++) {
            if (line == selected) {
                require(afterPlain.get(line).equals(PencilItem.tint(beforePlain.get(line), color)), "selected plain line recolored " + label, checks);
                require(afterFiltered.get(line).equals(PencilItem.tint(beforeFiltered.get(line), color)), "selected filtered line recolored " + label, checks);
            } else {
                require(afterPlain.get(line).equals(beforePlain.get(line)), "other plain line unchanged " + label + "/" + line, checks);
                require(afterFiltered.get(line).equals(beforeFiltered.get(line)), "other filtered line unchanged " + label + "/" + line, checks);
            }
        }
        List<Component> expectedPlain = new ArrayList<>(beforePlain);
        List<Component> expectedFiltered = new ArrayList<>(beforeFiltered);
        expectedPlain.set(selected, PencilItem.tint(expectedPlain.get(selected), color));
        expectedFiltered.set(selected, PencilItem.tint(expectedFiltered.get(selected), color));
        SignText expected = new SignText(List.copyOf(expectedPlain), List.copyOf(expectedFiltered),
                before.getColor(), before.hasGlowingText());
        require(encode(after).equals(encode(expected)), "only selected row differs in native SignText NBT " + label, checks);
    }

    private static Tag encode(SignText text) {
        return SignText.CODEC.encodeStart(NbtOps.INSTANCE, text).getOrThrow();
    }

    private static double rotationDegrees(BlockState state) {
        if (state.getBlock() instanceof WallSignBlock) return state.getValue(WallSignBlock.FACING).toYRot();
        if (state.getBlock() instanceof WallHangingSignBlock) return state.getValue(WallHangingSignBlock.FACING).toYRot();
        if (state.getBlock() instanceof CeilingHangingSignBlock) return RotationSegment.convertToDegrees(state.getValue(CeilingHangingSignBlock.ROTATION));
        return RotationSegment.convertToDegrees(state.getValue(StandingSignBlock.ROTATION));
    }

    /** Returns the native front/back text plane, normal and horizontal text axis. */
    private static Vec3[] textTransform(BlockPos pos, BlockState state, boolean hanging, double degrees, boolean front) {
        boolean wall = state.getBlock() instanceof WallSignBlock || state.getBlock() instanceof WallHangingSignBlock;
        double angle = Math.toRadians(-degrees + (front ? 0 : 180));
        double wallAngle = Math.toRadians(-degrees);
        double wallY = !hanging && wall ? -0.3125 : 0;
        double wallZ = hanging ? -0.3125 : wall ? -0.4375 : 0;
        double textY = hanging ? -0.32 : 0.33333334;
        double textZ = hanging ? 0.073 : 0.046666667;
        Vec3 plane = new Vec3(pos.getX() + 0.5 + wallZ * Math.sin(wallAngle) + textZ * Math.sin(angle),
                pos.getY() + (hanging ? 0.9375 : 0.5) + wallY + textY,
                pos.getZ() + 0.5 + wallZ * Math.cos(wallAngle) + textZ * Math.cos(angle));
        return new Vec3[]{plane, new Vec3(Math.sin(angle), 0, Math.cos(angle)),
                new Vec3(Math.cos(angle), 0, -Math.sin(angle))};
    }

    private static void require(boolean passed, String label, List<String> checks) {
        if (!passed) throw new AssertionError(label);
        checks.add(label);
    }

    private record SignCase(String name, BlockState state, boolean hanging) {}
    private record SavedBlock(BlockPos pos, BlockState state) {}
    private record ServerPlayerBundle(net.minecraft.server.level.ServerPlayer actor, ProbePackets packets) {}
}
