package dev.govnoshevanie2;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.List;

final class CopperContactsRulesTest {
    private CopperContactsRulesTest() {}

    static void run() {
        var slab = Blocks.CUT_COPPER_SLAB.weathering().unaffected().defaultBlockState();
        var bottom = slab.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE,
                SlabType.BOTTOM);
        var top = slab.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE,
                SlabType.TOP);
        var doubled = slab.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE,
                SlabType.DOUBLE);

        require(!CopperContacts.supportsFace(bottom, Direction.UP), "bottom slab has no contact above");
        require(CopperContacts.supportsFace(bottom, Direction.DOWN), "bottom slab contacts below");
        require(!CopperContacts.supportsFace(top, Direction.DOWN), "top slab has no contact below");
        require(CopperContacts.supportsFace(top, Direction.UP), "top slab contacts above");
        require(CopperContacts.supportsFace(doubled, Direction.UP)
                && CopperContacts.supportsFace(doubled, Direction.DOWN), "double slab faces");
        require(CopperContacts.faceContact(bottom, Direction.DOWN, top, Direction.UP), "filled slab faces contact");
        require(!CopperContacts.faceContact(bottom, Direction.UP, top, Direction.DOWN), "empty slab faces do not touch");
        require(!CopperContacts.faceContact(bottom, Direction.EAST, top, Direction.WEST),
                "slab side faces touching only along an edge do not conduct");
        require(CopperContacts.capacity(Blocks.COPPER_GRATE.weathering().unaffected().defaultBlockState()) == 1, "grate capacity");
        require(CopperContacts.capacity(Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState()) == Integer.MAX_VALUE,
                "ordinary copper capacity");
        require(CopperContacts.isInsulated(Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState()),
                "waxed copper is insulated");
        require(CopperContacts.isInsulated(Blocks.COPPER_BLOCK.waxed().oxidized().defaultBlockState()),
                "waxed oxidized copper remains insulated");
        require(!CopperContacts.isInsulated(Blocks.COPPER_BLOCK.weathering().oxidized().defaultBlockState()),
                "unwaxed oxidized copper is not insulated");
        var bulbOff = Blocks.COPPER_BULB.weathering().unaffected().defaultBlockState();
        var bulbOn = bulbOff.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT, true);
        require(CopperContacts.sameTopology(bulbOff, bulbOn), "bulb output state does not alter copper topology");

        List<Block> geometry = List.of(Blocks.CUT_COPPER_STAIRS.weathering().unaffected(),
                Blocks.CUT_COPPER_SLAB.weathering().unaffected(), Blocks.COPPER_BARS.weathering().unaffected(),
                Blocks.COPPER_CHAIN.weathering().unaffected(), Blocks.COPPER_DOOR.weathering().unaffected(),
                Blocks.COPPER_TRAPDOOR.weathering().unaffected());
        List<BlockState> states = new ArrayList<>();
        for (Block block : geometry) states.addAll(block.getStateDefinition().getPossibleStates());
        assertRotationSymmetry(states);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void assertRotationSymmetry(List<BlockState> states) {
        Rotation rotation = Rotation.CLOCKWISE_90;
        for (BlockState first : states) {
            BlockState rotatedFirst = first.rotate(rotation);
            for (Direction face : Direction.values()) {
                require(CopperContacts.supportsFace(first, face)
                                == CopperContacts.supportsFace(rotatedFirst, rotate(face)),
                        "contact face rotation symmetry: " + first + " " + face);
                for (BlockState second : states) {
                    Direction opposite = face.getOpposite();
                    boolean contact = CopperContacts.faceContact(first, face, second, opposite);
                    require(contact == CopperContacts.faceContact(second, opposite, first, face),
                            "contact reciprocity: " + first + " " + face + " / " + second + " " + opposite);
                    require(contact == CopperContacts.faceContact(rotatedFirst, rotate(face),
                                    second.rotate(rotation), rotate(opposite)),
                            "contact pair rotation symmetry: " + first + " " + face + " / " + second + " "
                                    + opposite + " (before=" + contact + ")");
                }
            }
        }
    }

    private static Direction rotate(Direction direction) {
        return direction.getAxis() == Direction.Axis.Y ? direction : direction.getClockWise();
    }
}
