package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import java.util.*;

/** Native vanilla dialogs; clicks validate a live equipment reference and a per-open nonce. */
public final class ArmorConfigurator extends SimplePolymerItem {
    public static final Identifier ACTION=Govnoshevanie2.id("armor_configurator");
    private static final Map<ServerPlayer,Session> SESSIONS=new IdentityHashMap<>();
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    private record Session(String nonce,long expires,Map<EquipmentSlot,ItemStack> armor){}
    public ArmorConfigurator(Properties properties){super(properties,Items.AMETHYST_SHARD,true);}
    static void initialize(){
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->SESSIONS.remove(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->SESSIONS.clear());
    }
    @Override public InteractionResult use(Level world,Player player,InteractionHand hand){if(player instanceof ServerPlayer serverPlayer)open(serverPlayer);return InteractionResult.SUCCESS;}
    public static void open(ServerPlayer player){
        var armor=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        for(var slot:SLOTS)if(AdvancedArmor.isPiece(player.getItemBySlot(slot)))armor.put(slot,player.getItemBySlot(slot));
        var session=new Session(UUID.randomUUID().toString(),player.level().getServer().overworld().getGameTime()+1200,Map.copyOf(armor));
        SESSIONS.put(player,session);showMain(player,session);
    }
    private static boolean holding(ServerPlayer player){return player.getMainHandItem().is(Content.ARMOR_CONFIGURATOR)||player.getOffhandItem().is(Content.ARMOR_CONFIGURATOR);}
    private static ActionButton button(Component label,Session session,String action,EquipmentSlot slot){
        var data=new CompoundTag();data.putString("nonce",session.nonce());data.putString("action",action);if(slot!=null)data.putString("slot",slot.getName());
        return new ActionButton(new CommonButtonData(label,300),Optional.of(new StaticAction(new ClickEvent.Custom(ACTION,Optional.of(data)))));
    }
    private static ActionButton exit(){return new ActionButton(new CommonButtonData(Component.translatable("gui.done"),150),Optional.empty());}
    private static void show(ServerPlayer player,Component title,List<ActionButton> buttons,List<DialogBody> body){
        var common=new CommonDialogData(title,Optional.empty(),true,false,DialogAction.WAIT_FOR_RESPONSE,body,List.of());
        player.connection.send(new ClientboundShowDialogPacket(Holder.direct(new MultiActionDialog(common,buttons,Optional.of(exit()),1))));
    }
    private static void showMain(ServerPlayer player,Session session){
        var buttons=new ArrayList<ActionButton>();
        for(var slot:SLOTS)if(session.armor().containsKey(slot))buttons.add(button(session.armor().get(slot).getHoverName(),session,"category",slot));
        show(player,Component.translatable("item.govnoshevanie2.armor_configurator"),buttons,
                List.of(new PlainMessage(Component.translatable(buttons.isEmpty()?"text.govnoshevanie2.armor_configurator.empty":"text.govnoshevanie2.armor_configurator.choose"),350)));
    }
    private static String abilityKey(AdvancedArmor.Ability ability){return "text.govnoshevanie2.armor_configurator."+ability.name().toLowerCase(Locale.ROOT);}
    private static void showCategory(ServerPlayer player,Session session,EquipmentSlot slot){
        var stack=player.getItemBySlot(slot);var buttons=new ArrayList<ActionButton>();
        for(var ability:AdvancedArmor.Ability.values())if(ability.supports(slot)){
            boolean enabled=AdvancedArmor.enabled(stack,ability);
            var label=Component.translatable(abilityKey(ability))
                    .append(Component.literal(" — ")).append(Component.translatable(enabled?"options.on":"options.off").withStyle(enabled?ChatFormatting.GREEN:ChatFormatting.RED));
            buttons.add(button(label,session,ability.name(),slot));
        }
        buttons.add(button(Component.translatable("gui.back"),session,"back",null));
        show(player,stack.getHoverName(),buttons,List.of());
    }
    public static void handle(ServerPlayer player,Optional<Tag> payload){
        var session=SESSIONS.get(player);
        if(session==null || !player.isAlive() || player.isRemoved() || !holding(player) || session.expires()<player.level().getServer().overworld().getGameTime()
                || payload.isEmpty() || !(payload.get() instanceof CompoundTag tag) || !session.nonce().equals(tag.getStringOr("nonce","")))return;
        String action=tag.getStringOr("action","");if(action.equals("back")){open(player);return;}
        EquipmentSlot slot;
        try{slot=EquipmentSlot.byName(tag.getStringOr("slot",""));}catch(IllegalArgumentException ignored){return;}
        var stack=player.getItemBySlot(slot);
        if(stack!=session.armor().get(slot) || !AdvancedArmor.isPiece(stack)){open(player);return;}
        if(!action.equals("category")){
            AdvancedArmor.Ability ability;try{ability=AdvancedArmor.Ability.valueOf(action);}catch(IllegalArgumentException ignored){return;}
            if(!ability.supports(slot))return;
            AdvancedArmor.toggle(stack,ability);
            player.inventoryMenu.broadcastChanges();player.containerMenu.broadcastChanges();AdvancedArmor.tick(player);
        }
        showCategory(player,session,slot);
    }
}
