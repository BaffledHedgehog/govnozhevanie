package dev.govnoshevanie2;

import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import com.mojang.serialization.Codec;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import java.util.List;

public final class Govnoshevanie2 implements ModInitializer {
    public static final String ID = "govnoshevanie2";
    private static final MetadataSectionType<List<String>> SODIUM_METADATA = new MetadataSectionType<>(
            "sodium", Codec.STRING.listOf().fieldOf("ignored_shaders").codec());
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(ID, path); }
    @Override public void onInitialize() {
        PolymerResourcePackUtils.addModAssets(ID);
        // Sodium uses the adapter in assets/sodium; terrain.fsh remains for vanilla clients.
        PolymerResourcePackUtils.RESOURCE_PACK_CREATION_EVENT.register(builder ->
                builder.getPackMcMetaBuilder().custom(SODIUM_METADATA, List.of("terrain.fsh")));
        PolymerResourcePackUtils.markAsRequired();
        PolymerPackTrafficLimiter.initialize();
        GrimPlayerDimensionState.initialize();
        PistonMovementGrace.initialize();
        PistonMotion.initialize();
        Content.initialize();
        NexusArtifacts.initialize();
        NexusMobAbilities.initialize();
        NexusMobTraits.initialize();
        NexusPotionProjection.initialize();
        NexusAbilityRuntime.initialize();
        NexusAbilityTriggers.initialize();
        NexusWorlds.initialize();
        AdvancedArmor.initialize();
        ArmorConfigurator.initialize();
        FactoryRecipes.initialize();
        FactoryStructure.initialize();
        LostEngineer.initialize();
        LostEngineerHouse.initialize();
        WorldDecay.initialize();
        RottenVillagers.initialize();
        WirelessRedstone.initialize();
        RailwayCharging.initialize();
        WorldAttacks.initialize();
        EndCrystalChain.initialize();
        MobEquipmentScaling.initialize();
        LegacyLootEnchantments.initialize();
        MachineInventory.initialize();
        PencilItem.initialize();
        TrackingMapArrows.initialize();
        CartographerBags.initialize();
        ArtifactBags.initialize();
        ArtifactPassives.initialize();
        EndElytra.initialize();
        EndDragonMechanics.initialize();
        EndFightRecovery.initialize();
        HopperEnhancers.initialize();
        UnloadingFrames.initialize();
        LocalRedirect.initialize();
        OreGeneration.initialize();
        PhaseleonZombie.initialize();
        ResonantCreeper.initialize();
        CrimsonWitherSkeleton.initialize();
        Ronin.initialize();
        BedrockZombifiedPiglin.initialize();
        Darkst.initialize();
        Inverman.initialize();
        DarkstBlackHoles.initialize();
        NetherRoofMobs.initialize();
        HellTower.initialize();
        KatanaDash.initialize();
        SurveillanceCameras.initialize();
        LifeFactorMaskers.initialize();
        BloodWandItem.initialize();
        WeakPoints.initialize();
        Resonance.initialize();
        PackagerItem.initialize();
        CopperNetworks.initialize();
        ElectricLamps.initialize();
        NetherRoofHoles.initialize();
        NetherRoofStartupPrewarm.initialize();
        DimensionalVulnerabilitySensors.initialize();
        PhantomMining.initialize();
        Brains.initialize();
        BrainFood.initialize();
        Machinegun.initialize();
        PhantomSkyPresentation.initialize();
        ExplosionAbsorption.initialize();
        LaserExchangers.initialize();
        LinkedBarrels.initialize();
        Voltmeters.initialize();
        MapSurfaceCache.initialize();
        CartographicScanner.initialize();
        WorkSoundLoop.initialize();
        StoryRecipeMigration.initialize();
        RecipeCatalog.initialize();
        LivingDrillChunks.initialize();
        MinerLaser.initialize();
        PhantomTerrainSampler.initialize();
        NetherRoofAccess.initialize();
        NetherRoofSafety.initialize();
        PlayerCorpses.initialize();
        NetherPortalLinks.initialize();
        TabStats.initialize();
        dev.govnoshevanie2.async.AsyncStructureSearch.initialize();
        VerificationCommand.register();
        AbilityHud.initialize();
    }
}
