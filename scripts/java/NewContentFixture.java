package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Isolated native and real-client fixtures; never included in the content mod. */
public final class NewContentFixture implements ModInitializer {
    static boolean nativeGeometryReady;
    private static final Path WORK = Path.of(System.getProperty("gv2.contentWork"));
    private static final boolean ANVIL_ONLY = Boolean.getBoolean("gv2.anvilOnly");
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final ArrayList<CrimsonCircle> visualCircles = new ArrayList<>();
    private final Set<Long> newlyForcedChunks = new HashSet<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer viewer;
    private WitherSkeleton visual;
    private ItemFrame frame;
    private int ticks, viewerTicks;
    private boolean nativeDone, visualPrepared;
    private WitherSkeleton aiSkeleton;
    private ServerPlayer aiTarget;
    private Vec3 aiStart;
    private int aiTicks;
    private boolean paidAnvilPrepared;
    private boolean unaffordableAnvilPrepared;
    private int armorRepairPrepared = -1;
    private boolean armorIronPrepared;
    private static final BlockPos SCANNER = new BlockPos(8,80,12), HEART = SCANNER.east(), ROD = HEART.east();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s; level = s.overworld();
            forceFixtureChunks();
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> tick());
        ServerTickEvents.START_SERVER_TICK.register(s -> {
            if (aiSkeleton != null && !aiSkeleton.isRemoved()) aiSkeleton.setTarget(aiTarget);
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,s) -> {
            if (handler.player.getGameProfile().name().equals("GV2ContentTest")
                    || handler.player.getGameProfile().name().equals("GV2AnvilTest")) {
                viewer = handler.player; viewerTicks = 0; visualPrepared = false;
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,s) -> {
            if (viewer == handler.player) { viewer = null; s.execute(this::cleanupVisual); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            cleanupVisual();
            releaseFixtureChunks();
        });
    }

    private void tick() {
        if (Files.exists(WORK.resolve("stop.flag"))) { server.halt(false); return; }
        if (server == null) return;
        ticks++;
        if (!nativeDone && ticks > 60 && ready()) {
            nativeDone = true;
            if (!ANVIL_ONLY) nativeChecks();
        }
        if (aiSkeleton != null && ++aiTicks >= 40) {
            try { require(!aiSkeleton.isNoAi() && aiSkeleton.position().subtract(aiStart).horizontalDistance() > .5,
                    "native wither skeleton AI moves toward its aggro target"); }
            catch (Throwable failure) { failures.add(failure.toString()); }
            aiSkeleton.discard(); aiSkeleton=null; writeNativeReport();
        }
        if (viewer == null || !viewer.connection.hasClientLoaded() || !nativeDone) return;
        if (++viewerTicks == 20) prepareVisual();
        if (!visualPrepared) return;
        if (viewer.getGameProfile().name().equals("GV2AnvilTest")) {
            if (!armorIronPrepared && Files.exists(WORK.resolve("game/anvil-armor-iron.flag"))) {
                armorIronPrepared=true; clearAnvilTestInventory(); openAnvil();
                var armor=new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD));
                armor.setDamageValue(armor.getMaxDamage()/4*2);
                viewer.containerMenu.getSlot(0).set(armor);
                viewer.containerMenu.getSlot(1).set(new ItemStack(Items.IRON_INGOT,2));
            }
            for (int i=0;i<4;i++) if (i>armorRepairPrepared && Files.exists(WORK.resolve("game/anvil-armor-"+i+".flag"))) {
                armorRepairPrepared=i;
                clearAnvilTestInventory(); viewer.experienceLevel=100; viewer.experienceProgress=0;
                viewer.totalExperience=(int)AnvilExperience.available(viewer); viewer.giveExperiencePoints(0);
                viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(
                        viewer.experienceProgress,viewer.totalExperience,viewer.experienceLevel));
                var slots=new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
                var armor=new ItemStack(Content.ADVANCED_ARMOR.get(slots[i])); armor.setDamageValue(armor.getMaxDamage()/4*2);
                armor.set(Content.ADVANCED_ARMOR_SETTINGS,new AdvancedArmor.Settings(32,123,456));
                openAnvil(); viewer.containerMenu.getSlot(0).set(armor);
                viewer.containerMenu.getSlot(1).set(new ItemStack(Content.STEEL_INGOT,2));
            }
            if (!paidAnvilPrepared && Files.exists(WORK.resolve("game/anvil-paid.flag"))) {
                paidAnvilPrepared=true;
                clearAnvilTestInventory(); viewer.experienceLevel=100; viewer.experienceProgress=.25F;
                viewer.totalExperience=(int)AnvilExperience.available(viewer);
                viewer.giveExperiencePoints(0);
                viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(
                        viewer.experienceProgress,viewer.totalExperience,viewer.experienceLevel));
                openAnvil();
                var sword = new ItemStack(Items.IRON_SWORD); sword.setDamageValue(100); sword.set(DataComponents.REPAIR_COST,41);
                viewer.containerMenu.getSlot(0).set(sword);
                viewer.containerMenu.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
            }
            if (!unaffordableAnvilPrepared && Files.exists(WORK.resolve("game/anvil-unaffordable.flag"))) {
                unaffordableAnvilPrepared=true;
                clearAnvilTestInventory(); viewer.experienceLevel=130; viewer.experienceProgress=0;
                viewer.totalExperience=(int)AnvilExperience.available(viewer);
                viewer.giveExperiencePoints(0);
                viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(
                        viewer.experienceProgress,viewer.totalExperience,viewer.experienceLevel));
                openAnvil();
                var protection=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION);
                var left=new ItemStack(Items.NETHERITE_HELMET); left.enchant(protection,1000);
                var right=new ItemStack(Items.NETHERITE_HELMET); right.enchant(protection,1000);
                MobGearEnchantments.markCrafted(left); MobGearEnchantments.markCrafted(right);
                viewer.containerMenu.getSlot(0).set(left);
                viewer.containerMenu.getSlot(1).set(right);
                var result=viewer.containerMenu.getSlot(2).getItem();
                System.out.println("GV2_ANVIL_HELMET_FIXTURE cost="+((AnvilMenu)viewer.containerMenu).getCost()
                        +",price="+((AnvilExperience.Menu)viewer.containerMenu).experiencePrice()
                        +",result="+result+",lore="+result.get(DataComponents.LORE));
            }
            return;
        }
        if (viewerTicks % 100 == 30) {
            var center = AttackSurface.find(level,new Vec3(8.5,80,7.5));
            if (center != null) visualCircles.add(new CrimsonCircle(visual,center,2));
        }
        for (int i=visualCircles.size()-1;i>=0;i--)
            if (visualCircles.get(i).tick()) visualCircles.remove(i).close();
        if (frame != null) {
            var powerSource = level.getBlockState(ROD);
            if (!powerSource.getValue(BlockStateProperties.POWERED))
                level.setBlock(ROD,powerSource.setValue(BlockStateProperties.POWERED,true),3);
            if (viewerTicks % 100 == 0) {
                var n = CopperNetworks.get(level);
                var c = n.members.get(SCANNER.asLong());
                var st = n.data.scanners.get(SCANNER.asLong());
                System.out.println("GV2_SCANNER_AUDIO ticks="+viewerTicks+",voltage="+(c==null?-1:c.voltage)
                        +",cursor="+(st==null?-1:st.cursor)+",alive="+frame.isAlive()+",rod="+level.getBlockState(ROD));
            }
            if (Files.exists(WORK.resolve("game/content-stop-scanner.flag"))) { frame.discard(); frame = null; }
            else {
                var network = CopperNetworks.get(level);
                var state = network.data.scanners.get(SCANNER.asLong());
                if (state != null && state.cursor > 14000) frame.setItem(MapItem.create(level,8,8,(byte)0,true,false));
            }
        }
    }

    private boolean ready() {
        int radius = ANVIL_ONLY ? 0 : 3;
        for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++)
            if (level.getChunkSource().getChunkNow(x,z)==null) return false;
        return true;
    }

    private void forceFixtureChunks() {
        int radius = ANVIL_ONLY ? 0 : 3;
        for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++) {
            long key = net.minecraft.world.level.ChunkPos.pack(x,z);
            if (!level.getForceLoadedChunks().contains(key)) {
                level.setChunkForced(x,z,true);
                newlyForcedChunks.add(key);
            }
        }
    }

    private void releaseFixtureChunks() {
        if (level == null) return;
        for (long key : newlyForcedChunks)
            level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(key),
                    net.minecraft.world.level.ChunkPos.getZ(key),false);
        newlyForcedChunks.clear();
    }

    private void nativeChecks() {
        WitherSkeleton owner = EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);
        var target = FakePlayer.get(level,new GameProfile(UUID.nameUUIDFromBytes("CrimsonTarget".getBytes(StandardCharsets.UTF_8)),"CrimsonTarget"));
        target.setGameMode(GameType.SURVIVAL); target.setPos(8,80,8); owner.setPos(0,80,0); owner.setTarget(target);
        try {
            int[] expected = {11,40,56,1,20,60,32}, lengths = {35,80,105,35,112,154,105};
            for (int pattern=0;pattern<7;pattern++) {
                var state = new CrimsonWitherSkeleton.State(owner); state.nextPattern=pattern;
                var baseline = Collections.newSetFromMap(new IdentityHashMap<CrimsonCircle,Boolean>());
                for (var effect : WorldAttacks.active(level))
                    if (effect instanceof CrimsonCircle circle && circle.owner() == owner) baseline.add(circle);
                var seen = Collections.newSetFromMap(new IdentityHashMap<CrimsonCircle,Boolean>());
                for (int t=0;t<lengths[pattern];t++) {
                    if (t>0) state.activeTicks=1;
                    state.tick();
                    for (var effect : WorldAttacks.active(level))
                        if (effect instanceof CrimsonCircle circle && circle.owner() == owner && !baseline.contains(circle)) seen.add(circle);
                }
                require(seen.size()==expected[pattern],"pattern "+(pattern+1)+" emits "+expected[pattern]+" actual="+seen.size());
                state.close();
            }
            owner.setTarget(null);
            Cow inside = cow(0,80,0), corner=cow(1.9,80,1.9), high=cow(0,86.1,0);
            try (var circle = new CrimsonCircle(owner,new Vec3(0,80.0001,0),2)) {
                for (int t=0;t<31;t++) circle.tick();
                require(inside.getHealth()==20,"circle has no early damage");
                circle.tick();
                require(inside.getHealth()==13,"circle applies seven damage at attack onset");
                require(inside.getEffect(MobEffects.WITHER)!=null && inside.getEffect(MobEffects.WITHER).getAmplifier()==1
                        && inside.getEffect(MobEffects.WITHER).getDuration()==160,"wither II for eight seconds");
                require(corner.getHealth()==20 && high.getHealth()==20,"cylinder excludes corner and above six blocks");
                require(circle.tick(),"red flash disappears the following tick");
            } finally { inside.discard(); corner.discard(); high.discard(); }

            var command = server.getCommands().getDispatcher();
            command.execute("summon gv2:crimson_wither_skeleton 4 80 4 {NoAI:1b}",server.createCommandSourceStack());
            var actual = level.getEntitiesOfClass(WitherSkeleton.class,new AABB(3,79,3,6,84,6)).getFirst();
            require(CrimsonWitherSkeleton.isCrimson(actual) && actual.getMaxHealth()==60 && actual.getHealth()==60,
                    "native summon guarantees variant and sixty health");
            require(Govnoshevanie2.id("crimson_skeleton_head").equals(actual.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.ITEM_MODEL)),
                    "old head model installed");
            actual.setHealth(47);
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess()); actual.saveWithoutId(output);
            var loaded = EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);
            loaded.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));
            CrimsonWitherSkeleton.prepareTracking(loaded);
            require(CrimsonWitherSkeleton.isCrimson(loaded) && loaded.getHealth()==47 && loaded.getMaxHealth()==60,
                    "variant and health persist without healing on reload");
            loaded.discard();
            CompoundTag plain = output.buildResult();
            plain.getCompoundOrEmpty(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY)
                    .putBoolean("govnoshevanie2:crimson_wither_skeleton",false);
            var ordinary = EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);
            ordinary.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),plain));
            for (int t=0;t<200;t++) CrimsonWitherSkeleton.prepareTracking(ordinary);
            require(!CrimsonWitherSkeleton.isCrimson(ordinary),"negative selection never rerolls"); ordinary.discard();
            actual.hurtServer(level,level.damageSources().genericKill(),10000);
            int hearts = level.getEntitiesOfClass(ItemEntity.class,new AABB(0,78,0,8,85,8)).stream()
                    .filter(item->item.getItem().is(Content.CRIMSON_HEART)).mapToInt(item->item.getItem().getCount()).sum();
            require(hearts==1,"native death drops one crimson heart");
            actual.discard();
            for (var item : level.getEntitiesOfClass(ItemEntity.class,new AABB(0,78,0,8,85,8))) item.discard();
            aiSkeleton=EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);
            var aiData=new CompoundTag(); CrimsonWitherSkeleton.prepareSummon(aiData);
            aiSkeleton.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),aiData));
            aiSkeleton.setPos(-16,80,0); aiTarget=target; aiTarget.setPos(-8,80,0);
            aiSkeleton.setTarget(aiTarget); level.addFreshEntity(aiSkeleton); aiStart=aiSkeleton.position();
        } catch (Throwable failure) { failures.add(failure.toString()); failure.printStackTrace(); }
        finally { owner.discard(); }
        nativeGeometryReady = true;
        writeNativeReport();
    }

    private void writeNativeReport() {
        var result = Map.of("status",!failures.isEmpty()?"FAIL":aiSkeleton==null?"PASS":"RUNNING","checks",checks,"failures",failures);
        try { Files.writeString(WORK.resolve("crimson-native.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result)); }
        catch (Exception failure) { failure.printStackTrace(); }
        System.out.println("GV2_CRIMSON_NATIVE "+result);
    }

    private Cow cow(double x,double y,double z) {
        Cow cow = EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(20);
        cow.setHealth(20); cow.setNoAi(true); cow.setPos(x,y,z); level.addFreshEntity(cow); return cow;
    }

    private void prepareVisual() {
        cleanupVisual();
        viewer.setGameMode(GameType.SURVIVAL); viewer.getAbilities().invulnerable = true;
        viewer.teleportTo(level,8.5,80,.5,Set.of(),0,5,true);
        if (viewer.getGameProfile().name().equals("GV2AnvilTest")) {
            clearAnvilTestInventory(); viewer.experienceLevel=0; viewer.experienceProgress=0; viewer.totalExperience=0;
            openAnvil();
            viewer.containerMenu.getSlot(0).set(new ItemStack(Items.IRON_SWORD));
            visualPrepared=true; return;
        }
        visual = EntityTypes.WITHER_SKELETON.create(level,EntitySpawnReason.COMMAND);
        var tag = new CompoundTag(); CrimsonWitherSkeleton.prepareSummon(tag);
        visual.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));
        visual.setNoAi(true); visual.setPos(8.5,80,9.5); level.addFreshEntity(visual);
        level.setBlock(SCANNER,Content.CARTOGRAPHIC_SCANNER.defaultBlockState(),3);
        level.setBlock(HEART,Content.MECHANISM_HEART.defaultBlockState(),3);
        var rod = Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                .setValue(BlockStateProperties.FACING,Direction.WEST)
                .setValue(BlockStateProperties.POWERED,true);
        level.setBlock(ROD,rod,3);
        frame = new ItemFrame(level,SCANNER.above(),Direction.UP);
        frame.setItem(MapItem.create(level,8,8,(byte)0,true,false)); level.addFreshEntity(frame);
        visualPrepared=true;
    }

    private void openAnvil() {
        var menu = new SimpleMenuProvider((id,inventory,player)->new AnvilMenu(id,inventory,ContainerLevelAccess.NULL),
                net.minecraft.network.chat.Component.translatable("container.repair"));
        viewer.openMenu(menu);
    }

    private void clearAnvilTestInventory() {
        viewer.closeContainer();
        viewer.getInventory().clearContent();
        viewer.containerMenu.setCarried(ItemStack.EMPTY);
        viewer.containerMenu.broadcastChanges();
    }

    private void cleanupVisual() {
        visualCircles.forEach(CrimsonCircle::close); visualCircles.clear();
        if (visual!=null) visual.discard(); visual=null;
        if (frame!=null) frame.discard(); frame=null;
        if (level!=null) for (var pos : List.of(SCANNER,HEART,ROD)) level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
        visualPrepared=false;
    }

    private void require(boolean value,String message) { if (!value) throw new AssertionError(message); checks.add(message); }
}
