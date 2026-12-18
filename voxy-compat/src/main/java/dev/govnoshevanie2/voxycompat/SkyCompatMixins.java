package dev.govnoshevanie2.voxycompat;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;
import java.util.*;

/** Vanilla/Sodium support does not require Voxy classes to exist. */
public final class SkyCompatMixins implements IMixinConfigPlugin {
    @Override public void onLoad(String name){}
    @Override public String getRefMapperConfig(){return null;}
    @Override public boolean shouldApplyMixin(String target,String mixin){
        if(mixin.endsWith("NvidiumSkyPassMixin"))
            return FabricLoader.getInstance().isModLoaded("nvidium")&&FabricLoader.getInstance().isModLoaded("sodium");
        if(!mixin.substring(mixin.lastIndexOf('.')+1).startsWith("Voxy"))return true;
        return FabricLoader.getInstance().getModContainer("voxy").map(mod->mod.getMetadata().getVersion().getFriendlyString().equals("0.2.20-beta")).orElse(false);
    }
    @Override public void acceptTargets(Set<String> mine,Set<String> others){}
    @Override public List<String> getMixins(){return null;}
    @Override public void preApply(String target,ClassNode node,String mixin,IMixinInfo info){}
    @Override public void postApply(String target,ClassNode node,String mixin,IMixinInfo info){}
}
