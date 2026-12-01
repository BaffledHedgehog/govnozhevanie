package dev.govnoshevanie2.furnaceclickprobe.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.govnoshevanie2.FurnaceClickSyncClientProbe;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerboundContainerClickPacket.class)
abstract class FurnaceClickPacketProbeMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void gv2$recordClick(int containerId, int stateId, short slotNum, byte buttonNum,
            ContainerInput input, it.unimi.dsi.fastutil.ints.Int2ObjectMap<HashedStack> changedSlots,
            HashedStack carriedItem, CallbackInfo callback) {
        if (input != ContainerInput.QUICK_MOVE || buttonNum != 1) return;
        JsonObject report = new JsonObject();
        report.addProperty("container_id", containerId);
        report.addProperty("state_id", stateId);
        report.addProperty("clicked_slot", slotNum);
        report.addProperty("button", buttonNum);
        report.addProperty("input", input.name());
        JsonArray changed = new JsonArray();
        var indices = changedSlots.keySet().iterator();
        while (indices.hasNext()) changed.add(indices.nextInt());
        report.add("changed_slots", changed);
        report.addProperty("carried_stack_present", carriedItem != null);
        FurnaceClickSyncClientProbe.recordClickPacket(report);
    }
}
