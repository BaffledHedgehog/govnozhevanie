package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Agent-only native checks, called by the serial fixture on an already loaded test area. */
public final class NexusObjectChecks {
    public static void run(ServerLevel level,NexusProfile profile,Vec3 pos,List<String> checks) {
        require(level.hasChunkAt(BlockPos.containing(pos)),"object fixture must be loaded");
        var featureMaterials=NexusPalette.featureMaterials();
        require(featureMaterials==NexusPalette.featureMaterials()&&featureMaterials.size()>500,"immutable memoized broad feature palette");
        for(var block:List.of(Blocks.SAND,Blocks.WATER,Blocks.LAVA,Blocks.OAK_STAIRS,Blocks.RAIL,Blocks.TORCH,Blocks.TNT))
            require(featureMaterials.contains(block.defaultBlockState()),"feature material category excluded: "+block);
        for(var state:featureMaterials)require(!state.hasBlockEntity()&&!state.isAir(),"technical feature state excluded");
        checks.add("Feature materials: "+featureMaterials.size()+" default states, including liquids, gravity, stairs, rail, torch and TNT; no block entities");
        var placement=new net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement(
                profile.strongholdSpacing(),profile.strongholdSeparation(),
                net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType.LINEAR,profile.strongholdSalt());
        for(Vec3 origin:List.of(pos,new Vec3(-15001,pos.y,-34007),new Vec3(29999970,pos.y,-29999970))) {
            Vec3 target=NexusObjectSpawns.strongholdTarget(profile,origin);
            int gx=Math.floorDiv((int)Math.floor(origin.x),profile.strongholdSpacing()*16);
            int gz=Math.floorDiv((int)Math.floor(origin.z),profile.strongholdSpacing()*16);
            double best=Double.POSITIVE_INFINITY;boolean found=false;
            for(int z=gz-3;z<=gz+3;z++)for(int x=gx-3;x<=gx+3;x++) {
                var nativePos=placement.getPotentialStructureChunk(profile.seed(),x*profile.strongholdSpacing(),z*profile.strongholdSpacing());
                double bx=nativePos.x()*16.0+8,bz=nativePos.z()*16.0+8;
                if(Math.abs(bx)>29999984||Math.abs(bz)>29999984)continue;
                double dx=bx-origin.x,dz=bz-origin.z;best=Math.min(best,dx*dx+dz*dz);
                found|=target.x==bx&&target.z==bz;
            }
            double dx=target.x-origin.x,dz=target.z-origin.z;
            require(found&&Math.abs(best-dx*dx-dz*dz)<.001,"eye target is nearest native stronghold, including negative/border coords");
        }
        var ids=NexusObjectSpawns.allowedTypes();
        require(ids.stream().filter(id->id.getPath().endsWith("_boat")||id.getPath().endsWith("_raft")).count()==22,
                "all eleven boats and eleven chest boats");
        for(String forbidden:List.of("command_block_minecart","painting","mannequin","leash_knot","player",
                "fishing_bobber","item_display","block_display","text_display","ominous_item_spawner"))
            require(!NexusObjectSpawns.supports(Identifier.withDefaultNamespace(forbidden)),"excluded "+forbidden);
        for(var state:NexusObjectSpawns.fallingStates()) require(!state.hasBlockEntity()
                && state.getRenderShape()==RenderShape.MODEL
                && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft"),"native model pool");
        int created=0;
        for(var id:ids) {
            if(id.getPath().contains("frame"))continue;
            var entity=NexusObjectSpawns.create(level,id,pos,profile);
            require(entity!=null,"native factory "+id);
            require(level.getEntity(entity.getUUID())==null,"factory must not add "+id);
            if(entity instanceof FallingBlockEntity block)require(block.time==1 && block.getY()>pos.y,"safe sky falling block");
            if(entity instanceof ContainerEntity container)require(container.getContainerLootTable()!=null
                    && container.getContainerLootTable().identifier().getPath().startsWith("chests/"),"unopened native loot");
            if(entity instanceof ExperienceOrb orb)require(orb.getValue()>=1&&orb.getValue()<=10000,"orb value range");
            if(entity instanceof PrimedTnt tnt) {
                var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
                tnt.saveWithoutId(output);
                var tag=output.buildResult();
                require(tag.getFloatOr("explosion_power",4)>=1 && tnt.getFuse()>=1,"native TNT fields");
                var again=(PrimedTnt)NexusObjectSpawns.create(level,id,pos,profile);
                var second=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
                again.saveWithoutId(second);
                require(tnt.getFuse()==again.getFuse()&&tag.getFloatOr("explosion_power",4)
                        ==second.buildResult().getFloatOr("explosion_power",4),"TNT fixed per pool");
            }
            created++;
        }
        RandomSource random=RandomSource.create(8172);long sum=0;int samples=100000;
        for(int i=0;i<samples;i++)sum+=NexusObjectSpawns.geometric(random,100,10000);
        require((double)sum/samples>98&&(double)sum/samples<102,"geometric XP mean "+(double)sum/samples);
        // A temporary support verifies placement from air. No entity is inserted or item dropped.
        BlockPos support=BlockPos.containing(pos).offset(2,0,0);
        require(level.hasChunkAt(support),"frame support fixture loaded");
        var before=level.getBlockState(support);
        try {
            level.setBlock(support,Blocks.STONE.defaultBlockState(),2);
            for(String frameId:List.of("item_frame","glow_item_frame")) {
                var frame=(ItemFrame)NexusObjectSpawns.create(level,Identifier.withDefaultNamespace(frameId),pos,profile);
                require(frame!=null&&frame.survives()&&!frame.getItem().isEmpty()
                        &&NexusArtifacts.isArtifact(frame.getItem()),"anchored artifact "+frameId);
                require(level.getEntity(frame.getUUID())==null,"frame not inserted");
            }
        } finally {level.setBlock(support,before,2);}
        checks.add("Physical objects: "+created+" native factories, all 22 boats, unopened loot, fixed TNT/orbs, model states, anchored artifact frames and load-free native stronghold eye targets");
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
