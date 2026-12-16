# Nexus ability trigger catalogue

149 usable event names are implemented. The groups below explicitly distinguish native event sources from contextual predicates and timer scopes. Names are stable serialized IDs; the visible name uses the corresponding translation key.

The callbacks preserve native actions and resource consumption. A carrier event uses that exact stack; owner events inspect the runtime equipment/inventory scopes. Crafting, furnace, anvil, smithing and enchanting operations notify equipped abilities and also component-bearing output stacks; shared cooldowns prevent repeating the same ability. Passive dispatch uses native owner ticks and typed item components, without a global block/entity tick scan or chunk loading. Large actions and target searches use the shared resumable work queue. Mobs receive owner events as well as native item events they actually perform. Player interaction callbacks are player-only.

## Native player interactions

Fabric callbacks before use/attack; mine_start means native attack-block callback, not every mining tick. block_break fires after successful native destruction. All callbacks return PASS.

- `use_air`
- `use_block`
- `use_entity`
- `attack_entity`
- `mine_start`
- `block_break`

## Successful native combat and life events

hit_entity means actual positive damage to a living target, including projectiles; attack_entity means an attempted player attack. critical_hit and enchantment_hit use native server combat notifications. land uses native fall processing even when the fall causes zero damage. heal requires an actual health increase. shield_block uses the Fabric blocked-damage flag. teleport uses successful ServerPlayer.teleportTo; dimension_change observes native level replacement and dispatches at the next player tick so effects use the final destination coordinates.

- `hit_entity`
- `kill_entity`
- `hurt`
- `shield_block`
- `death`
- `respawn`
- `login`
- `dimension_change`
- `critical_hit`
- `enchantment_hit`
- `teleport`
- `jump`
- `land`
- `heal`
- `totem_save`

## Native item use and results

Consumption completion keeps the original carrier even if the last item is consumed. charge and animation-specific charge/use events are sampled every 10 use ticks. crossbow_load observes the actual empty-to-loaded component transition. Tool transformations require native accepted use and changed block state where applicable. shear here means block shearing, not entity shearing. brush/horn/spyglass are native ongoing-use callbacks, not a claim that archaeology produced loot. craft uses native onCraftedBy, smelt means taking a native furnace-family output. anvil includes rename/enchantment operations; repair additionally requires lower damage than the native input. enchant fires after a successful enchanting menu action. smithing means taking a native smithing result. durability_loss covers the LivingEntity equipment-slot overload after actual damage increases; item_break uses the native equipment break notification.

- `consume`
- `eat`
- `drink`
- `release_use`
- `charge`
- `bow_charge`
- `crossbow_charge`
- `trident_charge`
- `crossbow_load`
- `craft`
- `durability_loss`
- `item_break`
- `equip`
- `unequip`
- `pickup`
- `drop`
- `block_place`
- `strip`
- `scrape`
- `unwax`
- `till`
- `flatten`
- `ignite`
- `wax`
- `shear`
- `brush`
- `horn`
- `spyglass`
- `smelt`
- `anvil`
- `repair`
- `enchant`
- `smithing`

## Native projectile dispatch

launch observes the native shoot call once per projectile instance; impact observes Projectile.onHit before native impact handling. The owner must be living. Custom projectiles which bypass the native shoot/onHit methods do not emit these events.

- `projectile_launch`
- `projectile_hit`
- `projectile_hit_entity`
- `projectile_hit_block`

## Owner timers

Each marked living owner emits timers every 20 ticks. Inventory timer includes player inventory; held timer selects hands; equipped timer selects equipment including hands. These are four activation scopes over one native living tick, not four separate engine hooks.

- `tick`
- `tick_inventory`
- `tick_held`
- `tick_equipped`

## Interaction context variants

The same six native callbacks additionally emit these names when the actor is sneaking or sprinting at that moment. They are predicates over those six hooks.

- `use_air_sneaking`
- `use_air_sprinting`
- `use_block_sneaking`
- `use_block_sprinting`
- `use_entity_sneaking`
- `use_entity_sprinting`
- `attack_entity_sneaking`
- `attack_entity_sprinting`
- `mine_start_sneaking`
- `mine_start_sprinting`
- `block_break_sneaking`
- `block_break_sprinting`

## Damage source context variants

Predicates over the actual positive-damage callback. fire/projectile/explosion/fall/drowning/freezing/lightning/mace/armor_bypass use native damage-type tags. magic follows witch-resistant damage sources. melee means a direct living source without explosion; player/mob classify the credited attacker. Several predicates can be true for one hit; normal per-program cooldowns and queued work pacing still apply. Some combinations, such as a fall credited to an attacker, are rare but reflect real native damage sources.

- `hurt_fire`
- `hurt_projectile`
- `hurt_explosion`
- `hurt_fall`
- `hurt_drowning`
- `hurt_freezing`
- `hurt_lightning`
- `hurt_magic`
- `hurt_melee`
- `hurt_player`
- `hurt_mob`
- `hurt_mace`
- `hurt_armor_bypass`
- `hit_entity_fire`
- `hit_entity_projectile`
- `hit_entity_explosion`
- `hit_entity_fall`
- `hit_entity_drowning`
- `hit_entity_freezing`
- `hit_entity_lightning`
- `hit_entity_magic`
- `hit_entity_melee`
- `hit_entity_player`
- `hit_entity_mob`
- `hit_entity_mace`
- `hit_entity_armor_bypass`

## Sampled owner state transitions

States are compared every 10 native living ticks only for owners carrying abilities. Short states which begin and end between samples can be missed. First observation establishes a baseline without inventing a start event. These are ten predicates sampled from one native tick hook, not twenty extra native method hooks.

- `sprint_start`
- `sprint_stop`
- `sneak_start`
- `sneak_stop`
- `swim_start`
- `swim_stop`
- `elytra_start`
- `elytra_stop`
- `riptide_start`
- `riptide_stop`
- `mount_start`
- `mount_stop`
- `submerged_start`
- `submerged_stop`
- `burning_start`
- `burning_stop`
- `sleep_start`
- `sleep_stop`
- `climb_start`
- `climb_stop`

## Timer context variants

Predicates over the 20-tick timer. Rain requires rain at the owner; thunder is the current world thunder flag; clear means no rain. Vanilla dimension names select those exact dimensions. Low health is at most 25%; full health is current maximum. Full hunger is 20 and low hunger at most 6 (players only). Moving uses horizontal velocity squared greater than 0.0025; still is its complement. Day/night use native bright/dark-outside flags.

- `tick_day`
- `tick_night`
- `tick_rain`
- `tick_thunder`
- `tick_clear`
- `tick_overworld`
- `tick_nether`
- `tick_end`
- `tick_water`
- `tick_underwater`
- `tick_lava`
- `tick_fire`
- `tick_ground`
- `tick_airborne`
- `tick_sprinting`
- `tick_sneaking`
- `tick_swimming`
- `tick_elytra`
- `tick_riptide`
- `tick_mounted`
- `tick_sleeping`
- `tick_climbing`
- `tick_powder_snow`
- `tick_full_health`
- `tick_low_health`
- `tick_full_hunger`
- `tick_low_hunger`
- `tick_moving`
- `tick_still`

## Compatibility and generation

`compatible(event, stack)` rejects impossible dedicated carriers: foods/drinks need their actual consumption/animation component; durability events need a damageable item; block placement needs a block item; transformation events need their native tool class; ranged charge/load needs its actual ranged class. All ordinary items can receive generic `use_air`, owner combat, and passive events. `candidates(stack)` deliberately repeats suitable food, tool, ranged, armor and durability events as generation weights. Native recipes and item classes remain responsible for their own behavior.

## Limits and events deliberately omitted

This catalogue does not advertise an arbitrary 100 different native callbacks. Context names have the predicates documented above. There is no global block scan or tick-by-tick inventory parse. Runtime recursion protection, cooldowns and budgets may suppress additional activations from one action. Merely invoking a use event does not guarantee vanilla accepted the attempted interaction.

No synthetic mining-speed event, sweep event, arbitrary slot-click event, entity-shearing completion, enchantment-repair completion outside anvil, crossbow shot inferred from charge, projectile ground polling, or universal teleport event is claimed. Release means native release processing, not a guarantee of a successful shot. Projectile events belong to the owner rather than a remembered weapon snapshot; switching held gear before impact changes which equipped abilities can react. Death item drops are not the explicit drop event. Player death/respawn and non-player life events use the actual native callbacks available above.
