package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native ServerPlayerGameMode checks for block interactions preceding generic item use. */
public final class BlockUsePriorityProbe implements ModInitializer {
    private static final BlockPos POS = new BlockPos(-604, 211, 568);
    private ServerLevel level; private ServerPlayer player; private ProbePackets packets; private boolean done, forced;
    private Cow target;
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> original = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level=server.overworld(); int cx=POS.getX()>>4,cz=POS.getZ()>>4;
            forced=!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(cx,cz));
            if(forced)level.setChunkForced(cx,cz,true); level.getChunk(cx,cz);
            var profile=new GameProfile(UUID.randomUUID(),"GV2UsePriority");ProbeActors.create(level,profile);
            player=new ServerPlayer(server,level,profile,net.minecraft.server.level.ClientInformation.createDefault());
            packets=new ProbePackets(player);player.initInventoryMenu();player.setPos(POS.getX()+.5,POS.getY(),POS.getZ()+2.5);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{if(!done&&player!=null)run(server);});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(server,new AssertionError("server stopped before block-use probe"));});
    }
    private void run(net.minecraft.server.MinecraftServer server) {
        try {
            Item[] tools={Content.RESONATOR,Content.RONIN_KATANA,Content.GOODWILL_SCEPTER,Content.CARTOGRAPHER_BAG,Content.SURVEILLANCE_CAMERA};
            Block[] blocks={Blocks.OAK_TRAPDOOR,Blocks.OAK_DOOR,Blocks.STONE_BUTTON,Blocks.CHEST};
            String[] blockNames={"trapdoor","door","button","chest"};
            for(int i=0;i<tools.length;i++) for(int j=0;j<blocks.length;j++) {
                player.closeContainer();
                for(String group:List.of("resonator","ronin_katana","goodwill_scepter"))player.getCooldowns().removeCooldown(Govnoshevanie2.id(group));
                player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(tools[i]));
                BlockPos at=POS.offset(j*2,0,0); snapshot(at); snapshot(at.below()); snapshot(at.south()); snapshot(at.above());
                if(blocks[j] instanceof DoorBlock)level.setBlock(at.below(),Blocks.STONE.defaultBlockState(),3);
                if(blocks[j] instanceof ButtonBlock){level.setBlock(at.below(),Blocks.STONE.defaultBlockState(),3);level.setBlock(at.south(),Blocks.STONE.defaultBlockState(),3);}
                level.setBlock(at,blocks[j].defaultBlockState(),3);
                if(blocks[j] instanceof DoorBlock) level.setBlock(at.above(),blocks[j].defaultBlockState().setValue(DoorBlock.HALF,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),3);
                player.setPos(at.getX()+.5,at.getY()+.5,at.getZ()+2.5);player.setYRot(180);player.setXRot(0);
                var before=level.getBlockState(at);
                var hit=new BlockHitResult(Vec3.atCenterOf(at),Direction.NORTH,at,false);
                packets.sent.clear();
                var result=player.gameMode.useItemOn(player,level,player.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
                check(result.consumesAction(),tools[i]+" preserves native "+blockNames[j]+" interaction ("+result+")");
                check(level.getBlockState(at)!=before || j==3 && player.containerMenu!=player.inventoryMenu,
                        "native "+blockNames[j]+" responds before "+tools[i]);
                if(i<3) check(!player.getCooldowns().isOnCooldown(player.getMainHandItem()),tools[i]+" does not activate on handled "+blockNames[j]);
                if(j<3) check(player.containerMenu==player.inventoryMenu,tools[i]+" does not open its UI on handled "+blockNames[j]);
                if(i==4) check(packets.sent.stream().noneMatch(ClientboundShowDialogPacket.class::isInstance),"camera does not open its view on handled "+blockNames[j]);
            }
            BlockPos stone=POS; snapshot(stone);level.setBlock(stone,Blocks.STONE.defaultBlockState(),3);
            target=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);target.setNoAi(true);target.setNoGravity(true);
            target.setPos(stone.getX()+.5,stone.getY()+.5,stone.getZ()-2.0);level.addFreshEntity(target);
            for(Item tool:tools) {
                player.closeContainer(); for(String group:List.of("resonator","ronin_katana","goodwill_scepter"))player.getCooldowns().removeCooldown(Govnoshevanie2.id(group));
                player.setPos(stone.getX()+.5,stone.getY()+.5,stone.getZ()+2.5);player.setYRot(180);player.setXRot(0);
                player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(tool)); packets.sent.clear();
                var result=player.gameMode.useItemOn(player,level,player.getMainHandItem(),InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(stone),Direction.NORTH,stone,false));
                check(result.consumesAction(),"plain stone falls through to "+tool+" item use");
                if(tool==Content.RESONATOR||tool==Content.RONIN_KATANA||tool==Content.GOODWILL_SCEPTER)
                    check(player.getCooldowns().isOnCooldown(player.getMainHandItem()),tool+" activates on plain stone");
                if(tool==Content.CARTOGRAPHER_BAG)check(player.containerMenu!=player.inventoryMenu,"bag opens on plain stone");
                if(tool==Content.SURVEILLANCE_CAMERA)check(packets.sent.stream().anyMatch(ClientboundShowDialogPacket.class::isInstance),"camera opens on plain stone");
            }
            finish(server,null);
        } catch(Throwable failure) { finish(server,failure); }
    }
    private void check(boolean ok,String message){(ok?checks:failures).add(message);}
    private void snapshot(BlockPos pos){original.putIfAbsent(pos,level.getBlockState(pos)); if(level.getBlockEntity(pos) instanceof ChestBlockEntity)original.putIfAbsent(pos,Blocks.AIR.defaultBlockState());}
    private void finish(net.minecraft.server.MinecraftServer server,Throwable error){
        if(done)return;done=true;if(error!=null)failures.add(error.toString());
        for(var entry:original.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
        if(target!=null)target.discard();
        if(forced)level.setChunkForced(POS.getX()>>4,POS.getZ()>>4,false);if(player!=null)player.discard();
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures)));}catch(Exception e){throw new RuntimeException(e);}
    }
}
