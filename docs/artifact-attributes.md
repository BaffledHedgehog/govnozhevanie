# Artifact attributes

78 stat choices: 27 existing native attributes and 51 new server-only attributes.

Initial main bonus = coefficient * sqrt(value) * 1.8. Initial substat multiplier is 0.45-0.75 instead of 1.8. Ratios in this table are raw ratings; chance/protection ratings have diminishing returns, so a displayed rating is not a guaranteed percentage of immunity.

Post-hit immunity is measured in seconds and extends the server damage cooldown, including the shorter Machinegun cooldown. It does not extend the red hurt animation or refresh itself on rejected damage.

| Attribute ID | Display name | Coefficient | Initial main at value 6.2 |
|---|---|---:|---:|
| `minecraft:max_health` | Максимальное здоровье | .7 | 3.137 |
| `minecraft:armor` | Броня | .12 | 0.538 |
| `minecraft:armor_toughness` | Твёрдость брони | .08 | 0.359 |
| `minecraft:attack_damage` | Урон атаки | .12 | 0.538 |
| `minecraft:attack_speed` | Скорость атаки | .004 | 1.793% rating |
| `minecraft:attack_knockback` | Отбрасывание атакой | .008 | 0.036 |
| `minecraft:movement_speed` | Скорость движения | .004 | 1.793% rating |
| `minecraft:block_break_speed` | Скорость добычи | .008 | 3.586% rating |
| `minecraft:mining_efficiency` | Эффективность добычи | .15 | 0.672 |
| `minecraft:block_interaction_range` | Дальность работы с блоками | .015 | 0.067 |
| `minecraft:entity_interaction_range` | Дальность взаимодействия | .015 | 0.067 |
| `minecraft:jump_strength` | Сила прыжка | .001 | 0.004 |
| `minecraft:step_height` | Высота шага | .008 | 0.036 |
| `minecraft:safe_fall_distance` | Безопасная высота падения | .08 | 0.359 |
| `minecraft:fall_damage_multiplier` | Сила защиты от падения | .01 | reduction rating 4.482% rating |
| `minecraft:burning_time` | Сокращение времени горения | .01 | reduction rating 4.482% rating |
| `minecraft:gravity` | Ослабление гравитации | .004 | reduction rating 1.793% rating |
| `minecraft:knockback_resistance` | Сопротивление отбрасыванию | .003 | 0.013 |
| `minecraft:explosion_knockback_resistance` | Устойчивость к толчку взрыва | .003 | 0.013 |
| `minecraft:luck` | Удача | .08 | 0.359 |
| `minecraft:oxygen_bonus` | Подводное дыхание | .08 | 0.359 |
| `minecraft:movement_efficiency` | Проходимость местности | .003 | 0.013 |
| `minecraft:water_movement_efficiency` | Скорость движения в воде | .003 | 0.013 |
| `minecraft:submerged_mining_speed` | Скорость добычи под водой | .006 | 0.027 |
| `minecraft:sneaking_speed` | Скорость скрытного движения | .003 | 0.013 |
| `minecraft:sweeping_damage_ratio` | Урон разящей атаки | .003 | 0.013 |
| `minecraft:max_absorption` | Вместимость поглощения | .25 | 1.120 |
| `govnoshevanie2:artifact_regeneration` | Здоровье в секунду | .012 | 0.054 |
| `govnoshevanie2:artifact_food_regeneration` | Сытость в секунду | .012 | 0.054 |
| `govnoshevanie2:artifact_saturation_regeneration` | Насыщение в секунду | .012 | 0.054 |
| `govnoshevanie2:artifact_hunger_reduction` | Сила уменьшения голода | .008 | reduction rating 3.586% rating |
| `govnoshevanie2:artifact_protection` | Сила общей защиты | .004 | 1.793% rating |
| `govnoshevanie2:artifact_void_protection` | Сила защиты от пустоты | .012 | 5.378% rating |
| `govnoshevanie2:artifact_electric_protection` | Сила защиты от электричества | .012 | 5.378% rating |
| `govnoshevanie2:artifact_melee_protection` | Сила защиты от ближних атак | .008 | 3.586% rating |
| `govnoshevanie2:artifact_projectile_protection` | Сила защиты от снарядов | .008 | 3.586% rating |
| `govnoshevanie2:artifact_fire_protection` | Сила защиты от огня | .008 | 3.586% rating |
| `govnoshevanie2:artifact_explosion_protection` | Сила защиты от взрывов | .008 | 3.586% rating |
| `govnoshevanie2:artifact_magic_protection` | Сила защиты от магии | .008 | 3.586% rating |
| `govnoshevanie2:artifact_thrown_speed` | Начальная скорость снарядов | .008 | 3.586% rating |
| `govnoshevanie2:artifact_bow_power` | Урон стрел | .008 | 3.586% rating |
| `govnoshevanie2:artifact_bow_punch` | Отбрасывание стрелами | .012 | 0.054 |
| `govnoshevanie2:artifact_flame_duration` | Секунды огня от стрел | .06 | 0.269 |
| `govnoshevanie2:artifact_barehand_damage` | Урон без оружия | .012 | 5.378% rating |
| `govnoshevanie2:artifact_axe_damage` | Урон топорами | .008 | 3.586% rating |
| `govnoshevanie2:artifact_sword_damage` | Урон мечами | .008 | 3.586% rating |
| `govnoshevanie2:artifact_critical_chance` | Рейтинг шанса крита | .002 | 0.896% rating |
| `govnoshevanie2:artifact_critical_bonus` | Бонус критического урона | .008 | 3.586% rating |
| `govnoshevanie2:artifact_lifesteal` | Сила вампиризма | .001 | 0.448% rating |
| `govnoshevanie2:artifact_vein_blocks` | Дополнительные соседние блоки | .5 | 2.241 |
| `govnoshevanie2:artifact_fortune` | Уровень удачи при добыче | .025 | 0.112 |
| `govnoshevanie2:artifact_looting` | Уровень добычи с существ | .025 | 0.112 |
| `govnoshevanie2:artifact_unbreaking` | Сила сохранения прочности | .012 | 5.378% rating |
| `govnoshevanie2:artifact_mending` | Прочность за свободный опыт | .025 | 0.112 |
| `govnoshevanie2:artifact_frost_walker` | Сила ледохода | .025 | 0.112 |
| `govnoshevanie2:artifact_experience_bonus` | Бонус опыта | .008 | 3.586% rating |
| `govnoshevanie2:artifact_thorns` | Урон шипов | .025 | 0.112 |
| `govnoshevanie2:artifact_melee_fire` | Секунды огня от ближних атак | .15 | 0.672 |
| `govnoshevanie2:artifact_armor_breach` | Сила пробития брони булавой | .008 | 3.586% rating |
| `govnoshevanie2:artifact_mace_density` | Урон булавой за блок падения | .025 | 0.112 |
| `govnoshevanie2:artifact_undead_damage` | Урон по нежити | .012 | 5.378% rating |
| `govnoshevanie2:artifact_arthropod_damage` | Урон по членистоногим | .012 | 5.378% rating |
| `govnoshevanie2:artifact_aquatic_damage` | Урон по водным существам | .012 | 5.378% rating |
| `govnoshevanie2:artifact_piercing` | Уровень пронзания стрел | .025 | 0.112 |
| `govnoshevanie2:artifact_quick_charge` | Скорость зарядки арбалета | .008 | 3.586% rating |
| `govnoshevanie2:artifact_fishing_luck` | Уровень рыболовной удачи | .025 | 0.112 |
| `govnoshevanie2:artifact_lure` | Сила рыболовной приманки | .08 | 0.359 |
| `govnoshevanie2:artifact_loyalty` | Уровень верности трезубца | .025 | 0.112 |
| `govnoshevanie2:artifact_riptide_strength` | Бонус силы тягунa | .008 | 3.586% rating |
| `govnoshevanie2:artifact_channeling` | Рейтинг шанса громовержца | .003 | 1.345% rating |
| `govnoshevanie2:artifact_infinity` | Рейтинг шанса сберечь стрелу | .003 | 1.345% rating |
| `govnoshevanie2:artifact_silk_touch` | Рейтинг шанса шёлкового касания | .003 | 1.345% rating |
| `govnoshevanie2:artifact_multishot` | Рейтинг шанса тройного выстрела | .003 | 1.345% rating |
| `govnoshevanie2:artifact_enchantment_resistance` | Сила сопротивления чарам | .008 | 3.586% rating |
| `govnoshevanie2:artifact_soul_speed` | Бонус скорости на песке душ | .008 | 3.586% rating |
| `govnoshevanie2:artifact_wind_burst` | Уровень порыва ветра | .025 | 0.112 |
| `govnoshevanie2:artifact_lunge` | Сила выпада копьём | .025 | 0.112 |
| `govnoshevanie2:artifact_post_hit_immunity` | Неуязвимость после урона, с | .025 | 0.112 |
