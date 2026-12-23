package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.entity.vehicle.minecart.MinecartSpawner;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;

/** Native physical objects; factories never insert entities or load chunks. */
public final class NexusObjectSpawns {
    private static final Set<String> SIMPLE = Set.of("armor_stand", "item_frame", "glow_item_frame",
            "end_crystal", "item", "experience_orb", "falling_block", "tnt", "lightning_bolt",
            "evoker_fangs", "eye_of_ender", "area_effect_cloud");
    private static List<BlockState> fallingStates;
    private static List<Item> items;

    private NexusObjectSpawns() {}

    public static boolean supports(Identifier type) {
        if (!type.getNamespace().equals("minecraft")) return false;
        String path = type.getPath();
        return SIMPLE.contains(path) || path.endsWith("_boat") || path.endsWith("_raft")
                || path.equals("minecart") || path.endsWith("_minecart") && !path.equals("command_block_minecart");
    }

    public static List<Identifier> allowedTypes() {
        return BuiltInRegistries.ENTITY_TYPE.keySet().stream().filter(NexusObjectSpawns::supports)
                .sorted(java.util.Comparator.comparing(Identifier::toString)).toList();
    }

    /** Relative selection weights; the ecology director also applies loaded population caps. */
    public static double spawnWeight(Identifier type) {
        String path = type.getPath();
        if (path.equals("spawner_minecart")) return .25;
        if (path.contains("minecart")) return path.equals("furnace_minecart") ? .5 : 1;
        if (path.contains("frame")) return .5;
        if (path.contains("chest")) return 2;
        return 4;
    }

    static RandomSource settings(NexusProfile profile, Identifier type) {
        return RandomSource.create(NexusSpawnPools.seed(profile.seed()) ^ ((long)type.toString().hashCode() * 0x9e3779b97f4a7c15L));
    }

    /** Truncated geometric distribution: one native orb, rather than a loop awarding many orbs. */
    static int geometric(RandomSource random, double mean, int maximum) {
        return Math.min(maximum, 1 + (int)Math.floor(Math.log1p(-random.nextDouble()) / Math.log1p(-1.0 / mean)));
    }

    public static Entity create(ServerLevel level, Identifier type, Vec3 spawn, NexusProfile profile) {
        if (!supports(type)) return null;
        var fixed = settings(profile, type);
        var random = level.getRandom();
        String path = type.getPath();
        if (path.equals("item_frame") || path.equals("glow_item_frame")) return frame(level,type,spawn,profile);
        if (path.equals("experience_orb")) return new ExperienceOrb(level,spawn.x,spawn.y,spawn.z,
                geometric(fixed,100,10_000));
        if (path.equals("item")) return new ItemEntity(level,spawn.x,spawn.y,spawn.z,randomItem(level,spawn,profile));
        var entityType = BuiltInRegistries.ENTITY_TYPE.getValue(type);
        if (entityType == null) return null;
        Entity entity = entityType.create(level, EntitySpawnReason.EVENT);
        if (entity == null) return null;
        if (entity instanceof FallingBlockEntity falling) {
            var states = fallingStates();
            if (states.isEmpty()) return null;
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
            output.store("BlockState",BlockState.CODEC,states.get(fixed.nextInt(states.size())));
            output.putInt("Time",1); // The first native tick must not remove an unrelated world block.
            falling.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));
            falling.setHurtsEntities(2,40);
            spawn = sky(level,spawn);
            falling.setStartPos(BlockPos.containing(spawn));
        }
        if (entity instanceof PrimedTnt tnt) {
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
            output.putFloat("explosion_power",geometric(fixed,2,128));
            output.putShort("fuse",(short)geometric(fixed,80,1600));
            tnt.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));
        }
        if (path.equals("tnt_minecart")) spawn = sky(level,spawn);
        entity.setPos(spawn);
        if (entity instanceof ContainerEntity container) {
            var tables = level.getServer().reloadableRegistries().lookup().lookupOrThrow(Registries.LOOT_TABLE)
                    .listElements().map(holder -> holder.key()).filter(key -> key.identifier().getNamespace().equals("minecraft")
                            && key.identifier().getPath().startsWith("chests/"))
                    .sorted(java.util.Comparator.comparing(key -> key.identifier().toString())).toList();
            if (!tables.isEmpty()) {
                container.setContainerLootTable(tables.get(fixed.nextInt(tables.size())));
                container.setContainerLootTableSeed(random.nextLong());
            }
        }
        if (path.endsWith("_boat") || path.endsWith("_raft")) entity.setNoGravity(fixed.nextInt(8) == 0);
        if (entity instanceof ArmorStand stand) MobEquipmentScaling.equipNexusArmorStand(stand,fixed);
        if (entity instanceof MinecartSpawner cart) NexusEntitySpawning.configureSpawner(level,cart.getSpawner(),profile,spawn);
        if (entity instanceof AreaEffectCloud cloud) NexusProjectileSpawns.configureCloud(cloud,level,profile);
        if (entity instanceof EyeOfEnder eye) {
            eye.setItem(new ItemStack(Items.ENDER_EYE));
            eye.signalTo(strongholdTarget(profile,spawn));
        }
        return entity;
    }

    /** Exact native random-spread starts, whose portal biome is guaranteed by NexusBiomeSource. */
    static Vec3 strongholdTarget(NexusProfile profile, Vec3 origin) {
        int spacing=profile.strongholdSpacing();
        int gridX=Math.floorDiv((int)Math.floor(origin.x),spacing*16);
        int gridZ=Math.floorDiv((int)Math.floor(origin.z),spacing*16);
        Vec3 nearest=null;double best=Double.POSITIVE_INFINITY;
        // The current region's candidate is <sqrt(2)*spacing away. Regions beyond this
        // 5x5 square are >=2*spacing away, so no nearer candidate is omitted.
        for(int z=gridZ-2;z<=gridZ+2;z++)for(int x=gridX-2;x<=gridX+2;x++) {
            long packed=NexusBiomeSource.candidate(profile.seed(),spacing,profile.strongholdSeparation(),profile.strongholdSalt(),x,z);
            double bx=(int)packed*16.0+8,bz=(int)(packed>>>32)*16.0+8;
            if(Math.abs(bx)>29_999_984||Math.abs(bz)>29_999_984)continue;
            double dx=bx-origin.x,dz=bz-origin.z,distance=dx*dx+dz*dz;
            if(distance<best){best=distance;nearest=new Vec3(bx,profile.minY()+32,bz);}
        }
        if(nearest==null)throw new IllegalStateException("No Nexus stronghold candidate inside world bounds");
        return nearest;
    }

    private static Vec3 sky(ServerLevel level, Vec3 base) {
        return new Vec3(base.x, Math.min(level.getMaxY()-2,base.y+24),base.z);
    }

    /** Only native MODEL block states: custom Polymer/shader and block entity renderers are excluded. */
    static List<BlockState> fallingStates() {
        if (fallingStates == null) fallingStates = BuiltInRegistries.BLOCK.stream()
                .filter(block -> BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft"))
                .map(block -> block.defaultBlockState()).filter(state -> !state.isAir() && !state.hasBlockEntity()
                        && state.getRenderShape() == RenderShape.MODEL && state.getFluidState().isEmpty())
                .map(state -> state.hasProperty(BlockStateProperties.WATERLOGGED)
                        ? state.setValue(BlockStateProperties.WATERLOGGED,false) : state).toList();
        return fallingStates;
    }

    static ItemStack randomItem(ServerLevel level, Vec3 pos, NexusProfile profile) {
        var random = level.getRandom();
        if (random.nextInt(3) == 0) return artifact(level,pos,profile,false);
        if (items == null) items = BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR).toList();
        ItemStack stack = new ItemStack(items.get(random.nextInt(items.size())));
        if (stack.has(DataComponents.POTION_CONTENTS)) stack.set(DataComponents.POTION_CONTENTS,
                NexusProjectileSpawns.generatedPotionContents(level,profile,Identifier.withDefaultNamespace("item"),random));
        if (random.nextInt(4) == 0) {var input=stack;stack=NexusStructureAbilities.in(level,()->NexusArtifacts.rollLoot(input,level.getServer(),profile.qualityDepth(),random.nextDouble(),1));}
        return stack;
    }

    private static ItemStack artifact(ServerLevel level, Vec3 pos, NexusProfile profile, boolean requireArtifact) {
        var random = level.getRandom();
        var table = level.getServer().reloadableRegistries().getLootTable(NexusLoot.table(profile,BlockPos.containing(pos),false));
        var params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN,pos).create(LootContextParamSets.CHEST);
        for (int attempt=0;attempt<4;attempt++) {
            var drops = table.getRandomItems(params,random.nextLong()).stream()
                    .filter(stack -> !stack.isEmpty() && (!requireArtifact || NexusArtifacts.isArtifact(stack))).toList();
            if (!drops.isEmpty()) return drops.get(random.nextInt(drops.size())).copyWithCount(1);
        }
        return NexusStructureAbilities.in(level,()->NexusArtifacts.rollLoot(new ItemStack(Items.AMETHYST_SHARD),level.getServer(),profile.qualityDepth(),random.nextDouble(),1));
    }

    private static ItemFrame frame(ServerLevel level, Identifier type, Vec3 spawn, NexusProfile profile) {
        BlockPos origin = BlockPos.containing(spawn);
        // Native distance order finds the nearest valid surface, even if the original point was in air.
        for (BlockPos candidate : BlockPos.withinManhattan(origin,8)) {
            if (!level.hasChunkAt(candidate) || !level.hasChunkAt(candidate.offset(-1,0,-1))
                    || !level.hasChunkAt(candidate.offset(1,0,1))) continue;
            for (Direction direction : Direction.values()) {
                BlockPos support = candidate.relative(direction.getOpposite());
                if (!level.hasChunkAt(support) || !level.getBlockState(support).isFaceSturdy(level,support,direction)) continue;
                @SuppressWarnings("unchecked") var frameType = (EntityType<? extends ItemFrame>)BuiltInRegistries.ENTITY_TYPE.getValue(type);
                var frame = new ItemFrame(frameType,level,candidate.immutable(),direction);
                if (!frame.survives()) continue;
                frame.setItem(artifact(level,frame.position(),profile,true),false);
                return frame;
            }
        }
        return null;
    }
}
