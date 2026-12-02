package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Native menu clicks with the actual enlarged item stacks; no player commands. */
public final class StackedMenusProbe implements ModInitializer {
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                var level=server.overworld();
                String anvil=AnvilRecipeProbe.stackedInputChecks(level);
                Files.writeString(Path.of(System.getProperty("gv2.beamWork"),"anvil-stacks.json"),anvil);
                require(JsonParser.parseString(anvil).getAsJsonObject().get("passed").getAsBoolean(),"anvil stack conservation");
                var pos=new BlockPos(0,220,0);level.getChunk(pos);
                var original=level.getBlockState(pos);require(original.isAir(),"enchant fixture occupied");
                try {
                    level.setBlock(pos,Blocks.ENCHANTING_TABLE.defaultBlockState(),3);
                    var player=new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"StackEnchant"),
                            net.minecraft.server.level.ClientInformation.createDefault());
                    player.connection=new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
                    player.initInventoryMenu();player.experienceLevel=100;player.totalExperience=(int)AnvilExperience.pointsAtLevel(100);
                    for(var item:java.util.List.of(Items.BOOK,Items.FISHING_ROD,Content.STEEL_EQUIPMENT.get("steel_fishing_rod"))){
                        var menu=new EnchantmentMenu(0,player.getInventory(),ContainerLevelAccess.create(level,pos));
                        int offered=item==Items.BOOK?64:1;
                        menu.setCarried(new ItemStack(item,offered));
                        menu.clicked(0,0,ContainerInput.PICKUP,player);
                        require(menu.getSlot(0).getItem().getCount()==1,"enchant input must admit one item");
                        require(menu.getCarried().getCount()==offered-1,"enchant input retains carried remainder");
                        menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI,64));menu.costs[2]=30;
                        require(menu.clickMenuButton(player,2),"native enchant offer succeeds");
                        require(menu.getSlot(0).getItem().getCount()==1,"enchanting preserves one result");
                        require(menu.getSlot(1).getItem().getCount()==61,"enchanting consumes exactly three lapis");
                        require(menu.getCarried().getCount()==offered-1,"enchanting preserves unused items");
                    }
                } finally {level.setBlock(pos,original,3);}
                System.out.println("GV2_STACKED_MENUS_PASS anvil/books/rename/materials, enchanting/books/rods/lapis");
            } catch(Throwable failure) {throw new IllegalStateException("Stacked menu fixture failed",failure);}
        });
    }
    private static void require(boolean value,String detail){if(!value)throw new AssertionError(detail);}
}
