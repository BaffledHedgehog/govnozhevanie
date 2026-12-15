package dev.govnoshevanie2.mixin;

import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.RegistryLayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MinecraftServer.class)
public interface MinecraftServerRegistriesAccessor {
    @Accessor("levels")
    java.util.Map<ResourceKey<Level>, ServerLevel> nexus$getLevels();

    @Accessor("storageSource")
    LevelStorageSource.LevelStorageAccess nexus$getStorage();

    @Mutable
    @Accessor("registries")
    void nexus$setRegistries(LayeredRegistryAccess<RegistryLayer> registries);
}
