package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Complete asynchronous crater, native fluid boundary and counted-loot click regression. */
public final class MeteorImpactProbe implements ModInitializer {
    final List<String> checks=new ArrayList<>();
    final Map<BlockPos,net.minecraft.world.level.block.state.BlockState> original=new LinkedHashMap<>();
    ServerLevel level;MeteorLoot.Vault vault;List<MeteorLoot.Vault> baseline;int age;boolean done,queued;
    final BlockPos center=new BlockPos(8,220,8);ServerPlayer a,b;
    void require(boolean value,String text){if(!value)throw new AssertionError(text);checks.add(text);}
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();baseline=List.copyOf(MeteorLoot.get(level).vaults);});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done)return;
            try{
                if(++age>5000)throw new AssertionError("impact timed out");
                if(!queued){if(age<40)return;setup();queued=true;return;}
                if(!vault.installed){
                    if(!level.getBlockState(center.above(13)).is(Blocks.WATER))throw new AssertionError("outside water changed before excavation completed");
                    return;
                }
                if(!vault.complete||MeteorExplosions.pending(level))return;
                if(!level.getBlockState(center.above(12)).is(Blocks.WATER)){if(age<4900)return;throw new AssertionError("outside water did not flow after excavation");}
                require(level.getBlockState(vault.core).is(Blocks.COMMAND_BLOCK),"meteor core contains a command block");
                require(vault.core.getY()>=193&&vault.core.getY()<=195,"command block is inside central 3x3x3 on the crater floor");
                int magma=0;for(int x=6;x<=10;x++)for(int z=6;z<=10;z++)for(int y=192;y<=196;y++)if(level.getBlockState(new BlockPos(x,y,z)).is(Blocks.MAGMA_BLOCK))magma++;
                require(magma==124,"floor core is exactly a 5x5x5 magma cube with one command block");
                long diamonds=vault.entries.stream().filter(e->e.item.is(Items.DIAMOND)).mapToLong(e->e.count).sum();
                if(diamonds!=17)throw new AssertionError("container diamond count "+diamonds+"; entries "+vault.entries.stream().map(e->e.item+"="+e.count).toList());
                require(true,"container contents are collected exactly once");
                require(vault.entries.stream().filter(e->e.item.is(Items.EMERALD)).mapToInt(e->e.count).sum()==0,"packed shulker inventory is not duplicated as loose loot");
                var packed=vault.entries.stream().filter(e->e.item.is(Items.SHULKER_BOX)).findFirst().orElseThrow();
                require(packed.item.get(net.minecraft.core.component.DataComponents.CONTAINER).nonEmptyItemCopyStream().filter(item->item.is(Items.EMERALD)).mapToInt(ItemStack::getCount).sum()==11,"shulker contents survive inside the original dropped block");
                require(vault.entries.stream().anyMatch(e->e.item.is(Items.DIAMOND_ORE)),"broken ore is stored as its block, not silently deleted");
                var ops=RegistryOps.create(NbtOps.INSTANCE,level.registryAccess());
                var saved=MeteorLoot.Vault.CODEC.encodeStart(ops,vault).getOrThrow();var loaded=MeteorLoot.Vault.CODEC.parse(ops,saved).getOrThrow();
                require(loaded.installed&&loaded.complete&&loaded.core.equals(vault.core)&&loaded.entries.size()==vault.entries.size(),"native NBT codec preserves core, progress and loot");
                gui();saturation();finish(null);
            }catch(Throwable failure){finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("early stop"));});
    }
    void setup(){
        level.getChunk(0,0);
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=190;y<=234;y++)original.put(new BlockPos(x,y,z),level.getBlockState(new BlockPos(x,y,z)));
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=191;y<=220;y++)level.setBlock(new BlockPos(x,y,z),Blocks.STONE.defaultBlockState(),2|16);
        level.setBlock(new BlockPos(10,215,8),Blocks.DIAMOND_ORE.defaultBlockState(),2|16);
        var chestPos=new BlockPos(7,215,8);level.setBlock(chestPos,Blocks.CHEST.defaultBlockState(),2|16);
        ((net.minecraft.world.Container)level.getBlockEntity(chestPos)).setItem(0,new ItemStack(Items.DIAMOND,17));
        var shulkerPos=new BlockPos(9,215,8);level.setBlock(shulkerPos,Blocks.SHULKER_BOX.defaultBlockState(),2|16);
        ((net.minecraft.world.Container)level.getBlockEntity(shulkerPos)).setItem(0,new ItemStack(Items.EMERALD,11));
        level.setBlock(center.above(13),Blocks.WATER.defaultBlockState(),2|16);
        require(MeteorExplosions.enqueue(level,Vec3.atCenterOf(center),123),"impact is accepted and starts asynchronous chunk preloading");
        vault=MeteorLoot.get(level).vaults.getLast();
        require(MeteorChunks.leaseCount()>=169,"blast area and ticking margin are leased before destructive edits");
    }
    ServerPlayer actor(String name){
        var p=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),name),ClientInformation.createDefault());new ProbePackets(p);
        p.setPos(vault.core.getX()+.5,vault.core.getY()+.5,vault.core.getZ()+.5);return p;
    }
    void gui(){
        a=actor("LootA");b=actor("LootB");var data=MeteorLoot.get(level);
        a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var use=net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.invoker().interact(a,level,net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(vault.core),net.minecraft.core.Direction.UP,vault.core,false));
        require(a.containerMenu instanceof MeteorLoot.Menu,"survival right-click opens native six-row loot GUI without command permissions");a.closeContainer();
        var storage=data.create(center.offset(0,0,1),77);storage.core=vault.core;storage.installed=true;storage.complete=true;
        storage.add(new ItemStack(Items.COBBLESTONE,Integer.MAX_VALUE));storage.add(new ItemStack(Items.COBBLESTONE,10));
        require(storage.entries.size()==2&&storage.entries.getFirst().count==Integer.MAX_VALUE&&storage.entries.getLast().count==10,"integer limit overflow starts another slot without losing items");
        for(int i=0;i<60;i++)storage.entries.add(new MeteorLoot.Entry(new ItemStack(Items.STONE),1));
        var one=new MeteorLoot.Menu(1,a,level,data,storage);var two=new MeteorLoot.Menu(2,b,level,data,storage);a.containerMenu=one;b.containerMenu=two;
        var entry=storage.entries.getFirst();int initial=entry.count;
        one.clicked(0,1,ContainerInput.PICKUP,a);require(one.getCarried().getCount()==32&&entry.count==initial-32,"right-click withdraws half a native stack");
        one.clicked(-999,0,ContainerInput.PICKUP,a); // Native outside drop of the real carried items.
        two.clicked(0,0,ContainerInput.PICKUP,b);require(two.getCarried().getCount()==64&&entry.count==initial-96,"stale second viewer atomically withdraws from current count");two.setCarried(ItemStack.EMPTY);
        one.clicked(0,1,ContainerInput.QUICK_MOVE,a);require(entry.count==initial-160,"shift-right-click moves a stack into inventory");
        one.clicked(0,1,ContainerInput.THROW,a);require(entry.count==initial-224,"Ctrl+Q removes exactly one stack from persistent storage");
        one.clicked(0,2,ContainerInput.SWAP,a);require(a.getInventory().getItem(2).getCount()==64&&entry.count==initial-288,"number key withdraws a real stack into the selected hotbar slot");
        int before=entry.count;one.clicked(54,0,ContainerInput.QUICK_MOVE,a);require(entry.count==before,"player inventory shift-click cannot deposit or duplicate a GUI preview");
        one.clicked(53,0,ContainerInput.PICKUP,a);require(one.page==1,"maximum-size GUI pages through more than 54 resource types");
        one.clicked(0,0,ContainerInput.PICKUP,a);require(one.getCarried().is(Items.STONE)&&one.getCarried().getCount()==1,"second-page withdrawal returns the original item without a preview count name");
        require(!one.getCarried().has(net.minecraft.core.component.DataComponents.CUSTOM_NAME),"display name never contaminates withdrawn items");one.setCarried(ItemStack.EMPTY);
        var ops=RegistryOps.create(NbtOps.INSTANCE,level.registryAccess());var saved=MeteorLoot.Vault.CODEC.encodeStart(ops,storage).getOrThrow();
        require(MeteorLoot.Vault.CODEC.parse(ops,saved).getOrThrow().entries.getFirst().count==entry.count,"counts above normal stack size survive native NBT roundtrip");
        a.containerMenu=a.inventoryMenu;b.containerMenu=b.inventoryMenu;
    }
    void saturation(){
        // Fill the global arena budget with short aftermath leases, without
        // generating three destructive craters just to test the saturated path.
        var leases=new ArrayList<MeteorChunks.Lease>();
        for(int i=0;i<3;i++){var lease=MeteorChunks.acquire(level,new net.minecraft.world.level.ChunkPos(0,0),1);lease.releaseAfterFluids();leases.add(lease);}
        var waiting=new net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball(net.minecraft.world.entity.EntityTypes.FIREBALL,level);
        MeteorExplosions.mark(waiting);waiting.setPos(300000,220,0);
        require(!MeteorExplosions.hasCapacity(level)&&MeteorExplosions.impact(waiting,new Vec3(300000,220,0))&&!waiting.isRemoved(),"saturation holds meteor instead of falling back to native power-250 explosion");
        var saved=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());waiting.saveWithoutId(saved);
        var restored=new net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball(net.minecraft.world.entity.EntityTypes.FIREBALL,level);
        restored.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),saved.buildResult()));restored.tick();
        require(MeteorExplosions.marked(restored)&&!restored.isRemoved()&&restored.getDeltaMovement().lengthSqr()==0,"native tick and save/load preserve a saturated pending impact");
        require(level.getChunkSource().getChunkNow(18750,0)==null,"saturated retry does not generate distant impact terrain before capacity is available");
        waiting.discard();restored.discard();leases.forEach(MeteorChunks.Lease::close);
    }
    void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failure.printStackTrace();
        if(a!=null)a.discard();if(b!=null)b.discard();
        original.forEach((p,state)->level.setBlock(p,state,2|16));
        MeteorChunks.clear(level);
        if(baseline!=null){var data=MeteorLoot.get(level);data.vaults.clear();data.vaults.addAll(baseline);data.setDirty();}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString(),"ticks",age)));}
        catch(Exception error){throw new RuntimeException(error);}
    }
}
