package dev.govnoshevanie2;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.datafixers.util.Pair;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket.AttributeSnapshot;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EquipmentSlot;
import dev.govnoshevanie2.mixin.MannequinAccessor;

import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Polymer changes only the client representation; the native zombie keeps its AI and UUID. */
public final class PhaseleonPresentation implements PolymerEntity {
    private final Zombie zombie;
    private final PhaseEcho.Motion echoMotion;
    private final List<SynchedEntityData.DataValue<?>> metadata;
    private final HashMap<UUID, Viewer> viewers = new HashMap<>();
    private static final class Viewer {
        final PhaseSoundGate sounds;
        int flags;
        boolean equipmentVisible;
        Viewer(double distance, int flags, boolean equipmentVisible) {
            this.sounds = new PhaseSoundGate(distance);
            this.flags = flags;
            this.equipmentVisible = equipmentVisible;
        }
    }

    private static final class Model extends Mannequin {
        static final int FIRST_FIELD = Math.min(DATA_PLAYER_MAIN_HAND.id(), DATA_PLAYER_MODE_CUSTOMISATION.id());
        static final net.minecraft.network.syncher.EntityDataAccessor<Byte> FLAGS = DATA_SHARED_FLAGS_ID;
        private static final ResolvableProfile SKIN = ResolvableProfile.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("{\"texture\":\"govnoshevanie2:entity/phaseleon_zombie\",\"model\":\"wide\"}"))
                .getOrThrow();

        Model(Zombie source) {
            super(source.level());
            applyImplicitComponent(DataComponents.PROFILE, SKIN);
            setMainArm(source.getMainArm());
            getEntityData().set(DATA_PLAYER_MODE_CUSTOMISATION, (byte)0);
            ((MannequinAccessor)(Object)this).phaseleonHideDescription(true);
        }
    }

    public PhaseleonPresentation(Zombie zombie) {
        this.zombie = zombie;
        echoMotion = new PhaseEcho.Motion(zombie);
        metadata = new Model(zombie).getEntityData().getNonDefaultValues().stream()
                .filter(value -> value.id() >= Model.FIRST_FIELD).toList();
    }

    @Override public EntityType<?> getPolymerEntityType(PacketContext context) { return EntityTypes.MANNEQUIN; }

    @Override public void beforeEntityTrackerTick(Set<ServerPlayerConnection> connections) {
        if (!connections.isEmpty()) echoMotion.tick(zombie);
    }

    HumanoidPose.Part[] captureEchoPose() { return echoMotion.snapshot(zombie); }

    @Override public void onEntityPacketSent(java.util.function.Consumer<Packet<?>> consumer, Packet<?> packet) {
        if (packet instanceof ClientboundMoveEntityPacket movement && movement.hasPosition())
            echoMotion.receiveMovement(zombie);
        consumer.accept(packet);
    }

    void echoTeleported() { echoMotion.teleported(zombie); }

    @Override public void modifyRawTrackedData(List<SynchedEntityData.DataValue<?>> data, ServerPlayer viewer,
                                               boolean initial) {
        // Zombie/Mob-specific fields overlap numerically with Avatar and Mannequin fields.
        data.removeIf(value -> value.id() >= Model.FIRST_FIELD);
        boolean hasFlags = false;
        for (int i = 0; i < data.size(); i++) {
            var value = data.get(i);
            if (value.id() == Model.FLAGS.id()) {
                data.set(i, SynchedEntityData.DataValue.create(Model.FLAGS, flags(viewer, (Byte)value.value())));
                hasFlags = true;
            }
        }
        if (initial) {
            data.addAll(metadata);
            if (!hasFlags) data.add(SynchedEntityData.DataValue.create(Model.FLAGS,
                    flags(viewer, zombie.getEntityData().get(Model.FLAGS))));
        }
    }

    @Override public List<Pair<EquipmentSlot, ItemStack>> getPolymerVisibleEquipment(
            List<Pair<EquipmentSlot, ItemStack>> items, ServerPlayer viewer) {
        // Keep the native equipment on the server, but only expose its mannequin layers nearby.
        // Vanilla invisibility leaves armor visible, so explicitly clear the packet slots.
        // TelescopeVision can reveal the mob and its equipment to the lifescoper.
        if (!equipmentVisible(viewer)) {
            return items.stream().map(pair -> Pair.of(pair.getFirst(), ItemStack.EMPTY)).toList();
        }
        return items;
    }

    private boolean equipmentVisible(ServerPlayer viewer) {
        return TelescopeVision.isTarget(viewer, zombie)
                || !zombie.isInvisible() && distanceSquared(viewer) < 49;
    }

    private double distanceSquared(ServerPlayer viewer) {
        double dx = viewer.getX() - zombie.getX(), dz = viewer.getZ() - zombie.getZ();
        double dy = viewer.getEyeY() - (zombie.getY() + zombie.getBbHeight() * .5);
        return dx * dx + dy * dy + dz * dz;
    }

    private byte flags(ServerPlayer viewer, byte original) {
        if (TelescopeVision.isTarget(viewer, zombie)) return TelescopeVision.visibleFlags(original);
        double distance = distanceSquared(viewer);
        // Native invisibility also hides shadows/stuck arrows beyond the shader's end.
        // Do not let a separate vanilla fire layer reveal the spectral form.
        return (byte)((original & ~0x41) | clientFlags(distance));
    }

    private static int clientFlags(double distanceSquared) {
        // The entity shader owns the visible 5–7 block fade. Vanilla glowing
        // draws a second, through-wall outline pass, which defeats that fade's
        // normal depth occlusion. Lifescoper targets add glowing in flags().
        return distanceSquared >= 49 ? 0x20 : 0;
    }

    @Override public void modifyRawEntityAttributeData(List<AttributeSnapshot> attributes, ServerPlayer viewer,
                                                       boolean initial) {
        // Mannequin has no baby flag: carry the effective native zombie scale explicitly.
        attributes.removeIf(value -> value.attribute().equals(Attributes.SCALE));
        attributes.add(new AttributeSnapshot(Attributes.SCALE, zombie.getScale(), List.of()));
    }

    @Override public void onEntityTrackerTick(Set<ServerPlayerConnection> connections) {
        long now = zombie.level().getGameTime();
        if (now % 2 != 0) return;
        if (connections.isEmpty()) { viewers.clear(); return; }
        for (var connection : connections) {
            var player = connection.getPlayer();
            double distance = Math.sqrt(distanceSquared(player));
            int flags = clientFlags(distance * distance);
            var state = viewers.get(player.getUUID());
            if (state == null) {
                state = new Viewer(distance, flags, equipmentVisible(player));
                viewers.put(player.getUUID(), state);
            } else if (state.flags != flags) {
                state.flags = flags;
                player.connection.send(new ClientboundSetEntityDataPacket(zombie.getId(), List.of(
                        SynchedEntityData.DataValue.create(Model.FLAGS,
                                flags(player, zombie.getEntityData().get(Model.FLAGS))))));
            }
            boolean equipmentVisible = equipmentVisible(player);
            if (state.equipmentVisible != equipmentVisible) {
                state.equipmentVisible = equipmentVisible;
                var equipment = java.util.Arrays.stream(EquipmentSlot.values())
                        .map(slot -> Pair.of(slot, zombie.getItemBySlot(slot))).toList();
                if (!equipmentVisible) equipment = equipment.stream()
                        .map(pair -> Pair.of(pair.getFirst(), ItemStack.EMPTY)).toList();
                player.connection.send(new ClientboundSetEquipmentPacket(zombie.getId(), equipment));
            }
            var sound = state.sounds.update(distance, now);
            if (sound != PhaseSoundGate.Sound.NONE) {
                SoundVibrations.entity(zombie,sound==PhaseSoundGate.Sound.APPEAR?Content.PHASE_APPEAR:Content.PHASE_DISAPPEAR);
                player.connection.send(new ClientboundSoundPacket(Holder.direct(
                        sound == PhaseSoundGate.Sound.APPEAR ? Content.PHASE_APPEAR : Content.PHASE_DISAPPEAR),
                        SoundSource.HOSTILE, zombie.getX(), zombie.getY(), zombie.getZ(), 1, 1,
                        zombie.getRandom().nextLong()));
            }
        }
        if (now % 40 == 0) viewers.values().removeIf(state -> state.sounds.stale(now));
    }
}
