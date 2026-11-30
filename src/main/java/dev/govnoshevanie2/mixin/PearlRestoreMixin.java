package dev.govnoshevanie2.mixin;

import net.minecraft.core.UUIDUtil;
import net.minecraft.core.SectionPos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reuse a pearl already present in the target level instead of restoring a second copy with its UUID. */
@Mixin(ServerPlayer.class)
abstract class PearlRestoreMixin {
    @Inject(method = "loadAndSpawnEnderPearl", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$reuseExistingPearl(ValueInput input, CallbackInfo ci) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        var uuid = input.read("UUID", UUIDUtil.CODEC).orElse(null);
        var ownerUuid = input.read("Owner", UUIDUtil.CODEC).orElse(null);
        var dimension = input.read("ender_pearl_dimension", Level.RESOURCE_KEY_CODEC).orElse(null);
        var savedPosition = input.read("Pos", net.minecraft.world.phys.Vec3.CODEC).orElse(null);
        if (uuid == null || dimension == null) return;

        ServerLevel pearlLevel = player.level().getServer().getLevel(dimension);
        if (pearlLevel == null) return;
        PersistentEntitySectionManager<Entity> entityManager =
                ((ServerLevelEntityManagerAccessor) pearlLevel).govnoshevanie2$getEntityManager();
        Entity existing = pearlLevel.getEntity(uuid);
        if (existing == null && savedPosition != null) {
            EntitySectionStorage<Entity> sections =
                    ((PersistentEntitySectionManagerAccessor) (Object) entityManager)
                            .govnoshevanie2$getSectionStorage();
            EntitySection<Entity> section = sections.getSection(
                    SectionPos.asLong(BlockPos.containing(savedPosition)));
            if (section != null) {
                existing = section.getEntities().filter(entity -> uuid.equals(entity.getUUID())).findFirst().orElse(null);
            }
        }

        if (existing == null) {
            // A UUID can already be registered in a non-accessible entity section, even
            // though ServerLevel.getEntity cannot return it yet. Do not retry the native
            // addWithUUID path in that case: PersistentEntitySectionManager rejects it.
            boolean uuidAlreadyRegistered = entityManager.isLoaded(uuid);
            if (uuidAlreadyRegistered) ci.cancel();
            return;
        }

        if (existing instanceof ThrownEnderpearl pearl && player.getUUID().equals(ownerUuid)) {
            EntityReference<Entity> existingOwner = ((ProjectileOwnerAccessor) (Object) pearl)
                    .govnoshevanie2$getOwnerReference();
            Entity resolvedOwner = pearl.getOwner();
            if (existingOwner != null && player.getUUID().equals(existingOwner.getUUID())
                    && (resolvedOwner == null || resolvedOwner == player)) {
                pearl.setOwner(player);
                player.registerEnderPearl(pearl);
                ServerPlayer.placeEnderPearlTicket(pearlLevel, pearl.chunkPosition());
            }
        }

        // The UUID is occupied in the target level. Reusing the owned pearl above is
        // lossless; for any other collision the saved copy is stale/corrupt, and vanilla's
        // addWithUUID failure would otherwise leave a phantom in the player's pearl set.
        ci.cancel();
    }
}
