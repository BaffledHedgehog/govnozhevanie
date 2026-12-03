# Разработка Govnoshevanie2

## Ронин

`/summon gv2:ronin` принудительно выбирает редкую вариацию эндермена с 80 HP;
`/summon gv2:ronin_clone` создаёт отдельную подделку для просмотра. Обычные
эндермены временно не превращаются в Ронина случайно; ручной призыв и
сохранённые варианты продолжают работать. Нейтральная навигация и
выбор цели остаются ванильными. Подвижная модель и катана — Polymer displays;
невидимый клиентский interaction сохраняет размеры настоящего серверного
эндермена, не рисуя отдельные ванильные глаза поверх анимации.

Цикл: извлечение катаны 20 тиков, стойка 60, контратака вблизи либо 50 линий
за 100 тиков; предупреждение линии 16 тиков и пролёт катаны 3 тика. Снаряд
в бою вызывает безопасную телепортацию и предупреждение на 20 тиков перед
трёхтактовым дэшем. Затем ближний бой 60 тиков, подделки до 10 убийств
игроками или 15 секунд, ещё дэш и 140 тиков ближнего боя. Точное членство подделок и число
убийств хранятся в SavedData; смерть владельца убирает загруженные подделки
во всех измерениях и запрещает возвращение выгруженных. Круговой взмах
наносит 20 урона и завершается отступлением телепортацией перед дэшем.
Дроп основного Ронина: 16–32 жемчуга с ванильным бонусом Добычи и 2000 опыта.
Подделки не роняют предметы и сохраняют обычный опыт эндермена.
Неоднозначные параметры записаны в [вопросах по Ронину](docs/ronin-questions.md).

Геометрия, положение катаны и специальные анимации берутся из авторского проекта Blockbench. Между фазами локальные положения и повороты костей плавно смешиваются за четыре тика. Погоня использует ванильное движение эндермена с прямыми руками, отведёнными назад и в стороны на 30° от плеч. В обычном ближнем бою используется ванильная анимация со взмахом руки; катана следует за правой кистью.

В [проекте Blockbench](docs/models/ronin.bbmodel) находятся десять клипов и вся модель; [инструкция](docs/models/README.md) объясняет редактирование без аддона. Сборка автоматически преобразует этот файл в модели ресурспака и общий риг с ключами анимации. Экспортёр не перезаписывает авторский файл. Старые `validation/ronin-animation.json`, `validation/ronin-katana.json` и `validation/ronin-presentation.json` описывают предыдущие варианты.

Снаряды Ронина появляются в момент взмаха, а не скрываются до него условием видимости. Шторм создаёт 50 предупреждений за пять секунд, с запуском мечей через два тика. Звуки взмахов выбираются из пяти вариантов при запуске снарядов; подготовка, казнь и начало дэша имеют отдельные звуки. В обычной драке скорость снижена на 20%; ускоренная погоня сохранена.

Перекрашивание использует обычные shapeless-рецепты: один краситель и от одного до восьми блоков одной семьи, включая разные старые цвета. Поддержаны терракота, стекло и панели, свечи, шерсть, кровати, ковры, подушки, шерстяные плиты и ступени, бетон, бетонный порошок и глазурованная терракота. В книге рецепты появляются при получении красителя или блока семьи. Шалкеры сохраняют ванильное перекрашивание по одному с переносом содержимого; массовое перекрашивание знамён не добавлено, чтобы не терять узоры.

Стальные ножницы имеют 2380 прочности и скорость добычи в 1,5 раза выше обычных. Рецепт из двух стальных слитков по диагонали открывается вместе со стальной экипировкой. Используются ванильные действия ножниц, включая раздатчики, стрижку и получение блоков ножницами.

Мод добавляет серверный контент для Fabric 26.3 с Polymer. Клиент получает обычные Minecraft-блоки, предметы и ресурс-пак; отдельный клиентский мод не нужен. Мод не использует reflection или глобальный обход блоков. Обычные кубы обходятся без block entity; у бура block entity хранит время производства. Движение руды работает через ванильные random ticks.

Готовый сервер: `start.bat`. Сборка с проверкой генерации, движения и содержимого JAR: `powershell -File .\scripts\build.ps1 -Offline`. Восстановление скачанных инструментов и зависимостей по закреплённым версиям: `python scripts/bootstrap.py`. Для первой сборки на другой машине может понадобиться запуск без `-Offline`, чтобы Gradle скачал свой плагин Loom. Подробности запуска и защиты — в [README-OPERATIONS.md](README-OPERATIONS.md).

## Добавление предмета или блока

1. Зарегистрируйте объект в [`Content.java`](src/main/java/dev/govnoshevanie2/Content.java). Для простого предмета используйте `simpleItem`; для текстурированного блока — `TexturedBlock` и его Polymer модель. Не создавайте новые registry ID во время тиков или запросов.
2. Добавьте JSON и изображения в `assets/govnoshevanie2/items`, `models`, `textures` и подписи в `lang/en_us.json` и `lang/ru_ru.json`. Проверьте, что каждый model parent, model id и texture id ссылается на существующий файл.
3. Для дропа добавьте таблицу в `data/govnoshevanie2/loot_table/blocks`; рецепты размещайте в singular-каталоге `data/govnoshevanie2/recipe/`. Ванильные рецепты переопределяйте JSON-файлами в `data/minecraft/recipe/`, без подмены результатов через Java. Для нового рудного блока обновите нужные block tags.
4. Соберите мод обычной Gradle задачей `build`, разверните jar после штатной остановки сервера и запустите его снова. Проверьте `/govnoshevanie2 verify`, затем подключитесь ванильным клиентом и проверьте ресурс-пак.

`TexturedBlock` и `TexturedBlockItem` используют общее предсказание установки: предмет передаёт клиенту все свойства выделенного состояния. Для каждого визуального варианта сначала выделяется одно стабильное состояние улья или пчелиного гнезда с `honey_level` 1–4: обновления соседей не меняют его модель, сбор мёда недоступен. Изначальные 28 вариантов занимают 28 состояний вместо 1300; для будущего переполнения компактного пула остаётся резерв целого семейства нотного блока. В мире сервера это обычные блоки без дополнительных сущностей или block entity. Ванильные ульи Polymer отображает обычными ульями. Polymer Sound Patcher заменяет предсказанный деревянный звук настоящим серверным, для руды — каменным; обычное дерево сохраняет свои звуки через серверные aliases. Движение компактных носителей поршнями восстанавливается существующей синхронизацией ванильного `moving_piston`, включая липкое притягивание. Обновления соседей для механизмов не отключаются. ПКМ сохраняет порядок действий основной и второй руки; пустое действие не воспроизводится повторно. Частицы разрушения используют собственную текстуру руды.

## Беспроводной редстоун

`redstone_receiver` связывает один обычный компас по ПКМ. Вставьте этот компас в `redstone_transmitter`: входной редстоун-сигнал передатчика выдаётся приёмником без потери уровня, включая компаратор. Повторный ПКМ по передатчику извлекает компас; разрушение тоже возвращает его вместе с сохранёнными компонентами. Несколько передатчиков на одном приёмнике дают максимальный входной сигнал, как несколько обычных редстоун-источников.

Связи и единственный слот компаса сохраняются в `wireless_redstone.dat`. Чанки сами не загружаются: выгруженный передатчик временно даёт ноль, при загрузке вход пересчитывается. Ограничения расстояния нет, позиция компаса включает измерение. Нет block entity, дисплеев, случайных тиков или постоянного обхода терминалов; на изменения входа используется отложенный тик, а при загрузке чанка — индекс позиций. Терминалы неподвижны для поршней, чтобы сохранять слот и привязку к позиции. В рецептах по шесть редстоун-пыли, магнетит в центре и два компаратора для приёмника либо два повторителя для передатчика. Оба рецепта открываются при получении редстоун-пыли, без торговли инженера, и находятся в категории редстоуна.

## Правила генерации руды

`OreGeneration.java` добавляет feature к биомам из тега `data/govnoshevanie2/tags/worldgen/biome/has_serenotenous_ore.json`. Генерация запускается на `TOP_LAYER_MODIFICATION`, чтобы использовать готовую высотную карту поверхности.

`OrePlacementPlan.java` задаёт воспроизводимый план по seed и координатам чанка. Кандидатные чанки разнесены на 3 чанка по каждой оси (48 блоков); в каждом таком 3×3 секторе выбирается центральный чанк, а шанс появления одного месторождения равен 50%. Размер месторождения — от 15 до 30 блоков. `SurfaceOreFeature.java` сначала строит связную жилу целиком и размещает её только если удалось получить весь запрошенный размер. Рост остаётся внутри чанка и разрешён только в блоках подходящей породы и внутри допустимого диапазона глубины до 10 блоков от `OCEAN_FLOOR`, включая морское дно.

Для нового правила распределения сохраняйте детерминированность между повторными вызовами генерации одного чанка. Не изменяйте соседние чанки, не используйте общие изменяемые генераторные кэши и не ставьте жилу частично при неудаче. Список допустимых биомов задаётся registry tag, а не строковыми проверками названий.

`SurfaceProfile` один раз вычисляет 256 высот для выбранного чанка. Поверхностью считается грунт: древесные кроны, стволы, снежное покрытие, вода и лёд пропускаются. Поэтому тайга может содержать руду под деревьями, а замёрзший океан — под морским дном. Генерация и диагностическое сканирование переиспользуют этот хелпер. Для правильной добычи используются ванильные теги в пространстве имён `data/minecraft/tags/block`, каменная кирка или лучше.

## Движение руды

Общий тег `data/govnoshevanie2/tags/block/serenotenous_ore_hosts.json` используется и при генерации, и при движении. По умолчанию он содержит камень, глубинный сланец, гранит, диорит, андезит и туф. При каждом полученном random tick руда с вероятностью 1/64 пробует поменяться местами с одним из шести соседей из этого тега. Состояние соседнего блока сохраняется. Блоки с block entity и воздух исключены даже при добавлении в тег.

Приоритет имеют соседи с гранью к `#minecraft:air`. Уже открытая руда остаётся на месте, если все доступные перемещения её закроют. Подземная руда может двигаться без контакта с воздухом. Непрогруженные чанки не подгружаются. Движение подчиняется обычным правилам random ticks (чанки, которые сервер реально тикает, и gamerule `minecraft:random_tick_speed`); при значении 0 движения нет. Вероятность 1/64 применяется к random tick, а не к каждому серверному тику. При стандартном значении 3 движение отдельного блока очень редкое; для наблюдения можно временно повысить gamerule в тестовом мире, затем вернуть исходное значение.

После движения руда может выйти за первоначальные ограничения биома, глубины, размера и связности жилы. `/govnoshevanie2 scan` поэтому показывает статистику, а не считает эти изменения ошибками генерации.

## Происхождение руд и живой бур

Ванильные руды всех обычных, глубинных и незерских вариантов, древние обломки, серенотенистая руда и блоки из `#c:ores` используют общую метку происхождения в чанке. Природными считаются руды только из чанков, впервые сгенерированных с этой версией мода. Старые чанки не получают доверие задним числом. Установка, `/setblock` и замена породы на руду во время работы сервера помечают новый блок как поставленный. Смена состояния того же блока (например, свечение красной руды), собственное перемещение руды и перенос поршнем сохраняют происхождение. Перенос одной природной руды в старый чанк не делает остальные его руды природными.

Сердце механизмов (`mechanism_heart`) сохраняет медную внешность и старый рецепт: восемь резных медных блоков вокруг компаратора. Буровое механическое ядро (`miner_core`) крафтится по схеме `323/212/323`: 1 — сердце, 2 — железная кирка, 3 — медный слиток. Заменяемая текстура: `assets/govnoshevanie2/textures/block/miner_core.png`.

Сердце объединяет соприкасающуюся гранями медь из `govnoshevanie2:copper_conductors` в электрическую сеть. Топология и порты сохраняются отдельно от загрузки чанков; изменение блоков запускает ограниченный по работе обход, обычные тики не обходят провода. Сеть использует собственные сохраняемые билеты прогрузки, без ограничения количества чанков по запросу пользователя; ручные forceload не меняются. Подключённый активный громоотвод даёт 1000 поинтов, присоединение магнетита поршнем — 25 на 5 тиков. Отсоединение энергии не даёт. Источники каждый тик дают новый бюджет, накопления нет. Ядра по очереди тратят 50 за рабочий тик подходящего алмазного инструмента. Частичный урон блока хранится в его загруженном чанке; замена блока сбрасывает урон. Ядро копает послойно в 7×7 вниз до границы мира. Добыча идёт в ближайший доступный контейнер сети либо под ядро; опыт — под ядро. Остаток бюджета включает соседние редстоун-механизмы, а при значении выше 10 наносит контактный урон молнией раз в 10 тиков: `0.1 + (напряжение - 10) * 0.012`.

В варочной стойке слизь превращает суспензию в `obscene_ball` — непристойный шар (до трёх входных предметов за варку). ПКМ бросает подбираемый предмет со скоростью снежка, Q использует обычное выбрасывание. Контакт с блоками вызывает настоящий взрыв силы 2 и случайный отскок с сохранением инерции. Сам шар невосприимчив к взрывам. Шаблон текстуры: `assets/govnoshevanie2/textures/item/obscene_ball.png`.

Живой бур (`living_drill`) крафтится по схеме `515/525/434`: 1 — серенотенистый орб, 2 — буровое ядро, 3 — фантомный жемчуг, 4 — железный слиток, 5 — булыжник. Его можно поставить где угодно; для работы блок снизу должен принадлежать природному патчу минимум в восемь блоков. Связность учитывает все 26 соседей, включая касание одним углом; разные виды природной руды объединяются, поставленные блоки не служат мостами.

Скорость патча пропорциональна числу природных руд и обратно пропорциональна их средней твёрдости. Каменный уголь с твёрдостью 3 — базовый уровень: 8 таких блоков дают один цикл за 600 мировых тиков, 16 — за 300; 8 блоков глубинного угля с твёрдостью 4,5 дают цикл за 900 тиков. Для смешанного патча берётся средняя твёрдость всех руд. Накопленная работа сохраняется при изменении размера и твёрдости патча; уже прошедшее время не переоценивается. Каждый цикл выбирает один работающий бур и случайную руду, разыгрывает её добычу незачарованной незеритовой киркой и выдаёт ванильный опыт этой руды без её разрушения. Несколько буров делят общую выработку; работа и номер розыгрыша сохраняются в чанке опорной руды и следуют за её движением. Выход модели и выброс предметов повёрнуты к игроку при установке. Накопленная за выгрузку добыча обрабатывается порциями; одинаковые предметы складываются в стаки перед выбросом. Обход патча и таблицы добычи имеют общий бюджет работы на серверный тик. Чанки не подгружаются ради поиска: на непрогруженной границе бур ждёт, сохраняя долг. Обход ограничен 65536 блоками для защиты от патологически больших связных залежей.

Заменяемые временные звуки находятся в `assets/govnoshevanie2/sounds/`: `scope_open.ogg`, `drill_place_fine.ogg`, `drill_place_not_fine.ogg`, `drill_loot.ogg`. Это соответственно открытие телескопа, установка рабочего бура, установка без подходящего патча и выдача добычи. Ванильное предсказание звука открытия телескопа подавляется через Polymer Sound Patcher; обычный телескоп сохраняет серверный ванильный звук.

Жизнескоп меняет именно FoV ванильной камеры: пакет способностей временно задаёт клиентский знаменатель расчёта FoV так, чтобы множитель был 0,2, включая полёт. Серверные способности, атрибут скорости движения и скорость полёта не меняются; закрытие линзы восстанавливает обычный пакет способностей. Это изменение проходит через клиентскую настройку «Эффекты FoV»; при её значении 100% получается точный множитель 0,2. Постшейдер только накладывает ванильную PNG рамки с целочисленными границами и точечной выборкой пикселей, без масштабирования или смещения сцены. Текстура извлекается при сборке в `textures/effect`. Предмет-носитель с ванильной анимацией исключает жёсткий зум обычного spyglass. Частные рудные объёмы имеют отдельную метку в outline-буфере; обычные пиксели листвы и других полупрозрачных текстур не включают спираль. Индекс чанков строится с ближайших к смотрящему, с прежним бюджетом работы за тик. Звук открытия отправляется самому смотрящему при начале использования, в том числе в воздухе.

Суспензия задаёт добыче и новым сферам опыта также скорость: X/Z от −1,5 до +1,5 с горизонтальным радиусом до 2, Y от 0 до 4. В точке применения появляется `explosion_emitter`. Заменяемый звук срабатывания: `assets/govnoshevanie2/sounds/drilling_suspension_use.ogg`.

Крафтер игнорирует питание от медных блоков и механических проводников, включая вощёные и окисленные варианты и ванильную передачу сильного сигнала через цельный блок. Фильтр действует только при проверке входа крафтера, в том числе во время его установки. Остальные редстоун-компоненты работают как прежде. Конвейерная автоматика крафтера сохраняет по одному предмету образца; обычные редстоун-источники продолжают запускать ванильный крафт.

## Мировые часы производства

`ProcessingClock` — общий расчёт прошедшего времени по `ServerLevel.getGameTime()`. Все три вида печей, варочные стойки и костры сохраняют последнюю обработанную отметку времени и при следующем обращении досчитывают работу по границам операций, без цикла на каждый пропущенный тик. Учитываются топливо, вместимость выхода, ингредиенты, остатки топлива и опыт за плавку. Перед изменением инвентаря или состояния блока сначала обрабатывается прежнее содержимое: новые ресурсы не получают производство задним числом.

Бур использует тот же счётчик времени, сохранённый курсор и отложенные тики Minecraft; постоянного обхода всех блоков нет. Новые производственные механизмы должны пользоваться этими часами и ограничивать объём работы одного пробуждения. `/time set` не влияет на накопленную работу, поскольку меняет время суток, а не `gameTime`; пока весь сервер остановлен, игровые часы стоят. Редстоун, спавнеры и случайные тики в этот пересчёт не включены.

## Фантомный жемчуг

Успешный бросок обычного жемчуга и Q в одном серверном тике расходуют один обычный жемчуг, создают обычный летящий жемчуг и выбрасывают один `phantom_ender_pearl`. Поддерживаются оба порядка пакетов; Q без броска остаётся обычным выбрасыванием. Ctrl+Q дополнительно выбрасывает оставшуюся обычную стопку. Повторные Q не создают дополнительные фантомы от одного броска.

Для последней жемчужины удерживайте ПКМ и нажмите Q. Ванильный клиент сначала предсказывает выбрасывание и не отправляет ПКМ по воздуху из пустой руки, поэтому сервер подтверждает реальную жемчужину в слоте и оставляет короткое окно для повторной попытки удерживаемого ПКМ: от 6 до 20 тиков с учётом пинга. Обычный Q без броска после этого окна выбрасывает один исходный предмет. Смена слота, неуспешное использование и выход не создают фантомов.

Фантомный жемчуг — пассивный материал с клиентской основой аметистового осколка, поэтому ПКМ его не бросает. Его PNG готовится из ванильного жемчуга при сборке: RGB сохраняется, альфа всех непустых пикселей становится ровно 20/255. Частное покрытие в item-шейдере позволяет показать такой материал и на отсечённых по альфе конвейерах. Обычный жемчуг получает переводимую подсказку про одновременные выбрасывание и бросок.

## Фазелеоновый зомби

Имеет 40 HP и даёт 100 очков опыта при обычном зачёте убийства игроку. Первый переход на новое здоровье сохраняет долю текущего здоровья; дальнейшие загрузки не лечат моба. При смерти с включённым `minecraft:mob_drops` дополнительно к обычной добыче выпадает одна **Преобразующая линза** (`govnoshevanie2:transforming_lens`). Бесформенный рецепт: линза + обычная подзорная труба → **Реагирующий телескоп** (`govnoshevanie2:reacting_spyglass`).

При использовании реагирующего телескопа отслеживаемые клиентом мобы в направлении взгляда, включая невидимых, получают яркий сиреневый оверлей с вращающейся спиралью. Радиус поиска мобов берётся из текущей области отслеживания чанков игрока. Серенотенистая руда выделяется и сквозь стены, до края уже отправленных игроку чанков, без отдельного ограничения расстояния. Приватные виртуальные `item_display` Polymer рисуют только маску оверлея; сплошные ряды руды объединяются в точные прямоугольные объёмы. Настоящие блоки и их клиентские состояния не заменяются. Прекращение использования уничтожает маркеры и восстанавливает metadata мобов. Сервер обрабатывает только активные телескопы: мобов раз в четыре тика, до 128 на игрока; поиск руды распределён по тикам с лимитами на обход чанков, заполнение индекса и создание маркеров. Индекс создаётся лениво в загруженном чанке и обновляется при изменениях. Чанки не подгружаются, а исключённые из области отслеживания маркеры удаляются. Первичное обнаружение при большой дальности может занять несколько тиков. Кэш LOD из Voxy за пределами отправленных сервером чанков сюда не относится.

Прямой призыв: `/summon gv2:phaseleon_zombie` или `/summon gv2:phaseleon_zombie ~ ~ ~`. Поддерживаются обычные координаты и NBT после них. Команда гарантирует фазелеоновый вариант, сохраняя ванильные права и проверки призыва. Все будущие мобы регистрируются в этой же ветке `/summon gv2:<name>` через общий хелпер `Content.summonMob`.

Каждый обычный `minecraft:zombie` из любого источника один раз получает 1% шанс стать фазелеоновым. Результат сохраняется Fabric attachment, включая отрицательный результат; перезагрузка чанка не повторяет выбор. Исходный зомби сохраняет UUID, ИИ и ванильную добычу. Фазелеоновый вариант не превращается в утопленника.

Polymer показывает его ванильному клиенту как призрачную фигуру со скином зомби. Шейдер плавно растворяет изображение на расстоянии 5–7 блоков и добавляет фиолетовый блум с пиком около 6 блоков. Отдельная отрисовка брони и предметов отключена, чтобы снаряжение не выдавало невидимую фигуру; реальные предметы, их свойства и дроп сохраняются. Звуки проявления и исчезновения используют отдельные состояния для каждого наблюдателя и не повторяются от колебаний на границе.

При получении урона есть 50% шанс телепорта на безопасный пол в пределах 15 блоков и не ближе 7 блоков от ударившего игрока. При успешной рукопашной атаке игрока есть 50% шанс переместить его в пределах 25 блоков, минимум на 5 блоков. Поиск ограничен вертикалью ±3, сохраняет положение внутри/снаружи пещеры по доступу к небу, исключает жидкости, опасные опоры, незагруженные чанки и высоту над логическим потолком измерения. Если безопасного места нет, перемещение пропускается.

Исходная текстура зомби использует старую развёртку с общими конечностями. При `processResources` хелпер `PrepareSkin` переносит зеркальные грани левых конечностей в развёртку манекена 64×64, сохраняя маркер шейдера. `skinRulesTest` проверяет в готовом JAR непрозрачность всех базовых граней головы, туловища, обеих рук и ног. Преобразование выполняется только при сборке.

Телепортация моба оставляет шесть частей виртуальной модели Polymer в прежних мировых координатах; они плавно исчезают за 2,1 секунды. До телепорта захватываются повороты головы, корпуса и конечностей с учётом ходьбы, взмаха, приседания и посадки. Поза не пересчитывается при затухании. Текстура образа генерируется из уже исправленного скина манекена, включая обе левые конечности; её RGB сохраняется, непустые пиксели имеют альфу 253. Геометрия и преобразования учитывают поворот item_display и отсечение обратных граней. Сервер воспроизводит ванильные формулы позы; точный субтик отрисовки конкретного клиента серверу неизвестен.

Телепортация игрока включает фиксацию исходного кадра: пиксель освобождается только при изменении живого изображения и успешном случайном выборе, затем остаётся живым. Общая непрозрачность эффекта плавно падает до нуля за четыре секунды. Перед перемещением игрока даются четыре серверных тика для захвата кадра, после завершения затухания цепочка удаляется с запасом по времени. Только выбранный телепортирующий удар подавляет ванильный звук боли и останавливает звуки; обычный удар сохраняет ванильный звук. Временные эффекты ограничены по количеству и длительности, очищаются при выходе, возрождении и остановке сервера; глобального обхода сущностей нет.

Аудиослоты находятся в `src/main/resources/assets/govnoshevanie2/sounds/phaseleon_zombie/`: `appear.ogg`, `disappear.ogg`, `teleport_mob.ogg` и `teleport_player.ogg`. Сейчас это короткие тихие валидные заглушки; их можно заменить файлами Ogg Vorbis с теми же именами. Для телепортации моба и игрока используется по одному отдельному звуку; звук игрока отправляется ему после остановки звуков удара. Ambient, боль, смерть и шаги заведены отдельными событиями `entity.phaseleon_zombie.*` в `sounds.json` и пока ссылаются на ванильные варианты без дополнительного параллельного воспроизведения.

## Резонансный крипер и буровая суспензия

`/summon gv2:resonant_creeper [x y z] [NBT]` гарантированно создаёт новую вариацию. Обычный крипер при первом появлении получает один сохранённый бросок 1/100; отрицательный результат тоже сохраняется. Резонансный крипер имеет 75 HP, скорость ×3, не зажигается и не взрывается сам. Он сохраняет обычный выбор цели, отступает при сближении и подходит только до дистанции для дальней атаки. Все визуальные части используют один редактируемый ванильный скин `assets/govnoshevanie2/textures/item/resonant_creeper.png` формата 64×32, отображаемый через Polymer.

При агрессии на видимого игрока каждые 100 тиков выбираются случайное горизонтальное направление и снимок позиции цели. С интервалом 10 тиков (0,5 секунды) появляются пять сфер: в 10 и 5 блоках с одной стороны, над позицией игрока, затем в 5 и 10 блоках с другой стороны. Следующий ряд начинается через 100 тиков от начала предыдущего. Сфера из медитации gaycaster растёт до радиуса 2 за 30 тиков, остаётся полной ещё 10 тиков и взрывается. Поверхность ищется вниз от высоты цели +6 максимум на 6 блоков; центр поднимается на блок над найденной поверхностью, иначе используется высота цели +1. Поиск не загружает чанки. Потеря цели, прямой видимости или выгрузка отменяют незавершённую атаку и очищают виртуальные сферы.

Модель обновляется через `holder.tick()` вместе с позицией настоящего моба и анимацией ног. Крипер начинает подходить с дистанции больше 14 блоков, пока цель ещё находится в пределах ванильной агрессии; при сближении отступает, удерживая около 12–14 блоков.

Взрыв не меняет блоки: он наносит обычный взрывной урон от 16 в центре до 2 на краю, включая сущностей за стенами и самого крипера, и добавляет радиальное отбрасывание с вертикальной прибавкой 1. Обычные иммунитеты, броня и защита от взрывов работают. Крипер даёт 250 очков опыта и таблицу `entities/resonant_creeper`: 16–64 пороха, 8–25 сахара, 1–2 буровой суспензии и одно обычное зелье скорости II. Первые три количества используют ванильное увеличение от «Добычи» (до одного дополнительного предмета за уровень).

Буровая суспензия (`drilling_suspension`) при ПКМ добывает руды и полные блоки ресурсов в столбце 5×5 от нижней границы мира до высоты выбранного блока включительно. Учитываются все варианты руд, общие теги руд/ресурсных блоков и полные медные блоки с их вариантами окисления и вощения. Проверки разрушения и добыча идут через штатный серверный путь с незачарованной незеритовой киркой. Только созданные этим применением предметы и опыт перенаправляются к точке ПКМ: X/Z от −1,5 до +1,5 с радиусом не больше 2, Y от 0 до +4. Суспензия расходует один предмет вне творческого режима; творческий режим тоже выдаёт добычу. Шаблон текстуры: `assets/govnoshevanie2/textures/item/drilling_suspension.png`.

## Служебные проверки

Жизнескоп, орб и живой бур открываются при получении линзы, осколка и орба соответственно. Сердце механизмов, буровое ядро и картографический сканер открываются книгами кузнеца. Дополнительные рецепты из `recipe/vanilla` открываются при нахождении любого своего ингредиента; правила находятся в соседних JSON-достижениях `advancement/recipes/vanilla`. Для уже игравших персонажей предусмотрен переход с прежней автоматической выдачи. Описания предметов используют общий `Content.description` с явным `italic=false`. Модели блоков наследуют ванильные преобразования GUI и руки через `minecraft:block/block`.

Внутренние `verify` и `scan` доступны только локальной серверной консоли. Их сообщения находятся в `diagnostics/messages.json` внутри мода и не входят в клиентские языковые файлы.

Для Sodium 0.9.2 и 0.9.4-beta.2 (Minecraft 26.3) ресурс-пак содержит terrain-адаптер в `assets/sodium/shaders/blocks`. Он сохраняет родные форматы вершин, освещение, туман, RGSS и OIT; различие CPU/GPU-смещения камеры выбирается по определению родного пайплайна. Подсветка руды использует частные item_display, а не маркеры в terrain-текстурах. Метаданные `sodium.ignored_shaders` относятся только к ванильному `terrain.fsh`. Проверяется соответствие всех объявленных входов фрагмента выходам вершины: RenderPearl требует его даже для переменных, которые обычный GL-линкер удаляет как неиспользуемые.

Для установленного Nvidium 0.4.4-beta7 добавлен fragment adapter: native scene/vertex includes остаются в клиентском моде. Поддерживаются оба формата вершин, barycentric/interpolant, fog, RGSS и OIT; типизированная обёртка устраняет неоднозначность `clamp` в native OIT при NV_gpu_shader5. Шейдер не распознаёт подсветку по альфе обычных terrain-текстур. Nvidium этой версии требует ровно Sodium 0.9.2; бета Sodium проверяется отдельно, без него. Дальние LOD из Voxy не превращаются в отслеживаемые сервером сущности.

Внутренний `scripts/check-shaders.py` принимает повторяемый `--sodium-jar` для матрицы реальных JAR. Помимо компиляции вариантов тумана, отсечения альфы и OIT, GPU-readback проверяет частные маски, передачу FoV и наложение настоящей PNG линзы. Адаптированные части Sodium сопровождаются его лицензией в `assets/sodium/LICENSE.md`. Кадры настоящего клиента и измерения масштаба находятся в `validation/scope-client-regression.json` и `validation/scope-client-sodium-*.png`.

`scripts/check-server.py` — внутренняя проверка разработки. Она читает Minecraft status и HTTP endpoint Polymer AutoHost, сверяет версию `26.3`, протокол, отданный ZIP и `server/polymer/resource_pack.zip`, ресурсы, JSON, ссылки моделей и кадры анимаций. Отчёт сохраняется в `.tools/network-check.json`. Технические проверки выполняет агент, пользователю передаётся готовый результат.

Команда `/govnoshevanie2 scan` рассматривает только уже загруженные чанки в радиусе четырёх чанков вокруг источника команды. Команда `/govnoshevanie2 verify` проверяет registry, рецепты, дроп, random-tick флаг, общий тег пород и Polymer-состояние. Отсутствие руды в сканируемых чанках не означает ошибку: генерация имеет разреженный шанс и работает только на новых чанках. Полная сборка дополнительно проверяет 197589 планов генерации, все 8192 варианта выбора соседей, ссылки ресурсов, кадры анимаций и ключи переводов без запуска сервера.

Результаты первоначального серверного прогона — в `validation/results.json` и `validation/server-checks.log`. Жизнескоп дополнительно проверен настоящим игровым клиентом: вход, загрузка ресурспака, рамка линзы, FoV, рудная подсветка перед стеной и сквозь неё, отключение при отпускании ПКМ. Эти результаты не проверяют физику элитр, маунтов и трезубца. Региональные игровые тики уровня Folia и полное повторение функциональности CoreProtect в этой сборке не реализованы.

## Player corpses and Nether roof

Players above the Nether roof are returned below it to a safe floor, preferring the same column. If necessary, a nearby search continues across ticks, with temporary chunk tickets released after the rescue. A landing requires two literal air blocks above a sturdy, dry, non-hazardous floor.

With `keepInventory` disabled, native player death drops (inventory, equipment, cursor, crafting contents and vanilla death XP) go into an invulnerable native mannequin corpse. Right-clicking releases that loot once with vanilla item scatter. `keepInventory` retains normal vanilla behavior. Corpses use the player's profile and a lying pose, fall normally, and reject damage, `/kill` and vanilla void destruction.

The player's last safe grounded position is a persistent attachment copied through respawn. Each corpse also retains that fallback independently of the owner. Void deaths and corpses falling below the world return to the saved safe floor, even across dimensions; an invalidated floor uses a nearby safe surface or the world spawn. The database is `<world>/govnoshevanie2/corpses/`: one compressed NBT record per uncollected corpse, written via atomic replacement. Inventories are not stored on mannequins. Claiming removes the record before releasing loot, so repeated interactions and stale entity saves cannot pay twice. A metadata index recreates missing mannequin handles when their chunks load, without permanently loading corpse chunks.

Operators can use `/corpse list [player]`, `/corpse locate <UUID>` and `/corpse bring <UUID>`. Owner names work while offline; `bring` can recover a corpse from an unloaded chunk. `/summon gv2:player_corpse` creates an empty protected mannequin through the shared summon helper.

## Story journals and mechanism instructions

Smiths also keep one persistent random knowledge-book offer for the mechanism heart or miner core, costing 2–16 copper ingots. These two recipes require the matching book before crafting. The reactive spyglass unlocks after obtaining a transforming lens; the orb recipe after a serenotenous shard; the living drill after an orb. These three discoveries use native `inventory_changed` advancements. Existing players lose unqualified former automatic grants once; already completed discoveries and qualifying carried items remain valid. Recipe migration markers survive death, so later logins retain knowledge-book recipes. All custom villager trades work for every villager biome type, including with the trade-rebalance experiment enabled.

The server example enables minecart improvements and villager trade rebalance. Seed `7174113392652596466` has ordinary plains at `(0,65,0)`, verified in the actual 26.3 server; the remote world's spawn is set there. Russian MOTD characters are written as Java-properties Unicode escapes.

All 16 native village chest loot tables add the alchemist journal and engineer's notes after vanilla loot. Each journal has independent chances/history: 100% before first acquisition, 0% while carried (including the menu cursor), otherwise 10%. Both histories persist through death. Opening and player breaking use the same bonus path; null/hopper access preserves a pending decision for the first player, including across container saves. Full containers emit the bonus without replacing existing stacks. Cursor pickup records acquisition immediately. The engineer's notes use translated black/red/white text and a gray second-page note. Librarian and cartographer offers guide players from the lens to the ore-biome explorer map and the second research journal. The cartographer returns journal I after purchase.

The TAB display reuses the Skywars heart font/layout and adds a numeric ping column plus a translated TPS header. Names have no rank prefix or suffix. The server samples TPS in a fixed 20-tick ring and checks changed player displays once a second; newly loaded connections receive the current header independently of previous viewers. Offline player and server caches are cleared. Native heart/ascii textures are reused without duplicate image assets.

Armorers, toolsmiths and weaponsmiths keep one random instruction offer for one copper ingot. Instruction screenshots are loaded from src/main/resources/data/govnoshevanie2/map_images/magnetic_generator.png and storm_safety.png; images are resized to 128x128 and converted to the native map palette. /reload refreshes existing copies; their native map data is locked.

The mechanism heart, miner core and living drill all conduct copper power. The drill does not require energy. Pistons can move lodestone and up to 256 blocks, and refuse moves into unloaded destination chunks.

The miner skips water, lava and bubble columns, and advances after a refused native break. Two water/lava cells immediately above its target reduce mining speed to one fifth. Its full-bright cyan laser with colored bloom connects block centers, has no shadow, and interpolates target changes over five ticks. Instruction maps describe generator output in aqua, non-italic lore: magnetite supplies 25 energy for five ticks per connection, and lightning supplies 1000 for each eight-tick rod pulse. Disconnecting lodestone supplies no energy; native piston completion supplies a single pulse per connected circuit, including when moving along several copper contacts.

Productive miner-core work plays `sounds/drill_ambient.ogg` at pitch 1 every 30 ticks. The mono sample lasts 1.65 seconds and has complementary 150 ms start/end fades, so successive 1.5-second repeats overlap smoothly. Idle cores do not schedule more samples; the last sample finishes naturally. Each warning sphere plays `sounds/creaper_charge_sphere.ogg` once at its center when created.

Copper doors and trapdoors remain conductors but ignore circuit voltage, including power forwarded through their support blocks. Ordinary redstone still operates them. Receiver state changes retain the circuit's power calculation, so five-tick pulses hold steady and redstone torches and lamps follow native delays.

Custom mechanical blocks conduct network energy without powering neighboring redstone. Comparators read their local voltage as `min(15, floor(voltage * 15 / 1000))`; cached comparator endpoints update when this value changes, including changes between two positive voltages. Vanilla copper conductors retain their full redstone output.

Vanilla pearl lore uses a plain Polymer overlay, preserving the native registry entry. A server-only overlay would remove ender pearl from the client ID table and shift later item IDs (including written books and lodestone).

## Copper shapes, stacks and drill timing

Non-oxidized, exposed and weathered copper shapes conduct, including waxed variants. Fully oxidized copper breaks the circuit. Copper torches, lanterns and chests do not conduct; containers still work as network I/O. Slabs, stairs, doors and trapdoors connect only where their faces overlap with positive area. Bars use their connected sides and vertical ends, and chains use their axis ends. Wax prevents electric contact damage. Hearts, miner cores and living drills also conduct.

Each grate passes at most one point per tick, shared across all consumers and branches. Parallel grates add capacity, and an unrestricted copper path bypasses their limit. Unlimited copper regions are compressed when topology changes; ordinary ticks do not simulate current through every wire. Geometry and network membership persist through unloading and restart.

Requested stack families use native `MAX_STACK_SIZE=64` defaults, synchronized through Polymer, including creative inventory slots. Wolf armor keeps stack size 1 and durability because the native client rejects damageable items stacked above 1. The 97 native crafting stair recipes that produced 4 now produce 8 through explicit JSON overrides in `data/minecraft/recipe/`. Stonecutting and slab recipes retain their vanilla outputs; count-1 waxing recipes stay unchanged. Recipe-book displays use the native recipe data. Brewing also uses a native datapack recipe (`govnoshevanie2:obscene_ball`).

Living drills show native destruction stages on every ore in their patch as a timer until the next loot cycle. One drill sends the shared patch animation; stages reset after production and clear when the fixture is removed or unloaded. Visual packets have a separate bounded budget so they cannot consume production work allowance.

`storm_safety.png` is a 128x128 native-palette map image with adaptive error-diffusion dithering. `scripts/convert-map-image.py` prepares replacement screenshots with the same palette.

The full offline build and dedicated-server probes passed. Native checks cover stack defaults, stair outputs, copper geometry, grate flow, saved state and 256-block piston push/pull limits, including lodestone retraction and unloaded destinations. A real 26.3 client checked 64-item stacks, durable wolf armor, the instruction map, eight simultaneous ore cracks, their clearing and their restart from stage 0. Reports and captured frames are in `validation/mechanics-*`, `validation/copper-shapes.json` and `validation/piston-rules.json`.

## Mining, moving lodestone and native limits

Miner cores use the appropriate unenchanted diamond tool, advancing block damage once per paid work tick. Stone takes six ticks with a diamond pickaxe. Block progress is shared between cores in a transient chunk attachment and cleared on replacement. Native destruction stages show current damage. A core joined to a heart circuit loads every chunk intersecting its 7x7 work area; an unconnected core does not.

Active living drills own persistent tickets covering their complete natural ore patch and its observed border. Missing frontier chunks get temporary discovery leases. Valid patches survive restarts and share ticket anchors between drills; removing the final owner releases them. Ticket changes are processed four at a time per level tick, with no total ownership cap.

Lodestone remains a native server lodestone. Immediately before a piston event, clients receive a movable Polymer state with the vanilla lodestone model. The native client creates and interpolates its own moving block entity for extension and sticky retraction. The packet-only visual block is never placed into the server world and has no item or entity.

The server movement-speed attribute cap and native player, flying-player and vehicle moved-too-quickly thresholds are removed. Collision checks, finite-coordinate validation and Grim remain separate. Direct melee knockback uses the unmodified vanilla implementation, including its horizontal direction, grounded lift and knockback resistance. This patch does not assert movement compatibility for mounts, elytra or riptide.

Stored enchantments can exceed 255 on the server and in saved items. Vanilla clients reject larger component levels, so their wire view is clamped to 255; Polymer retains the original server component for inventory and creative roundtrips. Enchantment definitions keep their vanilla-compatible declared max level, including ordinary `/enchant` command rules. Obscene balls now stack to 64.

The magnetic-generator instruction was resampled to 128x128 with adaptive dithering and the exact native map palette (166 colors).

## Cartographic scanner, anvil and crimson skeleton

Scanner surface profiles are read asynchronously without loading their terrain chunks. A delayed profile no longer blocks later ready pixels within a bounded lookahead; saved progress remains the fully traversed radial prefix so restart cannot skip gaps.

`cartographic_scanner` is a full cube and a 10-point copper consumer. Attach a native item frame containing an unlocked, filled map of its dimension; the scanner chunk must overlap the mapped area. It samples up to 20 previously blank pixels per paid tick in radial order outward from the scanner's own pixel on the map. The origin and radial progress persist; older center-based progress restarts its traversal while retaining already painted pixels. A shared compact offset table avoids sorting or retaining an order array per machine. Missing chunks are generated asynchronously, with two requests in flight and a bounded cache of 64 recently sampled chunks. Progress is saved with the copper network. Finished maps, missing frames and unpowered scanners do no work. The smith's random recipe-book pool now includes its recipe. Placeholder textures are `textures/block/cartographic_scanner_top.png` and `cartographic_scanner_side.png`; the latter also covers the bottom. `sounds/cartographer_loop.ogg` has a 202-tick loop, with an explicit stop when work ends.

Anvil renaming is free, including the rename portion of a combined operation. Other operations charge the experience points required to reach their native level price from level zero: a price of 10 costs 160 XP at any current level. The native level-40 restriction is removed. The native anvil screen retains its required level; the server checks and charges the equivalent absolute XP on pickup. Free renames have no displayed cost.

`/summon gv2:crimson_wither_skeleton` guarantees the 60-health variant; ordinary wither skeletons roll its persistent 1% selection once. Its old custom head and crimson equipment textures are retained, together with native skeleton AI. Seven attack patterns rotate every five seconds while targeting a survival player. Circles charge for 32 ticks, aligned with the rise in `sounds/crimson_attack.ogg`, then inflict 7 damage and Wither II for eight seconds inside their cylinder. The sixth pattern emits 20 triangles, or 60 circles. The extra drop is `crimson_heart`, whose original model and texture are retained.

Recipes in `recipe/vanilla` use individual native inventory advancements, unlocking after any input ingredient is discovered. Existing players are migrated once, including their currently held ingredients. The smith's three distinct additional knowledge books choose between the heart, miner core, scanner, conveyor, laser exchanger and the complete wooden voltmeter family; these recipes remain book-gated.

Вертикальные конвейеры проверяют фактический путь предмета: печь может перекрывать его сбоку от блока ленты, а не только стоять прямо над ним. Проверки используют форму столкновения и не загружают чанки.

Shift+ПКМ карандашом в основной руке с картой в левой удаляет ближайшую к игроку карандашную метку этой карты. Остальные значки сохраняются; удаление сохраняется после рестарта.

ПКМ карандашом по карте в рамке или публичной проекции ставит метку под курсором; Shift+ПКМ удаляет не более одной карандашной метки в радиусе трёх пикселей. Учтены поворот рамки, все крайние пиксели и копии изменённого масштаба. Проекции обновляют значки для текущих и новых зрителей. Старые метки читаются из прежнего формата сохранения.

Большая карта привязывается к выбранной грани блока под прицелом в пределах прежних пяти блоков, включая стены, пол и потолок. Позиции рамок соответствуют ванильной сетке. В воздухе сохраняется прежнее размещение. Короткий луч использует только загруженные чанки. Каждая исходная карта отображается в полном разрешении 128×128 без уменьшения сетки; пустые клетки не создают рамок. Построение выполняется небольшими порциями, временные ID карт возвращаются в общий пул при закрытии.

У всех ванильных видов скелетов оружие повторно согласуется с ванильным ИИ после загрузки. Лук в любой руке означает дальний бой; при выборе 60-процентной роли ближнего боя лук заменяется мечом и убирается из второй руки. Возле центра такой скелет получает деревянный меч. Выбранная экипировка не перебрасывается после перезагрузки.

## Blood tools and connected devices

Crimson skeleton loot now guarantees a skull and a material heart, plus 32–64 coal and 8–16 bones, increased by Looting. Its native experience reward is 500.

Hold use with the blood wand to begin after 20 ticks, creating one warning circle every two ticks around the mob or player nearest the aim point (within five blocks). The ray follows loaded terrain without a fixed range cap. Each circle costs one of 5000 durability and retains the firing player's weapon/enchantments. Power adds one damage per level; Flame burns, Looting affects native loot functions, and Knockback adds 0.75 upward velocity per level. Incoming damage while using is multiplied by `max(1, 5 - 0.5 * Efficiency)`. Normal durability enchantments and Vanishing are supported through native enchantment data. Player circles use a projectile damage type that respects armor/protection and bypasses damage cooldown.

Mending globally costs two XP per durability (four times vanilla). A saved one-point credit on the item handles small orbs; full repair returns unused XP. Its native enchantment effect also declares the new rate.

Conveyors are six-direction full cubes requiring at least one energy point without consuming it. They apply native velocity, clear lateral inertia on turns and lift/lower items on vertical sides. Laser exchangers persist undirected endpoint pairs and merge the existing copper graph, requiring only one heart. Only endpoint/network chunks receive tickets. Nearby virtual ray segments follow each observer's tracking range; no midpoint chunks are loaded for rendering, and native depth hides the beam behind terrain. Wooden voltmeters use native standing/wall signs, read only their supporting block, and keep an allocation-free 100-tick min/max/average window. Unchanged readings do not resend sign text. Electrical contact excludes item entities.

Автоматическая загрузка печей конвейером и выходом механизмов распределяет предметы по назначению независимо от стороны: топливо — только в топливный слот, сырьё — только при наличии рецепта этого устройства. Проверка использует собственный ванильный кеш рецептов печи, коптильни или плавильни, включая рецепты датапаков. Если предмет одновременно является топливом и сырьём, приоритет у топливного слота; при заполнении остаток остаётся снаружи. Выходной слот не используется. Ванильные воронки сохраняют свои правила сторон.

The old packager transfers native container contents, preserves slot positions and item components through saves, requires an empty compatible destination, and rejects nested packagers. Its recipe unlocks from any ingredient. The resonator unlocks from the crimson heart: a recipient-only white pulse advances ten blocks per tick in a 10-degree cone up to 200 blocks, queries only loaded sections with metal palettes, and fades after the scan. Its native cooldown group lasts five seconds. Edit `tags/block/resonator_metals.json` to change detected blocks; `textures/item/resonator.png` is a placeholder.

Nether portal links now also live in overworld SavedData, including shared one-to-many pairs. A saved player route takes precedence; otherwise the paired endpoint nearest the scaled position is selected. Endpoint chunks begin loading during the native portal charge. Shape validation and the actual transition still use vanilla processing. The necromancer notes reuse the existing per-player village journal discovery and chest refill rules.

## Parallel tick compatibility review

Region and dimension ticks remain on the server thread. [Folia](https://github.com/PaperMC/Folia/blob/ver/26.3.x/README.md) provides a region scheduler and ownership model in its Paper fork and requires explicit plugin support. [DimensionalThreading](https://github.com/WearBlackAllDay/DimensionalThreading) is an older Fabric experiment without verified 26.3 support. [Ruthenium](https://github.com/BaconCat1/Ruthenium) is an archived experimental region-threading project, not a compatible production dependency.

A direct executor around `ServerLevel.tick` would bypass this mod's server-thread guards for ore provenance and copper topology and race shared item, effect and work-budget state. Parallel ticking also needs coordinated portals, global services, network ownership and compatible Polymer/Lithium/Ledger/Grim hooks. Those architecture changes are not enabled by this patch. C2ME continues to parallelize chunk work rather than region ticks.

## Local LAN gateway

`start.bat` advertises the local server using Minecraft LAN multicast announcements. Its local-only `server/config/govnoshevanie2/local-redirect.json` redirects every exact username except `BaffledHedgehog` to the hosted endpoint before local resource-pack configuration. Server/native-client probes cover the exact-name exemption, transfer packets, three distinct stable book offers for all smith professions, and native level-10 display with a 160-XP charge. The destination already accepts native transfer connections. The local whitelist is disabled so joining players can reach the redirect. Disabling or removing the redirect configuration leaves the content mod inactive as a gateway; the hosted server does not receive this local configuration.

The launcher copies the hosted MOTD from the local configuration into Java property Unicode escapes, applies an available newer local build through the existing deployment helper before startup, and stops its bounded multicast job when Java exits. It never deploys or restarts the remote server. The broadcaster uses the native LAN announcement protocol because LANBroadcaster's plugin build does not run on Fabric.

## Разгружающая рамка

`unloading_frame` крафтится без формы из обычной рамки и воронки. Рецепт открывается в книге и у новых, и у существующих игроков. Рамка использует ванильные установку на шесть сторон, вращение, снятие предмета и разрушение; после снятия выпадает тот же специальный предмет.

На контейнере рамка выгружает наружу один стак раз в секунду без питания. Пустая рамка принимает любые предметы, вставленный предмет фильтрует только тип, независимо от имени, чар и других компонентов и сам не расходуется. Двойные сундуки и ограничения сторон контейнеров обрабатываются общим `MachineInventory`. Заблокированный выход или отказ регистрации предмета не расходуют содержимое. Метка и время следующей операции сохраняются в Fabric attachment; выгруженная рамка не работает и не создаёт пачку предметов задним числом при возвращении. Глобального поиска рамок и загрузки соседних чанков нет.

## Ускоритель воронки

`hopper_enhancer` переносит старые название, описание, обе текстуры и модель. Крафт `232 / 313 / 232`: 1 — воронка, 2 — золотой слиток, 3 — блок редстоуна. Рецепт открывается при получении любого из этих материалов. Для установки используйте Shift + ПКМ по верхней стороне воронки; повторная установка не расходует предмет.

Ускоренная ванильная воронка передаёт до одного стака наружу и забирает до одного стака из верхнего контейнера за тик. Лежащий сверху предмет подбирается первым доступным нативным тиком; при касании области сбора весь доступный стак подбирается сразу, включая тик после выгрузки. Подбор при касании не запускает дополнительную выгрузку. Стороны контейнеров, заполненность, компоненты предметов и блокировка редстоуном по-прежнему учитываются. Частичная передача расходует только реально перемещённое количество. Модель прикреплена к чанку через Polymer и не нуждается в отдельном тике. Улучшение сохраняется с block entity; при разрушении воронки выпадает один ускоритель. Регрессия подбора проверена с Lithium: `validation/hopper-pickup.json`.

## Steel production and factory logistics

The steel factory accepts coal and iron in two 64-item slots. It consumes 200 network energy every tick for 200 continuous ticks, then ejects one steel ingot while consuming two coal and one iron ingot. A power gap resets progress without consuming materials. Its recipe is in the smith knowledge-book pool; steel unlocks the equipment recipes through a native inventory advancement. Steel tools, spear and armor retain netherite attributes with 30% greater durability and iron enchantability. The bow takes 30 ticks to draw and scales native launch velocity by 2.5 without changing base arrow damage. The unbreakable rod has a cast texture; the banner-compatible shield has 1700 durability and uses six iron plus one steel ingot. Only the steel shield blocks explosions. Renaming in an anvil explicitly disables italic on the resulting name.

Conveyor-fed crafters require a sample in every enabled slot, with unused slots disabled. Incoming stacks fill matching slots evenly; native crafts run immediately, up to 64 per game tick shared across all inputs. One sample remains in every enabled slot, and output exits opposite the latest input. Mechanical blocks carry network energy without emitting redstone; vanilla copper conductors retain their 15-strength output. Conveyor items do not despawn and queue behind other items; merging is restricted to forward movement on the same belt. Unloading frames extract furnace results and their accumulated experience, retain their filter, and pause above a belt containing more than four items. Their world arrow uses one attached Polymer display.

Any sculk shrieker connected to a heart-backed copper network captures explosions within ten blocks. Each capture supplies `100 × explosion strength` energy on every tick of its 20-tick pulse. Repeated nearby explosions change the fixed-width blue bloom ray towards orange after twenty captures. Master smiths sell its instruction map; replace `src/main/resources/data/govnoshevanie2/map_images/explosion_generator.png` with a 128×128 image. Mechanical blocks are insulated conductors through `tags/block/insulated_mechanisms.json`.

Native server reports are in `validation/factory-*.json`. The render fixture checks steel equipment, the frame arrow, warning circles over glass and depth-occluded bloom rays with a real client. Warning circles use a private depth-checked outline mask and smooth post composite, so they do not write scene depth or erase translucent blocks. There is no circle coverage dithering. Working-machine audio uses real-time overlap and explicit stops when work ends.


## End update and item changes

Unreachable shale generates only in the four outer End biomes. Each eligible chunk gets 20 deterministic candidates at uniformly chosen heights from the world floor to the chunk's highest surface; a separate 1-in-40 gate keeps candidates forty times rarer than the original generation. Each surviving successful attempt places one or two connected End-stone ore blocks, with separate deposits kept apart. Player mining and miner-core work schedule a three-tick swap with loaded End stone within 20 blocks; piston push/pull attempts also trigger a swap. Immediate breaking, drilling suspension and TNT can win without starting a teleport. The ore retains native Fortune, Silk Touch and diamond-style XP, and preserves natural/placed provenance when it moves.

The dragon chestplate uses iron armor attributes and repairs only with Unreachable Gem. Sprint and hold jump after pressing it while airborne to spend up to 100 acceleration ticks; a jump held from the ground does not activate it. Releasing jump pauses acceleration, and another airborne hold may use the remaining reserve. Charge restores one tick per grounded tick, including while sprinting. Full exhaustion locks acceleration until all 100 ticks return. Each boost start adds one vanilla jump-strength upward impulse and one dragon growl alongside its breath sound; held acceleration plays a wing flap every three active ticks. The shared Grim movement gate also covers charge-consuming chestplate ticks, using a server-written thread-safe UUID snapshot; pausing, exhaustion and landing revoke it on the next non-boosting tick. The equipped-only HUD shows one 16-pixel icon and an integer tick count: red while locked, light purple while available. Fall protection lasts through landing, even after the charge runs out. Legacy End Ship Elytra frames migrate once to the chestplate, tracked by persistent marker claims.

Grim movement prediction, movement-only packet checks, vehicle heuristics, velocity enforcement and corrective setbacks are disabled. Combat and general packet checks remain active; native teleport acknowledgements remain intact. Block-placement decisions use the native server path. Real-client checks covered 36 corner placements, dragon flight and landing, and 80 ticks of native experimental minecart movement up to 2.56 blocks per tick with no movement corrections. This does not establish compatibility for every other mount, elytra or riptide scenario; details are in `validation/end-update.json`.

The native End fight restores destroyed spike crystals after 400 game ticks, saves pending deadlines, keeps its exit portal active after the first native fight scan, and excludes phantom dragons from fight ownership. The real dragon occasionally charges, launches eight non-self-colliding fireballs, summons dragon-immune endermites while sitting, and creates disposable flight/charge-only copies on takeoff. Console-only native probes exercise these paths and restart recovery.

Item descriptions default to aqua without italics; explicitly colored spans retain their colors. Existing engineer journals refresh their research page when read. Voltmeter descriptions have two lines, including translated poplar variants. A timed-out obscene ball becomes the existing drilling suspension in the same item entity; suspension item entities have unlimited lifetime and reject damage, fire and explosions.

Frames sharing one container divide one stack per second between eligible outputs, rotating odd remainders and single items. Filters compare item type. Sided extraction, furnace output/XP, blocked exits, conveyor backpressure and double chests remain native/container-aware. The steel factory has no GUI: conveyors and all native hopper variants feed its two input slots. Its roof and bottom use the same unlit top sprite. Steel shield UVs are checked against the native 26.3 shield layer.

Player pearl restoration reuses an already-loaded projectile with matching UUID and owner, avoiding duplicate registration and stale saved ghost entries. Other occupied UUIDs are left intact. Remote profiling on 2026-11-30 found G1 pauses up to about one second under a 5-GiB process quota (4-GiB heap); the captured chunk-lighting/storage allocation paths are native/C2ME, not a proven project tick bug. The separate reported two-second stalls are not declared fixed. Remote settings were not changed during this update.

LSS 0.24.0 supports `far_players.distance.max_blocks` in `config/lss-server-config.yaml`: 3000 enables a three-thousand-block radius, 16384 is the supported maximum. Compatible clients must enable far players; zero client limits use the server limit. This changes distant player models, not simulation distance. See the [tagged LSS settings reference](https://raw.githubusercontent.com/VoX/lod-server-support/v0.24.0/docs/reference/settings.md).

Map scanners draw 20 pixels per active work tick. A bounded cache keeps native surface colors, height and water depth for all five map scales; block changes invalidate the affected columns. Completed profiles persist in the native dimension folder under `govnoshevanie2/map_surface`, so cached terrain does not need to be loaded again. Existing FULL chunks receive one resumable background backfill from saved chunk NBT, without terrain loading or generation.

Pencils recolor only the aimed line on either face of every native sign family, preserving filtered text, glow and the other rows. Bag projections support walls, floors and ceilings and keep their temporary player pointer outside persistent source maps. Scope targeting includes players, mannequins and all three custom mob variants; the Resonant Creeper preserves its client-only invisible body while receiving a private scope outline.

Packagers skip all shulker-box items during future packing, leaving them in their source slots. Ordinary contents still pack and unpack normally, including to and from placed shulkers. Existing packaged shulkers can still be unpacked. Delayed Grim block repairs now check the recipient dimension both before reading a captured world and again before sending its blocks. Native and real-client reports are in `validation/map-surface-cache.json`, `packager-shulkers.json`, `scope-entity-types.json`, `piston-client-movement.json`, `furnace-click-sync.json` and `grim-dimension-resync.json`.

## Distance equipment and stack safety

Ordinary supported vanilla mobs scale their visible equipment in the Overworld and Nether; the End and custom variants retain their own rules. Distance is sampled once on initial spawn. Gear approaches iron and native level-30 enchanting at 10,000 blocks, netherite and elevated enchantments at 50,000, levels 20–30 at 100,000, and 1,000–20,000 at 1,000,000. XP scales from actual equipment, while native drop chances and curses remain in effect. Rare replacements gain one percentage point per 1,000 blocks outside the End; natural Ronin replacement remains disabled.

Anvil combining consumes one item from stacked books/equipment while renaming preserves the whole stack. Jukebox automation admits one disc and preserves legacy stacked discs during extraction. New packager captures read only the clicked chest half; old double-chest packages remain unloadable. Laser observers are recreated after client-world changes without changing durable endpoint pairs.


High-speed minecart impacts use the `minecart_collision` damage type: 1 damage from 20 blocks/s, plus 1 per complete additional 10 blocks/s. Armor applies normally. Living targets receive an impulse with the cart speed magnitude and a 30-degree upward angle; the cart retains its incoming velocity. Own passengers, items, mannequins and armor stands are excluded.

Living-drill and steel-furnace outputs first insert into a loaded container at the output face, then drop any remainder. Conveyor insertion sweeps the next movement step, including upward and downward ports, and stops a remaining stack at a full port. Living conveyor riders stop horizontal steering against solid walls. Native crafter ejection velocity and random spread are halved; ordinary dispenser output is unchanged.

Unloading frames create drops at rest inside their occupied cell. Furnace recipe-use XP is cleared after the native XP payout, so later frame extractions, manual extraction or furnace destruction cannot award the same completed recipes again.

Steel tools and armor use their native item categories, including sword sweeps and full amethyst-cluster harvesting for steel pickaxes. Blood Wand retains its specific enchantment allow-list. Dragon chestplate exhaust uses 26.3 power-bearing dragon-breath particle options at the existing paired jet positions.

Laser displays remain in the viewer?s loaded entity section while the mesh is translated into world coordinates. Shift-breaking an exchanger selects its intact former partner as the pending endpoint; cancelled and ordinary breaks retain the previous pending choice.

Each worn steel armor piece separately reduces remaining projectile damage by 10%, linearly up to 40% for four pieces, after native armor, enchantments and resistance. Generic/fall damage and steel armor held in hand receive no bonus.
