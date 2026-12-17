# Native relic sample index

The detailed ability explanations are given in chat. This index refers to the current native generation report; it replaces the previous pre-balance sample descriptions.

Source: [native report](../validation/nexus-relic-examples.json), fixed seed 52454c49435f3130, first marked item per selected chest table, with no carrier/effect/quality filtering.

| Depth | Carrier | Practical quality | Trigger |
| --- | --- | --- | --- |
| 1 | minecraft:wooden_spear | 0.859 | tick_moving |
| 2 | govnoshevanie2:dragon_chestplate | 0.964 | tick_lava |
| 3 | minecraft:enchanted_book | 0.942 | attack_entity_sprinting |
| 4 | minecraft:crossbow | 2.331 | tick_still |
| 5 | minecraft:echo_shard | 1.534 | smithing |
| 6 | minecraft:bow | 2.180 | hit_entity_armor_bypass |
| 7 | minecraft:enchanted_book | 0.345 | tick_moving |
| 8 | minecraft:trident | 1.936 | sneak_start |
| 9 | minecraft:enchanted_book | 4.682 | use_block |
| 10 | minecraft:trident | 2.665 | hurt_armor_bypass |

All ten items passed native NBT and JSON semantic save round trips. These are illustrative production loot samples, not a statistical distribution and not a claim that every sampled conditional action was played through. Enchantment definitions, native components, exact parameters and per-report tested JAR hashes remain in the JSON report.
