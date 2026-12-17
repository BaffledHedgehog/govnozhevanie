# Artifact attributes

128 stat choices: 26 native attributes and 102 custom server-only attributes.

Each stat can roll a flat number or a relative percentage. Flat rolls and percentage rolls are stored separately and use native ADD_VALUE and ADD_MULTIPLIED_TOTAL modifiers. Relative bonuses sum before multiplying: `(base + sum(flat)) * (1 + sum(relative))`. A relative bonus to a zero-based rating needs a flat source of that rating. A fresh main stat therefore rolls flat when its natural base is zero.

Initial main = coefficient * sqrt(initial value) * 1.8; substats use 0.45-0.75 instead of 1.8. Relative rolls use coefficient 0.02 (five times the original 0.004). Flat coefficients account for attack-speed base 4, movement-speed base 0.1 and gravity base 0.08. Other flat units follow the native attribute or documented rating. No shared raw flat increment is used for these differently scaled attributes.

At initial value 6.2, a relative main gives 8.964%; a substat gives 2.241-3.735% (2.988% at its middle roll). For flat substats, multiply the main column by 0.25-0.4167 (one third at the middle roll). Level 20 still multiplies the main by twenty seeded 3-7% increases: 1.806-3.870 times its initial roll, about 2.65 times on average. Substat milestones and their seeded 2-10% increases are unchanged.

Balance version 2 multiplies sealed flat rolls according to the stat-specific effective coefficients below and relative rolls by five. Existing artifacts migrate once, retaining their seed, chosen stats, flat/relative modes, original/current value, level and sealed future stats. The formula `(base + flat) * (1 + percent)` is unchanged, including a zero result when only percentages affect a zero-based rating.

Evasion is `sqrt(rating) / (19 + sqrt(rating))`, with a representational ceiling strictly below one. It gives 5% at 1, about 14.3% at 10 and 19.1% at 20. Chance-critical damage and jumping-critical damage are independent. Post-hit immunity adds seconds to the real damage cooldown, including Machinegun arrows.

Enchantment strength adds virtual levels only to enchantments already present; fractional levels contribute without rewriting equipment. Potion strength multiplies effect strength, including the exponential scaling of instant healing/harming. Damage bonuses for each element are health points added to the same incoming attack, then reduced by that component's own defenses and immunities.

Chest loot uses guaranteed whole bonus rolls plus one probabilistic fractional roll per native loot pool: 2.3 means two extra rolls and a 30% chance of a third. Reopening an already generated container never rolls its loot again. Plant growth uses existing random ticks near an eligible player within 16 blocks; it does not scan or force-load chunks.

Smelting output, experience and speed apply to the last player to open that furnace, smoker or blast furnace while that player is online. Equipped/held smelting relics add their ratings to artifact attributes. Output adds whole bonus items plus saved fractional credit after a real native cook, limited by the output slot's free room; whole overflow is discarded. Experience credit comes from actual recipe XP and is saved until a native output pickup or furnace break. Each claim creates at most one native experience orb, using the native integer XP range; fractional credit remains saved. Speed divides the native recipe duration by `1 + rating`, with a one-tick minimum. Fuel and native recipes remain in use; the elapsed furnace clock uses the same bonuses.

| Stat ID | Display name | Flat coefficient | Main flat at value 6.2 | Main relative at value 6.2 |
|---|---|---:|---:|---:|
| `max_health` | Максимальное здоровье | 1.4 | 6.275 | 8.964% |
| `armor` | Броня | 0.48 | 2.151 | 8.964% |
| `armor_toughness` | Твёрдость брони | 0.32 | 1.434 | 8.964% |
| `attack_damage` | Урон атаки | 0.48 | 2.151 | 8.964% |
| `attack_speed` | Скорость атаки | 0.064 | 0.2868 | 8.964% |
| `attack_knockback` | Отбрасывание атакой | 0.04 | 0.1793 | 8.964% |
| `movement_speed` | Скорость движения | 0.002 | 0.008964 | 8.964% |
| `block_break_speed` | Скорость добычи | 0.032 | 0.1434 | 8.964% |
| `mining_efficiency` | Эффективность добычи | 0.6 | 2.689 | 8.964% |
| `block_interaction_range` | Дальность работы с блоками | 0.09 | 0.4034 | 8.964% |
| `entity_interaction_range` | Дальность взаимодействия | 0.09 | 0.4034 | 8.964% |
| `jump_strength` | Сила прыжка | 0.01 | 0.04482 | 8.964% |
| `step_height` | Высота шага | 0.08 | 0.3586 | 8.964% |
| `safe_fall_distance` | Безопасная высота падения | 0.4 | 1.793 | 8.964% |
| `fall_damage_reduction` | Сила защиты от падения | 0.03 | 0.1345 | 8.964% |
| `burning_time_reduction` | Сокращение времени горения | 0.03 | 0.1345 | 8.964% |
| `gravity_reduction` | Ослабление гравитации | 0.00096 | 0.004303 | 8.964% |
| `knockback_resistance` | Сопротивление отбрасыванию | 0.018 | 0.08068 | 8.964% |
| `explosion_knockback_resistance` | Устойчивость к толчку взрыва | 0.018 | 0.08068 | 8.964% |
| `luck` | Удача | 0.32 | 1.434 | 8.964% |
| `oxygen_bonus` | Подводное дыхание | 0.24 | 1.076 | 8.964% |
| `movement_efficiency` | Проходимость местности | 0.018 | 0.08068 | 8.964% |
| `water_movement_efficiency` | Скорость движения в воде | 0.018 | 0.08068 | 8.964% |
| `submerged_mining_speed` | Скорость добычи под водой | 0.024 | 0.1076 | 8.964% |
| `sneaking_speed` | Скорость скрытного движения | 0.012 | 0.05378 | 8.964% |
| `sweeping_damage_ratio` | Урон разящей атаки | 0.018 | 0.08068 | 8.964% |
| `regeneration` | Здоровье в секунду | 0.024 | 0.1076 | 8.964% |
| `food_regeneration` | Сытость в секунду | 0.024 | 0.1076 | 8.964% |
| `saturation_regeneration` | Насыщение в секунду | 0.024 | 0.1076 | 8.964% |
| `hunger_reduction` | Сила уменьшения голода | 0.032 | 0.1434 | 8.964% |
| `protection` | Сила общей защиты | 0.016 | 0.07171 | 8.964% |
| `void_protection` | Сила защиты от пустоты | 0.048 | 0.2151 | 8.964% |
| `electric_protection` | Сила защиты от электричества | 0.048 | 0.2151 | 8.964% |
| `melee_protection` | Сила защиты от ближних атак | 0.032 | 0.1434 | 8.964% |
| `projectile_protection` | Сила защиты от снарядов | 0.032 | 0.1434 | 8.964% |
| `fire_protection` | Сила защиты от огня | 0.032 | 0.1434 | 8.964% |
| `explosion_protection` | Сила защиты от взрывов | 0.032 | 0.1434 | 8.964% |
| `magic_protection` | Чарозащита | 0.032 | 0.1434 | 8.964% |
| `thrown_speed` | Начальная скорость снарядов | 0.032 | 0.1434 | 8.964% |
| `bow_power` | Урон стрел | 0.032 | 0.1434 | 8.964% |
| `bow_punch` | Отбрасывание стрелами | 0.048 | 0.2151 | 8.964% |
| `flame_duration` | Секунды огня от стрел | 0.18 | 0.8068 | 8.964% |
| `barehand_damage` | Урон без оружия | 0.048 | 0.2151 | 8.964% |
| `axe_damage` | Урон топорами | 0.032 | 0.1434 | 8.964% |
| `sword_damage` | Урон мечами | 0.032 | 0.1434 | 8.964% |
| `critical_chance` | Рейтинг шанса крита | 0.01 | 0.04482 | 8.964% |
| `critical_bonus` | Урон шансового крита | 0.032 | 0.1434 | 8.964% |
| `lifesteal` | Сила вампиризма | 0.003 | 0.01345 | 8.964% |
| `vein_blocks` | Дополнительные соседние блоки | 2 | 8.964 | 8.964% |
| `fortune` | Уровень удачи при добыче | 0.1 | 0.4482 | 8.964% |
| `looting` | Уровень добычи с существ | 0.1 | 0.4482 | 8.964% |
| `unbreaking` | Сила сохранения прочности | 0.048 | 0.2151 | 8.964% |
| `mending` | Прочность за свободный опыт | 0.1 | 0.4482 | 8.964% |
| `experience_bonus` | Бонус опыта | 0.032 | 0.1434 | 8.964% |
| `thorns` | Урон шипов | 0.1 | 0.4482 | 8.964% |
| `melee_fire` | Секунды огня от ближних атак | 0.45 | 2.017 | 8.964% |
| `undead_damage` | Урон по нежити | 0.048 | 0.2151 | 8.964% |
| `arthropod_damage` | Урон по членистоногим | 0.048 | 0.2151 | 8.964% |
| `aquatic_damage` | Урон по водным существам | 0.048 | 0.2151 | 8.964% |
| `piercing` | Уровень пронзания стрел | 0.1 | 0.4482 | 8.964% |
| `infinity` | Рейтинг шанса сберечь стрелу | 0.012 | 0.05378 | 8.964% |
| `multishot` | Рейтинг шанса тройного выстрела | 0.012 | 0.05378 | 8.964% |
| `enchantment_resistance` | Сила сопротивления чарам | 0.032 | 0.1434 | 8.964% |
| `soul_speed` | Бонус скорости на песке душ | 0.032 | 0.1434 | 8.964% |
| `lunge` | Сила выпада копьём | 0.1 | 0.4482 | 8.964% |
| `post_hit_immunity` | Неуязвимость после урона, с | 0.05 | 0.2241 | 8.964% |
| `jump_critical_bonus` | Критический бонус прыжка | 0.032 | 0.1434 | 8.964% |
| `evasion` | Уклонение | 0.32 | 1.434 | 8.964% |
| `enchantment_strength` | Сила чар | 0.1 | 0.4482 | 8.964% |
| `potion_strength` | Сила зелий | 0.1 | 0.4482 | 8.964% |
| `pickup_radius` | Радиус подбора предметов | 0.6 | 2.689 | 8.964% |
| `experience_pickup_radius` | Радиус сбора опыта | 0.6 | 2.689 | 8.964% |
| `chest_loot` | Дополнительные броски добычи | 0.1 | 0.4482 | 8.964% |
| `crop_growth` | Скорость роста культур | 0.032 | 0.1434 | 8.964% |
| `animal_breeding_recovery` | Восстановление животных | 0.032 | 0.1434 | 8.964% |
| `villager_restock` | Скорость пополнения запасов | 0.032 | 0.1434 | 8.964% |
| `food_use_speed` | Скорость употребления еды | 0.032 | 0.1434 | 8.964% |
| `food_nutrition` | Питательность еды | 0.032 | 0.1434 | 8.964% |
| `food_saturation` | Насыщение от еды | 0.032 | 0.1434 | 8.964% |
| `beneficial_duration` | Длительность полезных эффектов | 0.032 | 0.1434 | 8.964% |
| `harmful_duration_reduction` | Сокращение вредных эффектов | 0.032 | 0.1434 | 8.964% |
| `stun_resistance` | Сопротивление оглушению | 0.032 | 0.1434 | 8.964% |
| `suffocation_protection` | Защита от удушья | 0.048 | 0.2151 | 8.964% |
| `drowning_protection` | Защита от утопления | 0.048 | 0.2151 | 8.964% |
| `freezing_protection` | Защита от замерзания | 0.048 | 0.2151 | 8.964% |
| `elytra_collision_protection` | Защита при столкновении в элитрах | 0.048 | 0.2151 | 8.964% |
| `shield_raise_speed` | Скорость поднятия щита | 0.032 | 0.1434 | 8.964% |
| `shield_angle` | Угол блокирования щитом | 0.032 | 0.1434 | 8.964% |
| `shield_disable_reduction` | Сокращение отключения щита | 0.032 | 0.1434 | 8.964% |
| `shield_reflect` | Шанс отражения щитом | 0.012 | 0.05378 | 8.964% |
| `shield_knockback` | Отбрасывание щитом | 0.048 | 0.2151 | 8.964% |
| `air_control` | Управление в воздухе | 0.032 | 0.1434 | 8.964% |
| `elytra_control` | Управление элитрой | 0.032 | 0.1434 | 8.964% |
| `firework_duration` | Длительность фейерверка | 0.18 | 0.8068 | 8.964% |
| `extra_jumps` | Дополнительные прыжки | 0.1 | 0.4482 | 8.964% |
| `projectile_homing` | Самонаведение снарядов | 0.032 | 0.1434 | 8.964% |
| `projectile_ricochets` | Рикошеты снарядов | 0.1 | 0.4482 | 8.964% |
| `projectile_gravity_reduction` | Снижение гравитации снарядов | 0.032 | 0.1434 | 8.964% |
| `projectile_drag_reduction` | Снижение сопротивления воздуха | 0.032 | 0.1434 | 8.964% |
| `dash_distance` | Дальность рывка | 0.032 | 0.1434 | 8.964% |
| `dash_momentum` | Сохранение импульса рывка | 0.032 | 0.1434 | 8.964% |
| `ability_recovery` | Восстановление способностей | 0.032 | 0.1434 | 8.964% |
| `ability_radius` | Радиус способностей | 0.032 | 0.1434 | 8.964% |
| `ability_charges` | Заряды способностей | 0.1 | 0.4482 | 8.964% |
| `kill_cooldown_refund` | Возврат перезарядки за убийство | 0.18 | 0.8068 | 8.964% |
| `range_damage` | Урон на расстоянии | 0.032 | 0.1434 | 8.964% |
| `backstab_damage` | Урон в спину | 0.032 | 0.1434 | 8.964% |
| `first_hit_damage` | Урон первого удара | 0.032 | 0.1434 | 8.964% |
| `low_health_damage` | Урон по ослабленным целям | 0.032 | 0.1434 | 8.964% |
| `combo_damage` | Урон серии попаданий | 0.008 | 0.03586 | 8.964% |
| `crowd_damage` | Урон по группе врагов | 0.008 | 0.03586 | 8.964% |
| `kill_absorption` | Поглощение после убийства | 0.32 | 1.434 | 8.964% |
| `ability_charge_preservation` | Сохранение заряда способности | 0.012 | 0.05378 | 8.964% |
| `melee_magic` | Урон магией в ближнем бою | 0.32 | 1.434 | 8.964% |
| `ranged_magic` | Урон магией в дальнем бою | 0.32 | 1.434 | 8.964% |
| `melee_void` | Урон пустотой в ближнем бою | 0.32 | 1.434 | 8.964% |
| `ranged_void` | Урон пустотой в дальнем бою | 0.32 | 1.434 | 8.964% |
| `melee_fire_bonus` | Урон огнём в ближнем бою | 0.32 | 1.434 | 8.964% |
| `ranged_fire_bonus` | Урон огнём в дальнем бою | 0.32 | 1.434 | 8.964% |
| `melee_fall` | Урон падением в ближнем бою | 0.32 | 1.434 | 8.964% |
| `ranged_fall` | Урон падением в дальнем бою | 0.32 | 1.434 | 8.964% |
| `melee_piercing` | Пронзающий урон в ближнем бою | 0.32 | 1.434 | 8.964% |
| `ranged_piercing` | Пронзающий урон в дальнем бою | 0.32 | 1.434 | 8.964% |
| `melee_explosion` | Урон взрывом в ближнем бою | 0.32 | 1.434 | 8.964% |
| `ranged_explosion` | Урон взрывом в дальнем бою | 0.32 | 1.434 | 8.964% |
| `smelting_output` | Дополнительный выход переплавки | 0.1 | 0.4482 | 8.964% |
| `smelting_experience` | Опыт за переплавку | 0.32 | 1.434 | 8.964% |
| `smelting_speed` | Скорость переплавки | 0.16 | 0.7171 | 8.964% |
