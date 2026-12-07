package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.SimplePolymerItem;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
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

/** One native dialog configures every currently equipped advanced armor piece. */
public final class ArmorConfigurator extends SimplePolymerItem {
    public static final Identifier ACTION=Govnoshevanie2.id("armor_configurator");
    private static final Map<ServerPlayer,Session> SESSIONS=new IdentityHashMap<>();
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    private static final Map<EquipmentSlot,String> HEADING=Map.of(EquipmentSlot.HEAD,"helmet",EquipmentSlot.CHEST,"chestplate",EquipmentSlot.LEGS,"leggings",EquipmentSlot.FEET,"boots");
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
    private static ClickEvent.Custom click(Session session,String action,EquipmentSlot slot){
        var data=new CompoundTag();data.putString("nonce",session.nonce());data.putString("action",action);if(slot!=null)data.putString("slot",slot.getName());
        return new ClickEvent.Custom(ACTION,Optional.of(data));
    }
    private static ActionButton exit(Session session){return new ActionButton(new CommonButtonData(Component.translatable("gui.done"),150),Optional.of(new StaticAction(click(session,"close",null))));}
    private static void show(ServerPlayer player,Session session,Component title,List<DialogBody> body){
        var common=new CommonDialogData(title,Optional.empty(),true,false,DialogAction.NONE,body,List.of());
        player.connection.send(new ClientboundShowDialogPacket(Holder.direct(new NoticeDialog(common,exit(session)))));
    }
    private static Component icon(String glyph,String tooltip,Session session,String action,EquipmentSlot slot){
        return Component.literal(glyph).withStyle(style->style.withFont(new FontDescription.Resource(Govnoshevanie2.id("armor_configurator")))
                .withColor(ChatFormatting.WHITE).withoutShadow().withClickEvent(click(session,action,slot))
                .withHoverEvent(new HoverEvent.ShowText(Component.translatable(tooltip))));
    }
    private static void showMain(ServerPlayer player,Session session){
        var body=new ArrayList<DialogBody>();
        for(var slot:SLOTS){
            var stack=session.armor().get(slot);if(stack==null)continue;
            var row=Component.translatable("text.govnoshevanie2.armor_configurator."+HEADING.get(slot)).append(Component.literal(" "));
            for(var ability:AdvancedArmor.Ability.values())if(ability!=AdvancedArmor.Ability.TRANSFER && ability.supports(slot)){
                boolean enabled=AdvancedArmor.enabled(stack,ability);
                String key=ability.name().toLowerCase(Locale.ROOT);
                String glyph=String.valueOf((char)((enabled?0xE220:0xE230)+ability.ordinal()));
                row.append(icon(glyph,"text.govnoshevanie2.armor_configurator.tooltip."+key,session,ability.name(),slot)).append(Component.literal(" "));
            }
            // Native dialog scrolling clips glyphs above the first text widget.
            if(body.isEmpty())row=Component.literal("\n").append(row);
            body.add(new PlainMessage(row,350));
        }
        if(!session.armor().isEmpty()){
            boolean allOn=session.armor().values().stream().allMatch(stack->AdvancedArmor.enabled(stack,AdvancedArmor.Ability.TRANSFER));
            var row=Component.translatable("text.govnoshevanie2.armor_configurator.all_armor").append(Component.literal(" "));
            row.append(icon(String.valueOf((char)(allOn?0xE225:0xE235)),"text.govnoshevanie2.armor_configurator.tooltip.transfer_all",session,"transfer_all",null));
            body.add(new PlainMessage(row,350));
        }else body.add(new PlainMessage(Component.translatable("text.govnoshevanie2.armor_configurator.empty"),200));
        show(player,session,Component.translatable("item.govnoshevanie2.armor_configurator"),body);
    }
    public static void handle(ServerPlayer player,Optional<Tag> payload){
        var session=SESSIONS.get(player);
        if(session==null || payload.isEmpty() || !(payload.get() instanceof CompoundTag tag) || !session.nonce().equals(tag.getStringOr("nonce","")))return;
        String action=tag.getStringOr("action","");
        if(action.equals("close")){SESSIONS.remove(player);player.connection.send(ClientboundClearDialogPacket.INSTANCE);return;}
        if(!player.isAlive() || player.isRemoved() || !holding(player) || session.expires()<player.level().getServer().overworld().getGameTime())return;
        if(action.equals("transfer_all")){
            for(var slot:SLOTS){
                var captured=session.armor().get(slot);var current=player.getItemBySlot(slot);
                if(captured!=null ? current!=captured : AdvancedArmor.isPiece(current)){open(player);return;}
            }
            boolean allOn=session.armor().values().stream().filter(AdvancedArmor::isPiece).allMatch(stack->AdvancedArmor.enabled(stack,AdvancedArmor.Ability.TRANSFER));
            for(var slot:SLOTS){var stack=player.getItemBySlot(slot);if(stack==session.armor().get(slot)&&AdvancedArmor.isPiece(stack)&&AdvancedArmor.enabled(stack,AdvancedArmor.Ability.TRANSFER)==allOn)AdvancedArmor.toggle(stack,AdvancedArmor.Ability.TRANSFER);}
            player.inventoryMenu.broadcastChanges();player.containerMenu.broadcastChanges();AdvancedArmor.tick(player);open(player);return;
        }
        EquipmentSlot slot;
        try{slot=EquipmentSlot.byName(tag.getStringOr("slot",""));}catch(IllegalArgumentException ignored){return;}
        var stack=player.getItemBySlot(slot);
        if(stack!=session.armor().get(slot) || !AdvancedArmor.isPiece(stack)){open(player);return;}
        AdvancedArmor.Ability ability;try{ability=AdvancedArmor.Ability.valueOf(action);}catch(IllegalArgumentException ignored){return;}
        if(ability==AdvancedArmor.Ability.TRANSFER || !ability.supports(slot))return;
        AdvancedArmor.toggle(stack,ability);
        player.inventoryMenu.broadcastChanges();player.containerMenu.broadcastChanges();AdvancedArmor.tick(player);open(player);
    }
}
