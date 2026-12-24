"""Serial, bounded native regressions for newly introduced content interactions."""
from pathlib import Path
import hashlib,json,shutil,socket,subprocess,time,zipfile,sys,os
ROOT=Path(__file__).resolve().parents[1];W=ROOT/'.tools/ronin-check';S=ROOT/'.tools/scanner-beam-check/server';J=ROOT/'.tools/jdk-25.0.5+8/bin'
mode=sys.argv[1];entry={'relic-migration':'RelicBalanceMigrationProbe','bedrock-void':'BedrockVoidDamageProbe','nexus-rtp':'NexusAsyncTeleportProbe','copper-topology':'CopperTopologyProbe','nexus-sky-environment':'NexusSkyEnvironmentProbe','nexus-dimension-catalog':'NexusDimensionCatalogProbe','nexus-imported-sources':'NexusImportedSourcesProbe','nexus-catalog-audit':'NexusImportedCatalogAudit','nexus-import-world-cycle':'NexusImportedWorldCycleProbe','nexus-boss-rate':'NexusBossRateProbe','copper-direction':'CopperDirectionProbe','inverman-damage':'InvermanDamageProbe','wireless-multi':'WirelessMultiProbe','copper-comparator':'CopperComparatorProbe','recipe-craftability':'RecipeCraftabilityProbe','orb-waterlogged':'OrbChamberProbe','meteor-impact':'MeteorImpactProbe','drill-copper-output':'DrillCopperOutputProbe','saw-copper-output':'CircularSawNetworkProbe','legacy-books':'LegacyBookTooltipProbe','corpse-registry':'CorpseRegistryProbe','relic-lore':'NexusRelicLoreProbe','linked-barrel-refresh':'LinkedBarrelRefreshProbe','darkst-block-pull':'DarkstBlockPullProbe','crafter-orientation':'CrafterOrientationProbe','conveyor-furnace-hopper':'ConveyorFurnaceHopperProbe','custom-block-sounds':'CustomBlockSoundProbe','piston-links':'PistonLinksProbe','drowned-combat':'DrownedCombatProbe','meteor-flight':'MeteorFlightProbe','artifact-smelting':'ArtifactSmeltingProbe','artifact-health':'ArtifactHealthRefreshProbe','relic-validation':'NexusRelicValidationProbe','relic-examples':'NexusRelicExamplesProbe','camera-storage':'SurveillanceStorageProbe','nexus-entities':'NexusEntitiesProbe','nexus-terrain':'NexusTerrainProbe','nexus-rings':'NexusRingsProbe','nexus-runtime':'NexusRuntimeProbe','nexus-atlas':'NexusAtlasProbe','nexus-rewards':'NexusRewardsProbe','nexus':'NexusGenerationProbe','conveyor-sorter':'ConveyorSorterProbe','minecart-collision':'MinecartCollisionProbe','brains-food':'BrainsFoodProbe','phantom-enchants':'PhantomEnchantProbe','brains':'BrainsProbe','machinegun':'MachinegunProbe','tracking-any':'TrackingAnyEntityProbe','roof-border-mushroom':'RoofBorderMushroomProbe','nether-roof-startup':'NetherRoofStartupProbe','settings':'ContentSettingsProbe','railway-charger':'RailwayChargerProbe','engineer-armor':'LostEngineerArmorProbe','sky-harvest':'PhantomSkyHarvestProbe','hopper':'HopperPickupProbe','nether-roof-loading':'NetherRoofLoadingProbe','corpse-roof':'CorpseRoofProbe','dimlaser-audio':'DimlaserAudioProbe','nether-roof-terrain':'NetherRoofTerrainProbe','nether-roof-displacement':'NetherRoofDisplacementProbe','conveyor-routing-power':'ConveyorRoutingPowerProbe','phantom-mining':'PhantomMiningProbe','phantom-light':'PhantomLightProbe','magic-availability':'MagicProtectionAvailabilityProbe','electric-lamp':'ElectricLampProbe','air-sun':'AirSunProbe','mob-transport':'MobTransportProbe','ronin-fall':'RoninFallProbe','tracking-player':'TrackingPlayerProbe','glider-wear':'GlidingWearProbe','conveyor-factory':'ConveyorFactoryQueueProbe','piston-interaction':'PistonInteractionProbe','life-masker':'LifeFactorMaskerProbe','experience':'ExperienceOrbMergeProbe','linked-barrel-persistence':'LinkedBarrelPersistenceProbe','phantom-miner':'PhantomMinerProbe','tracking-revocation':'TrackingRevocationProbe','linked-barrel':'LinkedBarrelProbe','mob-equipment':'MobEquipmentScalingProbe','resonator-enchants':'ResonatorEnchantProbe','magic-protection':'MagicProtectionProbe','ronin-balance':'RoninBalanceProbe','meteor':'MeteorBlastProbe','ronin-continuation':'RoninContinuationProbe','armor-resistance':'AdvancedArmorEnchantResistanceProbe','block-use':'BlockUsePriorityProbe','conveyor':'ConveyorQueueEdgeProbe','conveyor-routing':'ConveyorRoutingProbe','conveyor-routing-paths':'ConveyorRoutingPathsProbe','weak':'WeakPointEdgeProbe','armor':'AdvancedArmorProbe','piston':'PistonCargoEdgeProbe','sound':'SoundVibrationProbe','merge-perf':'ItemMergePerfProbe','merge':'ConveyorMergeProbe','crafter':'CopperCrafterProbe','tab':'TabDimensionProbe','shoes':'ShoeCoversProbe','idle-roof':'IdleRoofProbe','mob-enchants':'MobEnchantRebalanceProbe','anvil-enchants':'AnvilEnchantLevelProbe','discovery-ronin':'DiscoveryRoninProbe','fimoz':'FimozProbe','knockback':'StrongKnockbackProbe','katana':'KatanaProbe','factory-audio':'FactoryAudioProbe','processor':'ProcessorFactoryProbe','house':'LostEngineerHouseProbe','house-backfill':'LostEngineerHouseBackfillProbe','fast-frame':'FastUnloadingFrameProbe','world-decay':'WorldDecayProbe','structure-frequency':'WorldDecayStructureProbe','laser-magnet':'LaserMagnetProbe','tracking-maps':'CartographerBagProbe','orb-expiry':'OrbExpiryProbe','dragon-rebirth':'EndDragonRebirthProbe','dragon-combat':'EndDragonMechanicsProbe','world-water':'WorldDecayProbe','nether-roof-portal':'NetherRoofPortalProbe','nether-roof-sensor':'NetherRoofSensorProbe','nether-roof-mobs':'NetherRoofMobsProbe','laser-loss':'LaserLossProbe','orb-frame-blast':'OrbFrameBlastProbe','orb-chamber':'OrbChamberProbe','orb-recycle':'OrbRecycleProbe','nether-roof-expansion':'NetherRoofExpansionProbe'}[mode]
source=Path(sys.argv[sys.argv.index('--jar')+1]).resolve() if '--jar' in sys.argv else ROOT/'build/libs/govnoshevanie2-0.1.0.jar'
ns={'__file__':str(W/'run_scanner_map_render.py')}
exec((W/'run_scanner_map_render.py').read_text(encoding='utf-8').split('server_classpath =',1)[0],ns)
cp=str(ROOT/'build/libs/govnoshevanie2-0.1.0.jar')+';'+(ROOT/'.tools/scanner-beam-check/factory-render-server.args').read_text(encoding='utf-8').splitlines()[3].strip(chr(34))
cp=cp.replace('E:/servers_mew/govnozhevanie',ROOT.as_posix())
if mode in ('world-decay','world-water'):cp+=';'+str(ROOT/'server/mods/ledger-1.3.25.jar')
sources=[ROOT/'scripts/java'/(entry+'.java')]
if mode=='artifact-health':sources.extend(ROOT/'scripts/java'/name for name in ('ProbePackets.java','VulnerableProbePlayer.java','ArtifactBagTickAccess.java'))
if mode in ('nexus-rtp','bedrock-void'):sources.append(ROOT/'scripts/java/ProbeActors.java')
if mode=='nexus-sky-environment':sources.extend(ROOT/'scripts/java'/name for name in ('NexusSkyFixture.java','ProbePackets.java'))
if mode in ('nexus-dimension-catalog','nexus-imported-sources','nexus-catalog-audit','nexus-import-world-cycle'):sources.append(ROOT/'scripts/java/NexusRuntimeProbeAccess.java')
if mode=='nexus-import-world-cycle':sources.append(ROOT/'scripts/java/NexusImportedWorldCycleProbeAccess.java')
if mode=='recipe-craftability':sources.extend(ROOT/'scripts/java'/name for name in ('RecipePearlChecks.java','ProbePackets.java'))
if mode=='linked-barrel-refresh':sources.extend(ROOT/'scripts/java'/name for name in ('LinkedBarrelRefreshAccess.java','LinkedBarrelRefreshPublication.java'))
if mode=='darkst-block-pull':sources.append(ROOT/'scripts/java/BlockPullFailureMixin.java')
if mode=='custom-block-sounds':sources.append(ROOT/'scripts/java/ProbePackets.java')
if mode=='wireless-multi':sources.append(ROOT/'scripts/java/ProbeActors.java')
if mode=='inverman-damage':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java','VulnerableProbePlayer.java'))
if mode=='piston-links':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java','PistonCompassProbe.java'))
if mode=='drowned-combat':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
if mode in ('meteor-flight','meteor-impact'):sources.append(ROOT/'scripts/java/ProbePackets.java')
if mode in ('artifact-smelting','artifact-health'):sources.append(ROOT/'scripts/java/ProbeActors.java')
if mode=='relic-validation':sources.extend(ROOT/'scripts/java'/name for name in ('NexusRelicExamplesProbe.java','NexusRelicExamplesContext.java','NexusRelicValidationEquipmentAccess.java','NexusRelicAppraisalChecks.java','NexusRelicPolicyChecks.java','ProbeActors.java'))
if mode=='relic-examples':sources.append(ROOT/'scripts/java/NexusRelicExamplesContext.java')
if mode in ('relic-lore','nexus-rewards'):sources.append(ROOT/'scripts/java/RelicDurabilityChecks.java')
if mode=='relic-lore':sources.extend(ROOT/'scripts/java'/name for name in ('ProjectileDuplicateChecks.java','NexusItemActionCooldownChecks.java'))
if mode=='relic-lore':sources.extend(ROOT/'scripts/java'/name for name in ('AsyncMapLootPreservationChecks.java','ArtifactRarityChecks.java','NexusEnchantmentNormalizationChecks.java','NexusEnchantmentNameChecks.java','NexusArmorBalanceChecks.java','NexusBookLoreChecks.java','NexusCarrierTriggerChecks.java','NexusCustomMobRelicChecks.java','NexusTeleportChecks.java','NexusAbilityFeedbackChecks.java','NexusRelicAppraisalEdgeChecks.java','NexusRelicStrengthChecks.java','ElectricArmorWearChecks.java','NexusSkyFixture.java','ProbeActors.java','ProbePackets.java'))
if mode=='nexus-rewards':sources.extend(ROOT/'scripts/java'/name for name in ('NexusRelicEffectChecks.java','NexusReactiveDefenseChecks.java','VulnerableProbePlayer.java','ProbePackets.java'))
if mode=='camera-storage':sources.extend(ROOT/'scripts/java'/name for name in ('SurveillanceStorageAccess.java','SurveillanceStoragePublication.java'))
if mode in ('nexus-entities','nexus-runtime'):sources.append(ROOT/'scripts/java/NexusMobLandingChecks.java')
if mode=='nexus-entities':sources.extend(ROOT/'scripts/java'/name for name in ('NexusEcologyChecks.java','NexusSpawnPoolChecks.java','NexusObjectChecks.java','NexusProjectileProbeChecks.java','NexusAbilityChecks.java','NexusCaveFeatureChecks.java','NexusMobTraitsChecks.java','NexusMobNbtChecks.java','NexusMobEquipmentChecks.java','NexusAbilityExecutionChecks.java','NativeAmplifierChecks.java','NexusPotionProjectionChecks.java'))
if mode=='nexus-rewards':sources.extend(ROOT/'scripts/java'/name for name in ('NexusSpawnPoolChecks.java','NexusActionChecks.java','NexusRelicUsabilityChecks.java','NexusArtifactChecks.java','NexusRelicOutlierChecks.java','NexusRelicBudgetChecks.java','NexusReportedMaceChecks.java','NexusRewardsLootChecks.java','NexusGeneratedEnchantmentChecks.java','NexusEnchantmentDiscoveryChecks.java','NexusEnchantmentMenuProbeAccess.java','NexusEnchantmentMetricChecks.java','NexusComponentMetricChecks.java','NexusAbilityMetricChecks.java','NexusAbilityChecks.java','NexusActiveActionChecks.java','ProbeActors.java'))
if mode in ('recipe-craftability','legacy-books','corpse-registry','brains','machinegun','phantom-enchants','brains-food','nexus-entities','meteor-flight','relic-lore'):
    sources.append(ROOT/'scripts/java/ProbeActors.java')
    api=ROOT/'.tools/phantom-brains-check/api';api.mkdir(parents=True,exist_ok=True)
    with zipfile.ZipFile(next((S/'mods').glob('polymer-bundled-*.jar'))) as bundle:
        entries=[n for n in bundle.namelist() if n.startswith(('META-INF/jars/polymer-core-','META-INF/jars/polymer-common-'))]
        assert len(entries)==2
        for n in entries:
            target=api/Path(n).name
            if not target.exists():target.write_bytes(bundle.read(n))
    cp+=';'+';'.join(str(api/Path(n).name) for n in entries)
if mode=='nexus-rings':sources.append(ROOT/'scripts/java/NexusRingsLocatorProbeMixin.java')
if mode in ('nexus-runtime','nexus-terrain','nexus-atlas'):sources.append(ROOT/'scripts/java/NexusRuntimeProbeAccess.java')
if mode=='brains-food':sources.append(ROOT/'scripts/java/ProbePackets.java')
if mode=='minecart-collision':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','MinecartProbeAccess.java','MinecartExperimentProbeMixin.java'))
if mode=='roof-border-mushroom':sources.append(ROOT/'scripts/java/RoofBorderMushroomProbeMixin.java')
if mode=='sky-harvest':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
if mode=='hopper':sources.append(ROOT/'scripts/java/HopperEnhancerPendingChecks.java')
if mode=='corpse-roof':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
if mode=='dimlaser-audio':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
if mode=='nether-roof-displacement':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java','VulnerableProbePlayer.java'))
if mode in ('nether-roof-terrain','nether-roof-loading','nether-roof-mobs'):sources.append(ROOT/'scripts/java/NetherRoofHoleTerrainProbeAccess.java')
if mode in ('orb-chamber','orb-waterlogged'):sources.append(ROOT/'scripts/java/OrbChamberTraceMixin.java')
if mode=='orb-recycle':sources.extend(ROOT/'scripts/java'/name for name in ('OrbRecycleProbeAccess.java','OrbRecycleDispenserAccess.java','OrbRecycleHopperAccess.java'))
if mode=='orb-expiry':sources.append(ROOT/'scripts/java/OrbExpiryProbeAccess.java')
if mode=='dragon-rebirth':sources.extend(ROOT/'scripts/java'/name for name in ('EndDragonRebirthProbeAccess.java','ProbeActors.java','ProbePackets.java'))
if mode=='dragon-combat':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java','EndDragonProjectileAccess.java','EndDragonContactAccess.java','EndDragonStrafeAccess.java','EndDragonCombatFightAccess.java','EndDragonFightCrystalsProbeAccess.java'))
if mode=='nether-roof-expansion':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java','VulnerableProbePlayer.java','HellTowerObstacleProbe.java'))
if mode=='nether-roof-mobs':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java','RoofProjectileChecks.java','VulnerableProbePlayer.java','DarkstSpikeSpawnChecks.java'))
if mode=='nether-roof-sensor':sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java','NetherRoofSensorProbeAccess.java'))
if mode=='electric-lamp':sources.append(ROOT/'scripts/java/LampLightFieldChecks.java')
if mode=='air-sun':sources.append(ROOT/'scripts/java/SunAirProbeAccess.java')
if mode=='glider-wear':sources.append(ROOT/'scripts/java/GlidingWearProbeAccess.java')
if mode=='armor-resistance':sources.extend(ROOT/'scripts/java'/name for name in ('AdvancedSweepProbeAccess.java','AdvancedEquipmentProbeAccess.java'))
if mode in ('world-decay','world-water'):sources.extend(ROOT/'scripts/java'/name for name in ('WorldDecayJigsawProbeMixin.java','WorldDecayScopeProbeMixin.java','WorldDecayMigrationProbeMixin.java','WorldDecayDensityProbeMixin.java','ProbeActors.java'))
if mode=='structure-frequency':sources.append(ROOT/'scripts/java/WorldDecayStructureLocatorProbeMixin.java')
if mode=='house-backfill':sources.append(ROOT/'scripts/java/LostEngineerHouseBackfillSuppressMixin.java')
if mode in ('phantom-mining','magic-protection','ronin-continuation','armor-resistance','block-use','weak','armor','shoes','idle-roof','mob-enchants','anvil-enchants','knockback','katana'):sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
if mode in ('factory-audio','meteor'):sources.append(ROOT/'scripts/java/ProbePackets.java')
if mode=='armor':sources.append(ROOT/'scripts/java/VulnerableProbePlayer.java')
if mode in ('tab','discovery-ronin','fimoz'):sources.append(ROOT/'scripts/java/ProbePackets.java')
if mode=='merge-perf':sources.append(ROOT/'scripts/java/ItemMergePerfAccess.java')
if mode=='tracking-maps':
    sources.extend(ROOT/'scripts/java'/name for name in ('ProbePackets.java','ProbeActors.java'))
    cp+=';'+str(next((ROOT/'server/mods').glob('easyauth-*.jar')))
if mode=='mob-equipment':sources.append(ROOT/'scripts/java/MobEquipmentDropAccess.java')
if mode=='phantom-mining':sources.extend(ROOT/'scripts/java'/name for name in ('PhantomInputTrace.java','PhantomInputTraceMixin.java','PhantomSolarSleepChecks.java','SolarSleepProbeAccess.java'))
if mode in ('tracking-any','settings','nether-roof-portal','air-sun','electric-lamp','mob-transport','ronin-fall','tracking-player','glider-wear','piston-interaction','life-masker','experience','tracking-revocation','linked-barrel','resonator-enchants'):sources.extend(ROOT/'scripts/java'/name for name in ('ProbeActors.java','ProbePackets.java'))
fixture=ns['compile_probe']('content_edge_'+mode+'_probe',sources,cp,'dev.govnoshevanie2.'+entry,'server','artifact-health-test.mixins.json' if mode=='artifact-health' else 'linked-barrel-refresh-test.mixins.json' if mode=='linked-barrel-refresh' else 'darkst-block-pull-test.mixins.json' if mode=='darkst-block-pull' else 'nexus-relic-validation.mixins.json' if mode=='relic-validation' else 'nexus-relic-examples.mixins.json' if mode=='relic-examples' else 'surveillance-storage-test.mixins.json' if mode=='camera-storage' else 'nexus-discovery-probe.mixins.json' if mode=='nexus-rewards' else 'nexus-rings-probe.mixins.json' if mode=='nexus-rings' else 'nexus-import-world-cycle.mixins.json' if mode=='nexus-import-world-cycle' else 'nexus-runtime-probe.mixins.json' if mode in ('nexus-dimension-catalog','nexus-imported-sources','nexus-catalog-audit','nexus-runtime','nexus-terrain','nexus-atlas') else 'minecart-collision-test.mixins.json' if mode=='minecart-collision' else 'nether-roof-terrain-probe.mixins.json' if mode in ('nether-roof-terrain','nether-roof-loading','nether-roof-mobs') else 'orb-chamber-test.mixins.json' if mode in ('orb-chamber','orb-waterlogged') else 'orb-recycle-test.mixins.json' if mode=='orb-recycle' else 'glider-wear-test.mixins.json' if mode=='glider-wear' else 'mob-equipment-test.mixins.json' if mode=='mob-equipment' else 'armor-resistance-test.mixins.json' if mode=='armor-resistance' else 'item-merge-perf-test.mixins.json' if mode=='merge-perf' else 'house-backfill-test.mixins.json' if mode=='house-backfill' else 'world-decay-test.mixins.json' if mode in ('world-decay','world-water') else 'structure-frequency-test.mixins.json' if mode=='structure-frequency' else 'orb-expiry-test.mixins.json' if mode=='orb-expiry' else 'sun-air-test.mixins.json' if mode=='air-sun' else 'phantom-input-trace-test.mixins.json' if mode=='phantom-mining' else 'dragon-rebirth-probe.mixins.json' if mode=='dragon-rebirth' else 'dragon-combat-probe.mixins.json' if mode=='dragon-combat' else 'nether-roof-sensor-probe.mixins.json' if mode=='nether-roof-sensor' else 'roof-border-mushroom-test.mixins.json' if mode=='roof-border-mushroom' else None)
if mode=='relic-validation':
    with zipfile.ZipFile(fixture,'a') as archive:archive.write(ROOT/'scripts/resources/nexus-crossbow-appraisal.json','nexus-crossbow-appraisal.json')
if mode=='nexus-rewards':
    with zipfile.ZipFile(fixture,'a') as archive:archive.write(ROOT/'scripts/resources/nexus-projectile-defense.json','nexus-projectile-defense.json')
if mode in ('world-decay','world-water'):
    with zipfile.ZipFile(fixture,'a') as archive:archive.write(ROOT/'scripts/resources/world-decay-dimension.json','data/gv2_probe/dimension/decay.json')
port_option=os.environ.get('GV2_TEST_PORT','auto')
with socket.socket() as test:
    test.bind(('0.0.0.0',0 if port_option=='auto' else int(port_option)))
    PORT=test.getsockname()[1]
if mode in ('nexus-runtime','nexus-terrain','nexus-atlas'):
    # Only IDs reserved by these agent fixtures; never touch normal server/world data.
    reserved=range(200000,200003) if mode=='nexus-runtime' else range(300000,300008) if mode=='nexus-terrain' else range(600000,600005)
    chain=S/'world/gv2_nexus/chains.json'
    if chain.exists():
        data=json.loads(chain.read_text(encoding='utf8'))
        data['worlds']=[w for w in data.get('worlds',[]) if w['profile']['id'] not in reserved]
        data['routes']=[route for route in data.get('routes',[]) if route['target'] not in reserved]
        chain.write_text(json.dumps(data),encoding='utf8')
    nexus_fixture=(S/'world/dimensions/govnoshevanie2/nexus').resolve()
    def base36(value):
        result=''
        while value:result='0123456789abcdefghijklmnopqrstuvwxyz'[value%36]+result;value//=36
        return result or '0'
    for native_id in map(base36,reserved):
        scratch=(nexus_fixture/native_id).resolve()
        if not scratch.is_relative_to(nexus_fixture) or not nexus_fixture.is_relative_to(S.resolve()):raise RuntimeError('invalid Nexus fixture cleanup path')
        if scratch.exists():shutil.rmtree(scratch)
main=S/'mods/govnoshevanie2-0.1.0.jar';old=main.read_bytes();log=W/('content-edge-'+mode+'-server.log');report=W/('content-edge-'+mode+'.json');started=time.time();disabled=['lss','skinrestorer']+([] if mode=='tracking-maps' else ['easyauth'])
for path in (S/'mods').glob('*.jar'):
    try:
        with zipfile.ZipFile(path) as z:mid=json.loads(z.read('fabric.mod.json'))['id']
        if 'fixture' in mid or 'probe' in mid:disabled.append(mid)
    except (KeyError,zipfile.BadZipFile):pass
server=None
isolated_world = (S/'content-edge-nexus-entities-world').resolve() if mode=='nexus-entities' else None
isolated_owner = W/'content-edge-nexus-entities-world.owner'
world_args = []
if isolated_world is not None:
    if isolated_world.parent != S.resolve() or isolated_world.name != 'content-edge-nexus-entities-world':
        raise RuntimeError('invalid native entity fixture world')
    if isolated_world.exists():
        if not isolated_owner.exists() or isolated_owner.read_text() != str(isolated_world):
            raise RuntimeError('native entity fixture world is not owned')
        shutil.rmtree(isolated_world)
    isolated_owner.write_text(str(isolated_world))
    world_args = ['--world',isolated_world.name]
try:
    shutil.copyfile(source,main)
    if mode=='house-backfill':
        phases=[]
        token=time.time_ns()//1000
        cell_x=64+(token%900);cell_z=-73-(token//900%900)
        for phase in ('prepare','check','repeat'):
            phase_report=W/('content-edge-house-backfill-'+phase+'.json')
            phase_log=W/('content-edge-house-backfill-'+phase+'-server.log')
            if phase_report.exists():phase_report.unlink()
            phase_started=time.time()
            command=[str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2',
                     '-Dgv2.edgeReport='+str(phase_report),'-Dgv2.houseCellX='+str(cell_x),'-Dgv2.houseCellZ='+str(cell_z),'-Dfabric.addMods='+str(fixture),
                     '-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--port',str(PORT),'nogui']
            if phase=='prepare':command.insert(4,'-Dgv2.houseBackfillPrepare=true')
            elif phase=='repeat':command.insert(4,'-Dgv2.houseBackfillRepeat=true')
            with phase_log.open('w',encoding='utf-8') as output:
                server=subprocess.Popen(command,cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
                for i in range(300):
                    if server.poll() is not None:raise RuntimeError('house backfill '+phase+' server exited')
                    if phase_report.exists() and phase_report.stat().st_mtime>=phase_started and 'Done (' in phase_log.read_text(encoding='utf-8',errors='replace'):break
                    time.sleep(1)
                else:raise TimeoutError('house backfill '+phase+' produced no report')
                phase_result=json.loads(phase_report.read_text())
                if phase_result.get('status')!='PASS':raise AssertionError(phase_result.get('error',phase_result))
                server.communicate(b'stop\n',timeout=300)
                assert server.returncode==0 and 'Successfully drained database queue' in phase_log.read_text(encoding='utf-8',errors='replace')
                phases.append(phase_result)
                server=None
        result={'status':'PASS' if all(p.get('status')=='PASS' for p in phases) else 'FAIL',
                'checks':[check for phase_result in phases for check in phase_result.get('checks',[])],
                'phases':{'prepare':phases[0],'startup_backfill':phases[1],'restart_idempotence':phases[2]},'world_and_ledger_saved':True}
        print(json.dumps({'mode':mode,'status':result['status'],'checks':len(result['checks'])}),flush=True)
        name='nexus-relic-validation.json' if mode=='relic-validation' else 'nexus-relic-examples.json' if mode=='relic-examples' else 'content-edge-'+mode+('-'+sys.argv[sys.argv.index('--phase')+1] if mode in ('linked-barrel-persistence','railway-charger') else '')+('-geometry' if mode=='railway-charger' and '--geometry' in sys.argv else '')+('-support' if mode=='railway-charger' and '--support' in sys.argv else '')+('-plain-gap' if mode=='railway-charger' and '--plain-gap' in sys.argv else '')+('-nether' if mode=='laser-magnet' and '--nether' in sys.argv else '')+('-baseline' if '--baseline' in sys.argv else '')+'.json'
        target_name=name.replace('.json','-loot.json') if mode=='nether-roof-expansion' and '--loot-only' in sys.argv else name
        if mode=='nexus-entities' and '--entity-subset' in sys.argv:target_name=target_name.replace('.json','-'+sys.argv[sys.argv.index('--entity-subset')+1]+'.json')
        (ROOT/'validation'/target_name).write_text(json.dumps(result,indent=2)+'\n')
        if result['status']!='PASS' and '--baseline' not in sys.argv:raise AssertionError(result)
    else:
        with log.open('w',encoding='utf-8') as output:
            extra=['-Dgv2.bagWork='+str(W/'tracking-map-probe'),'-Dgv2.bagNoHalt=true'] if mode=='tracking-maps' else []
            if mode=='nexus-imported-sources':extra.extend(['-Dgv2.nexusSourceCatalog='+os.environ['GV2_NEXUS_SOURCE_CATALOG'],'-Dgv2.nexusImportPhase='+os.environ['GV2_NEXUS_IMPORT_PHASE'],'-Dgv2.nexusImportFixture='+os.environ['GV2_NEXUS_IMPORT_FIXTURE']])
            if mode=='nexus-catalog-audit':extra.extend(['-Dgv2.nexusAuditCatalog='+os.environ['GV2_NEXUS_AUDIT_CATALOG'],'-Dgv2.nexusAuditAcceptedCatalog='+os.environ['GV2_NEXUS_AUDIT_ACCEPTED_CATALOG'],'-Dgv2.nexusAuditTestedModSha256='+os.environ['GV2_NEXUS_AUDIT_TESTED_MOD_SHA256'],'-Dgv2.nexusAuditValidatorSha256='+os.environ['GV2_NEXUS_AUDIT_VALIDATOR_SHA256']])
            if mode=='nexus-catalog-audit' and os.environ.get('GV2_NEXUS_AUDIT_MATERIAL_ANALOGS')=='true':extra.append('-Dgv2.nexusAuditMaterialAnalogs=true')
            if mode=='nexus-import-world-cycle':extra.append('-Dgv2.nexusSourceCatalog='+os.environ['GV2_NEXUS_SOURCE_CATALOG'])
            if mode in ('nexus-imported-sources','nexus-import-world-cycle') and os.environ.get('GV2_NEXUS_LEGACY_SOURCE_IMPORTS')=='true':extra.append('-Dgv2.nexusLegacySourceImports=true')
            if mode=='nexus-entities' and '--entity-subset' in sys.argv:
                subset=sys.argv[sys.argv.index('--entity-subset')+1]
                if subset not in ('nbt','equipment','pools'):raise ValueError('invalid native entity subset')
                extra.append('-Dgv2.nexusEntitySubset='+subset)
            if mode=='relic-examples' and '--seed' in sys.argv:
                seed=int(sys.argv[sys.argv.index('--seed')+1],0)
                if not -(1<<63)<=seed<(1<<63):raise ValueError('example seed must fit a signed Java long')
                extra.append('-Dgv2.relicExamplesSeed='+str(seed))
            if mode=='relic-migration' and '--saved-bag' in sys.argv:extra.append('-Dgv2.savedArtifactBag='+str(Path(sys.argv[sys.argv.index('--saved-bag')+1]).resolve()))
            if mode=='nether-roof-expansion' and '--loot-only' in sys.argv:extra.append('-Dgv2.roofLootOnly=true')
            if mode=='copper-topology':
                # The downloaded incident snapshot is temporary; the synthetic
                # native saved-data regression remains reproducible after cleanup.
                legacy=ROOT/'.tools/main-nexus11-copper_networks.dat'
                if legacy.is_file():extra.append('-Dgv2.copperLegacyFile='+str(legacy))
            if mode=='life-masker':extra.append('-Dgv2.probesNoHalt=true')
            if mode=='world-water':extra.append('-Dgv2.waterOnly=true')
            if mode=='orb-waterlogged':extra.append('-Dgv2.orbWaterlogged=true')
            if mode=='experience':extra.extend(['-Dgv2.probesNoHalt=true','-Dgv2.orbMergeResult='+str(report)])
            if mode=='dragon-combat':extra.append('-Dgv2.dragonResult='+str(report))
            if mode=='laser-magnet' and '--nether' in sys.argv:extra.append('-Dgv2.magnetNether=true')
            if mode=='railway-charger':
                extra.append('-Dgv2.railwayPhase='+sys.argv[sys.argv.index('--phase')+1])
                if '--support' in sys.argv:extra.append('-Dgv2.railwaySupportTest=true')
                if '--geometry' in sys.argv:extra.append('-Dgv2.railwayGeometryTest=true')
                if '--plain-gap' in sys.argv:extra.append('-Dgv2.railwayPlainGapTest=true')
            if mode=='linked-barrel-persistence':extra.append('-Dgv2.barrelPhase='+sys.argv[sys.argv.index('--phase')+1])
            server=subprocess.Popen([str(J/'java.exe'),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=2','-Dgv2.edgeReport='+str(report),'-Dgv2.resonatorReport='+str(report),'-Dgv2.processorReport='+str(report),'-Dgv2.beamWork='+str(W),'-Dgv2.armorReport='+str(report),'-Dgv2.copperCrafterResult='+str(report),*extra,'-Dfabric.addMods='+str(fixture),'-Dfabric.debug.disableModIds='+','.join(disabled),'-jar','fabric-server-launch.jar','--port',str(PORT),*world_args,'nogui'],cwd=S,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT,creationflags=0x4000)
            wait_seconds=int(os.environ.get('GV2_NEXUS_AUDIT_WAIT_SECONDS','1800')) if mode=='nexus-catalog-audit' else 1800 if mode=='nexus-import-world-cycle' else 300
            if wait_seconds<60 or wait_seconds>21600:raise ValueError('native audit wait must be between 60 and 21600 seconds')
            for i in range(wait_seconds):
                if server.poll() is not None:raise RuntimeError('server exited')
                if report.exists() and report.stat().st_mtime>=started and 'Done (' in log.read_text(encoding='utf-8',errors='replace'):break
                time.sleep(1)
            else:raise TimeoutError('no report/startup')
            result=json.loads(report.read_text(encoding='utf-8'))
            with source.open('rb') as tested:result['tested_mod_sha256']=hashlib.file_digest(tested,'sha256').hexdigest()
            print(json.dumps({'mode':mode,'status':result['status'],'checks':len(result.get('checks',[])),'failures':result.get('failures',[]),'error':result.get('error','')}),flush=True)
            server.communicate(b'stop\n',timeout=300)
            assert server.returncode==0 and 'Successfully drained database queue' in log.read_text(encoding='utf-8',errors='replace')
            result['world_and_ledger_saved']=True
        name='nexus-relic-validation.json' if mode=='relic-validation' else 'nexus-relic-examples.json' if mode=='relic-examples' else 'content-edge-'+mode+('-'+sys.argv[sys.argv.index('--phase')+1] if mode in ('linked-barrel-persistence','railway-charger') else '')+('-geometry' if mode=='railway-charger' and '--geometry' in sys.argv else '')+('-support' if mode=='railway-charger' and '--support' in sys.argv else '')+('-plain-gap' if mode=='railway-charger' and '--plain-gap' in sys.argv else '')+('-nether' if mode=='laser-magnet' and '--nether' in sys.argv else '')+('-baseline' if '--baseline' in sys.argv else '')+'.json'
        target_name=name.replace('.json','-loot.json') if mode=='nether-roof-expansion' and '--loot-only' in sys.argv else name
        if mode=='nexus-entities' and '--entity-subset' in sys.argv:target_name=target_name.replace('.json','-'+sys.argv[sys.argv.index('--entity-subset')+1]+'.json')
        (ROOT/'validation'/target_name).write_text(json.dumps(result,indent=2)+'\n')
        if result['status']!='PASS' and '--baseline' not in sys.argv:raise AssertionError(result.get('failures',result.get('error')))
finally:
    try:
        if server is not None and server.poll() is None:server.communicate(b'stop\n',timeout=300)
    finally:
        if server is None or server.poll() is not None:main.write_bytes(old)
        if mode in ('nexus-sky-environment','relic-lore') and (server is None or server.poll() is not None):
            props=dict(line.split('=',1) for line in (S/'server.properties').read_text().splitlines() if '=' in line and not line.startswith('#'))
            nexus_root=(S/props.get('level-name','world')/'dimensions/govnoshevanie2/nexus').resolve()
            if not nexus_root.is_relative_to(S.resolve()):raise RuntimeError('invalid native sky fixture root')
            for value in range(770001,770004):
                identifier=''
                while value:identifier='0123456789abcdefghijklmnopqrstuvwxyz'[value%36]+identifier;value//=36
                target=(nexus_root/identifier).resolve();marker=target/'.gv2-sky-fixture'
                if target.is_relative_to(nexus_root) and marker.is_file() and marker.read_text()=='native-nexus-sky-fixture':shutil.rmtree(target)
        if mode=='nexus-atlas' and (server is None or server.poll() is not None):
            reserved=range(600000,600005)
            chain=S/'world/gv2_nexus/chains.json'
            if chain.exists():
                data=json.loads(chain.read_text(encoding='utf8'))
                data['worlds']=[w for w in data.get('worlds',[]) if w['profile']['id'] not in reserved]
                data['routes']=[route for route in data.get('routes',[]) if route['target'] not in reserved]
                chain.write_text(json.dumps(data),encoding='utf8')
            nexus_fixture=(S/'world/dimensions/govnoshevanie2/nexus').resolve()
            for native_id in map(base36,reserved):
                scratch=(nexus_fixture/native_id).resolve()
                if not scratch.is_relative_to(nexus_fixture) or not nexus_fixture.is_relative_to(S.resolve()):raise RuntimeError('invalid Nexus fixture cleanup path')
                if scratch.exists():shutil.rmtree(scratch)
        if mode in ('artifact-health','relic-migration','bedrock-void','nexus-sky-environment','nexus-dimension-catalog','nexus-boss-rate','copper-direction','inverman-damage','wireless-multi','railway-charger','copper-comparator','recipe-craftability','meteor-impact','legacy-books','corpse-registry','ronin-continuation','nexus-entities','camera-storage','drowned-combat','meteor-flight','piston-links','custom-block-sounds','piston','meteor','world-decay','conveyor-furnace-hopper','crafter-orientation','darkst-block-pull','linked-barrel-refresh','relic-lore') and (server is None or server.poll() is not None):
            for path in (fixture,W/('content_edge_'+mode+'_probe.args'),W/('content_edge_'+mode+'_probe-classes')):
                if not path.resolve().is_relative_to(W.resolve()):raise RuntimeError('probe cleanup outside fixture directory')
                if path.is_dir():shutil.rmtree(path)
                else:path.unlink(missing_ok=True)

if isolated_world is not None and (server is None or server.poll() is not None):
    if isolated_world.exists():shutil.rmtree(isolated_world)
    isolated_owner.unlink(missing_ok=True)
