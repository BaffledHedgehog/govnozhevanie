package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.Brains;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import java.util.*;
import java.util.function.UnaryOperator;

public final class BrainlessTextMixin {
    @Mixin(ClientboundBlockEntityDataPacket.class)
    static abstract class SignUpdate {
        @ModifyReturnValue(method="getTag",at=@At("RETURN"))
        private CompoundTag gv2$signProjection(CompoundTag tag){return Brains.signTag(tag);}
    }
    @Mixin(targets="net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData$BlockEntityInfo")
    static abstract class ChunkSigns {
        @ModifyReturnValue(method="tag",at=@At("RETURN"))
        private Optional<CompoundTag> gv2$chunkSigns(Optional<CompoundTag> tag){return tag.map(Brains::signTag);}
    }
    @Mixin(ServerCommonPacketListenerImpl.class)
    static abstract class Clues {
        @ModifyVariable(method="send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",at=@At("HEAD"),argsOnly=true)
        private Packet<?> gv2$obscureClue(Packet<?> packet){
            return packet instanceof ClientboundContainerSetDataPacket data
                    && (Object)this instanceof ServerGamePacketListenerImpl listener?Brains.clue(listener.player,data):packet;
        }
    }
    @Mixin(SignBlockEntity.class)
    static abstract class PreserveSignComponents {
        @ModifyArg(method="updateSignText",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/entity/SignBlockEntity;updateText(Ljava/util/function/UnaryOperator;Lnet/minecraft/world/level/block/entity/SignTextSlot;)Z"),index=0)
        private UnaryOperator<SignText> gv2$preserveUnchangedComponentTrees(
                UnaryOperator<SignText> update,@Local(argsOnly=true) Player player,
                @Local(argsOnly=true) List<FilteredText> submitted){
            return Brains.preserveSignComponents(player,submitted,update);
        }
    }
    @Mixin(ServerGamePacketListenerImpl.class)
    static abstract class Edits {
        @Shadow public ServerPlayer player;
        // These private update methods run on the server executor after filtering.
        @ModifyVariable(method={"updateBookContents","signBook"},at=@At("HEAD"),argsOnly=true)
        private List<FilteredText> gv2$preserveBook(List<FilteredText> text,@Local(argsOnly=true) int slot){
            var raw=text.stream().map(FilteredText::raw).toList();
            var restored=Brains.editBook(player,new ServerboundEditBookPacket(slot,raw,Optional.empty())).pages();
            var result=new ArrayList<>(text);
            for(int i=0;i<text.size();i++)if(!raw.get(i).equals(restored.get(i)))result.set(i,FilteredText.passThrough(restored.get(i)));
            return result;
        }
    }
}
