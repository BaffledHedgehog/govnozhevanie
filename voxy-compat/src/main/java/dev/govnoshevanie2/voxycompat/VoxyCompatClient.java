package dev.govnoshevanie2.voxycompat;

import dev.govnoshevanie2.voxycompat.mixin.VoxyLevelRendererAccess;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

/** Rebuilds the active Voxy renderer after resource-pack changes. */
public final class VoxyCompatClient implements ClientModInitializer {
    private static final Identifier RELOADER_ID = Identifier.fromNamespaceAndPath(
            "govnoshevanie2-voxy-compat", "voxy_shader_resources");
    private static boolean adapterWasPresent;

    @Override
    public void onInitializeClient() {
        adapterWasPresent = false;
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public Identifier getFabricId() {
                        return RELOADER_ID;
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        Minecraft.getInstance().execute(SkyOpaqueBridge::close);
                        if (!net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("voxy")
                                .map(mod -> mod.getMetadata().getVersion().getFriendlyString().equals("0.2.20-beta")).orElse(false)) return;
                        boolean adapterPresent = VoxyCompatResources.skyAdapterPresent();
                        boolean shouldRebuild = adapterPresent || adapterWasPresent;
                        adapterWasPresent = adapterPresent;
                        if (!shouldRebuild) return;
                        VoxyCompatResources.resetForResourceReload();
                        Minecraft client = Minecraft.getInstance();
                        if (client.level == null) return;
                        client.execute(() -> {
                            if (client.level == null) return;
                            var access = (VoxyLevelRendererAccess) (Object) client.levelRenderer;
                            access.govnoshevanie2$shutdownRenderer();
                            access.govnoshevanie2$createRenderer();
                        });
                    }
                });
    }
}
