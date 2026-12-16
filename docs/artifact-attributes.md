# Artifact attributes

134 stat choices: 26 native attributes and 108 custom server-only attributes.

Each stat can roll a flat number or a relative percentage. Flat rolls and percentage rolls are stored separately and use native ADD_VALUE and ADD_MULTIPLIED_TOTAL modifiers. Relative bonuses sum before multiplying: `(base + sum(flat)) * (1 + sum(relative))`. A relative bonus to a zero-based rating needs a flat source of that rating. A fresh main stat therefore rolls flat when its natural base is zero.

Initial main = coefficient * sqrt(initial value) * 1.8; substats use 0.45-0.75 instead of 1.8. Relative rolls use coefficient 0.004. Flat coefficients account for attack-speed base 4, movement-speed base 0.1 and gravity base 0.08. Other flat units follow the native attribute or documented rating. No shared raw flat increment is used for these differently scaled attributes.

Evasion is `sqrt(rating) / (19 + sqrt(rating))`, with a representational ceiling strictly below one. It gives 5% at 1, about 14.3% at 10 and 19.1% at 20. Chance-critical damage and jumping-critical damage are independent. Post-hit immunity adds seconds to the real damage cooldown, including Machinegun arrows.

Enchantment strength adds virtual levels only to enchantments already present; fractional levels contribute without rewriting equipment. Potion strength multiplies effect strength, including the exponential scaling of instant healing/harming. Damage bonuses for each element are health points added to the same incoming attack, then reduced by that component's own defenses and immunities.

Chest loot uses guaranteed whole bonus rolls plus one probabilistic fractional roll per native loot pool: 2.3 means two extra rolls and a 30% chance of a third. Reopening an already generated container never rolls its loot again. Plant growth uses existing random ticks near an eligible player within 16 blocks; it does not scan or force-load chunks.

| Stat ID | Display name | Flat coefficient | Main flat at value 6.2 | Main relative at value 6.2 |
|---|---|---:|---:|---:|
| `max_health` | Максимальное здоровье | 0.7 | 3.137 | 1.793% |
| `armor` | Броня | 0.12 | 0.5378 | 1.793% |
| `armor_toughness` | Твёрдость брони | 0.08 | 0.3586 | 1.793% |
| `attack_damage` | Урон атаки | 0.12 | 0.5378 | 1.793% |
| `attack_speed` | Скорость атаки | 0.016 | 0.07171 | 1.793% |
| `attack_knockback` | Отбрасывание атакой | 0.008 | 0.03586 | 1.793% |
| `movement_speed` | Скорость движения | 0.0004 | 0.001793 | 1.793% |
| `block_break_speed` | Скорость добычи | 0.008 | 0.03586 | 1.793% |
| `mining_efficiency` | Эффективность добычи | 0.15 | 0.6723 | 1.793% |
| `block_interaction_range` | Дальность работы с блоками | 0.015 | 0.06723 | 1.793% |
| `entity_interaction_range` | Дальность взаимодействия | 0.015 | 0.06723 | 1.793% |
| `jump_strength` | Сила прыжка | 0.001 | 0.004482 | 1.793% |
| `step_height` | Высота шага | 0.008 | 0.03586 | 1.793% |
| `safe_fall_distance` | Безопасная высота падения | 0.08 | 0.3586 | 1.793% |
| `fall_damage_reduction` | Сила защиты от падения | 0.01 | 0.04482 | 1.793% |
| `burning_time_reduction` | Сокращение времени горения | 0.01 | 0.04482 | 1.793% |
| `gravity_reduction` | Ослабление гравитации | 0.00032 | 0.001434 | 1.793% |
| `knockback_resistance` | Сопротивление отбрасыванию | 0.003 | 0.01345 | 1.793% |
| `explosion_knockback_resistance` | Устойчивость к толчку взрыва | 0.003 | 0.01345 | 1.793% |
| `luck` | Удача | 0.08 | 0.3586 | 1.793% |
| `oxygen_bonus` | Подводное дыхание | 0.08 | 0.3586 | 1.793% |
| `movement_efficiency` | Проходимость местности | 0.003 | 0.01345 | 1.793% |
| `water_movement_efficiency` | Скорость движения в воде | 0.003 | 0.01345 | 1.793% |
| `submerged_mining_speed` | Скорость добычи под водой | 0.006 | 0.02689 | 1.793% |
| `sneaking_speed` | Скорость скрытного движения | 0.003 | 0.01345 | 1.793% |
| `sweeping_damage_ratio` | Урон разящей атаки | 0.003 | 0.01345 | 1.793% |
| `regeneration` | Здоровье в секунду | 0.012 | 0.05378 | 1.793% |
| `food_regeneration` | Сытость в секунду | 0.012 | 0.05378 | 1.793% |
| `saturation_regeneration` | Насыщение в секунду | 0.012 | 0.05378 | 1.793% |
| `hunger_reduction` | Сила уменьшения голода | 0.008 | 0.03586 | 1.793% |
| `protection` | Сила общей защиты | 0.004 | 0.01793 | 1.793% |
| `void_protection` | Сила защиты от пустоты | 0.012 | 0.05378 | 1.793% |
| `electric_protection` | Сила защиты от электричества | 0.012 | 0.05378 | 1.793% |
| `melee_protection` | Сила защиты от ближних атак | 0.008 | 0.03586 | 1.793% |
| `projectile_protection` | Сила защиты от снарядов | 0.008 | 0.03586 | 1.793% |
| `fire_protection` | Сила защиты от огня | 0.008 | 0.03586 | 1.793% |
| `explosion_protection` | Сила защиты от взрывов | 0.008 | 0.03586 | 1.793% |
| `magic_protection` | Чарозащита | 0.008 | 0.03586 | 1.793% |
| `thrown_speed` | Начальная скорость снарядов | 0.008 | 0.03586 | 1.793% |
| `bow_power` | Урон стрел | 0.008 | 0.03586 | 1.793% |
| `bow_punch` | Отбрасывание стрелами | 0.012 | 0.05378 | 1.793% |
| `flame_duration` | Секунды огня от стрел | 0.06 | 0.2689 | 1.793% |
| `barehand_damage` | Урон без оружия | 0.012 | 0.05378 | 1.793% |
| `axe_damage` | Урон топорами | 0.008 | 0.03586 | 1.793% |
| `sword_damage` | Урон мечами | 0.008 | 0.03586 | 1.793% |
| `critical_chance` | Рейтинг шанса крита | 0.002 | 0.008964 | 1.793% |
| `critical_bonus` | Урон шансового крита | 0.008 | 0.03586 | 1.793% |
| `lifesteal` | Сила вампиризма | 0.001 | 0.004482 | 1.793% |
| `vein_blocks` | Дополнительные соседние блоки | 0.5 | 2.241 | 1.793% |
| `fortune` | Уровень удачи при добыче | 0.025 | 0.112 | 1.793% |
| `looting` | Уровень добычи с существ | 0.025 | 0.112 | 1.793% |
| `unbreaking` | Сила сохранения прочности | 0.012 | 0.05378 | 1.793% |
| `mending` | Прочность за свободный опыт | 0.025 | 0.112 | 1.793% |
| `experience_bonus` | Бонус опыта | 0.008 | 0.03586 | 1.793% |
| `thorns` | Урон шипов | 0.025 | 0.112 | 1.793% |
| `melee_fire` | ???? ? ??????? ???: fire | 0.15 | 0.6723 | 1.793% |
| `armor_breach` | Сила пробития брони булавой | 0.008 | 0.03586 | 1.793% |
| `mace_density` | Урон булавой за блок падения | 0.025 | 0.112 | 1.793% |
| `undead_damage` | Урон по нежити | 0.012 | 0.05378 | 1.793% |
| `arthropod_damage` | Урон по членистоногим | 0.012 | 0.05378 | 1.793% |
| `aquatic_damage` | Урон по водным существам | 0.012 | 0.05378 | 1.793% |
| `piercing` | Уровень пронзания стрел | 0.025 | 0.112 | 1.793% |
| `quick_charge` | Скорость зарядки арбалета | 0.008 | 0.03586 | 1.793% |
| `fishing_luck` | Уровень рыболовной удачи | 0.025 | 0.112 | 1.793% |
| `lure` | Сила рыболовной приманки | 0.08 | 0.3586 | 1.793% |
| `loyalty` | Уровень верности трезубца | 0.025 | 0.112 | 1.793% |
| `riptide_strength` | Бонус силы тягунa | 0.008 | 0.03586 | 1.793% |
| `channeling` | Рейтинг шанса громовержца | 0.003 | 0.01345 | 1.793% |
| `infinity` | Рейтинг шанса сберечь стрелу | 0.003 | 0.01345 | 1.793% |
| `multishot` | Рейтинг шанса тройного выстрела | 0.003 | 0.01345 | 1.793% |
| `enchantment_resistance` | Сила сопротивления чарам | 0.008 | 0.03586 | 1.793% |
| `soul_speed` | Бонус скорости на песке душ | 0.008 | 0.03586 | 1.793% |
| `wind_burst` | Уровень порыва ветра | 0.025 | 0.112 | 1.793% |
| `lunge` | Сила выпада копьём | 0.025 | 0.112 | 1.793% |
| `post_hit_immunity` | Неуязвимость после урона, с | 0.025 | 0.112 | 1.793% |
| `jump_critical_bonus` | Критический бонус прыжка | 0.008 | 0.03586 | 1.793% |
| `evasion` | Уклонение | 0.08 | 0.3586 | 1.793% |
| `enchantment_strength` | Сила чар | 0.025 | 0.112 | 1.793% |
| `potion_strength` | Сила зелий | 0.025 | 0.112 | 1.793% |
| `pickup_radius` | Радиус подбора предметов | 0.15 | 0.6723 | 1.793% |
| `experience_pickup_radius` | Радиус сбора опыта | 0.15 | 0.6723 | 1.793% |
| `chest_loot` | Дополнительные броски добычи | 0.025 | 0.112 | 1.793% |
| `crop_growth` | Скорость роста культур | 0.008 | 0.03586 | 1.793% |
| `animal_breeding_recovery` | Восстановление животных | 0.008 | 0.03586 | 1.793% |
| `villager_restock` | Скорость пополнения запасов | 0.008 | 0.03586 | 1.793% |
| `food_use_speed` | Скорость употребления еды | 0.008 | 0.03586 | 1.793% |
| `food_nutrition` | Питательность еды | 0.008 | 0.03586 | 1.793% |
| `food_saturation` | Насыщение от еды | 0.008 | 0.03586 | 1.793% |
| `beneficial_duration` | Длительность полезных эффектов | 0.008 | 0.03586 | 1.793% |
| `harmful_duration_reduction` | Сокращение вредных эффектов | 0.008 | 0.03586 | 1.793% |
| `stun_resistance` | Сопротивление оглушению | 0.008 | 0.03586 | 1.793% |
| `suffocation_protection` | Защита от удушья | 0.012 | 0.05378 | 1.793% |
| `drowning_protection` | Защита от утопления | 0.012 | 0.05378 | 1.793% |
| `freezing_protection` | Защита от замерзания | 0.012 | 0.05378 | 1.793% |
| `elytra_collision_protection` | Защита при столкновении в элитрах | 0.012 | 0.05378 | 1.793% |
| `shield_raise_speed` | Скорость поднятия щита | 0.008 | 0.03586 | 1.793% |
| `shield_angle` | Угол блокирования щитом | 0.008 | 0.03586 | 1.793% |
| `shield_disable_reduction` | Сокращение отключения щита | 0.008 | 0.03586 | 1.793% |
| `shield_reflect` | Шанс отражения щитом | 0.003 | 0.01345 | 1.793% |
| `shield_knockback` | Отбрасывание щитом | 0.012 | 0.05378 | 1.793% |
| `air_control` | Управление в воздухе | 0.008 | 0.03586 | 1.793% |
| `elytra_control` | Управление элитрой | 0.008 | 0.03586 | 1.793% |
| `firework_duration` | Длительность фейерверка | 0.06 | 0.2689 | 1.793% |
| `extra_jumps` | Дополнительные прыжки | 0.025 | 0.112 | 1.793% |
| `projectile_homing` | Самонаведение снарядов | 0.008 | 0.03586 | 1.793% |
| `projectile_ricochets` | Рикошеты снарядов | 0.025 | 0.112 | 1.793% |
| `projectile_gravity_reduction` | Снижение гравитации снарядов | 0.008 | 0.03586 | 1.793% |
| `projectile_drag_reduction` | Снижение сопротивления воздуха | 0.008 | 0.03586 | 1.793% |
| `dash_distance` | Дальность рывка | 0.008 | 0.03586 | 1.793% |
| `dash_momentum` | Сохранение импульса рывка | 0.008 | 0.03586 | 1.793% |
| `ability_recovery` | Восстановление способностей | 0.008 | 0.03586 | 1.793% |
| `ability_radius` | Радиус способностей | 0.008 | 0.03586 | 1.793% |
| `ability_charges` | Заряды способностей | 0.025 | 0.112 | 1.793% |
| `kill_cooldown_refund` | Возврат перезарядки за убийство | 0.06 | 0.2689 | 1.793% |
| `range_damage` | Урон на расстоянии | 0.008 | 0.03586 | 1.793% |
| `backstab_damage` | Урон в спину | 0.008 | 0.03586 | 1.793% |
| `first_hit_damage` | Урон первого удара | 0.008 | 0.03586 | 1.793% |
| `low_health_damage` | Урон по ослабленным целям | 0.008 | 0.03586 | 1.793% |
| `combo_damage` | Урон серии попаданий | 0.002 | 0.008964 | 1.793% |
| `crowd_damage` | Урон по группе врагов | 0.002 | 0.008964 | 1.793% |
| `kill_absorption` | Поглощение после убийства | 0.08 | 0.3586 | 1.793% |
| `ability_charge_preservation` | Сохранение заряда способности | 0.003 | 0.01345 | 1.793% |
| `melee_magic` | Урон магией в ближнем бою | 0.08 | 0.3586 | 1.793% |
| `ranged_magic` | Урон магией в дальнем бою | 0.08 | 0.3586 | 1.793% |
| `melee_void` | Урон пустотой в ближнем бою | 0.08 | 0.3586 | 1.793% |
| `ranged_void` | Урон пустотой в дальнем бою | 0.08 | 0.3586 | 1.793% |
| `melee_fire_bonus` | Урон огнём в ближнем бою | 0.08 | 0.3586 | 1.793% |
| `ranged_fire_bonus` | Урон огнём в дальнем бою | 0.08 | 0.3586 | 1.793% |
| `melee_fall` | Урон падением в ближнем бою | 0.08 | 0.3586 | 1.793% |
| `ranged_fall` | Урон падением в дальнем бою | 0.08 | 0.3586 | 1.793% |
| `melee_piercing` | Пронзающий урон в ближнем бою | 0.08 | 0.3586 | 1.793% |
| `ranged_piercing` | Пронзающий урон в дальнем бою | 0.08 | 0.3586 | 1.793% |
| `melee_explosion` | Урон взрывом в ближнем бою | 0.08 | 0.3586 | 1.793% |
| `ranged_explosion` | Урон взрывом в дальнем бою | 0.08 | 0.3586 | 1.793% |
