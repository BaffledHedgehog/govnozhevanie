package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Console-only fixture for native dialog FPV, own body, genuine unload/reload and lease release. */
public final class SurveillanceClientFixture implements ModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.surveillanceWork"));
    private final Map<String,Object> checks=new LinkedHashMap<>();
    private final List<ItemStack> inventory=new ArrayList<>();
    private final Map<Long,Boolean> forced=new LinkedHashMap<>();
    private final Map<ServerLevel,Boolean> crossForces=new IdentityHashMap<>();
    private final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private ServerLevel level,crossLevel;private ServerPlayer player;private Cow cow,floorCow;private UUID cowId;private String bug;
    private Vec3 oldPos;private float oldYaw,oldPitch,oldHealth;private boolean oldGravity;private GameType oldMode;
    private int age,stage,stageAge;private boolean done,prepared,nearWatched,farWatched;private Vec3 home;
    private Float watchingBodyYaw;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish("server_stopped_early");});
    }
    private void tick(MinecraftServer server) {
        if(done)return;
        try {
            if(++age>2400)throw new AssertionError("surveillance fixture timeout stage="+stage);
            if(player==null) {
                player=server.getPlayerList().getPlayerByName("GV2CameraTest");if(player==null)return;
                level=player.level();setup();prepared=true;return;
            }
            if(!prepared)return;
            stageAge++;
            require(player.position().distanceToSqr(home)<.001,"server_body_stays_home");
            require(player.getCamera()==player,"server_camera_stays_on_real_body");
            require(player.gameMode.getGameModeForPlayer()==GameType.SURVIVAL,"server_preserves_survival_gameplay");
            var sender=RemoteSurveillanceView.observer(player);
            var flow=(dev.govnoshevanie2.mixin.SurveillanceViewMixin.ChunkFlowAccess)(Object)
                    (sender==null?player.connection.chunkSender:sender.connection.chunkSender);
            require(flow.gv2$unacknowledged()>=0,"chunk_acknowledgement_window_stays_nonnegative");
            if(RemoteSurveillanceView.active(player)) {
                if(watchingBodyYaw==null)watchingBodyYaw=player.getYRot();
                require(Math.abs(player.getYRot()-watchingBodyYaw)<.01,"free_look_does_not_rotate_real_body");
            } else watchingBodyYaw=null;
            if(floorCow!=null&&stageAge>25&&!checks.containsKey("lodestone_floor_releases_bug")) {
                require(SurveillanceCameras.bug(floorCow)==null,"lodestone_floor_releases_bug");
                require(!floorCow.isPersistenceRequired(),"release_restores_original_mob_persistence");
                require(nearbyBugs(floorCow)==1,"lodestone_floor_drops_exactly_one_bug");
            }
            if(stage==0) {
                if(stageAge>300&&!nearWatched)throw new AssertionError("near camera was not activated by native dialog click");
                if(RemoteSurveillanceView.active(player))nearWatched=true;
                if(nearWatched && Files.exists(work.resolve("near-returned.flag"))&&!RemoteSurveillanceView.active(player)) {
                    checks.put("near_shift_return",true);
                    require(RemoteSurveillanceView.leaseCount()==0,"near_shift_releases_all_view_leases");
                    // A shared card imports once, then export removes access and returns that card.
                    var camera=player.getMainHandItem();var second=new ItemStack(Content.SURVEILLANCE_CAMERA);
                    var link=SurveillanceCameras.data(server).links.get(bug);var card=SurveillanceCameras.card(link);
                    var cardCustom=card.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
                    require(card.get(SurveillanceCameras.CARD).equals(bug)&&cardCustom.contains("installed_at")&&cardCustom.contains("name")
                                    &&card.get(net.minecraft.core.component.DataComponents.LORE).lines().size()>=4,
                            "physical_card_persists_target_name_install_time_and_lore");
                    require(SurveillanceCameras.importCard(player,second,card)&&card.isEmpty()
                                    &&second.get(SurveillanceCameras.ENTRIES).contains(bug),"access_card_imports_and_consumes_one");
                    var duplicate=SurveillanceCameras.card(link);
                    require(!SurveillanceCameras.importCard(player,second,duplicate)&&duplicate.getCount()==1,
                            "duplicate_camera_import_keeps_the_physical_card");
                    var savedSlots=new ArrayList<ItemStack>();for(int slot=0;slot<36;slot++)savedSlots.add(player.getInventory().getItem(slot).copy());
                    for(int slot=0;slot<36;slot++)player.getInventory().setItem(slot,new ItemStack(net.minecraft.world.item.Items.STONE,64));
                    require(SurveillanceCameras.exportCard(player,second,bug)&&!second.getOrDefault(SurveillanceCameras.ENTRIES,List.of()).contains(bug),
                            "export_removes_camera_access");
                    var exportedCards=level.getEntitiesOfClass(ItemEntity.class,player.getBoundingBox().inflate(5),item->item.getItem().is(Content.ENTITY_TRACKING_CARD)
                            &&bug.equals(item.getItem().get(SurveillanceCameras.CARD)));
                    var exported=exportedCards.stream().findFirst().orElse(null);
                    require(exported!=null&&exportedCards.stream().mapToInt(item->item.getItem().getCount()).sum()==1,
                            "full_inventory_export_drops_one_physical_card");
                    var exportedStack=exported.getItem();var exportedCustom=exportedStack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
                    require(exportedCustom.contains("installed_at")&&exportedCustom.contains("name")
                                    &&exportedStack.get(net.minecraft.core.component.DataComponents.LORE).lines().size()>=4,
                            "exported_card_retains_installation_metadata");
                    for(int slot=0;slot<36;slot++)player.getInventory().setItem(slot,savedSlots.get(slot));
                    require(SurveillanceCameras.importCard(player,second,exportedStack)&&exportedStack.isEmpty()
                                    &&second.get(SurveillanceCameras.ENTRIES).contains(bug),"exported_card_reimports_once");
                    exported.discard();player.inventoryMenu.broadcastFullState();
                    player.setItemInHand(InteractionHand.MAIN_HAND,camera);player.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
                    force(256,0);level.getChunk(256,0);cow.setPos(4100.5,250,14.5);SurveillanceCameras.remember(cow);
                    level.getChunkSource().move(player);cowId=cow.getUUID();
                    level.setChunkForced(256,0,false);stage=1;stageAge=0;write("waiting-unload.flag",Map.of());
                }
            } else if(stage==1) {
                if(level.getEntity(cowId)==null) {
                    require(SurveillanceCameras.data(server).links.containsKey(bug),"unload_preserves_bug_link");
                    require(SurveillanceCameras.data(server).links.get(bug).position().pos().getX()==4100,"unload_preserves_last_global_position");
                    cow=null;stage=2;stageAge=0;write("far-ready.json",Map.of("x",4100.5,"y",250,"z",14.5,"uuid",cowId.toString()));
                }
                if(stageAge>900)throw new AssertionError("target chunk did not genuinely unload");
            } else if(stage==2) {
                if(RemoteSurveillanceView.active(player)) {
                    var loaded=level.getEntity(cowId);
                    if(loaded instanceof Cow found) {cow=found;farWatched=true;require(bug.equals(SurveillanceCameras.bug(found)),"watch_loads_same_persisted_bug_uuid");}
                }
                if(farWatched&&Files.exists(work.resolve("far-returned.flag"))&&!RemoteSurveillanceView.active(player)) {
                    checks.put("far_shift_return",true);
                    require(RemoteSurveillanceView.leaseCount()==0,"far_shift_releases_all_view_leases");
                    force(256,0);level.getChunk(256,0);stage=3;stageAge=0;
                }
            } else if(stage==3) {
                var reloaded=level.getEntity(cowId);
                if(stageAge>=20 && reloaded instanceof Cow found && !found.isRemoved()) {
                    cow=found;moveAcross(server.getLevel(Level.NETHER),"nether-ready.json");stage=4;stageAge=0;
                }
            } else if(stage==4) {
                if(Files.exists(work.resolve("nether-returned.flag"))&&!RemoteSurveillanceView.active(player)) {
                    require(RemoteSurveillanceView.leaseCount()==0,"nether_return_releases_view_leases");
                    require(crossLevel.players().stream().noneMatch(p->p instanceof SurveillanceObserver),"nether_return_removes_native_recipient");
                    moveAcross(server.getLevel(Level.END),"end-ready.json");stage=5;stageAge=0;
                }
            } else if(stage==5) {
                if(Files.exists(work.resolve("end-watched.flag"))&&RemoteSurveillanceView.active(player)) {
                    require(player.level()==level,"cross_dimension_view_preserves_real_body_dimension");
                    require(server.getPlayerList().getPlayers().stream().noneMatch(p->p instanceof SurveillanceObserver),"remote_recipient_never_enters_player_list");
                    int before=nearbyBugs(cow);cow.hurtServer(crossLevel,crossLevel.damageSources().genericKill(),10000);
                    require(SurveillanceCameras.bug(cow)==null&&!SurveillanceCameras.data(server).links.containsKey(bug),"death_releases_bug_and_link");
                    require(nearbyBugs(cow)==before+1,"death_drops_one_tracking_bug");
                    require(!RemoteSurveillanceView.active(player)&&RemoteSurveillanceView.leaseCount()==0,"remote_target_death_returns_and_releases_leases");
                    require(crossLevel.players().stream().noneMatch(p->p instanceof SurveillanceObserver),"remote_death_removes_native_recipient");
                    stage=6;stageAge=0;write("server-done.flag",Map.of());
                }
            } else if(stage==6 && Files.exists(work.resolve("client-verified.flag"))) finish(null);
        } catch(Throwable failure) {failure.printStackTrace();finish(failure.toString());}
    }
    private void setup() {
        var book=new ItemStack(Content.ENGINEER_NOTES);
        var content=book.get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT);
        require(content!=null&&content.pages().size()==4,"new_engineer_book_includes_nether_page");
        book.set(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT,new net.minecraft.world.item.component.WrittenBookContent(content.title(),content.author(),content.generation(),content.pages().subList(0,3),content.resolved()));
        require(StoryBooks.refresh(book,"engineer")&&book.get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT).equals(content),"old_engineer_book_refreshes_to_latest_pages");
        require(!StoryBooks.refresh(book,"engineer"),"book_refresh_is_idempotent");
        oldPos=player.position();oldYaw=player.getYRot();oldPitch=player.getXRot();oldHealth=player.getHealth();oldMode=player.gameMode.getGameModeForPlayer();oldGravity=player.isNoGravity();
        for(int i=0;i<player.getInventory().getContainerSize();i++)inventory.add(player.getInventory().getItem(i).copy());
        force(0,0);level.getChunk(0,0);home=new Vec3(8.5,250,8.5);
        // Minimal air fixture: no world terrain or user structures are replaced.
        for(int x=7;x<=12;x++)for(int z=7;z<=9;z++) {
            var pos=new BlockPos(x,249,z);blocks.put(pos,level.getBlockState(pos));level.setBlock(pos,Blocks.STONE.defaultBlockState(),3);
        }
        player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);player.setHealth(player.getMaxHealth());
        player.getInventory().clearContent();player.teleportTo(level,home.x,home.y,home.z,Set.of(),-90,0,false);player.setDeltaMovement(Vec3.ZERO);
        cow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);cow.setPos(11.5,250,8.5);cow.setNoAi(true);cow.setNoGravity(true);cow.setPersistenceRequired();level.addFreshEntity(cow);cowId=cow.getUUID();
        var emptyCamera=new ItemStack(Content.SURVEILLANCE_CAMERA);player.setItemInHand(InteractionHand.OFF_HAND,emptyCamera);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.TRACKING_BUG,2));
        SurveillanceCameras.attach(player,InteractionHand.MAIN_HAND,cow);bug=SurveillanceCameras.bug(cow);
        require(bug!=null&&player.getMainHandItem().getCount()==1,"bug_attaches_without_camera_and_consumes_one");
        require(emptyCamera.getOrDefault(SurveillanceCameras.ENTRIES,List.of()).isEmpty(),"attaching_bug_does_not_add_target_to_camera");
        ItemStack physicalCard=ItemStack.EMPTY;
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++) {
            var candidate=player.getInventory().getItem(slot);
            if(candidate.is(Content.ENTITY_TRACKING_CARD)&&bug.equals(candidate.get(SurveillanceCameras.CARD))) {physicalCard=candidate;break;}
        }
        var initialLink=SurveillanceCameras.data(player.level().getServer()).links.get(bug);
        var ops=net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,level.registryAccess());
        var encoded=SurveillanceCameras.Link.CODEC.encodeStart(ops,initialLink).getOrThrow().getAsJsonObject();
        var restored=SurveillanceCameras.Link.CODEC.parse(ops,encoded).getOrThrow();
        require(restored.installedAt()==initialLink.installedAt()&&restored.yaw()==initialLink.yaw()
                        &&restored.name().equals(initialLink.name()),"saved_link_codec_retains_original_name_time_and_yaw");
        encoded.remove("installed_at");encoded.remove("yaw");
        var legacy=SurveillanceCameras.Link.CODEC.parse(ops,encoded).getOrThrow();
        require(legacy.installedAt()==0&&legacy.yaw()==0&&legacy.entity().equals(initialLink.entity()),
                "pre_patch_saved_links_decode_with_safe_metadata_defaults");
        var initialCustom=physicalCard.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
        require(!physicalCard.isEmpty()&&initialCustom.contains("installed_at")&&initialCustom.contains("name")
                        &&physicalCard.get(net.minecraft.core.component.DataComponents.LORE).lines().size()>=4
                        &&initialLink.installedAt()>0,"attachment_gives_physical_card_with_original_metadata");
        require(SurveillanceCameras.visibleLinks(player).stream().anyMatch(link->link.id().equals(bug)),"physical_card_exposes_its_active_map_target");
        player.setItemInHand(InteractionHand.MAIN_HAND,emptyCamera);player.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
        require(SurveillanceCameras.importCard(player,emptyCamera,physicalCard)&&physicalCard.isEmpty()
                        &&emptyCamera.getOrDefault(SurveillanceCameras.ENTRIES,List.of()).contains(bug),"physical_card_import_consumes_one");
        force(1,0);level.getChunk(1,0);
        for(int x=29;x<=31;x++)for(int z=7;z<=9;z++){var pos=new BlockPos(x,249,z);blocks.put(pos,level.getBlockState(pos));level.setBlock(pos,Blocks.LODESTONE.defaultBlockState(),3);}
        floorCow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);floorCow.setPos(30.5,250,8.5);floorCow.setNoAi(true);floorCow.setNoGravity(true);floorCow.setOnGround(true);level.addFreshEntity(floorCow);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.TRACKING_BUG));
        SurveillanceCameras.attach(player,InteractionHand.MAIN_HAND,floorCow);
        require(floorCow.isPersistenceRequired(),"bug_protects_mob_from_distance_despawn");
        player.setItemInHand(InteractionHand.MAIN_HAND,emptyCamera);player.inventoryMenu.broadcastFullState();
        write("near-ready.json",Map.of("x",11.5,"y",250,"z",8.5,"bodyX",home.x,"bodyY",home.y,"bodyZ",home.z,"uuid",cowId.toString()));
    }
    private void moveAcross(ServerLevel destination,String file){
        checkChunkFlowHandoff();
        crossForces.putIfAbsent(destination,destination.getForceLoadedChunks().contains(0));
        destination.setChunkForced(0,0,true);destination.getChunk(0,0);
        cow.setPortalCooldown(0);
        var source=cow;
        cow=(Cow)cow.teleport(new net.minecraft.world.level.portal.TeleportTransition(destination,new Vec3(8.5,160,8.5),Vec3.ZERO,0,0,net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
        if(cow==null)throw new AssertionError("fixture teleport rejected from "+source.level().dimension()+" removed="+source.getRemovalReason()+" to "+destination.dimension());
        crossLevel=destination;cow.setNoAi(true);cow.setNoGravity(true);SurveillanceCameras.remember(cow);
        player.setItemInHand(InteractionHand.MAIN_HAND,player.getMainHandItem());player.inventoryMenu.broadcastFullState();
        write(file,Map.of("x",8.5,"y",160,"z",8.5,"uuid",cowId.toString(),"dimension",destination.dimension().identifier().toString()));
    }
    private void checkChunkFlowHandoff(){
        var source=new net.minecraft.server.network.PlayerChunkSender(false);
        var destination=new net.minecraft.server.network.PlayerChunkSender(false);
        var from=(dev.govnoshevanie2.mixin.SurveillanceViewMixin.ChunkFlowAccess)(Object)source;
        var to=(dev.govnoshevanie2.mixin.SurveillanceViewMixin.ChunkFlowAccess)(Object)destination;
        from.gv2$rate(2.5F);from.gv2$quota(.75F);from.gv2$unacknowledged(2);from.gv2$window(10);
        SurveillanceObserver.copyFlow(source,destination);
        require(to.gv2$rate()==2.5F&&to.gv2$quota()==.75F&&to.gv2$unacknowledged()==2&&to.gv2$window()==10,
                "scene_change_preserves_in_flight_chunk_flow");
        destination.onChunkBatchReceivedByClient(2.5F);destination.onChunkBatchReceivedByClient(2.5F);
        require(to.gv2$unacknowledged()==0,"late_chunk_acknowledgements_drain_preserved_window");
    }
    private int nearbyBugs(LivingEntity at) {return ((ServerLevel)at.level()).getEntitiesOfClass(ItemEntity.class,at.getBoundingBox().inflate(3),e->e.getItem().is(Content.TRACKING_BUG)).stream().mapToInt(e->e.getItem().getCount()).sum();}
    private void force(int x,int z) {long key=new ChunkPos(x,z).pack();forced.putIfAbsent(key,level.getForceLoadedChunks().contains(key));level.setChunkForced(x,z,true);}
    private void require(boolean valid,String label) {if(!valid)throw new AssertionError(label);checks.put(label,true);}
    private void write(String name,Object value) {try{Files.createDirectories(work);Files.writeString(work.resolve(name),new GsonBuilder().setPrettyPrinting().create().toJson(value));}catch(Exception failure){throw new RuntimeException(failure);}}
    private void finish(String error) {
        if(done)return;done=true;
        if(player!=null)RemoteSurveillanceView.stop(player);
        if(floorCow!=null){if(SurveillanceCameras.bug(floorCow)!=null)SurveillanceCameras.releaseBug(floorCow);for(var drop:level.getEntitiesOfClass(ItemEntity.class,floorCow.getBoundingBox().inflate(4),e->e.getItem().is(Content.TRACKING_BUG)))drop.discard();floorCow.discard();}
        if(level!=null&&cowId!=null) {
            for(var world:level.getServer().getAllLevels()){
                var entity=world.getEntity(cowId);if(entity instanceof LivingEntity living){if(SurveillanceCameras.bug(living)!=null)SurveillanceCameras.releaseBug(living);for(var drop:world.getEntitiesOfClass(ItemEntity.class,living.getBoundingBox().inflate(4),e->e.getItem().is(Content.TRACKING_BUG)))drop.discard();living.discard();}
            }
            if(bug!=null){SurveillanceCameras.data(level.getServer()).links.remove(bug);SurveillanceCameras.data(level.getServer()).setDirty();}
        }
        if(player!=null&&oldPos!=null&&!player.isRemoved()) {
            player.teleportTo(level,oldPos.x,oldPos.y,oldPos.z,Set.of(),oldYaw,oldPitch,false);player.setNoGravity(oldGravity);player.setGameMode(oldMode);player.setHealth(Math.min(oldHealth,player.getMaxHealth()));
            for(int i=0;i<inventory.size();i++)player.getInventory().setItem(i,inventory.get(i));player.inventoryMenu.broadcastFullState();
        }
        if(level!=null){for(var entry:blocks.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);for(var entry:forced.entrySet())if(!entry.getValue())level.setChunkForced(ChunkPos.getX(entry.getKey()),ChunkPos.getZ(entry.getKey()),false);}
        for(var entry:crossForces.entrySet())if(!entry.getValue())entry.getKey().setChunkForced(0,0,false);
        checks.put("status",error==null&&stage==6?"PASS":"FAIL");checks.put("error",error==null?"":error);write("surveillance-server-result.json",checks);
        System.out.println("GV2_SURVEILLANCE "+new GsonBuilder().create().toJson(checks));
    }
}
