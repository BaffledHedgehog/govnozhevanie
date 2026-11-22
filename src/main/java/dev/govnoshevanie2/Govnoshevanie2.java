package dev.govnoshevanie2;

import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;

public final class Govnoshevanie2 implements ModInitializer {
    public static final String ID = "govnoshevanie2";
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(ID, path); }
    @Override public void onInitialize() {
        PolymerResourcePackUtils.addModAssets(ID);
        PolymerResourcePackUtils.markAsRequired();
        Content.initialize();
        OreGeneration.initialize();
        PhaseleonZombie.initialize();
        VerificationCommand.register();
    }
}
