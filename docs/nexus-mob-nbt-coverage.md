# Nexus mob NBT coverage - Minecraft 26.3

This inventory covers **90 native Mob entity types and 13 custom Mob aliases (103 catalog entries)**. It is a static audit of the native 26.3 merged jar and the repository catalog, reconciled against the existing native snapshot in `validation/nexus-entity-catalog-26.3.json` (161 native types, exactly 90 Mobs). It does not claim that the generated patch passed runtime checks. `NexusSpecialMobs.speciesCatalog` includes serializable native instances of `Mob`, then aliases whose base types belong to that set. A MobCategory-only inventory is insufficient: villagers and golems can be MISC.

Evidence: `EntityTypes` generic class declarations, `DefaultAttributes` registrations, each listed class and its Mob ancestry via bounded `javap -p -c`, and `Content` / `MobSummons` registration sites. This inventory used no reflection and did not instantiate entities, run a server, or build; the referenced snapshot was produced separately. The implementation is in `NexusMobTraits` and the bounded `NexusMobNbt` whitelist; equipment is handled separately by `NexusMobEquipment`.

## Shared coverage and exclusions

Every row receives generic Nexus traits: the supported attribute profile, equipment roll, left handedness, and a saved tactical role. `G` in the table means this shared coverage; a row with only `G` is deliberately inventoried even when the patch selects no further native variation. Equipment rolls respect supported native slots; their implementation defines the loot policy.

`A` adds native age handling for `AgeableMob`. `H` adds horse family temper, bred/tame flags, and a chance of adding a missing chest for chested horses. `R` adds `CanJoinRaid` for `Raider`. Family entries below describe the implemented semantic variation; public native setters or supported entity data components are preferred. A native field shown in the saved-fields column is an inventory entry, not permission to randomize it. Exact ranges and probabilities belong to the implementation.

Common save layers (only the matching ancestry applies to each row):

| Layer | Native saved fields | Policy |
|---|---|---|
| Entity | `Pos`, `Motion`, `Rotation`, `fall_distance`, `Fire`, `Air`, `OnGround`, `Invulnerable`, `PortalCooldown`, `invulnerable_time`, `UUID`, `CustomName`, `CustomNameVisible`, `Silent`, `NoGravity`, `Glowing`, `TicksFrozen`, `HasVisualFire`, `Tags`, `data`, `Passengers` | Preserve location, identity, movement, portal, passenger and transient state; no arbitrary entity-data overwrite. |
| LivingEntity | `Health`, `HurtTime`, `DeathTime`, `AbsorptionAmount`, `current_impulse_context_reset_grace_time`, `current_explosion_impact_pos`, `attributes`, `active_effects`, `FallFlying`, `Brain`, `last_hurt_by_player`, `last_hurt_by_player_memory_time`, `last_hurt_by_mob`, `ticks_since_last_hurt_by_mob`, `equipment`, `locator_bar_icon` | Attribute/equipment changes use their native APIs. Brain, targets, hurt/death timers and flight state stay native. |
| Mob | `CanPickUpLoot`, `PersistenceRequired`, `drop_chances`, `home_radius`, `home_pos`, `LeftHanded`, `DeathLootTableSeed`, `NoAI` | Native handedness/equipment APIs; preserve AI, home and loot identity. |
| AgeableMob | `Age`, `ForcedAge`, `AgeLocked` | Semantic baby/adult age through native API; selected babies may receive AgeLocked. Forced breeding ages remain native. |
| Animal | `InLove`, `LoveCause` | Preserve love timer and player identity. |
| TamableAnimal | `Owner`, `Sitting` | Preserve owner and orders; do not fabricate ownership. |
| AbstractHorse | `EatingHaystack`, `Bred`, `Temper`, `Tame`, `Owner` | Temper, bred and tame state use native setters; owner references and animation remain native. |
| AbstractChestedHorse | `ChestedHorse`, `Items` | Only add a previously absent chest through native loading; preserve existing chest contents. |
| AbstractCubeMob | `Size`, `wasOnGround` | Native size setter; preserve movement state. Includes SulfurCube, which is not a Slime. |
| AbstractPiglin | `IsImmuneToZombification`, `TimeInOverworld` | Native immunity setter; preserve conversion timer. |
| Raider | `Wave`, `CanJoinRaid` | Native raid eligibility setter; preserve live raid wave/context. |
| AbstractVillager | `Offers` | Preserve existing trades unless a native profession change regenerates them. |
| AbstractFish | `FromBucket` | Bucket origin is randomized through Bucketable.setFromBucket for every supporting family (including axolotl, fish, tadpole and sulfur cube); no bucket item or inventory is fabricated. |
| NeutralMob interface | `anger_end_time`, `angry_at` | Preserve anger timer and entity reference. Legacy `AngerTime` is read compatibility, not the current write key. |

Supported variant/color/sound components are checked on each instance before setting. Registry variants use entries from the actual level registry. Native components can serialize through the entity component path rather than an own-class literal field, so an empty saved-fields cell does not mean a mob has no variant. Sound components include cat, cow, pig, chicken and wolf; zombie nautilus has its own registry variant.

## Native entity types

Class names are relative to `net.minecraft.world.entity.`. The saved-fields column lists fields written by the concrete class and nonshared intermediate native families; the common table above supplies shared fields. `none` means no additional literal save keys in that chain. Timers, positions and technical state remain listed to make exclusions reviewable.

| Native ID | Native class | Family coverage | Additional native saved fields | Semantic family variation |
|---|---|---|---|---|
| `minecraft:allay` | `animal.allay.Allay` | G | `listener`, `DuplicationCooldown` | shared family only |
| `minecraft:armadillo` | `animal.armadillo.Armadillo` | G, A | `state`, `scute_time` | shared family only |
| `minecraft:axolotl` | `animal.axolotl.Axolotl` | G, A | `Variant`, `FromBucket` | variant; bucket origin |
| `minecraft:bat` | `ambient.Bat` | G | `BatFlags` | resting state |
| `minecraft:bee` | `animal.bee.Bee` | G, A | `hive_pos`, `flower_pos`, `HasNectar`, `HasStung`, `TicksSincePollination`, `CannotEnterHiveTicks`, `CropsGrownSincePollination` | nectar |
| `minecraft:blaze` | `monster.Blaze` | G | none | shared family only |
| `minecraft:bogged` | `monster.skeleton.Bogged` | G | `sheared` | sheared |
| `minecraft:breeze` | `monster.breeze.Breeze` | G | none | shared family only |
| `minecraft:camel` | `animal.camel.Camel` | G, A, H | `LastPoseTick` | shared family only |
| `minecraft:camel_husk` | `animal.camel.CamelHusk` | G, A, H | `LastPoseTick` | shared family only |
| `minecraft:cat` | `animal.feline.Cat` | G, A | `CollarColor` | coat/sound variant; collar |
| `minecraft:cave_spider` | `monster.spider.CaveSpider` | G | none | shared family only |
| `minecraft:chicken` | `animal.chicken.Chicken` | G, A | `IsChickenJockey`, `EggLayTime` | variant; sound variant; jockey flag only when a rider already exists |
| `minecraft:cod` | `animal.fish.Cod` | G | none | shared family only |
| `minecraft:copper_golem` | `animal.golem.CopperGolem` | G | `next_weather_age`, `weather_state` | weather state excluding OXIDIZED/statue removal |
| `minecraft:cow` | `animal.cow.Cow` | G, A | none | variant; sound variant |
| `minecraft:creaking` | `monster.creaking.Creaking` | G | `home_pos` | shared family only |
| `minecraft:creeper` | `monster.Creeper` | G | `powered`, `Fuse`, `ExplosionRadius`, `ignited` | powered; fuse duration; explosion radius |
| `minecraft:dolphin` | `animal.dolphin.Dolphin` | G, A | `GotFish`, `Moistness` | has fish |
| `minecraft:donkey` | `animal.equine.Donkey` | G, A, H | none | shared family only |
| `minecraft:drowned` | `monster.zombie.Drowned` | G | `IsBaby`, `CanBreakDoors` | baby; door breaking |
| `minecraft:elder_guardian` | `monster.ElderGuardian` | G | none | shared family only |
| `minecraft:enderman` | `monster.Enderman` | G | `carriedBlockState` | carried block |
| `minecraft:endermite` | `monster.Endermite` | G | `Lifetime` | shared family only |
| `minecraft:ender_dragon` | `boss.enderdragon.EnderDragon` | G | `DragonPhase`, `DragonDeathTime`, `sitting_damage_received` | shared family only |
| `minecraft:evoker` | `monster.illager.Evoker` | G, R | `SpellTicks`, `patrol_target`, `PatrolLeader`, `Patrolling` | shared family only |
| `minecraft:fox` | `animal.fox.Fox` | G, A | `Trusted`, `Sleeping`, `Type`, `Sitting`, `Crouching` | variant |
| `minecraft:frog` | `animal.frog.Frog` | G, A | none | variant |
| `minecraft:ghast` | `monster.Ghast` | G | `ExplosionPower` | explosion power |
| `minecraft:giant` | `monster.Giant` | G | none | shared family only |
| `minecraft:glow_squid` | `animal.squid.GlowSquid` | G, A | `DarkTicksRemaining` | shared family only |
| `minecraft:goat` | `animal.goat.Goat` | G, A | `IsScreamingGoat`, `HasLeftHorn`, `HasRightHorn` | screaming; horn presence |
| `minecraft:guardian` | `monster.Guardian` | G | none | shared family only |
| `minecraft:happy_ghast` | `animal.happyghast.HappyGhast` | G, A | `still_timeout` | shared family only |
| `minecraft:hoglin` | `monster.hoglin.Hoglin` | G, A | `IsImmuneToZombification`, `TimeInOverworld`, `CannotBeHunted` | zombification immunity; huntability |
| `minecraft:horse` | `animal.equine.Horse` | G, A, H | `Variant` | coat; markings |
| `minecraft:husk` | `monster.zombie.Husk` | G | `IsBaby`, `CanBreakDoors` | baby; door breaking |
| `minecraft:illusioner` | `monster.illager.Illusioner` | G, R | `SpellTicks`, `patrol_target`, `PatrolLeader`, `Patrolling` | shared family only |
| `minecraft:iron_golem` | `animal.golem.IronGolem` | G | `PlayerCreated` | player created |
| `minecraft:llama` | `animal.equine.Llama` | G, A, H | `Variant`, `Strength` | variant; strength |
| `minecraft:magma_cube` | `monster.cubemob.MagmaCube` | G, A | none | size |
| `minecraft:mooshroom` | `animal.cow.MushroomCow` | G, A | `Type`, `stew_effects` | variant; brown mooshroom native stew effect/duration payload |
| `minecraft:mule` | `animal.equine.Mule` | G, A, H | none | shared family only |
| `minecraft:nautilus` | `animal.nautilus.Nautilus` | G, A | none | shared family only |
| `minecraft:ocelot` | `animal.feline.Ocelot` | G, A | `Trusting` | trusting |
| `minecraft:panda` | `animal.panda.Panda` | G, A | `MainGene`, `HiddenGene` | main/hidden genes; native gene attributes |
| `minecraft:parched` | `monster.skeleton.Parched` | G | none | shared family only |
| `minecraft:parrot` | `animal.parrot.Parrot` | G, A | `Variant` | variant |
| `minecraft:phantom` | `monster.Phantom` | G | `anchor_pos`, `size` | size |
| `minecraft:pig` | `animal.pig.Pig` | G, A | none | variant; sound variant |
| `minecraft:piglin` | `monster.piglin.Piglin` | G | `IsBaby`, `CannotHunt` | baby; zombification immunity; hunt eligibility |
| `minecraft:piglin_brute` | `monster.piglin.PiglinBrute` | G | none | zombification immunity |
| `minecraft:pillager` | `monster.illager.Pillager` | G, R | `patrol_target`, `PatrolLeader`, `Patrolling` | shared family only |
| `minecraft:polar_bear` | `animal.polarbear.PolarBear` | G, A | none | shared family only |
| `minecraft:pufferfish` | `animal.fish.Pufferfish` | G | `PuffState` | puff state |
| `minecraft:rabbit` | `animal.rabbit.Rabbit` | G, A | `RabbitType`, `MoreCarrotTicks` | variant |
| `minecraft:ravager` | `monster.Ravager` | G, R | `AttackTick`, `StunTick`, `RoarTick`, `patrol_target`, `PatrolLeader`, `Patrolling` | shared family only |
| `minecraft:salmon` | `animal.fish.Salmon` | G | `type` | size variant |
| `minecraft:sheep` | `animal.sheep.Sheep` | G, A | `Sheared`, `Color` | color; sheared |
| `minecraft:shulker` | `monster.Shulker` | G | `AttachFace`, `Peek`, `Color` | color |
| `minecraft:silverfish` | `monster.Silverfish` | G | none | shared family only |
| `minecraft:skeleton` | `monster.skeleton.Skeleton` | G | none | shared family only |
| `minecraft:skeleton_horse` | `animal.equine.SkeletonHorse` | G, A, H | `SkeletonTrap`, `SkeletonTrapTime` | native trap/ambush eligibility |
| `minecraft:slime` | `monster.cubemob.Slime` | G, A | none | size |
| `minecraft:sniffer` | `animal.sniffer.Sniffer` | G, A | none | shared family only |
| `minecraft:snow_golem` | `animal.golem.SnowGolem` | G | `Pumpkin` | pumpkin |
| `minecraft:spider` | `monster.spider.Spider` | G | none | shared family only |
| `minecraft:squid` | `animal.squid.Squid` | G, A | none | shared family only |
| `minecraft:stray` | `monster.skeleton.Stray` | G | none | shared family only |
| `minecraft:strider` | `monster.Strider` | G, A | none | shared family only |
| `minecraft:sulfur_cube` | `monster.cubemob.SulfurCube` | G, A | `pickup_timer`, `from_bucket`, `fuse` | size |
| `minecraft:tadpole` | `animal.frog.Tadpole` | G | `Age`, `AgeLocked` | maturation age below native transformation threshold; growth lock; bucket origin |
| `minecraft:trader_llama` | `animal.equine.TraderLlama` | G, A, H | `DespawnDelay`, `Variant`, `Strength` | llama variant; strength |
| `minecraft:tropical_fish` | `animal.fish.TropicalFish` | G | `Variant` | pattern; base/pattern colors |
| `minecraft:turtle` | `animal.turtle.Turtle` | G, A | `home_pos`, `has_egg` | adult egg state |
| `minecraft:vex` | `monster.Vex` | G | `bound_pos`, `life_ticks`, `owner` | shared family only |
| `minecraft:villager` | `npc.villager.Villager` | G, A | `VillagerData`, `VillagerDataFinalized`, `FoodLevel`, `Gossips`, `Xp`, `LastRestock`, `LastGossipDecay`, `RestocksToday` | type; profession; level; matching XP |
| `minecraft:vindicator` | `monster.illager.Vindicator` | G, R | `Johnny`, `patrol_target`, `PatrolLeader`, `Patrolling` | Johnny |
| `minecraft:wandering_trader` | `npc.wanderingtrader.WanderingTrader` | G, A | `DespawnDelay`, `wander_target` | shared family only |
| `minecraft:warden` | `monster.warden.Warden` | G | `anger`, `listener` | shared family only |
| `minecraft:witch` | `monster.Witch` | G, R | `patrol_target`, `PatrolLeader`, `Patrolling` | shared family only |
| `minecraft:wither` | `boss.wither.WitherBoss` | G | `Invul` | shared family only |
| `minecraft:wither_skeleton` | `monster.skeleton.WitherSkeleton` | G | none | shared family only |
| `minecraft:wolf` | `animal.wolf.Wolf` | G, A | `CollarColor` | variant; sound variant; collar |
| `minecraft:zoglin` | `monster.Zoglin` | G | `IsBaby` | baby |
| `minecraft:zombie` | `monster.zombie.Zombie` | G | `IsBaby`, `CanBreakDoors` | baby; door breaking |
| `minecraft:zombie_horse` | `animal.equine.ZombieHorse` | G, A, H | none | shared family only |
| `minecraft:zombie_nautilus` | `animal.nautilus.ZombieNautilus` | G, A | none | variant |
| `minecraft:zombie_villager` | `monster.zombie.ZombieVillager` | G | `VillagerData`, `VillagerDataFinalized`, `Offers`, `Gossips`, `ConversionTime`, `ConversionPlayer`, `Xp`, `IsBaby`, `CanBreakDoors` | baby; door breaking; villager type; profession; level; matching XP |
| `minecraft:zombified_piglin` | `monster.zombie.ZombifiedPiglin` | G | `IsBaby`, `CanBreakDoors` | baby; door breaking |

## Custom species aliases

Each alias gets the same generic and native-family treatment as its base after the custom summon preparation runs. Preserve each custom variant's identity tags, attachments and fixed behavior; the table is not a list of separate registered EntityTypes.

| Species catalog ID | Native base | Inherited coverage |
|---|---|---|
| `gv2:lost_engineer` | `minecraft:villager` | G, A; villager type/profession/level/XP |
| `gv2:rotten_villager` | `minecraft:zombie_villager` | G; zombie + villager family |
| `gv2:phaseleon_zombie` | `minecraft:zombie` | G; zombie family |
| `gv2:resonant_creeper` | `minecraft:creeper` | G; powered/fuse/radius excluded because its custom attack replaces the native explosion |
| `gv2:crimson_wither_skeleton` | `minecraft:wither_skeleton` | G |
| `gv2:ronin` | `minecraft:enderman` | G; carried block |
| `gv2:bedrock_zombified_piglin` | `minecraft:zombified_piglin` | G; zombie family |
| `gv2:darkst` | `minecraft:ghast` | G; ExplosionPower excluded because its black-hole projectile replaces the native fireball |
| `gv2:inverman` | `minecraft:enderman` | G; carried block |
| `gv2:hell_tower` | `minecraft:blaze` | G |
| `gv2:ronin_clone` | `minecraft:enderman` | G; carried block |
| `gv2:phantom_dragon` | `minecraft:ender_dragon` | G; native boss phase machine preserved |
| `gv2:dragon_endermite` | `minecraft:endermite` | G; lifetime preserved |

`minecraft:mannequin` extends `Avatar`, not `Mob`, so `gv2:player_corpse` is excluded. Armor stands and players also are not Mob entries. The recursive aliases `gv2:nexus_special_1` / `gv2:nexus_special_2` are explicitly excluded from the species pool; each slot selects one of the catalog entries above. The legacy `corpse` alias is also filtered if registered. Project-native registered EntityTypes in this catalog: zero; the custom entries are summon aliases.

## Bounded native NBT whitelist

Fields without a public setter are patched into a single native save snapshot and loaded once through native deserialization, preserving all other snapshot values. Only an explicit per-family whitelist may change. The helper is not a generic NBT randomizer.

Native reload representation is tested separately from randomization. Enderman loading realizes a previously lazy default movement-speed attribute; the fixture materializes supported attributes and compares every base/modifier by stable IDs. Pillager loading unconditionally enables loot pickup even for untouched constructor/COMMAND-finalized saves that recorded false. The fixture proves this native behavior without traits and expects that one Pillager-only reload policy; generation itself must preserve pickup for every type. The NBT helper has no Pillager raw fields and never reloads Pillager during generation.

The phantom-dragon alias also has an existing reload policy: its initial native HOVER phase (10) is redirected to HOLDING_PATTERN (0) by DragonPhaseManagerMixin/EndDragonMechanics when a saved phase is applied. An untouched alias counterexample verifies this independently of trait generation. Only that marked phantom alias/phase transition is projected in the fixture; generation itself must leave every alias's phase unchanged.

| Family | Whitelisted native key | Native serialized type | Purpose |
|---|---|---|---|
| Creeper | `powered` | boolean | Charged appearance and native explosion behavior |
| Creeper | `Fuse` | short | Configured fuse duration, not current ignition progress |
| Creeper | `ExplosionRadius` | byte | Bounded native explosion radius |
| Horse | `Variant` | int | Native packed coat/markings |
| Llama / TraderLlama | `Strength` | int | Native 1-5 storage strength |
| Bee | `HasNectar` | boolean | Nectar appearance/behavior without forced hive references |
| Goat | `HasLeftHorn`, `HasRightHorn` | boolean | Horn presence without calling dropHorn and emitting items |
| Hoglin | `CannotBeHunted` | boolean | Native huntability |
| Piglin | `CannotHunt` | boolean | Native hunt eligibility |
| Brown mooshroom | `stew_effects` | native SuspiciousStewEffects codec | One native registered effect with a randomized duration |
| Ghast | `ExplosionPower` | byte | Bounded native projectile explosion strength |
| Vindicator | `Johnny` | boolean | Native alternate target behavior |
| Ocelot | `Trusting` | boolean | Native trusting behavior |
| Adult Turtle | `has_egg` | boolean | Native egg state; preserve home position |
| Baby AgeableMob | `AgeLocked` | boolean | Chance of retaining the baby form |
| Tadpole | `Age`, `AgeLocked` | int, boolean | Maturation progress below native transformation threshold and growth lock |
| AbstractChestedHorse | `ChestedHorse` | boolean | Add only when no chest already exists; preserve inventory |

Explicit exclusions include `NoAI`, brain/memories, positions, UUIDs/references/owners, passengers, current attack targets, duplication/conversion/despawn/anger/death timers, forced charging/ignition, `HasStung` (bee death), dragon battle/phase/death state, wither `Invul`, shulker attachment/peek transitions, skeleton trap elapsed time, and sulfur cube priming/fuse. Skeleton trap eligibility itself is intentionally randomized through setTrap, enabling the native lightning/horseman ambush. Frog tongue targets, creaking heart references, camel pose clocks, animation and navigation flags stay native. These exclusions describe this family-state module: the separate generic generator may roll NoAI for decorative bats and NoGravity for native flyers. Naturally advancing native AI may change generated transient states later; persistence means native serialization preserves a field, not that vanilla AI can never update it.

## Exhaustive observed native root keys

The native server separately instantiated and finalized every registered Mob with a deterministic COMMAND seed. The source snapshot contains full default and finalized SNBT plus finalized_keys; the table below partitions every observed root key into the common set and each actual entity-specific remainder. Optional keys absent from one sampled state are additionally audited in the class-field tables above. The observed fabric:attachments root belongs to this mod, not vanilla.

Observed in all 90 finalized Mob types: `AbsorptionAmount`, `Air`, `Brain`, `CanPickUpLoot`, `DeathTime`, `FallFlying`, `Fire`, `Health`, `HurtTime`, `Invulnerable`, `LeftHanded`, `Motion`, `OnGround`, `PersistenceRequired`, `PortalCooldown`, `Pos`, `Rotation`, `UUID`, `attributes`, `current_impulse_context_reset_grace_time`, `fall_distance`.

| Native Mob ID | Additional actual finalized root keys |
|---|---|
| `minecraft:allay` | `DuplicationCooldown`, `Inventory`, `fabric:attachments`, `listener` |
| `minecraft:armadillo` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `fabric:attachments`, `scute_time`, `state` |
| `minecraft:axolotl` | `Age`, `AgeLocked`, `ForcedAge`, `FromBucket`, `InLove`, `Variant`, `fabric:attachments` |
| `minecraft:bat` | `BatFlags`, `fabric:attachments` |
| `minecraft:bee` | `Age`, `AgeLocked`, `CannotEnterHiveTicks`, `CropsGrownSincePollination`, `ForcedAge`, `HasNectar`, `HasStung`, `InLove`, `TicksSincePollination`, `anger_end_time`, `fabric:attachments` |
| `minecraft:blaze` | `fabric:attachments` |
| `minecraft:bogged` | `equipment`, `fabric:attachments`, `sheared` |
| `minecraft:breeze` | `fabric:attachments` |
| `minecraft:camel` | `Age`, `AgeLocked`, `Bred`, `EatingHaystack`, `ForcedAge`, `InLove`, `LastPoseTick`, `Tame`, `Temper`, `fabric:attachments` |
| `minecraft:camel_husk` | `Bred`, `EatingHaystack`, `InLove`, `LastPoseTick`, `Tame`, `Temper`, `fabric:attachments` |
| `minecraft:cat` | `Age`, `AgeLocked`, `CollarColor`, `ForcedAge`, `InLove`, `Sitting`, `fabric:attachments`, `sound_variant`, `variant` |
| `minecraft:cave_spider` | none |
| `minecraft:chicken` | `Age`, `AgeLocked`, `EggLayTime`, `ForcedAge`, `InLove`, `IsChickenJockey`, `fabric:attachments`, `sound_variant`, `variant` |
| `minecraft:cod` | `FromBucket`, `fabric:attachments` |
| `minecraft:copper_golem` | `fabric:attachments`, `next_weather_age`, `weather_state` |
| `minecraft:cow` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `fabric:attachments`, `sound_variant`, `variant` |
| `minecraft:creaking` | `fabric:attachments` |
| `minecraft:creeper` | `ExplosionRadius`, `Fuse`, `fabric:attachments`, `ignited`, `powered` |
| `minecraft:dolphin` | `Age`, `AgeLocked`, `ForcedAge`, `GotFish`, `Moistness`, `fabric:attachments` |
| `minecraft:donkey` | `Age`, `AgeLocked`, `Bred`, `ChestedHorse`, `EatingHaystack`, `ForcedAge`, `InLove`, `Tame`, `Temper`, `fabric:attachments` |
| `minecraft:drowned` | `CanBreakDoors`, `DrownedConversionTime`, `InWaterTime`, `IsBaby`, `fabric:attachments` |
| `minecraft:elder_guardian` | `fabric:attachments` |
| `minecraft:ender_dragon` | `DragonDeathTime`, `DragonPhase`, `fabric:attachments`, `sitting_damage_received` |
| `minecraft:enderman` | `anger_end_time`, `fabric:attachments` |
| `minecraft:endermite` | `Lifetime`, `fabric:attachments` |
| `minecraft:evoker` | `CanJoinRaid`, `PatrolLeader`, `Patrolling`, `SpellTicks`, `Wave`, `fabric:attachments` |
| `minecraft:fox` | `Age`, `AgeLocked`, `Crouching`, `ForcedAge`, `InLove`, `Sitting`, `Sleeping`, `Trusted`, `Type`, `fabric:attachments` |
| `minecraft:frog` | `InLove`, `fabric:attachments`, `variant` |
| `minecraft:ghast` | `ExplosionPower`, `fabric:attachments` |
| `minecraft:giant` | `fabric:attachments` |
| `minecraft:glow_squid` | `Age`, `AgeLocked`, `DarkTicksRemaining`, `ForcedAge`, `fabric:attachments` |
| `minecraft:goat` | `Age`, `AgeLocked`, `ForcedAge`, `HasLeftHorn`, `HasRightHorn`, `InLove`, `IsScreamingGoat`, `fabric:attachments` |
| `minecraft:guardian` | `fabric:attachments` |
| `minecraft:happy_ghast` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `fabric:attachments`, `still_timeout` |
| `minecraft:hoglin` | `Age`, `AgeLocked`, `CannotBeHunted`, `ForcedAge`, `InLove`, `IsImmuneToZombification`, `TimeInOverworld`, `fabric:attachments` |
| `minecraft:horse` | `Age`, `AgeLocked`, `Bred`, `EatingHaystack`, `ForcedAge`, `InLove`, `Tame`, `Temper`, `Variant`, `fabric:attachments` |
| `minecraft:husk` | `CanBreakDoors`, `DrownedConversionTime`, `InWaterTime`, `IsBaby`, `fabric:attachments` |
| `minecraft:illusioner` | `CanJoinRaid`, `PatrolLeader`, `Patrolling`, `SpellTicks`, `Wave`, `equipment`, `fabric:attachments` |
| `minecraft:iron_golem` | `PlayerCreated`, `anger_end_time`, `fabric:attachments` |
| `minecraft:llama` | `Age`, `AgeLocked`, `Bred`, `ChestedHorse`, `EatingHaystack`, `ForcedAge`, `InLove`, `Strength`, `Tame`, `Temper`, `Variant`, `fabric:attachments` |
| `minecraft:magma_cube` | `Size`, `fabric:attachments`, `wasOnGround` |
| `minecraft:mooshroom` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `Type`, `fabric:attachments` |
| `minecraft:mule` | `Age`, `AgeLocked`, `Bred`, `ChestedHorse`, `EatingHaystack`, `ForcedAge`, `InLove`, `Tame`, `Temper`, `fabric:attachments` |
| `minecraft:nautilus` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `Sitting`, `fabric:attachments` |
| `minecraft:ocelot` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `Trusting`, `fabric:attachments` |
| `minecraft:panda` | `Age`, `AgeLocked`, `ForcedAge`, `HiddenGene`, `InLove`, `MainGene`, `fabric:attachments` |
| `minecraft:parched` | `equipment`, `fabric:attachments` |
| `minecraft:parrot` | `InLove`, `Sitting`, `Variant`, `fabric:attachments` |
| `minecraft:phantom` | `anchor_pos`, `fabric:attachments`, `size` |
| `minecraft:pig` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `fabric:attachments`, `sound_variant`, `variant` |
| `minecraft:piglin` | `CannotHunt`, `Inventory`, `IsBaby`, `IsImmuneToZombification`, `TimeInOverworld`, `equipment`, `fabric:attachments` |
| `minecraft:piglin_brute` | `IsImmuneToZombification`, `TimeInOverworld`, `equipment`, `fabric:attachments` |
| `minecraft:pillager` | `CanJoinRaid`, `Inventory`, `PatrolLeader`, `Patrolling`, `Wave`, `equipment`, `fabric:attachments` |
| `minecraft:polar_bear` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `anger_end_time`, `fabric:attachments` |
| `minecraft:pufferfish` | `FromBucket`, `PuffState`, `fabric:attachments` |
| `minecraft:rabbit` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `MoreCarrotTicks`, `RabbitType`, `fabric:attachments` |
| `minecraft:ravager` | `AttackTick`, `CanJoinRaid`, `PatrolLeader`, `Patrolling`, `RoarTick`, `StunTick`, `Wave`, `fabric:attachments` |
| `minecraft:salmon` | `FromBucket`, `fabric:attachments`, `type` |
| `minecraft:sheep` | `Age`, `AgeLocked`, `Color`, `ForcedAge`, `InLove`, `Sheared`, `fabric:attachments` |
| `minecraft:shulker` | `AttachFace`, `Color`, `Peek`, `fabric:attachments` |
| `minecraft:silverfish` | `fabric:attachments` |
| `minecraft:skeleton` | `FreezingTime`, `StrayConversionTime`, `equipment`, `fabric:attachments` |
| `minecraft:skeleton_horse` | `Age`, `AgeLocked`, `Bred`, `EatingHaystack`, `ForcedAge`, `InLove`, `SkeletonTrap`, `SkeletonTrapTime`, `Tame`, `Temper`, `fabric:attachments` |
| `minecraft:slime` | `Size`, `fabric:attachments`, `wasOnGround` |
| `minecraft:sniffer` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `fabric:attachments` |
| `minecraft:snow_golem` | `Pumpkin`, `fabric:attachments` |
| `minecraft:spider` | `fabric:attachments` |
| `minecraft:squid` | `Age`, `AgeLocked`, `ForcedAge`, `fabric:attachments` |
| `minecraft:stray` | `equipment`, `fabric:attachments` |
| `minecraft:strider` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `fabric:attachments` |
| `minecraft:sulfur_cube` | `Age`, `AgeLocked`, `ForcedAge`, `Size`, `fabric:attachments`, `from_bucket`, `fuse`, `pickup_timer`, `wasOnGround` |
| `minecraft:tadpole` | `Age`, `AgeLocked`, `FromBucket`, `fabric:attachments` |
| `minecraft:trader_llama` | `Age`, `AgeLocked`, `Bred`, `ChestedHorse`, `DespawnDelay`, `EatingHaystack`, `ForcedAge`, `InLove`, `Strength`, `Tame`, `Temper`, `Variant`, `fabric:attachments` |
| `minecraft:tropical_fish` | `FromBucket`, `Variant`, `fabric:attachments` |
| `minecraft:turtle` | `Age`, `AgeLocked`, `ForcedAge`, `InLove`, `fabric:attachments`, `has_egg`, `home_pos` |
| `minecraft:vex` | `drop_chances`, `equipment`, `fabric:attachments` |
| `minecraft:villager` | `Age`, `AgeLocked`, `FoodLevel`, `ForcedAge`, `Gossips`, `Inventory`, `LastGossipDecay`, `LastRestock`, `RestocksToday`, `VillagerData`, `VillagerDataFinalized`, `Xp`, `fabric:attachments` |
| `minecraft:vindicator` | `CanJoinRaid`, `PatrolLeader`, `Patrolling`, `Wave`, `drop_chances`, `equipment`, `fabric:attachments` |
| `minecraft:wandering_trader` | `Age`, `AgeLocked`, `DespawnDelay`, `ForcedAge`, `Inventory`, `fabric:attachments` |
| `minecraft:warden` | `anger`, `fabric:attachments`, `listener` |
| `minecraft:witch` | `CanJoinRaid`, `PatrolLeader`, `Patrolling`, `Wave`, `fabric:attachments` |
| `minecraft:wither` | `Invul`, `fabric:attachments` |
| `minecraft:wither_skeleton` | `equipment`, `fabric:attachments` |
| `minecraft:wolf` | `Age`, `AgeLocked`, `CollarColor`, `ForcedAge`, `InLove`, `Sitting`, `anger_end_time`, `fabric:attachments`, `sound_variant`, `variant` |
| `minecraft:zoglin` | `IsBaby`, `fabric:attachments` |
| `minecraft:zombie` | `CanBreakDoors`, `DrownedConversionTime`, `InWaterTime`, `IsBaby`, `fabric:attachments` |
| `minecraft:zombie_horse` | `Age`, `AgeLocked`, `Bred`, `EatingHaystack`, `ForcedAge`, `InLove`, `Tame`, `Temper`, `fabric:attachments` |
| `minecraft:zombie_nautilus` | `InLove`, `Sitting`, `fabric:attachments`, `variant` |
| `minecraft:zombie_villager` | `CanBreakDoors`, `ConversionTime`, `DrownedConversionTime`, `InWaterTime`, `IsBaby`, `VillagerData`, `VillagerDataFinalized`, `Xp`, `fabric:attachments` |
| `minecraft:zombified_piglin` | `CanBreakDoors`, `DrownedConversionTime`, `InWaterTime`, `IsBaby`, `anger_end_time`, `equipment`, `fabric:attachments` |

Evidence file: [native26.3 snapshot](../validation/nexus-entity-catalog-26.3.json), baseline mod SHA-256 `4878e41657db725596d0aac9c0a0ef39f9e7a818d90831f037ac35a38b52878b`. Generation and NBT preservation checks are in `scripts/java/NexusMobNbtChecks.java`; their pass/fail report is produced by the serial nexus-entities runner, independently of this inventory.
