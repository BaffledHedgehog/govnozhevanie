# Nexus active action catalogue

Exactly 200 composed actions: 40 compound payloads and five distinct delivery
mechanics. These are 200 saved action IDs, not 200 unrelated native primitives.
Every ID is `govnoshevanie2:active/<payload>_<delivery>` and is represented by
an `ACTIVE_ACTION` with that registry identifier.

| Delivery | Behavior |
| --- | --- |
| BOLT | First eligible visible entity along the cast direction. |
| NOVA | Radial pulse around the cast origin. |
| CONE | Eligible targets inside the forward cone. |
| CHAIN | Bounces between distinct eligible targets. |
| RUNE | Delayed pulse over an area. |

Power, duration, radius and count belong to the saved action parameters. Runtime
handles queue budgets, loaded chunks, target eligibility and caster ownership.
Beneficial payloads begin with `MEND`; earlier payloads are offensive.

## Execution and validation

The active trigger pool selects from 74 primitive actions and these 200 entries.
Passive timers retain the primitive pool. Each saved compound action uses one
point delivery, so an outer area target cannot accidentally multiply the cast.
Names and short descriptions are translated in both resource-pack languages.

Count controls ten-tick pulse bursts or the number of unique chain hops. Runes
arm after one tenth of their duration and wait for an eligible recipient until
their duration expires. A blocked chain stops rather than continuing from an
unreachable target. Beams hit the first eligible entity; targets moving during
queued visibility checks are cancelled. Native damage cooldowns are retained.

All queries use the existing loaded-entity index and cooperative work queue;
visibility advances in half-block segments without loading chunks. Delayed
callbacks have a 128-operation level/tick budget and the existing queue has its
256-unit budget. This paces execution rather than allocating all repeats at once.
Caster death, removal, dimension change and level unload cancel future work.
Pending casts are runtime state and do not survive restart.

Lifesteal uses actual removed health/absorption. Food siphoning transfers actual
removed resources; bounty requires an actual kill. Reflection redirects the same
projectile and updates native and artifact ownership. Resupply repairs the same
equipment stacks without copying items. Utility uses per-payload reference
metrics, delivery area/count and the existing quality estimator; it remains an
estimate rather than a full combat simulation.

`NexusActiveActionChecks` validates 200 unique saved IDs and codecs, all 200
reachable across 32768 seeded carrier programs, every native payload, and real
beam/nova/cone/chain/rune casts with wall and delay counterexamples. Results are
recorded in `validation/nexus-active-actions.json` after execution.

## All 200 actions

The five entries in each row are distinct delivery behaviors of that payload.

| Payload | Core behavior | Action IDs (suffixes) |
| --- | --- | --- |
| Impact | Damage and knockback | `impact_bolt`, `impact_nova`, `impact_cone`, `impact_chain`, `impact_rune` |
| Arcane | Magic damage and weakness | `arcane_bolt`, `arcane_nova`, `arcane_cone`, `arcane_chain`, `arcane_rune` |
| Ember | Damage and ignition | `ember_bolt`, `ember_nova`, `ember_cone`, `ember_chain`, `ember_rune` |
| Frost | Freezing and slowness | `frost_bolt`, `frost_nova`, `frost_cone`, `frost_chain`, `frost_rune` |
| Thunder | Electric damage and weakness | `thunder_bolt`, `thunder_nova`, `thunder_cone`, `thunder_chain`, `thunder_rune` |
| Venom | Damage and poison | `venom_bolt`, `venom_nova`, `venom_cone`, `venom_chain`, `venom_rune` |
| Wither | Wither and weakness | `wither_bolt`, `wither_nova`, `wither_cone`, `wither_chain`, `wither_rune` |
| Rupture | Damage grows with missing health | `rupture_bolt`, `rupture_nova`, `rupture_cone`, `rupture_chain`, `rupture_rune` |
| Execution | Finishes critically wounded targets | `execution_bolt`, `execution_nova`, `execution_cone`, `execution_chain`, `execution_rune` |
| Life siphon | Damage restores the caster's health | `life_siphon_bolt`, `life_siphon_nova`, `life_siphon_cone`, `life_siphon_chain`, `life_siphon_rune` |
| Hunger siphon | Drains food to feed the caster | `hunger_siphon_bolt`, `hunger_siphon_nova`, `hunger_siphon_cone`, `hunger_siphon_chain`, `hunger_siphon_rune` |
| Bounty | Damage and a reward for a kill | `bounty_bolt`, `bounty_nova`, `bounty_cone`, `bounty_chain`, `bounty_rune` |
| Gravity | Pull and slowness | `gravity_bolt`, `gravity_nova`, `gravity_cone`, `gravity_chain`, `gravity_rune` |
| Repulsion | Push and weakness | `repulsion_bolt`, `repulsion_nova`, `repulsion_cone`, `repulsion_chain`, `repulsion_rune` |
| Uplift | Launches targets upward | `uplift_bolt`, `uplift_nova`, `uplift_cone`, `uplift_chain`, `uplift_rune` |
| Downdraft | Drives targets down with damage | `downdraft_bolt`, `downdraft_nova`, `downdraft_cone`, `downdraft_chain`, `downdraft_rune` |
| Disarm | Weakens attacks without dropping gear | `disarm_bolt`, `disarm_nova`, `disarm_cone`, `disarm_chain`, `disarm_rune` |
| Armor rend | Damage and temporary armor reduction | `armor_rend_bolt`, `armor_rend_nova`, `armor_rend_cone`, `armor_rend_chain`, `armor_rend_rune` |
| Momentum | Damage scales with motion | `momentum_bolt`, `momentum_nova`, `momentum_cone`, `momentum_chain`, `momentum_rune` |
| Sky breaker | Punishes airborne targets | `sky_breaker_bolt`, `sky_breaker_nova`, `sky_breaker_cone`, `sky_breaker_chain`, `sky_breaker_rune` |
| Immolation | Consumes burning for bonus damage | `immolation_bolt`, `immolation_nova`, `immolation_cone`, `immolation_chain`, `immolation_rune` |
| Shatter | Consumes freezing for bonus damage | `shatter_bolt`, `shatter_nova`, `shatter_cone`, `shatter_chain`, `shatter_rune` |
| Purge | Damage and removal of beneficial effects | `purge_bolt`, `purge_nova`, `purge_cone`, `purge_chain`, `purge_rune` |
| Stasis | Stops motion and slows targets | `stasis_bolt`, `stasis_nova`, `stasis_cone`, `stasis_chain`, `stasis_rune` |
| Mending | Healing and extinguishing | `mend_bolt`, `mend_nova`, `mend_cone`, `mend_chain`, `mend_rune` |
| Rejuvenation | Recovery over time | `rejuvenate_bolt`, `rejuvenate_nova`, `rejuvenate_cone`, `rejuvenate_chain`, `rejuvenate_rune` |
| Bulwark | Absorption and damage resistance | `bulwark_bolt`, `bulwark_nova`, `bulwark_cone`, `bulwark_chain`, `bulwark_rune` |
| Haste | Faster work and attacks | `haste_bolt`, `haste_nova`, `haste_cone`, `haste_chain`, `haste_rune` |
| Resilience | Resistance to damage and knockback | `resilience_bolt`, `resilience_nova`, `resilience_cone`, `resilience_chain`, `resilience_rune` |
| Cleansing | Removes harmful effects | `cleanse_bolt`, `cleanse_nova`, `cleanse_cone`, `cleanse_chain`, `cleanse_rune` |
| Renewal | Recovery and renewed protection | `renewal_bolt`, `renewal_nova`, `renewal_cone`, `renewal_chain`, `renewal_rune` |
| Feather | Gentler falls and improved mobility | `feather_bolt`, `feather_nova`, `feather_cone`, `feather_chain`, `feather_rune` |
| Veil | Concealment and mobility | `veil_bolt`, `veil_nova`, `veil_cone`, `veil_chain`, `veil_rune` |
| Vitality | Health and recovery bonuses | `vitality_bolt`, `vitality_nova`, `vitality_cone`, `vitality_chain`, `vitality_rune` |
| Fortification | Temporary defensive attributes | `fortify_bolt`, `fortify_nova`, `fortify_cone`, `fortify_chain`, `fortify_rune` |
| Fury | Temporary offensive attributes | `fury_bolt`, `fury_nova`, `fury_cone`, `fury_chain`, `fury_rune` |
| Reflection | Deflects nearby projectiles | `reflect_bolt`, `reflect_nova`, `reflect_cone`, `reflect_chain`, `reflect_rune` |
| Recall | Returns the target toward the caster | `recall_bolt`, `recall_nova`, `recall_cone`, `recall_chain`, `recall_rune` |
| Phase step | Moves the target to a clear position | `phase_step_bolt`, `phase_step_nova`, `phase_step_cone`, `phase_step_chain`, `phase_step_rune` |
| Resupply | Repairs and restores supplies | `resupply_bolt`, `resupply_nova`, `resupply_cone`, `resupply_chain`, `resupply_rune` |
