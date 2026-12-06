package dev.govnoshevanie2;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;

/** A native server-owned work tray; no copied inventories or special item storage. */
final class FimozLoadingMenu extends ChestMenu {
    private final SimpleContainer tray;
    private FimozLoadingMenu(int id,Inventory inventory,SimpleContainer tray){
        super(MenuType.GENERIC_9x1,id,inventory,tray,1);this.tray=tray;
    }
    static void open(ServerPlayer player){
        player.openMenu(new SimpleMenuProvider((id,inventory,ignored)->new FimozLoadingMenu(id,inventory,new SimpleContainer(9)),
                Component.translatable("container.govnoshevanie2.fimoz")));
    }
    @Override public void removed(Player player){super.removed(player);clearContainer(player,tray);}
}
