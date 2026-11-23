package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import eu.pb4.polymer.core.api.other.PolymerSoundEvent;
import eu.pb4.polymer.soundpatcher.api.SoundPatcher;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import java.util.function.Function;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;

/** Register new daily content here; all visual/network conversion stays in reusable types. */
public final class Content {
    public static final Block ORE = block("serenotenous_ore",
            p -> new TexturedBlock(p.randomTicks(), "serenotenous_ore", OreMovement.HOST_BLOCKS));
    public static final Item ORE_ITEM = blockItem("serenotenous_ore", ORE);
    public static final Item SHARD = simpleItem("serenotenous_shard");
    public static final Item ORB = simpleItem("serenotenous_orb");
    public static final Item PHASE_ECHO = simpleItem("phaseleon_echo");
    public static final SoundEvent PHASE_APPEAR = sound("entity.phaseleon_zombie.appear");
    public static final SoundEvent PHASE_DISAPPEAR = sound("entity.phaseleon_zombie.disappear");
    public static final SoundEvent PHASE_TELEPORT_MOB = sound("entity.phaseleon_zombie.teleport_mob");
    public static final SoundEvent PHASE_TELEPORT_PLAYER = sound("entity.phaseleon_zombie.teleport_player");
    public static final SoundEvent PHASE_AMBIENT = sound("entity.phaseleon_zombie.ambient");
    public static final SoundEvent PHASE_HURT = sound("entity.phaseleon_zombie.hurt");
    public static final SoundEvent PHASE_DEATH = sound("entity.phaseleon_zombie.death");
    public static final SoundEvent PHASE_STEP = sound("entity.phaseleon_zombie.step");
    private Content() {}
    public static void initialize() {
        // The vanilla client predicts NoteBlock (wood) sounds for our allocated model state.
        // Move wood events to server-only aliases so local predictions are silent while real
        // vanilla wood sounds remain available through the aliases and custom blocks can
        // emit their actual server-side stone sound exactly once.
        SoundPatcher.convertIntoServerSound(SoundType.WOOD);
        summonMob("phaseleon_zombie", EntityTypes.ZOMBIE, PhaseleonZombie::prepareSummon);
        MobSummons.initialize();
    }
    public static void summonMob(String name, EntityType<?> type, Consumer<CompoundTag> prepare) {
        MobSummons.register(name, type, prepare);
    }
    public static SoundEvent sound(String path) {
        var id = Govnoshevanie2.id(path);
        return PolymerSoundEvent.registerOverlay(Registry.register(BuiltInRegistries.SOUND_EVENT, id,
                SoundEvent.createVariableRangeEvent(id)));
    }
    public static Item simpleItem(String name) {
        return item(name, p -> new SimplePolymerItem(p, Items.AMETHYST_SHARD, true));
    }
    public static Item blockItem(String name, Block block) {
        return item(name, p -> new TexturedBlockItem(block, p.useBlockDescriptionPrefix()));
    }
    public static Item item(String name, Function<Item.Properties, Item> factory) {
        var id = Govnoshevanie2.id(name);
        return Registry.register(BuiltInRegistries.ITEM, id, factory.apply(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id))));
    }
    public static Block block(String name, Function<BlockBehaviour.Properties, Block> factory) {
        var id = Govnoshevanie2.id(name);
        return Registry.register(BuiltInRegistries.BLOCK, id, factory.apply(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_ORE)
                .setId(ResourceKey.create(Registries.BLOCK, id))));
    }
}
