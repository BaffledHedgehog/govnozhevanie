package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static dev.govnoshevanie2.NexusAbility.*;

/** Real legacy programs and typed teleport calls, with native collision/liquid rejection. */
final class NexusTeleportChecks {
    static void run(MinecraftServer server,List<String> checks) {
        var level=server.overworld();level.getChunk(0,0);
        var actor=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2Teleport"));
        var saved=new LinkedHashMap<BlockPos,BlockState>();
        Vec3 origin=new Vec3(8.5,121,8.5);
        var item=Items.DIAMOND_PICKAXE.getDefaultInstance();item.setDamageValue(117);
        var before=item.copy();
        try {
            for(int x=1;x<=15;x++)for(int z=1;z<=15;z++)for(int y=120;y<=125;y++){
                var pos=new BlockPos(x,y,z);
                require(level.getBlockEntity(pos)==null,"teleport fixture must not replace a block entity");
                saved.put(pos,level.getBlockState(pos));
                level.setBlock(pos,(y==120?Blocks.STONE:Blocks.AIR).defaultBlockState(),2);
            }
            actor.setPos(origin);actor.getInventory().setItem(0,item);
            require(!actor.randomTeleport(9.5,124,8.5,false,BlockState::canOcclude),
                    "native counterexample no longer rejects ordinary stone support");
            for(float radius:new float[]{.6702f,4.721f}){
                var program=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("blink",radius,20)),1);
                for(int seed=0;seed<32;seed++){
                    actor.setPos(origin);level.getRandom().setSeed(104729L+seed);
                    program.applyAction(level,actor,actor,actor.position());
                    require(actor.position().distanceToSqr(origin)>1e-8,"saved action blink did not move on ordinary stone: "+radius+" / "+seed);
                    require(Math.abs(actor.getX()-origin.x)<=radius+1e-5&&Math.abs(actor.getZ()-origin.z)<=radius+1e-5,
                            "saved blink exceeded its horizontal radius");
                    require(LoadedCollisionView.isClear(level,actor,actor.getBoundingBox()),"saved blink moved into collision");
                }
                actor.setPos(origin);level.getRandom().setSeed(65431);
                program.apply(level,1,new EnchantedItemInUse(item,EquipmentSlot.MAINHAND,actor),actor,origin);
                require(actor.position().distanceToSqr(origin)>1e-8,"native generated enchantment blink did not move");
            }
            checks.add("Actual saved/native blink: both reported radii move on ordinary stone across64 seeded uses; native predicate counterexample proves previous rejection bug");
            for(var kind:List.of(Kind.TELEPORT,Kind.BLINK)){
                actor.setPos(origin);
                var action=new ActionSpec(kind,Identifier.withDefaultNamespace("stone"),new Parameters(1,20,1,1));
                NexusAbilityEffects.apply(action,actor,actor,new Vec3(12.5,125,8.5),item);
                require(Math.abs(actor.getX()-12.5)<1e-6&&Math.abs(actor.getY()-121)<1e-6,"typed teleport did not resolve actual grounded landing: "+kind);
            }
            actor.setPos(origin);
            for(int y=121;y<=124;y++)level.setBlock(new BlockPos(11,y,8),Blocks.STONE.defaultBlockState(),2);
            require(!NexusTeleports.grounded(level,actor,new Vec3(11.5,122,8.5))&&actor.position().equals(origin),"solid destination accepted");
            for(int y=121;y<=122;y++)level.setBlock(new BlockPos(13,y,8),Blocks.WATER.defaultBlockState(),2);
            require(!NexusTeleports.grounded(level,actor,new Vec3(13.5,124,8.5))&&actor.position().equals(origin),"liquid destination accepted");
            level.setBlock(new BlockPos(14,120,8),Blocks.MAGMA_BLOCK.defaultBlockState(),2);
            require(!NexusTeleports.grounded(level,actor,new Vec3(14.5,124,8.5)),"damaging support accepted");
            int loaded=level.getChunkSource().getLoadedChunksCount();
            require(!NexusTeleports.grounded(level,actor,new Vec3(20000000,124,20000000)),"unloaded destination accepted");
            require(loaded==level.getChunkSource().getLoadedChunksCount(),"teleport forced destination chunks to load");
            require(net.minecraft.world.item.ItemStack.isSameItemSameComponents(before,actor.getInventory().getItem(0)),"teleport changed/lost carried item components");
            checks.add("Actual typed TELEPORT/BLINK land safely; walls, fluids, damaging support and unloaded chunks reject without movement, chunk loads or item changes");
        } finally {
            actor.getInventory().clearContent();actor.discard();
            saved.forEach((pos,state)->level.setBlock(pos,state,2));
        }
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
