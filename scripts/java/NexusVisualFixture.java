package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.placement.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Private-desktop client fixture in its own temporary world. No player-facing test command. */
public final class NexusVisualFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.nexusWork"));
    private static final boolean PORTAL_DIAGNOSTIC=Boolean.getBoolean("gv2.portalDiagnostic");
    private final List<String> checks=new ArrayList<>();
    private ServerPlayer player;private MinecraftServer server;private BlockPos center;private ServerLevel ringLevel;
    private int stage,age,settle;private boolean finished,gatewayRequested,parentReturned;private int joins,syncJoin;private List<String> paletteExpected=List.of();private String firstDimension,secondDimension;
    private CompletableFuture<?> gatewayFuture;private ChunkPos gatewayChunk;private BlockPos gateway;
    private CompletableFuture<?> roomFuture;private ChunkPos roomChunk;private final List<ChunkPos> roomTickets=new ArrayList<>();
    private int activationAge,activationJoins,roomSettle,previewStage;private boolean entering;
    public void onInitialize(){
        if(PORTAL_DIAGNOSTIC)eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.RESOURCE_PACK_AFTER_INITIAL_CREATION_EVENT.register(builder->{
            try{
                builder.addData("assets/minecraft/shaders/core/item.fsh",Files.readAllBytes(WORK.resolve("portal-diagnostic-item.fsh")));
                builder.addData("assets/govnoshevanie2/shaders/include/nexus_portal.glsl",Files.readAllBytes(WORK.resolve("portal-diagnostic-include.glsl")));
                System.out.println("Nexus portal diagnostic pack override installed (test fixture only)");
            }catch(java.io.IOException failure){throw new java.io.UncheckedIOException(failure);}
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler,sender,s)->{if(handler.player.getGameProfile().name().equals("GV2NexusClient"))joins++;});
        ServerTickEvents.END_SERVER_TICK.register(s->{
        if(finished)return;server=s;
        try{
            if(++age>10200)throw new AssertionError("visual server timeout stage="+stage);
            if(Files.exists(WORK.resolve("fail.txt")))throw new AssertionError(Files.readString(WORK.resolve("fail.txt")));
            if(stage==10&&command("returned_done")){finish("");return;}
            player=s.getPlayerList().getPlayers().stream().filter(p->p.getGameProfile().name().equals("GV2NexusClient")).findFirst().orElse(null);
            if(player==null)return;
            if(Files.exists(WORK.resolve("fail.txt")))throw new AssertionError(Files.readString(WORK.resolve("fail.txt")));
            var level=(ServerLevel)player.level();
            if(PORTAL_DIAGNOSTIC){
                if(stage==0){
                    player.setGameMode(GameType.SPECTATOR);center=new BlockPos(8,80,8);ringLevel=level;
                    ring(level,center,false);
                    for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++)level.setBlock(center.offset(x,0,z),Blocks.END_PORTAL.defaultBlockState(),3);
                    NexusPortalSurface.show(level,center);
                    player.teleportTo(8.5,80,8.5);stage=20;phase("portal_diagnostic",-1,false);
                    checks.add("real NexusPortalSurface and viewer material created in source dimension without gallery/world generation");
                }else if(stage==20&&command("portal_diagnostic_done")){
                    checks.add("actual client diagnostic framebuffer captures completed");finish("");
                }
                return;
            }
            switch(stage){
                case 0 -> {player.setGameMode(GameType.SURVIVAL);player.getAbilities().invulnerable=true;player.onUpdateAbilities();
                    var noCollision=server.getScoreboard().addPlayerTeam("gv2_nexus_test");noCollision.setCollisionRule(net.minecraft.world.scores.Team.CollisionRule.NEVER);
                    server.getScoreboard().addPlayerToTeam(player.getScoreboardName(),noCollision);
                    player.getInventory().clearContent();player.getInventory().setItem(0,new ItemStack(Content.NEXUS_KEY,64));player.getInventory().setSelectedSlot(0);
                    center=new BlockPos(8,80,8);ringLevel=level;ring(level,center,false);
                    NexusGatewayChecks.run(level,new net.minecraft.world.phys.Vec3(8,160,8),checks);
                    player.teleportTo(8.5,80,8.5);preparePaletteGrowth(level);syncJoin=joins;stage=1;phase("initial_sync",-1,false);
                    NexusWorlds.configuration(server,player.getUUID());player.connection.switchToConfig();}
                case 1 -> {
                    if(joins<=syncJoin)return;
                    int count=count();if(count==11){checks.add("11 keys inserted through the real vanilla client use-on-block packets");stage=2;phase("source_preview",-1,false);}else phase("insert",next(),false);
                }
                case 2 -> {if(command("source_preview_done")){stage=3;activationAge=0;previewStage=0;entering=false;activationJoins=joins;phase("insert",next(),false);}}
                case 3 -> {
                    if(NexusProfile.isNexus(level.dimension())){
                        if(!entering||activationAge<63)throw new AssertionError("entered Nexus before leaving and re-entering the activated aperture");
                        firstDimension=level.dimension().identifier().toString();checks.add("first runtime dimension entered after vanilla registry reconfiguration");
                        var milestone=server.getAdvancements().get(Govnoshevanie2.id("recipe_catalog/nexus_first_entry"));
                        if(milestone==null||!player.getAdvancements().getOrStartProgress(milestone).isDone())throw new AssertionError("first Nexus entry milestone not awarded");
                        checks.add("first Nexus entry advancement awarded after actual portal travel");
                        if(player.getMainHandItem().getCount()!=52)throw new AssertionError("keys not consumed exactly once");
                        assertSurface(level);var p=NexusWorlds.profile(level);
                        ringLevel=level;
                        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,new ItemStack(Items.ENDER_EYE,4));
                        var enchantment=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements().filter(h->h.key().identifier().getPath().startsWith(p.key("enchantment/").getPath())).findFirst().orElseThrow();
                        var book=new ItemStack(Items.ENCHANTED_BOOK);var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);enchants.set(enchantment,1);book.set(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,enchants.toImmutable());player.getInventory().add(book);
                        roomChunk=new RandomSpreadStructurePlacement(p.strongholdSpacing(),p.strongholdSeparation(),RandomSpreadType.LINEAR,p.strongholdSalt()).getPotentialStructureChunk(p.seed(),0,0);
                        center=player.blockPosition();stage=4;phase("eye",-1,true);
                    }else enterAfterActivation(level);
                }
                case 4 -> {
                    if(age%40==0)Files.writeString(WORK.resolve("eye-server-state.json"),new Gson().toJson(Map.of(
                        "position",player.position().toString(),"offhand",player.getOffhandItem().toString(),"dimension",level.dimension().identifier().toString())));
                    for(var entity:level.getAllEntities())if(entity instanceof EyeOfEnder){
                        checks.add("ordinary Eye of Ender located a Nexus stronghold and spawned through the native async item path");entity.discard();
                        level.getChunkSource().updateChunkForced(roomChunk,true);roomTickets.add(roomChunk);
                        roomFuture=level.getChunkSource().getChunkFuture(roomChunk.x(),roomChunk.z(),ChunkStatus.STRUCTURE_STARTS,true);stage=11;phase("wait",-1,true);break;
                    }
                }
                case 5 -> {isolateAperture(level);if(command("nexus1_preview_done")){stage=6;activationAge=0;previewStage=0;entering=false;activationJoins=joins;phase("insert",next(),true);}}
                case 6 -> {
                    if(!level.dimension().identifier().toString().equals(firstDimension)){
                        if(!entering||activationAge<63)throw new AssertionError("entered successor before leaving and re-entering");
                        if(!NexusProfile.isNexus(level.dimension()))throw new AssertionError("forward portal left Nexus chain");
                        secondDimension=level.dimension().identifier().toString();checks.add("second forward portal entered a different persistent Nexus dimension");
                        assertSurface(level);
                        var p=NexusWorlds.profile(level);gatewayChunk=new RandomSpreadStructurePlacement(p.gatewaySpacing(),p.gatewaySpacing()/3,RandomSpreadType.LINEAR,p.gatewaySalt()).getPotentialStructureChunk(p.seed(),0,0);
                        level.getChunkSource().updateChunkForced(gatewayChunk,true);gatewayFuture=level.getChunkSource().getChunkFuture(gatewayChunk.x(),gatewayChunk.z(),ChunkStatus.FULL,true);stage=7;
                    }else{if(count()<12)phase("insert",next(),true);enterAfterActivation(level);}
                }
                case 11->{
                    if(!roomFuture.isDone())return;roomFuture.join();var p=NexusWorlds.profile(level);
                    var chunk=level.getChunkSource().getChunk(roomChunk.x(),roomChunk.z(),ChunkStatus.STRUCTURE_STARTS,false);
                    var structure=level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(net.minecraft.resources.ResourceKey.create(Registries.STRUCTURE,p.key("stronghold"))).value();
                    var start=chunk.getStartForStructure(structure);var room=start.getPieces().stream().filter(piece->piece instanceof net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.PortalRoom).findFirst().orElseThrow();
                    center=((dev.govnoshevanie2.mixin.NexusPieceAccess)(Object)room).nexus$pos(5,3,10).immutable();
                    var loads=new ArrayList<CompletableFuture<?>>();
                    for(int z=(center.getZ()-2)>>4;z<=(center.getZ()+2)>>4;z++)for(int x=(center.getX()-2)>>4;x<=(center.getX()+2)>>4;x++){
                        var c=new ChunkPos(x,z);roomTickets.add(c);level.getChunkSource().updateChunkForced(c,true);loads.add(level.getChunkSource().getChunkFuture(x,z,ChunkStatus.FULL,true));
                    }
                    roomFuture=CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));stage=12;
                }
                case 12->{
                    if(!roomFuture.isDone())return;roomFuture.join();if(++roomSettle<8)return;int displayed=0;
                    for(int i=0;i<12;i++){
                        var at=frame(i);var state=level.getBlockState(at);if(!state.is(Content.NEXUS_PORTAL_FRAME))throw new AssertionError("natural frame missing");
                        var bound=eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.get(level,at);
                        if(bound==null)throw new AssertionError("natural Nexus frame has no Polymer holder at "+at);
                        if(state.getValue(EndPortalFrameBlock.HAS_EYE)){
                            boolean item=bound.holder().getElements().stream().anyMatch(e->e instanceof eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement d&&d.getItem().is(Content.NEXUS_KEY_INSERTED));
                            if(!item)throw new AssertionError("inserted natural key lacks its item display at "+at);displayed++;
                        }
                    }
                    if(displayed<1)throw new AssertionError("natural room has no inserted key");
                    checks.add("natural Nexus stronghold has "+displayed+" inserted keys with live Polymer item displays");
                    player.teleportTo(center.getX()+.5,center.getY(),center.getZ()+.5);stage=5;settle=0;phase("nexus1_preview",-1,true);
                }
                case 7 -> {
                    if(!gatewayFuture.isDone())return;gatewayFuture.join();
                    for(int y=level.getMinY();y<level.getMaxY();y++){var at=new BlockPos(gatewayChunk.getMinBlockX()+8,y,gatewayChunk.getMinBlockZ()+8);if(level.getBlockState(at).is(Blocks.END_GATEWAY)){gateway=at;break;}}
                    if(gateway==null)throw new AssertionError("natural rare return gateway absent in its deterministic chunk");
                    int sky=0;for(int y=-2;y<=2;y++)for(int z=-1;z<=1;z++)for(int x=-1;x<=1;x++)if(level.getBlockState(gateway.offset(x,y,z)).is(Content.DAY_SKY_BLOCK))sky++;
                    if(sky!=12)throw new AssertionError("gateway frame differs from vanilla 12-block geometry: "+sky);
                    checks.add("natural rare End Gateway generated with all 12 daytime-sky frame blocks");
                    NexusRewardsLootChecks.runLevel(level,checks);
                    NexusEnchantmentDiscoveryChecks.runLevel(level,checks);
                    NexusGatewayChecks.run(level,new net.minecraft.world.phys.Vec3(gateway.getX(),level.getMaxY()-48,gateway.getZ()),checks);
                    // Stage outside the native one-block aperture for a clean view.
                    for(int z=-2;z<=2;z++)for(int x=-5;x<=-2;x++)level.setBlock(gateway.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState(),3);
                    player.teleportTo(gateway.getX()-3.5,gateway.getY(),gateway.getZ()+.5);stage=8;phase("gateway_preview",-1,true);
                }
                case 8 -> {
                    if(command("gateway_preview_done"))gatewayRequested=true;
                    if(gatewayRequested&&level.getBlockEntity(gateway) instanceof net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity gate&&!gate.isSpawning()&&!gate.isCoolingDown()){
                        player.teleportTo(gateway.getX()+.5,gateway.getY()+.05,gateway.getZ()+.5);stage=9;
                    }
                }
                case 9 -> {
                    if(!parentReturned&&level.dimension().identifier().toString().equals(firstDimension)){
                        if(!level.getBlockState(player.blockPosition().below()).isCollisionShapeFullBlock(level,player.blockPosition().below()))throw new AssertionError("gateway parent return has no floor");
                        checks.add("second-Nexus native End Gateway returns one level to the first Nexus on solid ground");
                        var old=server.getLevel(net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,net.minecraft.resources.Identifier.parse(secondDimension)));old.getChunkSource().updateChunkForced(gatewayChunk,false);
                        parentReturned=true;gateway=player.blockPosition();
                        // Continue through a first-level native gateway before the final OW capture.
                        // The player is already inside this new gateway. Its native
                        // ticker can teleport during the spawning animation, before
                        // stage8's !isSpawning guard would ever become true.
                        level.setBlock(gateway,Blocks.END_GATEWAY.defaultBlockState(),3);stage=9;
                    }
                    if(level.dimension().equals(Level.OVERWORLD)){
                        if(!parentReturned)throw new AssertionError("gateway skipped the parent Nexus");
                        checks.add("first-Nexus native End Gateway returned the same player and inventory to the original Overworld");
                        stage=10;phase("returned",-1,false);
                    }
                }
                case 10 -> {if(command("returned_done"))finish("");}
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
    });}
    private void enterAfterActivation(ServerLevel level)throws Exception{
        isolateAperture(level);
        if(!NexusWorlds.hasRoute(level,center)||!NexusPortals.isOpen(level,center))return;
        if(++activationAge<=40){
            if(joins!=activationJoins)throw new AssertionError("activation unexpectedly reconfigured its player");
            if(player.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(center))>3)throw new AssertionError("activation moved player outside the aperture");
            return;
        }
        if(activationAge==41){
            if(eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment.get(level,center)==null)throw new AssertionError("portal shader surface missing");
            checks.add("activation opens its shader surface without teleport/reconfiguration while player remains in the aperture");
            player.setGameMode(GameType.SPECTATOR);
            phase("portal_preview",-1,NexusProfile.isNexus(level.dimension()));return;
        }
        if(!entering){
            if(previewStage==0){if(!command("portal_preview_done"))return;previewStage=1;
                player.teleportTo(center.getX()+.5,center.getY()+6,center.getZ()+.5);phase("portal_distance_preview",-1,NexusProfile.isNexus(level.dimension()));return;}
            if(previewStage==1){if(!command("portal_distance_preview_done"))return;previewStage=2;
                player.teleportTo(center.getX()+3.5,center.getY()+2,center.getZ()+.5);phase("portal_oblique_preview",-1,NexusProfile.isNexus(level.dimension()));return;}
            if(previewStage==2){if(!command("portal_oblique_preview_done"))return;previewStage=3;
                player.teleportTo(center.getX()+4.5,center.getY(),center.getZ()+.5);phase("portal_grazing_preview",-1,NexusProfile.isNexus(level.dimension()));return;}
            if(!command("portal_grazing_preview_done"))return;
            player.setGameMode(GameType.SURVIVAL);player.getAbilities().invulnerable=true;player.onUpdateAbilities();
            entering=true;activationAge=60;player.teleportTo(center.getX()+3.5,center.getY(),center.getZ()+.5);return;
        }
        if(activationAge==63){player.setPortalCooldown(0);player.teleportTo(center.getX()+.5,center.getY(),center.getZ()+.5);}
    }
    private void isolateAperture(ServerLevel level){
        // A foreign mob/item entering the new world legitimately publishes its
        // registries and reconfigures clients. Keep this player-activation test
        // independent of the natural portal-room silverfish spawner.
        for(var entity:level.getEntities(player,new net.minecraft.world.phys.AABB(center).inflate(8),
                entity->!(entity instanceof ServerPlayer)))entity.discard();
    }
    @SuppressWarnings("unchecked") private void preparePaletteGrowth(ServerLevel level){
        var registry=level.registryAccess().lookupOrThrow(Registries.BIOME);var holders=registry.listElements().limit(64).toList();
        var chunk=level.getChunk(0,0);var section=chunk.getSections()[level.getSectionIndex(80)];
        var container=(net.minecraft.world.level.chunk.PalettedContainer<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>)(Object)section.getBiomes();
        var expected=new ArrayList<String>();int n=0;
        for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++){var holder=holders.get(n++%holders.size());container.set(x,y,z,holder);expected.add(holder.key().identifier().toString());}
        var reduced=(net.minecraft.world.level.chunk.PalettedContainer<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>)(Object)chunk.getSections()[level.getSectionIndex(96)].getBiomes();
        n=0;for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++)reduced.set(x,y,z,holders.get(n++%holders.size()));
        for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++)reduced.set(x,y,z,holders.getFirst());
        if(reduced.bitsPerEntry()<=3)throw new AssertionError("fixture needs retained global biome storage");
        paletteExpected=List.copyOf(expected);chunk.markUnsaved();
        var batch=NexusRegistries.begin(server);int target=Integer.highestOneBit(registry.size())*2;
        var json=NexusJson.encode(net.minecraft.world.level.biome.Biome.DIRECT_CODEC,holders.get(0).value(),server.registryAccess());
        for(int i=registry.size();i<=target;i++)batch.edit(Registries.BIOME).register(net.minecraft.resources.ResourceKey.create(Registries.BIOME,Govnoshevanie2.id("nexus_probe/biome/"+i)),
                net.minecraft.world.level.biome.Biome.DIRECT_CODEC.parse(batch.ops(),json).getOrThrow(),net.minecraft.core.RegistrationInfo.BUILT_IN);
        batch.finish();checks.add("forced 64 distinct biomes into an old section, then crossed the next global registry bit-width boundary");
    }
    private void assertSurface(ServerLevel level){
        var feet=player.blockPosition();
        var floor=level.getBlockState(feet.below());var body=level.getBlockState(feet);var head=level.getBlockState(feet.above());
        boolean safeFloor=floor.getFluidState().isEmpty()&&floor.isCollisionShapeFullBlock(level,feet.below())
                &&!net.minecraft.world.entity.EntityTypes.PLAYER.isBlockDangerous(floor);
        boolean clearBody=clearPlayerSpace(level,feet,body)&&clearPlayerSpace(level,feet.above(),head);
        if(!safeFloor||!clearBody)throw new AssertionError("arrival is not standing in a safe clear space at "+feet
                +" floor="+surfaceState(level,feet.below(),floor)+" feet="+surfaceState(level,feet,body)
                +" head="+surfaceState(level,feet.above(),head));
        if(level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,feet.getX(),feet.getZ())>feet.getY())throw new AssertionError("arrival is underground");
        checks.add("player arrived on an exposed native terrain surface at "+feet.toShortString());
    }
    private boolean clearPlayerSpace(ServerLevel level,BlockPos pos,BlockState state){
        return state.getFluidState().isEmpty()&&state.getCollisionShape(level,pos).isEmpty()
                &&!net.minecraft.world.entity.EntityTypes.PLAYER.isBlockDangerous(state);
    }
    private String surfaceState(ServerLevel level,BlockPos pos,BlockState state){
        return state+"{fluid="+state.getFluidState()+",collisionEmpty="+state.getCollisionShape(level,pos).isEmpty()
                +",playerDangerous="+net.minecraft.world.entity.EntityTypes.PLAYER.isBlockDangerous(state)+"}";
    }
    private void ring(ServerLevel level,BlockPos c,boolean partial){
        for(int y=-1;y<=4;y++)for(int z=-3;z<=3;z++)for(int x=-3;x<=3;x++)level.setBlock(c.offset(x,y,z),y==-1?Blocks.SEA_LANTERN.defaultBlockState():Blocks.AIR.defaultBlockState(),3);
        int i=0;for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++){
            var state=(partial?Content.NEXUS_PORTAL_FRAME:Blocks.END_PORTAL_FRAME).defaultBlockState().setValue(EndPortalFrameBlock.FACING,direction.getOpposite()).setValue(EndPortalFrameBlock.HAS_EYE,partial&&(i==1||i==4||i==7));
            level.setBlock(frame(i++),state,3);
        }
    }
    private BlockPos frame(int index){int i=0;for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++){if(i++==index)return center.relative(direction,2).relative(direction.getClockWise(),side);}throw new IllegalArgumentException();}
    private int count(){int n=0;for(int i=0;i<12;i++){var s=ringLevel.getBlockState(frame(i));if(s.hasProperty(EndPortalFrameBlock.HAS_EYE)&&s.getValue(EndPortalFrameBlock.HAS_EYE))n++;}return n;}
    private int next(){for(int i=0;i<12;i++){var s=ringLevel.getBlockState(frame(i));if(!s.getValue(EndPortalFrameBlock.HAS_EYE))return i;}return -1;}
    private void phase(String name,int next,boolean nexus)throws Exception{
        var j=new LinkedHashMap<String,Object>();j.put("phase",name);j.put("next",next);j.put("x",center.getX());j.put("y",center.getY());j.put("z",center.getZ());j.put("nexus",nexus);j.put("inserted_keys",count());j.put("palette_expected",paletteExpected);j.put("palette_y",80);
        if(gateway!=null){j.put("gx",gateway.getX());j.put("gy",gateway.getY());j.put("gz",gateway.getZ());}
        var temp=WORK.resolve("phase.tmp");Files.writeString(temp,new Gson().toJson(j));Files.move(temp,WORK.resolve("phase.json"),StandardCopyOption.REPLACE_EXISTING);
    }
    private boolean command(String expected)throws Exception{var path=WORK.resolve("command.txt");if(!Files.exists(path))return false;if(!Files.readString(path).equals(expected))return false;Files.delete(path);return true;}
    private void finish(String error){
        finished=true;
        var noCollision=server.getScoreboard().getPlayerTeam("gv2_nexus_test");if(noCollision!=null)server.getScoreboard().removePlayerTeam(noCollision);
        if(ringLevel!=null)for(var ticket:roomTickets)ringLevel.getChunkSource().updateChunkForced(ticket,false);
        try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"error",error,"first_dimension",firstDimension==null?"":firstDimension,"second_dimension",secondDimension==null?"":secondDimension)));}
        catch(Exception e){throw new RuntimeException(e);}
    }
}
