package dev.govnoshevanie2;

import com.google.gson.*;
import com.mojang.serialization.Codec;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.*;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Per-life state, oriented head mining, and receiver-only text projections. */
public final class Brains {
    private static final AttachmentType<Boolean> MISSING=AttachmentRegistry.create(Govnoshevanie2.id("no_brains"),
            builder->builder.persistent(Codec.BOOL).copyOnDeath());
    private static final AttachmentType<Boolean> HARVESTED=AttachmentRegistry.create(
            Govnoshevanie2.id("brain_harvested"),builder->builder.persistent(Codec.BOOL).copyOnDeath());
    private record View(long seed,String language){}
    private static final Map<UUID,View> VIEWS=new ConcurrentHashMap<>();
    private static final Map<ServerPlayer,Boolean> ACTIVE=new IdentityHashMap<>();
    private static final String ALPHABET=alphabet();
    private static final Map<String,String> EN=language("en_us"),RU=language("ru_ru");
    private Brains(){}
    public static void initialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            if(missing(handler.player))activate(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            VIEWS.remove(handler.player.getUUID());ACTIVE.remove(handler.player);
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer,player,alive)->{
            ACTIVE.remove(oldPlayer);
            if(!alive){
                ((AttachmentTarget)player).setAttached(MISSING,false);
                ((AttachmentTarget)player).setAttached(HARVESTED,false);
            }
            if(missing(player))activate(player);
            else{
                VIEWS.remove(player.getUUID());
                ACTIVE.put(player,true);
                AbilityHud.set(player,AbilityHud.Channel.BRAINS,null);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            var iterator=ACTIVE.entrySet().iterator();
            while(iterator.hasNext()){
                var entry=iterator.next();var player=entry.getKey();
                if(player.isRemoved()){iterator.remove();continue;}
                if(!missing(player)){
                    AbilityHud.set(player,AbilityHud.Channel.BRAINS,null);
                    if(entry.getValue() && player.connection.hasClientLoaded()){
                        refresh(player);iterator.remove();
                    }else if(!entry.getValue())iterator.remove();
                    continue;
                }
                AbilityHud.set(player,AbilityHud.Channel.BRAINS,Component.translatable("status.govnoshevanie2.no_brains"));
                if(entry.getValue() && player.connection.hasClientLoaded()){entry.setValue(false);refresh(player);}
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{VIEWS.clear();ACTIVE.clear();});
        AttackEntityCallback.EVENT.register((player,world,hand,entity,hit)->{
            if(!player.getMainHandItem().is(Content.PHANTOM_PICKAXE))return InteractionResult.PASS;
            if(!(player instanceof ServerPlayer caster) || Brains.aim(caster).player()==null)return InteractionResult.PASS;
            PhantomMining.punch(caster);
            return InteractionResult.FAIL;
        });
        PolymerItemUtils.CONTEXT_ITEM_CHECK.register((stack,context)->view(context)!=null && book(stack));
        PolymerItemUtils.ITEM_MODIFICATION_EVENT.register((original,client,context)->{
            var view=view(context);return view==null || !book(original)?client:projectBook(client,view);
        });
        VanillaItemHints.register(Items.PLAYER_HEAD,BrainBlockItem::present);
        net.minecraft.world.level.block.DispenserBlock.registerBehavior(Content.STEEL_FLINT_AND_STEEL,
                Objects.requireNonNull(net.minecraft.world.level.block.DispenserBlock.DISPENSER_REGISTRY.get(Items.FLINT_AND_STEEL)));
    }
    static boolean missing(ServerPlayer player){return Boolean.TRUE.equals(((AttachmentTarget)player).getAttached(MISSING));}
    static boolean harvested(ServerPlayer player){
        // Older versions kept a separate lifetime flag after the owner ate
        // their brain. Such saved flags must not block a restored brain.
        return missing(player);
    }
    static void take(ServerPlayer player){
        ((AttachmentTarget)player).setAttached(MISSING,true);
        ((AttachmentTarget)player).setAttached(HARVESTED,true);
        // Native book/sign editors cache their pages locally. Close the old
        // view before sending projections so it cannot retain readable text.
        player.closeContainer();activate(player);
    }
    static void restore(ServerPlayer player){
        ((AttachmentTarget)player).setAttached(HARVESTED,false);
        ((AttachmentTarget)player).setAttached(MISSING,false);
        player.closeContainer();
        VIEWS.remove(player.getUUID());
        // The normal language/text projection must be refreshed on the next
        // server tick, after any cached book or sign editor has closed.
        ACTIVE.put(player,true);
    }
    private static void activate(ServerPlayer player){
        VIEWS.put(player.getUUID(),new View(player.getRandom().nextLong(),player.clientInformation().language()));
        ACTIVE.put(player,true);
    }
    private static View view(PacketContext context){
        if(context==null)return null;var profile=context.get(PacketContext.GAME_PROFILE);
        return profile==null?null:VIEWS.get(profile.id());
    }
    private static void refresh(ServerPlayer player){
        player.inventoryMenu.sendAllDataToRemote();
        if(player.containerMenu!=player.inventoryMenu)player.containerMenu.sendAllDataToRemote();
        player.getChunkTrackingView().forEach(pos->{
            var chunk=player.level().getChunkSource().getChunkNow(pos.x(),pos.z());
            if(chunk!=null)for(var entity:chunk.getBlockEntities().values())if(entity instanceof SignBlockEntity){
                var packet=entity.getUpdatePacket();if(packet!=null)player.connection.send(packet);
            }
        });
    }
    public record Aim(ServerPlayer player,boolean blocked){}
    public record Head(Vec3 center,Vec3 right,Vec3 up,Vec3 forward,double side){
        Vec3 local(Vec3 point){var delta=point.subtract(center);return new Vec3(delta.dot(right),delta.dot(up),delta.dot(forward));}
        public Quaternionf rotation(){return new Quaternionf().setFromNormalized(new Matrix3f()
                .setColumn(0,right.toVector3f()).setColumn(1,up.toVector3f()).setColumn(2,forward.toVector3f()));}
    }
    public static Head head(ServerPlayer player){
        double scale=player.getScale()*.9375,yaw=Math.toRadians(player.getYRot()),pitch=Math.toRadians(player.getXRot());
        var right=new Vec3(Math.cos(yaw),0,Math.sin(yaw));var flat=new Vec3(-Math.sin(yaw),0,Math.cos(yaw));
        var up=new Vec3(flat.x*Math.sin(pitch),Math.cos(pitch),flat.z*Math.sin(pitch));
        var forward=new Vec3(flat.x*Math.cos(pitch),-Math.sin(pitch),flat.z*Math.cos(pitch));
        var center=player.getEyePosition().add(0,-.22*scale,0).add(up.scale(.25*scale));
        return new Head(center,right,up,forward,.5625*scale);
    }
    public static Aim aim(ServerPlayer caster){
        var eye=caster.getEyePosition();double reach=Math.min(caster.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE),
                LoadedRay.loadedDistance(caster.level(),eye,caster.getLookAngle(),caster.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE)));
        var end=eye.add(caster.getLookAngle().scale(reach));
        var block=caster.level().clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,caster));
        double limit=block.getType()==HitResult.Type.BLOCK?eye.distanceToSqr(block.getLocation()):reach*reach;
        ServerPlayer chosen=null;double nearestHead=limit;Entity nearestBody=null;double bodyDistance=limit;
        for(var entity:caster.level().getEntities(caster,new AABB(eye,end).inflate(1),e->e.isPickable() && e.isAlive() && !e.isSpectator())){
            var body=entity.getBoundingBox().clip(eye,end);
            if(body.isPresent() && eye.distanceToSqr(body.get())<bodyDistance){nearestBody=entity;bodyDistance=eye.distanceToSqr(body.get());}
            if(!(entity instanceof ServerPlayer target))continue;
            var head=head(target);double half=head.side/2;
            var hit=new AABB(-half,-half,-half,half,half,half).clip(head.local(eye),head.local(end));
            if(hit.isEmpty())continue;
            double distance=head.local(eye).distanceToSqr(hit.get());
            if(distance<nearestHead){nearestHead=distance;chosen=target;}
        }
        if(nearestBody!=null && nearestBody!=chosen && bodyDistance<nearestHead)return new Aim(null,true);
        return new Aim(chosen,chosen!=null || nearestBody!=null);
    }
    static boolean harvest(ServerPlayer miner,ServerPlayer target){
        if(missing(target) || harvested(target)){
            miner.level().playSound(null,target.getX(),target.getEyeY(),target.getZ(),Content.DRILL_PLACE_NOT_FINE,
                    net.minecraft.sounds.SoundSource.PLAYERS,1,1);
            miner.sendSystemMessage(Component.translatable("message.govnoshevanie2.no_brains"));return false;
        }
        if(!PhantomEnchantments.dropThrownBy(miner,target,BrainBlockItem.forPlayer(target)))return false;
        take(target);return true;
    }
    private static String alphabet(){
        var out=new StringBuilder();
        for(int[] range:new int[][]{{33,126},{0x391,0x3a9},{0x410,0x44f},{0x2190,0x21ff},{0x2500,0x257f}})
            for(int c=range[0];c<=range[1];c++)if(c!=0x3a2)out.append((char)c);
        return out.toString();
    }
    private static Map<String,String> language(String name){
        try(var stream=Brains.class.getResourceAsStream("/assets/govnoshevanie2/lang/"+name+".json")){
            if(stream==null)return Map.of();var result=new HashMap<String,String>();
            JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject()
                    .entrySet().forEach(e->result.put(e.getKey(),e.getValue().getAsString()));return Map.copyOf(result);
        }catch(IOException error){throw new UncheckedIOException(error);}
    }
    private static String render(Component text,View view){
        String base;
        if(text.getContents() instanceof TranslatableContents translated){
            String pattern=(view.language.startsWith("ru")?RU:EN).get(translated.getKey());
            if(pattern==null)pattern=net.minecraft.locale.Language.getInstance().getOrDefault(translated.getKey());
            Object[] args=Arrays.stream(translated.getArgs()).map(a->a instanceof Component c?render(c,view):a).toArray();
            try{base=String.format(Locale.ROOT,pattern,args);}catch(IllegalFormatException error){base=pattern;}
        }else base=text.getContents().<String>visit(Optional::of).orElse("");
        var result=new StringBuilder(base);for(var sibling:text.getSiblings())result.append(render(sibling,view));return result.toString();
    }
    private static String scramble(String source,View view){
        var random=new Random(view.seed^source.hashCode());var out=new StringBuilder(source.length());
        source.codePoints().forEach(c->out.append(c=='\n'?'\n':ALPHABET.charAt(random.nextInt(ALPHABET.length()))));return out.toString();
    }
    private static Component scramble(Component text,View view){
        return Component.literal(scramble(render(text,view),view)).setStyle(text.getStyle().withObfuscated(false)
                .withClickEvent(null).withHoverEvent(null).withFont(new FontDescription.Resource(Identifier.withDefaultNamespace("default"))));
    }
    public static CompoundTag signTag(CompoundTag original){
        var view=view(PacketContext.get());
        if(view==null || !original.contains("front_text") && !original.contains("back_text"))return original;
        var result=original.copy();
        for(String side:List.of("front_text","back_text")){
            var text=result.getCompoundOrEmpty(side);
            for(String field:List.of("messages","filtered_messages")){
                var lines=text.getListOrEmpty(field);
                for(int i=0;i<lines.size();i++){
                    var component=ComponentSerialization.CODEC.parse(NbtOps.INSTANCE,lines.get(i)).result();
                    if(component.isPresent())lines.set(i,ComponentSerialization.CODEC.encodeStart(NbtOps.INSTANCE,scramble(component.get(),view)).getOrThrow());
                }
            }
        }
        return result;
    }
    private static boolean book(ItemInstance stack){
        var type=stack.typeHolder().value();
        return type==Items.BOOK || type==Items.WRITABLE_BOOK || type==Items.WRITTEN_BOOK || type==Items.ENCHANTED_BOOK
                || type==Items.KNOWLEDGE_BOOK || stack.get(DataComponents.WRITTEN_BOOK_CONTENT)!=null
                || stack.get(DataComponents.WRITABLE_BOOK_CONTENT)!=null;
    }
    private static ItemStack projectBook(ItemStack source,View view){
        var output=source.copy();var written=source.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if(written!=null)output.set(DataComponents.WRITTEN_BOOK_CONTENT,new WrittenBookContent(
                Filterable.passThrough(scramble(written.title().raw(),view)),scramble(written.author(),view),written.generation(),
                written.pages().stream().map(p->Filterable.passThrough(scramble(p.raw(),view))).toList(),true));
        var writable=source.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if(writable!=null)output.set(DataComponents.WRITABLE_BOOK_CONTENT,new WritableBookContent(
                writable.pages().stream().map(p->Filterable.passThrough(scramble(p.raw(),view))).toList()));
        var lore=source.get(DataComponents.LORE);if(lore!=null)output.set(DataComponents.LORE,new ItemLore(lore.lines().stream().map(c->scramble(c,view)).toList()));
        for(var type:List.of(DataComponents.CUSTOM_NAME,DataComponents.ITEM_NAME)){
            var name=source.get(type);if(name!=null)output.set(type,scramble(name,view));
        }
        var enchants=source.get(DataComponents.STORED_ENCHANTMENTS);
        if(enchants!=null){
            var context=PacketContext.get();var access=context==null?null:context.get(PacketContext.REGISTRY_ACCESS);
            if(access!=null){var registry=access.lookupOrThrow(Registries.ENCHANTMENT);var mirrored=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
                for(var entry:enchants.entrySet()){
                    var key=entry.getKey().unwrapKey().orElseThrow().identifier();
                    var mirror=registry.get(net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT,mirror(key)));
                    mirrored.set(mirror.<net.minecraft.core.Holder<Enchantment>>map(h->h).orElse(entry.getKey()),entry.getIntValue());
                }
                output.set(DataComponents.STORED_ENCHANTMENTS,mirrored.toImmutable());
            }
        }
        return output;
    }
    public static Identifier mirror(Identifier id){return Govnoshevanie2.id("brainless/"+id.getNamespace()+"/"+id.getPath());}
    public static ClientboundContainerSetDataPacket clue(ServerPlayer player,ClientboundContainerSetDataPacket packet){
        if(!missing(player) || !(player.containerMenu instanceof EnchantmentMenu)
                || packet.getContainerId()!=player.containerMenu.containerId || packet.getId()<4 || packet.getId()>6 || packet.getValue()<0)return packet;
        var registry=player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);var original=registry.byId(packet.getValue());
        if(original==null)return packet;
        var replacement=registry.get(net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT,mirror(registry.getKey(original))));
        return replacement.isEmpty()?packet:new ClientboundContainerSetDataPacket(packet.getContainerId(),packet.getId(),registry.getId(replacement.get().value()));
    }
    public static ServerboundEditBookPacket editBook(ServerPlayer player,ServerboundEditBookPacket packet){
        var view=VIEWS.get(player.getUUID());if(view==null)return packet;
        var stack=player.getInventory().getItem(packet.slot());var book=stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if(book==null)return packet;var pages=new ArrayList<>(packet.pages());
        for(int i=0;i<Math.min(pages.size(),book.pages().size());i++){
            String original=book.pages().get(i).raw();if(pages.get(i).equals(scramble(original,view)))pages.set(i,original);
        }
        return new ServerboundEditBookPacket(packet.slot(),pages,packet.title());
    }
    public static java.util.function.UnaryOperator<SignText> preserveSignComponents(
            net.minecraft.world.entity.player.Player player, List<FilteredText> submitted,
            java.util.function.UnaryOperator<SignText> vanillaUpdate) {
        var view=VIEWS.get(player.getUUID());if(view==null)return vanillaUpdate;
        return original->{
            SignText updated=vanillaUpdate.apply(original);
            var raw=original.getMessages(false);var filtered=original.getMessages(true);
            var mutable=updated.asMutable();boolean restored=false;
            for(int i=0;i<Math.min(submitted.size(),raw.size());i++){
                if(submitted.get(i).raw().equals(scramble(render(raw.get(i),view),view))){
                    mutable.setLine(i,raw.get(i),filtered.get(i));restored=true;
                }
            }
            return restored?mutable.asImmutable():updated;
        };
    }
}
