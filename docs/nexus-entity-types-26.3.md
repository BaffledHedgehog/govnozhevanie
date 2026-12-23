# Сущности Minecraft 26.3 и варианты Govnoshevanie2

Это каталог реестра `BuiltInRegistries.ENTITY_TYPE`, снятый с сервера Minecraft 26.3.
Для каждой записи указаны ID, `descriptionId`, категория `MobCategory`, возможность `/summon` и размеры типа.
`can_summon` отражает флаг типа в реестре. Размеры указаны в блоках как ширина × высота.

Ванильных типов: **161**. Типов пространства `govnoshevanie2`: **0**.
Алиасов вызова вариантов мода: **16**.

Русские имена добавлены только при наличии локального `ru_ru` asset index версии 26.3. Индекс 26.3 не найден; названия не угадываются, поэтому оставлены registry ID и `descriptionId`.

## Варианты Govnoshevanie2

Каждая команда выбирает вариант через `Content.summonMob`; базовый ID показывает нативный тип,
который используется при создании сущности.

| Команда | Нативная база |
|---|---|
| `/summon gv2:lost_engineer` | `minecraft:villager` |
| `/summon gv2:rotten_villager` | `minecraft:zombie_villager` |
| `/summon gv2:phaseleon_zombie` | `minecraft:zombie` |
| `/summon gv2:resonant_creeper` | `minecraft:creeper` |
| `/summon gv2:crimson_wither_skeleton` | `minecraft:wither_skeleton` |
| `/summon gv2:ronin` | `minecraft:enderman` |
| `/summon gv2:bedrock_zombified_piglin` | `minecraft:zombified_piglin` |
| `/summon gv2:darkst` | `minecraft:ghast` |
| `/summon gv2:inverman` | `minecraft:enderman` |
| `/summon gv2:hell_tower` | `minecraft:blaze` |
| `/summon gv2:ronin_clone` | `minecraft:enderman` |
| `/summon gv2:player_corpse` | `minecraft:mannequin` |
| `/summon gv2:phantom_dragon` | `minecraft:ender_dragon` |
| `/summon gv2:dragon_endermite` | `minecraft:endermite` |
| `/summon gv2:nexus_special_1` | `minecraft:zombie` (вне Нексуса; в Нексусе вид зависит от seed) |
| `/summon gv2:nexus_special_2` | `minecraft:skeleton` (вне Нексуса; в Нексусе вид зависит от seed) |

## Ванильные сущности по MobCategory

### Фоновые существа (`AMBIENT`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:bat` | — | `entity.minecraft.bat` | да | 0.5 × 0.9 |

### Аксолотли (`AXOLOTLS`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:axolotl` | — | `entity.minecraft.axolotl` | да | 0.75 × 0.42 |

### Мирные существа (`CREATURE`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:allay` | — | `entity.minecraft.allay` | да | 0.35 × 0.6 |
| `minecraft:armadillo` | — | `entity.minecraft.armadillo` | да | 0.7 × 0.65 |
| `minecraft:bee` | — | `entity.minecraft.bee` | да | 0.55 × 0.5 |
| `minecraft:camel` | — | `entity.minecraft.camel` | да | 1.7 × 2.375 |
| `minecraft:cat` | — | `entity.minecraft.cat` | да | 0.6 × 0.7 |
| `minecraft:chicken` | — | `entity.minecraft.chicken` | да | 0.4 × 0.7 |
| `minecraft:cow` | — | `entity.minecraft.cow` | да | 0.9 × 1.4 |
| `minecraft:donkey` | — | `entity.minecraft.donkey` | да | 1.39648 × 1.5 |
| `minecraft:fox` | — | `entity.minecraft.fox` | да | 0.6 × 0.7 |
| `minecraft:frog` | — | `entity.minecraft.frog` | да | 0.5 × 0.5 |
| `minecraft:goat` | — | `entity.minecraft.goat` | да | 0.9 × 1.3 |
| `minecraft:happy_ghast` | — | `entity.minecraft.happy_ghast` | да | 4 × 4 |
| `minecraft:horse` | — | `entity.minecraft.horse` | да | 1.39648 × 1.6 |
| `minecraft:llama` | — | `entity.minecraft.llama` | да | 0.9 × 1.87 |
| `minecraft:mooshroom` | — | `entity.minecraft.mooshroom` | да | 0.9 × 1.4 |
| `minecraft:mule` | — | `entity.minecraft.mule` | да | 1.39648 × 1.6 |
| `minecraft:ocelot` | — | `entity.minecraft.ocelot` | да | 0.6 × 0.7 |
| `minecraft:panda` | — | `entity.minecraft.panda` | да | 1.3 × 1.25 |
| `minecraft:parrot` | — | `entity.minecraft.parrot` | да | 0.5 × 0.9 |
| `minecraft:pig` | — | `entity.minecraft.pig` | да | 0.9 × 0.9 |
| `minecraft:polar_bear` | — | `entity.minecraft.polar_bear` | да | 1.4 × 1.4 |
| `minecraft:rabbit` | — | `entity.minecraft.rabbit` | да | 0.49 × 0.6 |
| `minecraft:sheep` | — | `entity.minecraft.sheep` | да | 0.9 × 1.3 |
| `minecraft:skeleton_horse` | — | `entity.minecraft.skeleton_horse` | да | 1.39648 × 1.6 |
| `minecraft:sniffer` | — | `entity.minecraft.sniffer` | да | 1.9 × 1.75 |
| `minecraft:strider` | — | `entity.minecraft.strider` | да | 0.9 × 1.7 |
| `minecraft:tadpole` | — | `entity.minecraft.tadpole` | да | 0.4 × 0.3 |
| `minecraft:trader_llama` | — | `entity.minecraft.trader_llama` | да | 0.9 × 1.87 |
| `minecraft:turtle` | — | `entity.minecraft.turtle` | да | 1.2 × 0.4 |
| `minecraft:wandering_trader` | — | `entity.minecraft.wandering_trader` | да | 0.6 × 1.95 |
| `minecraft:wolf` | — | `entity.minecraft.wolf` | да | 0.6 × 0.85 |

### Прочие сущности и объекты (`MISC`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:acacia_boat` | — | `entity.minecraft.acacia_boat` | да | 1.375 × 0.5625 |
| `minecraft:acacia_chest_boat` | — | `entity.minecraft.acacia_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:area_effect_cloud` | — | `entity.minecraft.area_effect_cloud` | да | 6 × 0.5 |
| `minecraft:armor_stand` | — | `entity.minecraft.armor_stand` | да | 0.5 × 1.975 |
| `minecraft:arrow` | — | `entity.minecraft.arrow` | да | 0.5 × 0.5 |
| `minecraft:bamboo_chest_raft` | — | `entity.minecraft.bamboo_chest_raft` | да | 1.375 × 0.5625 |
| `minecraft:bamboo_raft` | — | `entity.minecraft.bamboo_raft` | да | 1.375 × 0.5625 |
| `minecraft:birch_boat` | — | `entity.minecraft.birch_boat` | да | 1.375 × 0.5625 |
| `minecraft:birch_chest_boat` | — | `entity.minecraft.birch_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:block_display` | — | `entity.minecraft.block_display` | да | 0 × 0 |
| `minecraft:breeze_wind_charge` | — | `entity.minecraft.breeze_wind_charge` | да | 0.3125 × 0.3125 |
| `minecraft:cherry_boat` | — | `entity.minecraft.cherry_boat` | да | 1.375 × 0.5625 |
| `minecraft:cherry_chest_boat` | — | `entity.minecraft.cherry_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:chest_minecart` | — | `entity.minecraft.chest_minecart` | да | 0.98 × 0.7 |
| `minecraft:command_block_minecart` | — | `entity.minecraft.command_block_minecart` | да | 0.98 × 0.7 |
| `minecraft:copper_golem` | — | `entity.minecraft.copper_golem` | да | 0.49 × 0.98 |
| `minecraft:cushion` | — | `entity.minecraft.cushion` | да | 1 × 0.25 |
| `minecraft:dark_oak_boat` | — | `entity.minecraft.dark_oak_boat` | да | 1.375 × 0.5625 |
| `minecraft:dark_oak_chest_boat` | — | `entity.minecraft.dark_oak_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:dragon_fireball` | — | `entity.minecraft.dragon_fireball` | да | 1 × 1 |
| `minecraft:egg` | — | `entity.minecraft.egg` | да | 0.25 × 0.25 |
| `minecraft:end_crystal` | — | `entity.minecraft.end_crystal` | да | 2 × 2 |
| `minecraft:ender_pearl` | — | `entity.minecraft.ender_pearl` | да | 0.25 × 0.25 |
| `minecraft:evoker_fangs` | — | `entity.minecraft.evoker_fangs` | да | 0.5 × 0.8 |
| `minecraft:experience_bottle` | — | `entity.minecraft.experience_bottle` | да | 0.25 × 0.25 |
| `minecraft:experience_orb` | — | `entity.minecraft.experience_orb` | да | 0.5 × 0.5 |
| `minecraft:eye_of_ender` | — | `entity.minecraft.eye_of_ender` | да | 0.25 × 0.25 |
| `minecraft:falling_block` | — | `entity.minecraft.falling_block` | да | 0.98 × 0.98 |
| `minecraft:fireball` | — | `entity.minecraft.fireball` | да | 1 × 1 |
| `minecraft:firework_rocket` | — | `entity.minecraft.firework_rocket` | да | 0.25 × 0.25 |
| `minecraft:fishing_bobber` | — | `entity.minecraft.fishing_bobber` | нет | 0.25 × 0.25 |
| `minecraft:furnace_minecart` | — | `entity.minecraft.furnace_minecart` | да | 0.98 × 0.7 |
| `minecraft:glow_item_frame` | — | `entity.minecraft.glow_item_frame` | да | 0.5 × 0.5 |
| `minecraft:hopper_minecart` | — | `entity.minecraft.hopper_minecart` | да | 0.98 × 0.7 |
| `minecraft:interaction` | — | `entity.minecraft.interaction` | да | 0 × 0 |
| `minecraft:iron_golem` | — | `entity.minecraft.iron_golem` | да | 1.4 × 2.7 |
| `minecraft:item` | — | `entity.minecraft.item` | да | 0.25 × 0.25 |
| `minecraft:item_display` | — | `entity.minecraft.item_display` | да | 0 × 0 |
| `minecraft:item_frame` | — | `entity.minecraft.item_frame` | да | 0.5 × 0.5 |
| `minecraft:jungle_boat` | — | `entity.minecraft.jungle_boat` | да | 1.375 × 0.5625 |
| `minecraft:jungle_chest_boat` | — | `entity.minecraft.jungle_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:leash_knot` | — | `entity.minecraft.leash_knot` | да | 0.375 × 0.5 |
| `minecraft:lightning_bolt` | — | `entity.minecraft.lightning_bolt` | да | 0 × 0 |
| `minecraft:lingering_potion` | — | `entity.minecraft.lingering_potion` | да | 0.25 × 0.25 |
| `minecraft:llama_spit` | — | `entity.minecraft.llama_spit` | да | 0.25 × 0.25 |
| `minecraft:mangrove_boat` | — | `entity.minecraft.mangrove_boat` | да | 1.375 × 0.5625 |
| `minecraft:mangrove_chest_boat` | — | `entity.minecraft.mangrove_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:mannequin` | — | `entity.minecraft.mannequin` | да | 0.6 × 1.8 |
| `minecraft:marker` | — | `entity.minecraft.marker` | да | 0 × 0 |
| `minecraft:minecart` | — | `entity.minecraft.minecart` | да | 0.98 × 0.7 |
| `minecraft:oak_boat` | — | `entity.minecraft.oak_boat` | да | 1.375 × 0.5625 |
| `minecraft:oak_chest_boat` | — | `entity.minecraft.oak_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:ominous_item_spawner` | — | `entity.minecraft.ominous_item_spawner` | да | 0.25 × 0.25 |
| `minecraft:painting` | — | `entity.minecraft.painting` | да | 0.5 × 0.5 |
| `minecraft:pale_oak_boat` | — | `entity.minecraft.pale_oak_boat` | да | 1.375 × 0.5625 |
| `minecraft:pale_oak_chest_boat` | — | `entity.minecraft.pale_oak_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:player` | — | `entity.minecraft.player` | нет | 0.6 × 1.8 |
| `minecraft:poplar_boat` | — | `entity.minecraft.poplar_boat` | да | 1.375 × 0.5625 |
| `minecraft:poplar_chest_boat` | — | `entity.minecraft.poplar_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:shulker_bullet` | — | `entity.minecraft.shulker_bullet` | да | 0.3125 × 0.3125 |
| `minecraft:small_fireball` | — | `entity.minecraft.small_fireball` | да | 0.3125 × 0.3125 |
| `minecraft:snow_golem` | — | `entity.minecraft.snow_golem` | да | 0.7 × 1.9 |
| `minecraft:snowball` | — | `entity.minecraft.snowball` | да | 0.25 × 0.25 |
| `minecraft:spawner_minecart` | — | `entity.minecraft.spawner_minecart` | да | 0.98 × 0.7 |
| `minecraft:spectral_arrow` | — | `entity.minecraft.spectral_arrow` | да | 0.5 × 0.5 |
| `minecraft:splash_potion` | — | `entity.minecraft.splash_potion` | да | 0.25 × 0.25 |
| `minecraft:spruce_boat` | — | `entity.minecraft.spruce_boat` | да | 1.375 × 0.5625 |
| `minecraft:spruce_chest_boat` | — | `entity.minecraft.spruce_chest_boat` | да | 1.375 × 0.5625 |
| `minecraft:text_display` | — | `entity.minecraft.text_display` | да | 0 × 0 |
| `minecraft:tnt` | — | `entity.minecraft.tnt` | да | 0.98 × 0.98 |
| `minecraft:tnt_minecart` | — | `entity.minecraft.tnt_minecart` | да | 0.98 × 0.7 |
| `minecraft:trident` | — | `entity.minecraft.trident` | да | 0.5 × 0.5 |
| `minecraft:villager` | — | `entity.minecraft.villager` | да | 0.6 × 1.95 |
| `minecraft:wind_charge` | — | `entity.minecraft.wind_charge` | да | 0.3125 × 0.3125 |
| `minecraft:wither_skull` | — | `entity.minecraft.wither_skull` | да | 0.3125 × 0.3125 |

### Враждебные сущности (`MONSTER`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:blaze` | — | `entity.minecraft.blaze` | да | 0.6 × 1.8 |
| `minecraft:bogged` | — | `entity.minecraft.bogged` | да | 0.6 × 1.99 |
| `minecraft:breeze` | — | `entity.minecraft.breeze` | да | 0.6 × 1.77 |
| `minecraft:camel_husk` | — | `entity.minecraft.camel_husk` | да | 1.7 × 2.375 |
| `minecraft:cave_spider` | — | `entity.minecraft.cave_spider` | да | 0.7 × 0.5 |
| `minecraft:creaking` | — | `entity.minecraft.creaking` | да | 0.9 × 2.7 |
| `minecraft:creeper` | — | `entity.minecraft.creeper` | да | 0.6 × 1.7 |
| `minecraft:drowned` | — | `entity.minecraft.drowned` | да | 0.6 × 1.95 |
| `minecraft:elder_guardian` | — | `entity.minecraft.elder_guardian` | да | 1.9975 × 1.9975 |
| `minecraft:ender_dragon` | — | `entity.minecraft.ender_dragon` | да | 16 × 8 |
| `minecraft:enderman` | — | `entity.minecraft.enderman` | да | 0.6 × 2.9 |
| `minecraft:endermite` | — | `entity.minecraft.endermite` | да | 0.4 × 0.3 |
| `minecraft:evoker` | — | `entity.minecraft.evoker` | да | 0.6 × 1.95 |
| `minecraft:ghast` | — | `entity.minecraft.ghast` | да | 4 × 4 |
| `minecraft:giant` | — | `entity.minecraft.giant` | да | 3.6 × 12 |
| `minecraft:guardian` | — | `entity.minecraft.guardian` | да | 0.85 × 0.85 |
| `minecraft:hoglin` | — | `entity.minecraft.hoglin` | да | 1.39648 × 1.4 |
| `minecraft:husk` | — | `entity.minecraft.husk` | да | 0.6 × 1.95 |
| `minecraft:illusioner` | — | `entity.minecraft.illusioner` | да | 0.6 × 1.95 |
| `minecraft:magma_cube` | — | `entity.minecraft.magma_cube` | да | 0.52 × 0.52 |
| `minecraft:parched` | — | `entity.minecraft.parched` | да | 0.6 × 1.99 |
| `minecraft:phantom` | — | `entity.minecraft.phantom` | да | 0.9 × 0.5 |
| `minecraft:piglin` | — | `entity.minecraft.piglin` | да | 0.6 × 1.95 |
| `minecraft:piglin_brute` | — | `entity.minecraft.piglin_brute` | да | 0.6 × 1.95 |
| `minecraft:pillager` | — | `entity.minecraft.pillager` | да | 0.6 × 1.95 |
| `minecraft:ravager` | — | `entity.minecraft.ravager` | да | 1.95 × 2.2 |
| `minecraft:shulker` | — | `entity.minecraft.shulker` | да | 1 × 1 |
| `minecraft:silverfish` | — | `entity.minecraft.silverfish` | да | 0.4 × 0.3 |
| `minecraft:skeleton` | — | `entity.minecraft.skeleton` | да | 0.6 × 1.99 |
| `minecraft:slime` | — | `entity.minecraft.slime` | да | 0.52 × 0.52 |
| `minecraft:spider` | — | `entity.minecraft.spider` | да | 1.4 × 0.9 |
| `minecraft:stray` | — | `entity.minecraft.stray` | да | 0.6 × 1.99 |
| `minecraft:sulfur_cube` | — | `entity.minecraft.sulfur_cube` | да | 0.49 × 0.49 |
| `minecraft:vex` | — | `entity.minecraft.vex` | да | 0.4 × 0.8 |
| `minecraft:vindicator` | — | `entity.minecraft.vindicator` | да | 0.6 × 1.95 |
| `minecraft:warden` | — | `entity.minecraft.warden` | да | 0.9 × 2.9 |
| `minecraft:witch` | — | `entity.minecraft.witch` | да | 0.6 × 1.95 |
| `minecraft:wither` | — | `entity.minecraft.wither` | да | 0.9 × 3.5 |
| `minecraft:wither_skeleton` | — | `entity.minecraft.wither_skeleton` | да | 0.7 × 2.4 |
| `minecraft:zoglin` | — | `entity.minecraft.zoglin` | да | 1.39648 × 1.4 |
| `minecraft:zombie` | — | `entity.minecraft.zombie` | да | 0.6 × 1.95 |
| `minecraft:zombie_horse` | — | `entity.minecraft.zombie_horse` | да | 1.39648 × 1.6 |
| `minecraft:zombie_nautilus` | — | `entity.minecraft.zombie_nautilus` | да | 0.875 × 0.95 |
| `minecraft:zombie_villager` | — | `entity.minecraft.zombie_villager` | да | 0.6 × 1.95 |
| `minecraft:zombified_piglin` | — | `entity.minecraft.zombified_piglin` | да | 0.6 × 1.95 |

### Подземные водные существа (`UNDERGROUND_WATER_CREATURE`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:glow_squid` | — | `entity.minecraft.glow_squid` | да | 0.8 × 0.8 |

### Водная среда (`WATER_AMBIENT`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:cod` | — | `entity.minecraft.cod` | да | 0.5 × 0.3 |
| `minecraft:pufferfish` | — | `entity.minecraft.pufferfish` | да | 0.7 × 0.7 |
| `minecraft:salmon` | — | `entity.minecraft.salmon` | да | 0.7 × 0.4 |
| `minecraft:tropical_fish` | — | `entity.minecraft.tropical_fish` | да | 0.5 × 0.4 |

### Водные существа (`WATER_CREATURE`)

| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |
|---|---|---|---:|---:|
| `minecraft:dolphin` | — | `entity.minecraft.dolphin` | да | 0.9 × 0.6 |
| `minecraft:nautilus` | — | `entity.minecraft.nautilus` | да | 0.875 × 0.95 |
| `minecraft:squid` | — | `entity.minecraft.squid` | да | 0.8 × 0.8 |

## Типы сущностей мода

В реестре нет отдельных типов с namespace `govnoshevanie2`; варианты мода перечислены выше как алиасы ванильных типов.

## Несуммонируемые сущности

Игрок и поплавок удочки не являются обычными целями команды `/summon`.
В частности, `minecraft:fishing_bobber` создаётся механикой удочки.

Полная машинно-читаемая таблица находится в `validation/nexus-entity-catalog-26.3.json`.
