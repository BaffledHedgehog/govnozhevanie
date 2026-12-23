# Разработка Govnoshevanie2

## Перекрёстки и маршрутизаторы конвейеров

Пять `mechanical_conveyor` крестом дают пять `conveyor_crossing`;
один конвейер в любом слоте даёт один `conveyor_router`.
Оба рецепта открываются при получении обычного конвейера.
Перекрёсток сохраняет последнее конвейерное направление каждого объекта,
включая движение вверх и вниз. Встречные потоки сохраняют отдельные направления.

Маршрутизатор перебирает выходы N/E/S/W/UP/DOWN, пропуская входную сторону,
выгруженные чанки и направления без конвейера либо приёмника предметов.
Выбранный выход закрепляется за объектом до передачи следующему блоку;
заполненный контейнер удерживает остаток стака. Курсор очередности принадлежит
чанку, очищается при удалении блока и сбрасывается при выгрузке чанка.
Последнее направление и выбранный маршрут сохраняются с сущностью.

Оба варианта требуют напряжение не ниже 1 и не расходуют энергию.
Это обычные полные блоки без block entity и display-сущностей;
их обслуживает существующий список работающих конвейеров цепи.

The normal `conveyor_sorter` passes matching item IDs straight ahead and diverts
other items sideways; `inverted_conveyor_sorter` reverses that rule. A native
editable frame on top supplies the filter; names, damage and other components
do not affect matching. Side outputs prefer conveyors/containers, then air,
alternating between equally suitable exits. Vertical arrivals can use the four
horizontal side exits. Both have separate editable side/top/bottom PNGs copied from the router and
require the same voltage as other conveyors. A frame above a conveyor crafts the normal sorter;
shapeless recipes convert either sorter into the other.

## Railway charger

`railway_charger` is a full cube emitting redstone strength 15 without electricity.
Its immediately unlocked recipe is `232/212/222`: copper ingot (1), redstone
block (2), powered rail (3). A charger touching powered rails permanently powers
their connected line, following powered-rail direction and slopes without a
distance limit. Ordinary, detector and activator rails interrupt this charge.
A solid redstone-conducting neighbor can relay the
charger's strong power to the track. Breaking a line or removing
its last charger clears the disconnected section's special power; native redstone
still works normally.

Rail positions, shapes and charged flags are saved per dimension. Topology changes
enqueue bounded component walks; idle lines have no scanning work. Walks can cross
indexed unloaded chunks without loading them, including the charger's chunk.
Chunk-load palette checks discover existing rails and reconcile stale entries.
Edit hooks read the final stored rail shape: native placement can reshape a rail
recursively before the original block-change call returns. Solid relay positions
are indexed only beside chargers, with no global scan of ordinary block edits.
When a rail endpoint reaches a missing index segment, the network reads the
neighboring saved chunk through native chunk storage. Palette decoding runs on
one bounded worker; no chunks are generated or integrated into the live world.
Live chunk loads and edits supersede pending snapshots. Read retries are capped,
and shutdown cancels outstanding work. This also discovers old, unloaded track
sections that predate the railway index.
Graph work is capped at 4096 steps and loaded block updates at 128 per dimension
per tick, with two live palette reconciliations and 256 discovered rail entries
per tick. Empty saved-chunk results use a bounded cache.

Its inventory icon requires the native `items/railway_charger.json` definition as
well as the item/block models. The build checks that every `Content.blockItem`
registration ships that definition. A real Sodium client verifies the inventory,
held and ground model contexts and captures the inventory/held framebuffer.

## Recipe advancements

The discovery catalogue has its own advancement tab. Every content recipe is
represented, with all pencil colors sharing one entry and all wood voltmeters
sharing another. A native recipe-unlocked criterion accepts any family member.
Descriptions identify the discovery item or the merchant selling the recipe.
Ten item discoveries cover custom mob drops and the phantom Ender Pearl.
Existing recipe knowledge and carried trophies reconcile on login and reload,
with a bounded 256-entry server-wide budget and no idle scans or extra rewards.

Only catalogue nodes bypass vanilla's two-level advancement visibility rule.
Their real completion state is unchanged, so undiscovered entries remain visibly
locked. Branches follow material production, mechanisms, steel, silicon,
processors and upgraded equipment; the native tree remains scrollable.

Advanced armor transfers damage only to hostile mobs or other players within
ten blocks; passive creatures are never selected.

The catalogue includes machine-produced materials and all four processors.
Their consumers descend from the corresponding material. Fimoz and the living
Serenotenous crystal each have one displayed node; previous recipe advancement
IDs remain as invisible aliases so saved progress is retained. The packager is
an independent root branch without child recipes.

Occupied and storage minecarts apply the same speed-scaled collision damage as
empty carts. Native contacts exclude the cart's passengers and deduplicate each
victim per game tick. Entity collisions retain incoming momentum, while solid
blocks still clip it. A rear cart supplies its horizontal velocity to a slower
cart ahead without losing its own; head-on collisions keep the native response.

Vanilla powered, detector and activator rail recipes each produce 16 rails.

The native `max_minecart_speed` gamerule accepts values up to 100,000,000.
Its default and existing saved values stay unchanged. Hell Towers have 300 HP.
Squirtularity uses the native oversized GUI flag and a padded shader carrier so
the accretion disk can extend beyond its inventory slot without clipping.

## Phantom pickaxe and sky blocks

The phantom pickaxe accepts the native pickaxe enchantments. Efficiency speeds up
phantom mining, Fortune uses the native ore multiplier for every phantom drop,
and Silk Touch keeps the same drops. Unbreaking and Mending use native durability.
Only the End sky item's inventory texture uses a 16-by-16 crop; its placed shader
is unchanged.

A player head takes 60 base ticks to mine. Its moving crack cube uses the native
16-by-16 destruction frames tinted black, outside both the skin and helmet.
The named brain head uses the victim's native forward item throw. A missing
brain cannot be harvested again until its owner eats their brain or respawns;
the brainless state persists across reconnects.
Brain heads are edible even at full hunger and provide no hunger or saturation.
Eating a head owned by the player's UUID removes the brainless view and allows
another harvest, including for previously saved lifetime harvest flags.
A foreign head stays in its original
stack, plays vomiting, displays a red rejection and applies Poison II for 60 ticks.
The native head form obtained after placement and breaking keeps its owner and
food behavior and visible translated name without replacing an anvil rename.
Rejected consumption resends inventory after native completion so
the client's predicted item shrink cannot leave a ghost empty slot.
The HUD shares the existing ` | ` separator. Signs, hanging signs, voltmeters,
book contents and enchanting clues are obscured only for that viewer. Packet
projections copy text without changing saved data; unchanged sign components and
book pages are restored when edited. Hint-only enchantment mirrors never occur
in enchanting, mob equipment, loot or trades.

`machinegun` shares Piercing's native weight, levels, discovery tags and conflict
group. Each level adds 25% of the base crossbow charge duration and one extra
projectile, spaced five ticks apart. Reload starts after the last shot; native
cooldown preserves a held use input until then. Native loading consumes one ammo per volley;
extra arrows keep native intangible pickup rules. Tagged arrows allow another
full hit after four ticks. Queued shots are discarded on owner unload or death.

Steel flint and steel is crafted natively from flint and a steel ingot. It uses
the native igniter and dispenser behavior, with an unbreakable component. Its
recipe unlocks with steel, including a refresh for existing recipe owners.

`phantom_pickaxe` uses three phantom pearls and two breeze rods. Holding attack
mines the Sun or Moon in 60 ticks; other sky objects take 15 ticks. Each object
consumes one of its 67 durability points.
It cannot break real blocks. A recipient-only, invisible level-zero light target
provides native held-mining input; it never changes the server world or collision.
Its selection outline is masked only for the private mining target.
Leaving, changing dimensions, looking away or releasing attack clears the target.
Correction packets retain server block states until Polymer serializes them.
Pre-mapped reserved carriers must not be sent through that mapping again; doing
so changes a custom cube's client model into an ordinary hive or note block.

Sun and moon drops appear 200 blocks along the view direction. Mining a body
hides it for every viewer until the next midnight (Sun) or noon (Moon); that state
survives a restart. A mined Sun darkens the remaining daytime without advancing
the server clock or showing an early Moon. During this artificial night, beds
still set the native respawn point but reject sleep with "You are not tired".
At real clock tick 12000, sleep becomes available immediately even though the
broken Sun remains hidden until midnight. Bed safety and spawn rules still apply.
Other upward views yield day/night sky or End sky; horizontal/downward
empty views yield a stackable, transparent air item four blocks away. Using an air item clears the targeted fluid or removes waterlogging without
destroying its host block; empty-space placement consumes it without collision.
Air can also be mined while aiming at blocks beyond reach.
Sky decoration has zero hardness and blast resistance; Sun and Moon cubes use stone harvesting.
Placed day, night and End sky cubes drop themselves by hand or with an ordinary
held item. Sun and Moon cubes retain native pickaxe harvesting and their own drops.

Sun cubes add strength-64 skylight with free downward propagation. Moon cubes
subtract up to 80 light over the same horizontal reach. Sun-block light also
activates native undead burning, sun avoidance and daylight detectors underground
and at night. Water, helmets, opaque cover and Moon darkening retain their normal
roles; electric-lamp light cannot burn mobs. Native light and the
unclamped extended sources compose before the final 0–15 packet clamp, so an
electric lamp can overpower a moon. Computation stays on the bounded lighting
worker, with no chunk generation. All five cubes use Polymer block states;
target states provide a final allocation fallback after the existing compact
beehive and note-family pools.

Extended light is refreshed after each actual full-chunk delivery, including
reconnects. Reloading an unchanged Sun/Moon source keeps its current calculation;
terrain edits queue a follow-up calculation instead of starving the current one.
Polymer's native light adjustments run before the extended-light composition.

The resource pack applies celestial cracks/hiding through private font markers,
an exact depth-bit prefix for body UVs, RGB signatures for control data, and a
post pass before the existing laser bloom. Ordinary scene pixels retain their RGBA.

Celestial body UVs use only the private depth payload; their glyph colors are
transparent. Mining overlays cracks onto the native scene, preserving weather
and Night Vision instead of reconstructing an unfaded body. The invisible mining
target's narrow outline is repaired from nearby unmasked scene pixels, avoiding
rectangular sky patches during rain. The isolated sky client supports `--rain`,
`--night-vision` and labeled before/after framebuffer captures.
Stale target projections cannot repair scene pixels without a coherent native
dark outline or a matching current-frame edge depth. The native depth-writing
line path uses the proxy's projected depths; nearer occluders remain untouched.
Night camera-turn captures compare the scene bit for bit outside
the control row. Hidden-body borders preserve their original scene; background
reconstruction uses the camera world ray and native star pattern, including
when zoom fills the view. The camera probe also tests a real 10-degree projection.

The 116 font data pixels have three independently validated copies on the bottom
framebuffer row: left, just right of center, and right. Held shields/maps can
occlude different portions without disabling sky materials: control, camera and environment sections each choose a fully validated surviving copy. Narrow framebuffers use fewer
copies, wrapping only below 116 pixels wide. Writers, readers and cleanup share
one layout, independent of GUI scale. Real-client checks cover 24 view angles
with a raised shield and a held map.

Day/night sky materials use the camera world ray,
native environment attributes and the original star pattern. The opposite sky
is evaluated with a read-only clock exactly 12000 ticks ahead, without
advancing world time. Cube faces and terrain behind them do not alter the sky. Outside the Overworld, the selector uses the same Overworld clock as its sampled sky attributes. Clouds use the unchanged native cloud texture, 12-by-12-by-4 block cells, native drift/color/height and bounded world-ray traversal; sky packets include both current and opposite cloud attributes.
Day/night cubes also respect the world's broken Sun/Moon flags, including
when they display the opposite time of day.
End-sky cubes likewise use the camera world ray and the native End panorama,
including its original six face rotations, texture repetition and brightness.

## Фантомный бур и связные бочки

`phantom_miner_core` добывает сектор 7x7 по всей высоте измерения сверху вниз,
независимо от высоты установки самого бура. Блоки берутся
из отдельной нетронутой генерации с теми же seed и генератором измерения.
Настоящие блоки, постройки и содержимое контейнеров игроков он не меняет.
После нижнего слоя курсор возвращается наверх. Луч фиолетовый и почти прозрачный.

Обычный и фантомный буры автоматически складывают добычу только в медные сундуки
своей цепи, начиная с ближайшего свободного. Живой бур использует только медный
сундук перед собой. Подходят все степени окисления и вощёные варианты, включая
двойные сундуки. Если сундуков или свободного места нет, остаток выпадает у бура.

Две `linked_barrel` соединяются последовательной установкой, как лазерные обменники.
У пары один инвентарь на 27 слотов; воронки, конвейеры и разгрузочные рамки
обращаются к одному остатку. При разрушении одного конца всё остаётся во втором;
последний конец выбрасывает содержимое один раз. Полные одиночные бочки
соединяются только если их содержимое помещается вместе. Поршень переносит
идентификатор конца, а не копию общего инвентаря. The green link shares the exchanger laser's physical width, core and bloom profile; only its color differs.
Comparator refresh drains at most 16 queued endpoints before invoking lazy block-entity
publication or neighbour callbacks. Reentrant load events remain queued for the next
tick; stale unloaded endpoints are discarded and enqueue themselves on later load.
`validation/content-edge-linked-barrel-refresh.json` covers callback reentry, the
bounded backlog and unchanged shared contents after the production CME fix.

Жучок устанавливается на любые сущности, включая предметы, снаряды и display.
Для невыбираемых ванильным курсором сущностей используется ограниченный луч
с проверкой препятствий. Удаление сущности возвращает жучок один раз;
выгрузка и смена измерения сохраняют связь. Смерть игрока также сохраняет жучок.
Магнетитная площадка 3×3 снимает жучок и отзывает его идентификатор навсегда.
Наблюдение и открытые диалоги обновляются сразу; доступные инвентари очищаются,
а выгруженные контейнеры и офлайн-инвентари очищаются при загрузке или обращении.
Отозванная карточка больше не даёт доступ к цели.

Маскировщик жизненного фактора можно надеть на живое существо правой кнопкой,
а снять через Shift+ПКМ магнетитом. На существе сохраняется один исходный
предмет со всеми компонентами; при смерти он выпадает один раз. Части дракона
обращаются к маскировщику основного моба. Маскировка игрока предметом в инвентаре
продолжает работать независимо от надетого маскировщика.

Объединённые сферы опыта показывают суммарную ценность и отдают её одним подбором,
сохраняя штатную обработку починки. Значения больше 32767 дополнительно сохраняются
целым числом, без обрезания ванильным short-полем. Бонус опыта за экипировку считается
до выброса снаряжения и применяется также к пиглинам с собственным расчётом награды.

## Гниение мира

Дистанционные метеориты, молнии, расширение jigsaw, шум рельефа и пещер,
изменённые спавнеры, зомби-деревни, бонусные роллы контейнеров и TNT-жилы
описаны в [world-decay.md](docs/world-decay.md), включая формулы и ограничения.
По умолчанию изменения действуют в обычном мире относительно мирового спавна.
Старые чанки заменяют воду постепенно при загрузке, без сканирования мира.

## Фабрика и новые предметы

Электролампа получает от цепи 20 энергии за тик. Уровень света 200 уменьшается по правилам
блочного света; клиент получает максимум 15. Непрозрачные блоки перекрывают свет.
Книга рецепта продаётся у потерявшегося инженера на третьем уровне, включая старых жителей.

Распространение света и сравнение результатов выполняет один фоновый поток с низким приоритетом.
Основной поток копирует палитры с бюджетом около 1 мс и отправляет до двух световых пакетов чанков
за тик; дальнее освещение обновляется с задержкой. Фоновые чтения сохранённых чанков не загружают
и не генерируют игровые чанки. Снимки местности хранятся только в памяти, пока есть работающие лампы;
выгрузка чанков не обрывает свет. Нативные массивы света и сохранения мира остаются четырёхбитными.
Один снимок ограничен 32 768 секциями, чтобы защитить память сервера; ошибки расчёта пишутся
в консоль и повторяются с задержкой, без блокирования серверного тика.

Фабрика микропроцессоров использует шаблон `data/govnoshevanie2/structure/microprocessor_factory.nbt`.
Его контроллер задаёт начало и ориентацию; стальные блоки исходной постройки заменены
на `smart_mechanisms` («Очень умные механизмы»). Книги обоих рецептов продаются
у потерявшегося инженера на втором уровне за 16 свекольных супов каждая.
Цены инженера фиксированы, включая ранее сохранённые сделки.
Сохранённые инженеры обновляют предложения своего уровня при загрузке и открытии торговли;
цены и результаты берутся из актуальных trade set, число использований сохраняется.
Кремниевая плавильня и фабрика озвучивают только фактическую работу;
фабрика отдельно сообщает звуком о нехватке энергии и успешном производстве.

`fimoz` использует обычные взаимодействия мешочка с четырёхкратной вместимостью.
Содержимое хранится обычными допустимыми стаками; клиент получает представление
с настоящими числами предметов и обычной сеткой мешочка. Полоска заполненности
клиента приблизительная; сервер отдельно проверяет полную четырёхкратную вместимость.
Покраска сохраняет содержимое.
В творческом режиме Shift+ПКМ открывает окно загрузки: оно позволяет наполнить
все четыре стака без клиентского ограничения экрана творческого инвентаря.
При закрытии окна оставленные в нём предметы возвращаются игроку.

Катана Техноронина падает с Ронина: 10 урона, 1,8 скорости атаки, рывок на ПКМ
с перезарядкой восемь секунд и защитой на тридцать тиков. Контактный урон использует
правила незеритового копья и скорость движения; предметы и декоративные сущности не атакуются.

Ронин при падении более чем на 10 блоков возвращается на безопасную поверхность без урона
от падения; проверяются только загруженные чанки. После спасения старая траектория дэша сбрасывается.
Особый крипер и багровый скелет выпрыгивают из лодок и вагонеток, фазелеоновый зомби
телепортируется, а Ронин телепортируется вокруг своей текущей цели и готовит дэш.
Теневые клоны выходят прыжком, сохраняя запрет на телепортацию. Обычные мобы остаются без изменений.

`life_factor_masker` в инвентаре скрывает игрока от жизнескопа, включая постоянный режим шлема.
Потерявшийся инженер также исключён из этой подсветки.
Жучок ставится на моба или игрока, камера показывает доступные цели и их последнее местоположение.
Камера загружает чанк выгруженной цели по сохранённому UUID; Shift возвращает зрителя к телу.
Наблюдаемая модель скрыта только от зрителя, а его настоящее тело остаётся на месте и уязвимо.
Наблюдение работает между измерениями: клиент получает чанки и сущности около цели,
а настоящее тело остаётся уязвимым в исходном мире. Shift возвращает к телу и
освобождает билеты загрузки. Удалённый получатель не добавляется в общий список
игроков и не сохраняется как сущность. Карточка позволяет поделиться доступом.
Shift+ПКМ жучком по воздуху устанавливает его на самого владельца и выдаёт карточку.
На игроке жучок сохраняется после смерти и возрождения; снять его можно площадкой магнетита 3×3.
Смерть моба снимает жучок и выбрасывает один предмет. Камера в основной руке и карточка во второй
позволяют вставить карточку через ПКМ; обратное расположение рук тоже поддерживается.

Дом инженера появляется в Аду по одному на регион 512×512 блоков, с верхом крыши на Y=127.
Существующие регионы проверяются при старте по четырёхбайтовым записям заголовков;
сканирование не загружает чанки без выбранной, уже созданной позиции.
Один фоновый поток отправляет по одной задаче, установка ограничена одним домом в 20 тиков.
SavedData хранит завершённые области и защищает дома от повторной установки.
Старые отметки областей 2048×2048 переводятся в регионы фактических старых домов;
остальные регионы получают новые дома, включая уже сгенерированные позиции.

На третьем уровне инженер продаёт отдельную книгу всех четырёх рецептов
продвинутой брони и книгу конфигуратора. Цены этих книг и ранее добавленных
рецептов жучка, камеры и маскировщика — случайная приготовленная еда, 1–2 штуки.
Цена выбирается один раз и сохраняется при повторном открытии и обновлении
сделок. Обмены с явно указанными ценами остаются прежними. Торговые пакеты
передают увеличенный размер стака супов: клиент не обрезает цену до одного.
На пятом уровне добавлен обмен 16 недостижимых самоцветов на одни элитры.
Сохранённые инженеры получают его при обновлении предложений. Исправлен порядок
параметров опыта и спроса при восстановлении сделок: отрицательный спрос после
пополнения больше не превращается в отрицательный опыт жителя.
Новая страница «Пометок Инженера» появляется и в старых экземплярах при чтении.

Подсказки структуры фабрики имеют масштаб 0,49 блока вместо 0,7 и остаются
центрированными в соответствующих клетках. Обычная активация предметов по ПКМ
выполняется после штатной интеракции блока; целевые действия инструментов по
блоку (например, покраска строки таблички) остаются отдельными интеракциями.

Продвинутая броня имеет в 2,5 раза больше прочности, чем стальная, и сохраняет
её дополнительную защиту от снарядов: 10% за часть, до 40%. Шанс переноса урона
при включённой способности: шлем 3%, нагрудник 8%, поножи 7%, ботинки 2%,
в сумме до 20%. Сопротивление бонусам вражеских чар даёт зачарование
«Защита от магии», сама броня его не добавляет.
Проверки: `python scripts/check-content-edges.py armor-resistance`.

## Сильное отбрасывание игроков

Серверное отбрасывание со скоростью выше 4 блоков/тик продлевает штатный
`post impulse grace` на время быстрого движения и доставки пакета. В этот период
ванильная проверка `moved wrongly` не отменяет рывок. Сила и направление удара,
проверка занятой конечной позиции и урон от падения остаются ванильными.
Допуск не выдаётся из входящих пакетов движения игрока и сам заканчивается.
Проверка настоящим клиентом: `python scripts/check-high-knockback.py`.

## Пауза без игроков и крыша Ада

`pause-when-empty-seconds=1` включает штатную паузу после секунды без игроков;
значение `0` её отключает. Принудительная прогрузка и билеты медных цепей
сохраняются. После входа игрока все измерения и механизмы продолжают тикать,
даже если игрок находится далеко; пропущенное реальное время не догоняется.
Следующий явный удалённый деплой включает этот же параметр, сохраняя остальные
байты конфигурации и одну копию прежнего файла рядом с резервной копией JAR.

Спасение с крыши Ада учитывает высоту корневого транспорта: сиденье лодки
может опустить ноги игрока ниже Y=128 при лодке на крыше. Игрок высаживается
на безопасный пол с двумя воздушными блоками; лодка и её груз сохраняются.
Проверки: `python scripts/check-content-edges.py idle-roof` и
`python scripts/test_remote_deploy_properties.py`.

Remote deployment normally requires completed native world and Ledger saves.
The main server console is https://mgr.hosting-minecraft.pro/server/ce4c2c09/
(`d12.joinserver.xyz:25916`). Use the connected Firefox panel for native `stop`
and startup; SFTP only transports the verified JAR through `scripts/deploy-mod.ps1`.
The latest deployment evidence is in `validation/remote-deployment.json`.
Only an explicitly authorized forced-stop recovery can use `-ForcedStopProof`:
its audit must confirm offline state within five minutes and match the current
log hash both before and after upload. Any restart invalidates that proof.

## Бахилы

`shoe_covers` крафтятся из двух лазуритов с промежутком в один слот;
рецепт открывается при получении лазурита. Дают 1 брони и 15 прочности,
защищают от контактного тока, не расходуя на владельца энергию цепи.
Полные пары вне слота брони складываются до 64; надетые и повреждённые — по одной.
Компонент `shoe_covers_worn` также исключает надетую пару из клиентского поиска боеприпасов.
Обычный и стальной луки используют пары из рук/инвентаря: при попадании
в игрока, зомби, скелета или пиглина надевают их, возвращая прежние ботинки
в инвентарь цели или на землю. Промахнувшийся снаряд подбирается как бахилы.
Проверка: `python scripts/check-content-edges.py shoes`, отчёт `validation/content-edge-shoes.json`.

## Ронин

`/summon gv2:ronin` принудительно выбирает редкую вариацию эндермена с 240 HP;
`/summon gv2:ronin_clone` создаёт отдельную подделку для просмотра. Обычные
эндермены снова могут стать Ронином: базовый шанс 1%, во всех измерениях он растёт
на 1 процентный пункт за каждую тысячу блоков от центра. Решение сохраняется;
ручной призыв и сохранённые варианты продолжают работать. Нейтральная навигация и
выбор цели остаются ванильными. Подвижная модель и катана — Polymer displays;
невидимый клиентский interaction сохраняет размеры настоящего серверного
эндермена, не рисуя отдельные ванильные глаза поверх анимации.
Катана в display-контексте использует геометрию авторского рига, а в руках
игрока - исходную модель Техноронина. Остановка бега не запускает повторное
вкладывание уже убранного меча. Проверка позы покоя и бега с восьми сторон:
`python scripts/check-ronin.py --belt-tour`, отчёт `validation/ronin-belt.json`.
Погоней и ближними ударами управляет штатный `MeleeAttackGoal`; отдельная цель
блокирует движение только во время подготовки и специальных атак. В погоне
добавляется 40% скорости. Проверки фактического движения к смотрящему игроку:
`python scripts/check-content-edges.py ronin-continuation` и
`python scripts/check-ronin.py --chase-check`. Кольцо казни и все части
прямоугольника дэша подняты на 0,5 блока, в том числе над снежным покровом.
Ронин и особый крипер краснеют на время штатных `hurtTime`/`deathTime`.
Нужные варианты текстур и моделей строятся из исходных автоматически;
прозрачность и освещение сохраняются, отдельный шейдер для покраснения не нужен.

Цикл: извлечение катаны 20 тиков, стойка 60, контратака вблизи либо 100 линий
за 100 тиков; предупреждение линии 16 тиков и пролёт катаны 3 тика. Снаряд
в бою вызывает безопасную телепортацию и предупреждение на 20 тиков перед
трёхтактовым дэшем. Затем ближний бой 60 тиков, подделки до 10 убийств
игроками или 15 секунд, ещё дэш и 140 тиков ближнего боя. Точное членство подделок и число
убийств хранятся в SavedData; смерть владельца убирает загруженные подделки
во всех измерениях и запрещает возвращение выгруженных. Круговой взмах
наносит 50 урона и завершается отступлением телепортацией перед дэшем.
Дэш наносит 20 урона; обычный ближний бой основного Ронина усилен на 30%.
Повторная загрузка не складывает бонусы; старые 200 HP переходят в 240
с сохранением доли текущего здоровья. Клоны сохраняют 1 HP и прежний урон.
Дроп основного Ронина: 16–32 жемчуга с ванильным бонусом Добычи и 2000 опыта.
Подделки не роняют предметы и сохраняют обычный опыт эндермена.
Неоднозначные параметры записаны в [вопросах по Ронину](docs/ronin-questions.md).

Геометрия, положение катаны и специальные анимации берутся из авторского проекта Blockbench. Между фазами локальные положения и повороты костей плавно смешиваются за четыре тика. Погоня использует обычную ванильную анимацию ходьбы эндермена. В ближнем бою используется ванильная анимация со взмахом руки; катана следует за правой кистью.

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

`redstone_receiver` отмечается компасом по ПКМ; ПКМ этим компасом по `redstone_transmitter` добавляет связь. Компас остаётся у игрока и подходит для следующих привязок. Входной сигнал передатчика выдаётся приёмником без потери уровня, включая компаратор. Несколько передатчиков на одном приёмнике дают максимальный сигнал; один передатчик может иметь несколько приёмников. Новые связи хранят снимок привязки и не создают предметов при удалении. Физические компасы из старых сохранённых связей возвращаются ровно один раз.

Связи сохраняются в `wireless_redstone.dat`. Чанки сами не загружаются: выгруженный передатчик временно даёт ноль, при загрузке вход пересчитывается. Ограничения расстояния нет, позиция компаса включает измерение. Нет block entity, дисплеев, случайных тиков или постоянного обхода терминалов; на изменения входа используется отложенный тик, а при загрузке чанка — индекс позиций. Поршни перемещают терминалы с сохранением привязок. В рецептах по шесть редстоун-пыли, магнетит в центре и два компаратора для приёмника либо два повторителя для передатчика. Оба рецепта открываются при получении редстоун-пыли, без торговли инженера, и находятся в категории редстоуна.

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

Сердце объединяет соприкасающуюся гранями медь из `govnoshevanie2:copper_conductors` в электрическую сеть. Топология и порты сохраняются отдельно от загрузки чанков; изменение блоков запускает ограниченный по работе обход, обычные тики не обходят провода. Сеть использует собственные сохраняемые билеты прогрузки, без ограничения количества чанков по запросу пользователя; ручные forceload не меняются. Подключённый активный громоотвод даёт 1000 поинтов, присоединение магнетита поршнем — 25 на 5 тиков. Отсоединение энергии не даёт. Источники каждый тик дают новый бюджет, накопления нет. Ядра по очереди тратят 50 за рабочий тик подходящего алмазного инструмента. Частичный урон блока хранится в его загруженном чанке; замена блока сбрасывает урон. Ядро копает послойно в 7×7 вниз до границы мира. Добыча идёт только в ближайший свободный медный сундук сети либо под ядро; опыт — под ядро. Остаток бюджета включает соседние редстоун-механизмы, а при значении выше 10 наносит контактный урон молнией раз в 10 тиков: `0.1 + (напряжение - 10) * 0.012`.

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

При агрессии на видимого игрока каждые 100 тиков выбираются случайное горизонтальное направление и снимок позиции цели. С интервалом 10 тиков (0,5 секунды) появляются пять сфер: в 10 и 5 блоках с одной стороны, над позицией игрока, затем в 5 и 10 блоках с другой стороны. Следующий ряд начинается через 100 тиков от начала предыдущего. Сфера из медитации gaycaster растёт до радиуса 2 за 30 тиков, остаётся полной ещё 10 тиков и взрывается. Поверхность ищется вниз от высоты цели +6 максимум на 6 блоков; центр поднимается на блок над найденной поверхностью, иначе используется высота цели +1. Поиск не загружает чанки. Потеря цели или прямой видимости прекращает создание новых сфер. Уже выпущенные сферы и круги багрового скелета завершаются по мировому таймеру даже после смены цели, смерти или удаления владельца; остановка мира очищает их.

Кнопка копирования в нижней строке сумки картографа создаёт по одной копии каждой уникальной карты выбранного масштаба и текущего измерения. Пустые карты расходуются только при достаточном количестве и наличии места для всех копий.

Новые трупы сохраняют отдельный визуальный снимок брони и обеих рук. Манекен восстанавливает его после загрузки; сбор выдаёт только исходное содержимое трупа, без повторного выпадения визуальных копий.

Близкие сферы опыта объединяются в обычном локальном цикле проверки Minecraft, включая сферы разных номиналов. Сумма опыта сохраняется точно; агрегаты свыше 32767 остаются отдельными из-за формата сохранения ванильной сферы. Починка сохраняет настроенный расход опыта.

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

Nether roof entry is unrestricted. The former automatic return below bedrock is
disabled: entering the roof never starts landing searches, acquires rescue chunk
tickets or teleports a player. Portal-trip metadata is retained for existing routes.

The dimensional vulnerability sensor costs 1,488 energy per successful Nether tick
and points to the nearest seeded roof shaft at Y125 with a black core and a white bloom.
Its recipe book is sold by the master-level lost engineer for 1-2 prepared foods.
Powered sensors play a 2.21-second startup, then a 9-second work loop with a
150 ms overlap and baked matching fades; losing power or removing the block
stops that voice and plays the 2.13-second shutdown. Re-entering hearing range
resumes the running loop, and nearby sensors share one closest voice per listener.
Existing engineers gain the offer when their trades refresh. One 1x1 shaft clears Y123 through the build limit per 4096x4096 cell
(64 region files). A dedicated seed salt makes the candidate independent of engineer
houses; current and legacy house footprints are excluded. Existing chunks receive the
shaft on their first load after this patch; the persisted marker preserves later edits.
Lookup never loads target or intermediate chunks. This ordinary insulated full cube
has no block entity, display entity for its block model, or random tick.

Physical traversal through a live shaft earns a player-specific roof trip, including
fast flight. Access checks only the original Y123–127 bedrock passage; player buildings
above that passage do not invalidate a legitimate crossing. Initial generation still
clears the column through the build limit. Server teleports clear movement history and cannot grant it. The trip
survives save/load and repeated native Nether portal returns. Successful portal
callbacks validate the saved endpoint pair before the next safety check, including
legacy trips with no new earned-access marker. Descending below the roof ends the
current trip; death clears earned access. Other roof entries are also allowed without rescue teleports.
The private beam material requires its exact sprite and parameter signature, keeps
the core black after screen blending, and leaves existing beam profiles unchanged.
Sensor proxy entity IDs retain an immutable world anchor. Rebasing creates fully
initialized replacements and briefly keeps the identical predecessors, avoiding
the native render-frame gap between position packets and display-matrix updates.
The client regression checks every rendered frame, not just client tick endpoints.

The roof now gains low bedrock hills, plateaus and rare tapered spikes. Existing
roof objects move safely above the one-time terrain backfill, including mushrooms;
engineer-house roofs at Y127 remain intact below it. Only generated low terrain moves, using coherent seeded noise every
five ticks. Heights are computed on one low-priority worker, with nearby chunks
first; block changes and safe upward displacement stay on the server thread.
Pending motion stops as soon as no player remains above the roof, including
in loaded or forced chunks while players are underground.
Spikes and shaft columns remain fixed. Ownership persists with each chunk.
Initial roof backfill runs after chunk-accessibility callbacks, in resumable
two-millisecond batches. The nearest 3x3 roof-viewer neighborhood has priority;
every fourth tick advances the FIFO queue. Entity rescue uses a loaded-only
collision view and never requests a missing neighbor chunk from a load callback.
On the next dedicated-server startup, a persisted one-time pass processes stored
FULL Nether chunks before the native Done message and player admission. Region
headers and chunk status reads are bounded; partial and missing slots are skipped.
Each center validates a window of at most nine existing chunks. Adjacent windows
share retained native tickets in batches of at most 32 unique chunks, avoiding
repeated neighbor loads and per-center unload waits.
Already completed roof attachments are checked directly in stored chunk NBT,
avoiding unnecessary loads. Remaining FULL chunks use explicit native load
futures; the chunk-source task queue is drained within the startup budget.
Each window invalidates its outstanding callbacks on release, so a late unload
result cannot modify or fail a later window. Progress and the current stage are
written to the normal server log.
Red and brown mushrooms at the edge of a saved FULL chunk can move without an
adjacent FULL chunk: they provide no lateral support. Their neighbor notifications
stay inside loaded chunks; ordinary blocks and containers retain the conservative
boundary checks. The active startup center gets a bounded retry every 250 ms
after its existing neighbors finish loading, without changing normal retry or
ticket-expiration timing.
Native unload/save maintenance runs without chunk simulation. Each batch releases
its own tickets, waits for newly loaded chunks to unload, then waits for the native
region-storage save barrier before advancing the persistent cursor. An interrupted
batch safely resumes from its last checkpoint; processed attachments skip saved work.
An unresolved 60-second chunk operation aborts startup with an incomplete journal.
Roof variants spawn on the actual bedrock surface at light 0-3, including near
creative viewers, while spectators do not activate them. Their roof cap is
independent of underground monsters. Biome and fortress restrictions remain.
Darksts instead spawn in open air within ten blocks of a large seeded bedrock
spike; plain roof surfaces cannot spawn them. A versioned backfill repairs old
mushroom columns above either Y126 or Y127 bedrock and retries temporarily blocked moves.
Implementation and validation are described in [nether-roof-terrain.md](docs/nether-roof-terrain.md).

Roof variants use translated type names without automatic nametags; old generated
names are cleared on tracking/load, while player-applied names remain native.
Bedrock piglins retain visible armor over an invisible Silent body and use five
stone-break grunt clips at native ambient intervals. Darkst cancels the native
item-display half-turn inside each mesh, leaving rear tentacle offsets behind
the face. Cube UVs match native Ghast vertices with upright faces. Black holes use
ordinary mob-attack damage with armor, shields and the native hurt cooldown.
Active Darkst black holes also pull breakable blocks one cardinal cell toward their
current centre, into air only. Every eligible cell within the five-block damage
radius is selected each tick; outside it the per-cell chance is
`(5 / distance)^6 * (48 - distance) / 43`, reaching zero at 48 blocks. Geometric
skips through immutable cube shells avoid a full 97-cube scan per projectile.
One tick shares the moved-position set across all holes, so overlapping projectiles
cannot repeatedly move the same block in that tick. Only already loaded chunks
participate. The transaction preserves native block state, block-entity data,
container contents, scheduled block ticks, ore provenance and existing piston link
identities; failed writes restore the source. Future-world support checks refuse
moves that would break the source or a neighbouring attachment. Multi-block halves,
extended/moving pistons and machines with non-transferable position-indexed jobs
(drills, circular saw, cartographic scanner) stay intact. Fluids and occupied
destinations are never replaced. `validation/content-edge-darkst-block-pull.json`
records native transfer/rollback, no-drop, radial-sampling and projectile checks.
Each Hell Tower rod clears the loaded surface independently, including swept
ribbon steps; a rising wave immediately lifts covered segments above the ground.
Invermen use time-reversed recordings for all six Enderman sound events (17 clips).
Native voice timing, pitch and volume are retained; stare audio is sent by the
server for the interaction carrier, and ability teleports use the same reversed set.
Their meshes use native Enderman face geometry/UVs with inverted colors. Ranged
attacks require facing the target, work at close range and stop pursuit within 55 blocks.
Darkst voices, charge and shooting use sixteen half-speed, ring-modulated clips;
native Ghast charge/shoot level events are replaced as well as entity voices.
Hell Tower volleys start 200 ticks apart, with three shots spaced 21 ticks apart.
Fireball travel takes twice its former duration; warnings follow the same path clock.
Each of the seven rings has an independent 5-25 second attack timer. Its rods
follow one shared, staggered three-dimensional ribbon with a random 10-60%
larger windup. Translucent red laser segments telegraph the path for two seconds;
fireball volleys run independently and may overlap ribbon attacks.
Hell Towers and Darksts acquire and attack visible targets within 512 blocks.
Walls and unloaded chunks block sight without triggering chunk loads. Emitted
projectiles remain independent after sight or the owner is lost. Towers approach
faster with native flight control, continue facing the target, and do not retreat.


With `keepInventory` disabled, native player death drops (inventory, equipment, cursor, crafting contents and vanilla death XP) go into an invulnerable native mannequin corpse. Right-clicking releases that loot once with vanilla item scatter. `keepInventory` retains normal vanilla behavior. Corpses use the player's profile and a lying pose, fall normally, and reject damage, `/kill` and vanilla void destruction.
Roof deaths retain their Nether position and roof fallback floor. Roof rescue
only moves living unauthorized players; it does not relocate corpses or other entities.

The player's last safe grounded position is a persistent attachment copied through respawn. Each corpse also retains that fallback independently of the owner. Void deaths and corpses falling below the world return to the saved safe floor, even across dimensions; an invalidated floor uses a nearby safe surface or the world spawn. The database is `<world>/govnoshevanie2/corpses/`: one compressed NBT record per uncollected corpse, written via atomic replacement. Inventories are not stored on mannequins. Claiming removes the record before releasing loot, so repeated interactions and stale entity saves cannot pay twice. A metadata index recreates missing mannequin handles when their chunks load, without permanently loading corpse chunks.

Corpse reads and writes resolve the current server registry access. This keeps
vanilla and generated enchantments serializable after Nexus registry publications,
including enchantments on visual equipment and inside nested containers.

Operators can use `/corpse list [player]`, `/corpse locate <UUID>` and `/corpse bring <UUID>`. Owner names work while offline; `bring` can recover a corpse from an unloaded chunk. `/summon gv2:player_corpse` creates an empty protected mannequin through the shared summon helper.

## Story journals and mechanism instructions

Smiths also keep one persistent random knowledge-book offer for the mechanism heart or miner core, costing 2–16 copper ingots. These two recipes require the matching book before crafting. The reactive spyglass unlocks after obtaining a transforming lens; the orb recipe after a serenotenous shard; the living drill after an orb. These three discoveries use native `inventory_changed` advancements. Existing players lose unqualified former automatic grants once; already completed discoveries and qualifying carried items remain valid. Recipe migration markers survive death, so later logins retain knowledge-book recipes. All custom villager trades work for every villager biome type, including with the trade-rebalance experiment enabled.

The server example enables minecart improvements and villager trade rebalance. Seed `7174113392652596466` has ordinary plains at `(0,65,0)`, verified in the actual 26.3 server; the remote world's spawn is set there. Russian MOTD characters are written as Java-properties Unicode escapes.

All 16 native village chest loot tables add the alchemist journal and engineer's notes after vanilla loot. Each journal has independent chances/history: 100% before first acquisition, 0% while carried (including the menu cursor), otherwise 10%. Both histories persist through death. Opening and player breaking use the same bonus path; null/hopper access preserves a pending decision for the first player, including across container saves. Full containers emit the bonus without replacing existing stacks. Cursor pickup records acquisition immediately. The engineer's notes use translated black/red/white text and a gray second-page note. Librarian and cartographer offers guide players from the lens to the ore-biome explorer map and the second research journal. The cartographer returns journal I after purchase.

The TAB display reuses the Skywars heart font/layout and adds a numeric ping column plus translated 5-second, 1-minute and 15-minute TPS averages. Names have no rank prefix or suffix. Numeric ping uses Grim's existing end-to-end transaction RTT in milliseconds, without new probe packets or vanilla's zero-initialized smoothing. Pending or stale transaction samples display a dash; without Grim the native estimate remains available. Player displays update once a second and connection samples clear on disconnect. Native heart/ascii textures are reused without duplicate image assets.

TAB names are white in the Overworld, orange/gold in the Nether and purple in the End. Native initial player-list entries include the color; dimension-change and respawn callbacks immediately update existing observers without additional tick polling. Health, ping and chat formatting are unchanged. Native packet checks are recorded in `validation/content-edge-tab.json`.

Armorers, toolsmiths and weaponsmiths keep one random instruction offer for one copper ingot. Instruction screenshots are loaded from src/main/resources/data/govnoshevanie2/map_images/magnetic_generator.png and storm_safety.png; images are resized to 128x128 and converted to the native map palette. /reload refreshes existing copies; their native map data is locked.

The mechanism heart, miner core and living drill all conduct copper power. The drill does not require energy. Pistons can move lodestone and up to 256 blocks, and refuse moves into unloaded destination chunks.

Ordinary and phantom miner cores and circular saws automatically insert loot only
into native copper chests on their circuit, nearest available chest first.
Weathered, oxidized and waxed chest variants remain valid destinations. The living
drill uses only the copper chest directly in front of it. Full or absent copper
chests leave the remaining loot as ordinary dropped items; ordinary chests,
barrels, furnaces, shulker boxes and container entities receive no direct machine
output. Native hopper access and manual container use remain unchanged.

The miner skips water, lava and bubble columns, and advances after a refused native break. Two water/lava cells immediately above its target reduce mining speed to one fifth. Its full-bright cyan laser with colored bloom connects block centers, has no shadow, and interpolates target changes over five ticks. Instruction maps describe generator output in aqua, non-italic lore: magnetite supplies 25 energy for five ticks per connection, and lightning supplies 1000 for each eight-tick rod pulse. Disconnecting lodestone supplies no energy; native piston completion supplies a single pulse per connected circuit, including when moving along several copper contacts.

Productive miner-core work plays `sounds/drill_ambient.ogg` at pitch 1 every 30 ticks. The mono sample lasts 1.65 seconds and has complementary 150 ms start/end fades, so successive 1.5-second repeats overlap smoothly. Idle cores do not schedule more samples; the last sample finishes naturally. Each warning sphere plays `sounds/creaper_charge_sphere.ogg` once at its center when created.

Copper doors and trapdoors remain conductors but ignore circuit voltage, including power forwarded through their support blocks. Ordinary redstone still operates them. Receiver state changes retain the circuit's power calculation, so five-tick pulses hold steady and redstone torches and lamps follow native delays.

Custom mechanical blocks conduct network energy without powering neighboring redstone. Comparators read their local voltage as `min(15, floor(voltage * 15 / 1000))`; cached comparator endpoints update when this value changes, including changes between two positive voltages. Vanilla copper conductors retain their full redstone output.

Vanilla pearl lore uses a plain Polymer overlay, preserving the native registry entry. A server-only overlay would remove ender pearl from the client ID table and shift later item IDs (including written books and lodestone).

## Copper shapes, stacks and drill timing

Non-oxidized, exposed and weathered copper shapes conduct, including waxed variants. Fully oxidized copper breaks the circuit. Copper torches, lanterns and chests do not conduct; containers still work as network I/O. Slabs, stairs, doors and trapdoors connect only where their faces overlap with positive area. Bars use their connected sides and vertical ends, and chains use their axis ends. Wax prevents electric contact damage. Hearts, miner cores and living drills also conduct.

Each grate passes at most one point per tick, shared across all consumers and branches. Parallel grates add capacity, and an unrestricted copper path bypasses their limit. Unlimited copper regions are compressed when topology changes; ordinary ticks do not simulate current through every wire. Geometry and network membership persist through unloading and restart.

Laser exchanger branches share one heart, but still need an unbroken conducting path to it. Fully oxidized copper at either endpoint disconnects the remote branch; clean and wax that connector rather than adding a second heart. Native remote generation, sticky push/pull, oxidation and recovery are covered by `python scripts/check-content-edges.py laser-magnet`.

Requested stack families use native `MAX_STACK_SIZE=64` defaults, synchronized through Polymer, including creative inventory slots. Beehives and bee nests also stack to 64; bee contents and all other components still have to match exactly. Wolf armor keeps stack size 1 and durability because the native client rejects damageable items stacked above 1. The 97 native crafting stair recipes that produced 4 now produce 8 through explicit JSON overrides in `data/minecraft/recipe/`. Stonecutting and slab recipes retain their vanilla outputs; count-1 waxing recipes stay unchanged. Recipe-book displays use the native recipe data. Brewing also uses a native datapack recipe (`govnoshevanie2:obscene_ball`).

Living drills show native destruction stages on every ore in their patch as a timer until the next loot cycle. One drill sends the shared patch animation; stages reset after production and clear when the fixture is removed or unloaded. Visual packets have a separate bounded budget so they cannot consume production work allowance.

`storm_safety.png` is a 128x128 native-palette map image with adaptive error-diffusion dithering. `scripts/convert-map-image.py` prepares replacement screenshots with the same palette.

The full offline build and dedicated-server probes passed. Native checks cover stack defaults, stair outputs, copper geometry, grate flow, saved state and 256-block piston push/pull limits, including lodestone retraction and unloaded destinations. A real 26.3 client checked 64-item stacks, durable wolf armor, the instruction map, eight simultaneous ore cracks, their clearing and their restart from stage 0. Reports and captured frames are in `validation/mechanics-*`, `validation/copper-shapes.json` and `validation/piston-rules.json`.

## Mining, moving lodestone and native limits

Miner cores use the appropriate unenchanted diamond tool, advancing block damage once per paid work tick. Stone takes six ticks with a diamond pickaxe. Block progress is shared between cores in a transient chunk attachment and cleared on replacement. Native destruction stages show current damage. A core joined to a heart circuit loads every chunk intersecting its 7x7 work area; an unconnected core does not.

Active living drills own persistent tickets covering their complete natural ore patch and its observed border. Missing frontier chunks get temporary discovery leases. Valid patches survive restarts and share ticket anchors between drills; removing the final owner releases them. Ticket changes are processed four at a time per level tick, with no total ownership cap.

Lodestone remains a native server lodestone. Immediately before a piston event, clients receive a movable Polymer state with the vanilla lodestone model. The native client creates and interpolates its own moving block entity for extension and sticky retraction. The packet-only visual block is never placed into the server world and has no item or entity.

Magnetized compasses follow a persistent lodestone identity through piston pushes and pulls.
Carried stacks update in their native inventory tick; stored stacks resolve their target when used again.
A replacement lodestone at the old position cannot steal an identified compass. Laser exchanger
links and wireless redstone slots move atomically, retaining links during network rebuilds.

Drowned have a native spear combat goal for distance-scaled spear equipment. Their ordinary
daytime target restriction is preserved: daylight land targets are ignored, water targets remain valid.

The server movement-speed attribute cap and native player, flying-player and vehicle moved-too-quickly thresholds are removed. Collision checks, finite-coordinate validation and Grim remain separate. Direct melee knockback uses the unmodified vanilla implementation, including its horizontal direction, grounded lift and knockback resistance. This patch does not assert movement compatibility for mounts, elytra or riptide.

Stored enchantments can exceed 255 on the server and in saved items. Vanilla clients reject larger component levels, so their wire view is clamped to 255; Polymer retains the original server component for inventory and creative roundtrips. Enchantment definitions keep their vanilla-compatible declared max level, including ordinary `/enchant` command rules. Obscene balls now stack to 64.

The magnetic-generator instruction was resampled to 128x128 with adaptive dithering and the exact native map palette (166 colors).

## Cartographic scanner, anvil and crimson skeleton

Scanner surface profiles are read asynchronously without loading their terrain chunks. A delayed profile no longer blocks later ready pixels within a bounded lookahead; saved progress remains the fully traversed radial prefix so restart cannot skip gaps.

`cartographic_scanner` is a full cube and a 10-point copper consumer. Attach a native item frame containing an unlocked, filled map of its dimension; the scanner chunk must overlap the mapped area. It samples up to 20 previously blank pixels per paid tick in radial order outward from the scanner's own pixel on the map. The origin and radial progress persist; older center-based progress restarts its traversal while retaining already painted pixels. A shared compact offset table avoids sorting or retaining an order array per machine. Missing chunks are generated asynchronously, with two requests in flight and a bounded cache of 64 recently sampled chunks. Progress is saved with the copper network. Finished maps, missing frames and unpowered scanners do no work. The smith's random recipe-book pool now includes its recipe. Placeholder textures are `textures/block/cartographic_scanner_top.png` and `cartographic_scanner_side.png`; the latter also covers the bottom. `sounds/cartographer_loop.ogg` has a 202-tick loop, with an explicit stop when work ends.

Anvil renaming is free, including the rename portion of a combined operation. Other operations charge the experience points required to reach their native level price from level zero: a price of 10 costs 160 XP at any current level. The native level-40 restriction is removed. The native anvil screen retains its required level; the server checks and charges the equivalent absolute XP on pickup. Free renames have no displayed cost. Paid result previews show the exact absolute XP price in their tooltip; the native high-cost label points to that tooltip. The server synchronizes the real native level requirement (with an affordability-safe projection above the signed-short wire range) so an unaffordable click cannot predict a fake XP deduction. Preview price lore is removed before normal or shift-click pickup.

Compatible anvil enchantments preserve the higher existing input level, including stored books: Sharpness 1000 + 200 produces 1000 in either order. Native compatibility and item applicability still apply. Normal equal-level upgrades retain their vanilla caps (doubled on advanced armor); an existing higher level is never clamped down. Legacy loot migration runs on inputs before merging; newly combined high-level results are marked current before native snapshots, without inventing a mob spawn distance. Native merge, pickup, XP, stack-consumption and item-codec checks run with `python scripts/check-content-edges.py anvil-enchants`.

`/summon gv2:crimson_wither_skeleton` guarantees the 60-health variant; ordinary wither skeletons roll its persistent 1% selection once. Its old custom head and crimson equipment textures are retained, together with native skeleton AI. Seven attack patterns rotate every five seconds while targeting a survival player. Circles charge for 32 ticks, aligned with the rise in `sounds/crimson_attack.ogg`, then inflict 7 damage and Wither II for eight seconds inside their cylinder. The sixth pattern emits 20 triangles, or 60 circles. The extra drop is `crimson_heart`, whose original model and texture are retained.

Recipes in `recipe/vanilla` use individual native inventory advancements, unlocking after any input ingredient is discovered. Existing players are migrated once, including their currently held ingredients. The smith's three distinct additional knowledge books choose between the heart, miner core, scanner, conveyor, laser exchanger and the complete wooden voltmeter family; these recipes remain book-gated.

The unloading-frame recipe unlocks on obtaining leather or a hopper. A separate one-time login migration removes its former unconditional unlock from unqualified players, preserves completed discovery, and recognizes either ingredient already held. Ore smelting and blasting remain available immediately.

Вертикальные конвейеры проверяют фактический путь предмета: печь может перекрывать его сбоку от блока ленты, а не только стоять прямо над ним. Проверки используют форму столкновения и не загружают чанки.

Shift+ПКМ карандашом в основной руке с картой в левой удаляет ближайшую к игроку карандашную метку этой карты. Остальные значки сохраняются; удаление сохраняется после рестарта.

ПКМ карандашом по карте в рамке или публичной проекции ставит метку под курсором; Shift+ПКМ удаляет не более одной карандашной метки в радиусе трёх пикселей. Учтены поворот рамки, все крайние пиксели и копии изменённого масштаба. Проекции обновляют значки для текущих и новых зрителей. Старые метки читаются из прежнего формата сохранения.

Большая карта привязывается к выбранной грани блока под прицелом в пределах прежних пяти блоков, включая стены, пол и потолок. Позиции рамок соответствуют ванильной сетке. В воздухе сохраняется прежнее размещение. Короткий луч использует только загруженные чанки. Каждая исходная карта отображается в полном разрешении 128×128 без уменьшения сетки; пустые клетки не создают рамок. Построение выполняется небольшими порциями, временные ID карт возвращаются в общий пул при закрытии.

У всех ванильных видов скелетов оружие повторно согласуется с ванильным ИИ после загрузки. Лук в любой руке означает дальний бой; при выборе 60-процентной роли ближнего боя лук заменяется мечом и убирается из второй руки. Возле центра такой скелет получает деревянный меч. Выбранная экипировка не перебрасывается после перезагрузки.

## Blood tools and connected devices

Crimson skeleton loot now guarantees a skull and a material heart, plus 32–64 coal and 8–16 bones, increased by Looting. Its native experience reward is 500.

Hold use with the blood wand to begin after 20 ticks, creating one warning circle every two ticks around the mob or player nearest the aim point (within five blocks). The ray follows loaded terrain without a fixed range cap. Each circle costs one of 5000 durability and retains the firing player's weapon/enchantments. Power adds one damage per level; Flame burns, Looting affects native loot functions, and Knockback adds 0.75 upward velocity per level. Incoming damage while using is multiplied by `max(1, 5 - 0.5 * Efficiency)`. Normal durability enchantments and Vanishing are supported through native enchantment data. Player circles use a projectile damage type that respects armor/protection and bypasses damage cooldown.

Mending I costs two XP per durability (four times vanilla). Its native enchantment effect scales repair efficiency linearly with enchantment level: II repairs one durability per XP and IV repairs two. A saved half-durability credit on the item handles small orbs, including odd levels; full repair returns unused whole XP.

Conveyors are six-direction full cubes requiring at least one energy point without consuming it. They apply native velocity, clear lateral inertia on turns and lift/lower items on vertical sides. Laser exchangers persist undirected endpoint pairs and merge the existing copper graph, requiring only one heart. Only endpoint/network chunks receive tickets. Nearby virtual ray segments follow each observer's tracking range; no midpoint chunks are loaded for rendering, and native depth hides the beam behind terrain. Wooden voltmeters use native standing/wall signs, read only their supporting block, and keep an allocation-free 100-tick min/max/average window. Unchanged readings do not resend sign text. Electrical contact excludes item entities.

Conveyor placement follows the clicked support face, independently of camera tilt: floor-up, ceiling-down, wall-outward. At an upward column capped with a horizontal belt, the riser and cap share a native-velocity handoff: riders first clear the top edge, then move inward onto the cap and follow its arrow. If the outgoing lane overhangs the incoming side, a collision-checked slide around a free corner avoids its underside. The handoff neither teleports entities nor loads neighboring chunks, and ignores unrelated stationary items beside the cap. `scripts/check-conveyor-cap.py` exercises real item/mob ticks from the foot of the column, all four exit directions, side/corner approaches, both belt-processing orders and native placement for all face/camera combinations; reports are in `validation/conveyor-cap*.json`.

A backed-up cap keeps incoming items beside its edge until the resident moves, merging compatible stacks through the existing queue helper. Stopping at a full horizontal port clears both horizontal velocity components, including sideways velocity inherited from a lift or turn. Native item ticks verify a blocked output followed by reopening, differently named items, and a 60+10 stack handoff without exceeding 64 or losing the remainder. `scripts/check-content-edges.py` also checks overlapping scepter stuns and removal cleanup, advanced-armor swaps and actual steel anvil repair, and barrel/shulker piston movement while native feeder/output hoppers transfer items. Compact results are in `validation/content-edge-*.json`; the conveyor baseline deliberately records the reproduced pre-fix failure.

Reachable container inputs are tried before stopping an item behind another queued stack. A full ingredient slot therefore cannot starve the other input of a steel factory; existing queued items retry automatically as space becomes available. Waiting stacks advance to the input lip so the preceding belt can deliver another ingredient. The native regression is `python scripts/check-content-edges.py conveyor-factory`.

A horizontal conveyor prioritizes the container physically in front of its riding item over a lower container's top port. Native hopper pickup cannot steal an item being offered to that container, including a partial stack waiting at a full furnace. Removing the belt or destination releases the item immediately; direct hopper outputs and extraction of finished furnace products remain available. `python scripts/check-content-edges.py conveyor-furnace-hopper` covers both furnace heights, all four horizontal directions, ordinary/enhanced hoppers and either processing order, with exact item conservation.

Audible sound events registered in the mod namespace emit native `ENTITY_ACTION` vibrations at their source through both positional and entity-attached server broadcasts. Recipient-only lifescoper and phaseleon sounds explicitly use the same path, with entity/tick deduplication. Each active work-loop block emits once every 20 game ticks independently of audio recipients; idle blocks stop emitting. Dragon flight uses native takeoff/exhaustion actions and `FLAP` for each audible wing beat. Other mod actions that reuse vanilla audio emit their corresponding native interaction, teleport, block-change or explosion event. Ordinary vanilla audio is unchanged. Wool occlusion and sensor range/filtering remain native. `scripts/check-content-edges.py sound` verifies all 24 registered mod sounds, actual lifescoper use and held dragon flight, work loops with no players, quiet/wool cases, both sensor types, a resonant-creeper blast and hopper-enhancer installation; results are in `validation/content-edge-sound.json`.

Автоматическая загрузка печей конвейером и выходом механизмов распределяет предметы по назначению независимо от стороны: топливо — только в топливный слот, сырьё — только при наличии рецепта этого устройства. Проверка использует собственный ванильный кеш рецептов печи, коптильни или плавильни, включая рецепты датапаков. Если предмет одновременно является топливом и сырьём, приоритет у топливного слота; при заполнении остаток остаётся снаружи. Выходной слот не используется. Ванильные воронки сохраняют свои правила сторон.

The old packager transfers native container contents, preserves slot positions and item components through saves, requires an empty compatible destination, and rejects nested packagers. Its recipe unlocks from any ingredient. The resonator unlocks from the crimson heart: a recipient-only white pulse advances ten blocks per tick in a 10-degree cone up to 200 blocks, queries only loaded sections with metal palettes, and fades after the scan. Its base native cooldown is five seconds. Efficiency gives +10% recharge speed per level (100/(1+0.1*level) ticks, rounded up), Power extends each ore layer by 40 ticks per level, and Sweeping Edge widens the cone by three degrees per level. Native Unbreaking and Mending work normally; Mending remains obtainable through the anvil only, while the other four enchantments are available at the enchanting table. Edit `tags/block/resonator_metals.json` to change detected blocks; `textures/item/resonator.png` is a placeholder.

Nether portal links now also live in overworld SavedData, including shared one-to-many pairs. A saved player route takes precedence; otherwise the paired endpoint nearest the scaled position is selected. Endpoint chunks begin loading during the native portal charge. Shape validation and the actual transition still use vanilla processing. The necromancer notes reuse the existing per-player village journal discovery and chest refill rules.

## Parallel tick compatibility review

Region and dimension ticks remain on the server thread. [Folia](https://github.com/PaperMC/Folia/blob/ver/26.3.x/README.md) provides a region scheduler and ownership model in its Paper fork and requires explicit plugin support. [DimensionalThreading](https://github.com/WearBlackAllDay/DimensionalThreading) is an older Fabric experiment without verified 26.3 support. [Ruthenium](https://github.com/BaconCat1/Ruthenium) is an archived experimental region-threading project, not a compatible production dependency.

A direct executor around `ServerLevel.tick` would bypass this mod's server-thread guards for ore provenance and copper topology and race shared item, effect and work-budget state. Parallel ticking also needs coordinated portals, global services, network ownership and compatible Polymer/Lithium/Ledger/Grim hooks. Those architecture changes are not enabled by this patch. C2ME continues to parallelize chunk work rather than region ticks.

## Local LAN gateway

`start.bat` advertises the local server using Minecraft LAN multicast announcements. Its local-only `server/config/govnoshevanie2/local-redirect.json` redirects every exact username except `BaffledHedgehog` to the hosted endpoint before local resource-pack configuration. Server/native-client probes cover the exact-name exemption, transfer packets, three distinct stable book offers for all smith professions, and native level-10 display with a 160-XP charge. The destination already accepts native transfer connections. The local whitelist is disabled so joining players can reach the redirect. Disabling or removing the redirect configuration leaves the content mod inactive as a gateway; the hosted server does not receive this local configuration.

The launcher copies the hosted MOTD from the local configuration into Java property Unicode escapes, applies an available newer local build through the existing deployment helper before startup, and stops its bounded multicast job when Java exits. It never deploys or restarts the remote server. The broadcaster uses the native LAN announcement protocol because LANBroadcaster's plugin build does not run on Fabric.

## Разгружающая рамка

`unloading_frame` crafts shapelessly from a frame and a hopper accelerator. The slower `slow_unloading_frame` uses a frame and an ordinary hopper. Both unlock for new and existing players on obtaining leather or a hopper, and keep native six-sided placement, filtering and removal. The slow variant unloads one item per tick and waits for its output conveyor to clear; fast frames retain stack output. Mixed variants share the source fairly without sending a fast batch through a slow frame.

На контейнере рамка выгружает наружу один стак за тик без питания. Пустая рамка принимает любые предметы, вставленный предмет фильтрует только тип, независимо от имени, чар и других компонентов и сам не расходуется. Двойные сундуки и ограничения сторон контейнеров обрабатываются общим `MachineInventory`. Заблокированный выход или отказ регистрации предмета не расходуют содержимое. Метка и время следующей операции сохраняются в Fabric attachment; выгруженная рамка не работает и не создаёт пачку предметов задним числом при возвращении. Глобального поиска рамок и загрузки соседних чанков нет.

## Ускоритель воронки

Отложенная установка моделей обрабатывает фиксированную порцию очереди за тик.
Вложенная загрузка новых воронок и повторные попытки для ещё недоступных чанков
остаются до следующего тика, без изменения обходящегося списка и загрузки чанков.
Регрессия: `python scripts/check-content-edges.py hopper`.

`hopper_enhancer` переносит старые название, описание, обе текстуры и модель. Крафт `232 / 313 / 232`: 1 — воронка, 2 — золотой слиток, 3 — блок редстоуна. Рецепт открывается при получении любого из этих материалов. Для установки используйте Shift + ПКМ по верхней стороне воронки; повторная установка не расходует предмет.

Ускоренная ванильная воронка передаёт до одного стака наружу и забирает до одного стака из верхнего контейнера за тик. Лежащий сверху предмет подбирается первым доступным нативным тиком; при касании области сбора весь доступный стак подбирается сразу, включая тик после выгрузки. Подбор при касании не запускает дополнительную выгрузку. Стороны контейнеров, заполненность, компоненты предметов и блокировка редстоуном по-прежнему учитываются. Частичная передача расходует только реально перемещённое количество. Модель прикреплена к чанку через Polymer и не нуждается в отдельном тике. Улучшение сохраняется с block entity; при разрушении воронки выпадает один ускоритель. Регрессия подбора проверена с Lithium: `validation/hopper-pickup.json`.

## Steel production and factory logistics

The steel factory accepts coal and iron in two 64-item slots. It consumes 200 network energy every tick for 200 continuous ticks, then ejects one steel ingot while consuming two coal and one iron ingot. A power gap resets progress without consuming materials. Its recipe is in the smith knowledge-book pool; steel unlocks the equipment recipes through a native inventory advancement. Steel tools, spear and armor retain netherite attributes with 30% greater durability and iron enchantability. The bow takes 30 ticks to draw and scales native launch velocity by 2.5 without changing base arrow damage. The unbreakable rod has a cast texture; the banner-compatible shield has 1700 durability and uses six iron plus one steel ingot. Only the steel shield blocks explosions. Renaming in an anvil explicitly disables italic on the resulting name.

Conveyor-fed crafters require a sample in every enabled slot, with unused slots disabled. Incoming stacks fill matching slots evenly; native crafts run immediately, up to 64 per game tick shared across all inputs. One sample remains in every enabled slot; output follows the crafter front chosen by the player. Conveyor input and automatic resumption preserve its full orientation, including the roll of vertical placements. Mechanical blocks carry network energy without emitting redstone; vanilla copper conductors retain their 15-strength output. Conveyor items use their native despawn timer and queue behind other items; native merging is allowed on the same belt, including blocked vertical belts and inactive belts; different belts retain their merge boundary. Unloading frames extract furnace results and their accumulated experience, retain their filter, and pause above a belt containing more than four items. Their world arrow uses one attached Polymer display.

Energized conveyors also retry a previously conveyor-fed crafter at their local output positions, even with no incoming item. A full grid can resume after an oxidized wire is cleaned; an offered item that cannot fit does not change the crafter orientation. The shipped input-face attachment remains only as the persistent marker that conveyor automation may resume this crafter. Both insertion and resumption share native recipe execution, the per-tick craft budget and the planned-layout guard. `validation/content-edge-crafter.json` covers actual circuit disconnection/restoration, 9x64 redstone yielding 63 blocks plus nine retained samples, blocked offers, normal redstone and enabled-empty layouts. `validation/content-edge-crafter-orientation.json` covers all 12 orientations and six input faces, native batch output, rejected inputs, resumption, later player rotation and native animation ticks.

Item merge queries discard unrelated item kinds before constructing candidate lists. Conveyor-boundary checks run only after native owner, capacity and component eligibility pass; they do not cache world state or alter despawn/merge boundaries. `validation/item-merge-optimization.json` compares a fixed native rejected-pair workload before and after the change; `content-edge-merge.json` retains same-belt, inactive-belt, cross-belt and component regression coverage.

Any sculk shrieker connected to a heart-backed copper network captures explosions within ten blocks. Silk Touch drops its ordinary item; player and dispenser placement always disable Warden summoning, including items carrying the legacy natural-state component. Natural world blocks retain their vanilla summoning flag. Each capture supplies `100 × explosion strength` energy on every tick of its 20-tick pulse. Repeated nearby explosions change the fixed-width blue bloom ray towards orange after twenty captures. Master smiths sell its instruction map; replace `src/main/resources/data/govnoshevanie2/map_images/explosion_generator.png` with a 128×128 image. Mechanical blocks are insulated conductors through `tags/block/insulated_mechanisms.json`.

Native server reports are in `validation/factory-*.json`. The render fixture checks steel equipment, the frame arrow, warning circles over glass and depth-occluded bloom rays with a real client. Warning circles use a private depth-checked outline mask and smooth post composite, so they do not write scene depth or erase translucent blocks. There is no circle coverage dithering. Working-machine audio uses real-time overlap and explicit stops when work ends.


## Laser bloom validation

Link rays use a fixed physical cross-section and a wider invisible raster proxy.
Their filtered white core blends into the local underlay according to coverage;
weak coverage never forces an opaque red or yellow pixel. Bloom radiance is
square-root encoded between native RGBA8 targets and decoded before filtering,
so distant light is not rounded away by successive blur passes. Material matching still requires
the private sprite and tint; ordinary scene colors never select bloom by brightness.
`python scripts/check-laser-bloom.py final` runs a real client on a private desktop,
checks continuous core luminance against its local underlay, glass/opaque occlusion, unrelated-source masks,
and native thunder audibility at 999 blocks. `--vanilla-renderer` selects the
vanilla pipeline; the default uses Sodium. JVMs stop and drain Ledger after each run.

## End update and item changes

Unreachable shale generates only in the four outer End biomes. Each eligible chunk gets 20 deterministic candidates at uniformly chosen heights from the world floor to the chunk's highest surface; a separate 1-in-40 gate keeps candidates forty times rarer than the original generation. Each surviving successful attempt places one or two connected End-stone ore blocks, with separate deposits kept apart. Player mining and miner-core work schedule a three-tick swap with loaded End stone within 20 blocks; piston push/pull attempts also trigger a swap. Immediate breaking, drilling suspension and TNT can win without starting a teleport. The ore retains native Fortune, Silk Touch and diamond-style XP, and preserves natural/placed provenance when it moves.

The dragon chestplate uses iron armor attributes and repairs only with Unreachable Gem. Sprint and hold jump after pressing it while airborne to spend up to 100 acceleration ticks; a jump held from the ground does not activate it. Releasing jump pauses acceleration, and another airborne hold may use the remaining reserve. Charge restores one tick per grounded tick, including while sprinting. Full exhaustion locks acceleration until all 100 ticks return. Each boost start adds one vanilla jump-strength upward impulse and one dragon growl alongside its breath sound; held acceleration plays a wing flap every three active ticks. The shared Grim movement gate also covers charge-consuming chestplate ticks, using a server-written thread-safe UUID snapshot; pausing, exhaustion and landing revoke it on the next non-boosting tick. The equipped-only HUD shows one 16-pixel icon and an integer tick count: red while locked, light purple while available. Fall protection lasts through landing, even after the charge runs out. Legacy End Ship Elytra frames migrate once to the chestplate, tracked by persistent marker claims.

Grim movement prediction, movement-only packet checks, vehicle heuristics, velocity enforcement and corrective setbacks are disabled. Combat and general packet checks remain active; native teleport acknowledgements remain intact. Block-placement decisions use the native server path. Real-client checks covered 36 corner placements, dragon flight and landing, and 80 ticks of native experimental minecart movement up to 2.56 blocks per tick with no movement corrections. This does not establish compatibility for every other mount, elytra or riptide scenario; details are in `validation/end-update.json`.

The native End fight restores destroyed spike crystals after 400 game ticks, saves pending deadlines, keeps its exit portal active after the first native fight scan, and excludes phantom dragons from fight ownership. A real-clock deadline saved with the End starts a complete native resurrection ritual 120 minutes after each main-dragon victory; it survives server restarts and restores the pillars, their crystals and one new main dragon. A due automatic ritual temporarily uses the normal arena ticket even while online players are elsewhere; empty servers remain paused. Manual rituals take precedence. Existing defeated arenas start their first deadline on upgrade. A native landing approach is scheduled after 60-90 airborne seconds even with all ten crystals alive. Charges keep their existing cooldowns, use targets within the native 150-block limit, and wait for strafe/takeoff to finish. The real dragon occasionally charges, launches eight non-self-colliding fireballs, summons dragon-immune endermites while sitting, and creates disposable flight/charge-only copies on takeoff. Console-only native probes exercise these paths and restart recovery.

Item descriptions default to aqua without italics; explicitly colored spans retain their colors. Existing engineer journals refresh their research page when read. Voltmeter descriptions have two lines, including translated poplar variants. A timed-out obscene ball becomes the existing drilling suspension in the same item entity; suspension item entities have unlimited lifetime and reject damage, fire and explosions.

Frames sharing one container divide one stack per second between eligible outputs, rotating odd remainders and single items. Filters compare item type. Sided extraction, furnace output/XP, blocked exits, conveyor backpressure and double chests remain native/container-aware. The steel factory has no GUI: conveyors and all native hopper variants feed its two input slots. Its roof and bottom use the same unlit top sprite. Steel shield UVs are checked against the native 26.3 shield layer.

Player pearl restoration reuses an already-loaded projectile with matching UUID and owner, avoiding duplicate registration and stale saved ghost entries. Other occupied UUIDs are left intact. Remote profiling on 2026-11-30 found G1 pauses up to about one second under a 5-GiB process quota (4-GiB heap); the captured chunk-lighting/storage allocation paths are native/C2ME, not a proven project tick bug. The separate reported two-second stalls are not declared fixed. Remote settings were not changed during this update.

LSS 0.24.0 supports `far_players.distance.max_blocks` in `config/lss-server-config.yaml`: 3000 enables a three-thousand-block radius, 16384 is the supported maximum. Compatible clients must enable far players; zero client limits use the server limit. This changes distant player models, not simulation distance. See the [tagged LSS settings reference](https://raw.githubusercontent.com/VoX/lod-server-support/v0.24.0/docs/reference/settings.md).

Map scanners draw 20 pixels per active work tick. A bounded cache keeps native surface colors, height and water depth for all five map scales; block changes invalidate the affected columns. Completed profiles persist in the native dimension folder under `govnoshevanie2/map_surface`, so cached terrain does not need to be loaded again. Existing FULL chunks receive one resumable background backfill from saved chunk NBT, without terrain loading or generation.

Pencils recolor only the aimed line on either face of every native sign family, preserving filtered text, glow and the other rows. Bag projections support walls, floors and ceilings and keep their temporary player pointer outside persistent source maps. Scope targeting includes players, mannequins and all three custom mob variants; the Resonant Creeper preserves its client-only invisible body while receiving a private scope outline.

Packagers skip all shulker-box items during future packing, leaving them in their source slots. Ordinary contents still pack and unpack normally, including to and from placed shulkers. Existing packaged shulkers can still be unpacked. Delayed Grim block repairs now check the recipient dimension both before reading a captured world and again before sending its blocks. Native and real-client reports are in `validation/map-surface-cache.json`, `packager-shulkers.json`, `scope-entity-types.json`, `piston-client-movement.json`, `furnace-click-sync.json` and `grim-dimension-resync.json`.

## Distance equipment and stack safety

Ordinary supported vanilla mobs scale their visible equipment in the Overworld and Nether; the End and other custom variants retain their own rules. Phaseleon zombies and crimson skeletons now receive equipment too, including a one-time migration for existing saved variants; their fixed XP and special combat rules are preserved. Distance is sampled once on initial spawn. Generated armor has a linear chance of one percentage point per500 blocks from (0,0), reaching100% at50,000. Material progression uses half the distance (iron around20,000 and netherite around100,000), with wider downward/upward variation. Forty percent of generated sets roll their slots independently, allowing mixed materials. Native enchanting power still reaches30 at10,000. Above-native enchantment levels use a cubic distance gate: an always-available one-in10001 nearby tail grows towards certainty at100,000; useful charge/loyalty limits remain intact. Enchantment levels keep the original progression through 100,000 blocks (including the 20-30 range there), then rise linearly from that saved-roll endpoint to 1000 at 30,000,000 blocks, remaining capped at 1000 along the diagonal too. Beyond 100,000 the random spread only shrinks towards the cap; Quick Charge and Loyalty retain their existing operational limits. XP scales from actual equipment, while native Looting and preserved player equipment remain in effect. Default equipment drop chance rises from 8.5% to 15%; generated damageable drops retain at least half durability, with the existing chance of a completely undamaged drop. Rare replacements gain one percentage point per 1,000 blocks outside the End; natural Ronin replacement has the same base one-percent chance and distance bonus in every dimension, including the End.

Existing supported mobs migrate once at tracking start using their saved spawn distance and roll, matching only enchantments generated by the old curve and preserving guaranteed player-supplied equipment. New gear stores distance and curve version in native `custom_data`. Unmarked legacy loot is eligible when any normal or stored enchantment exceeds X; all its enchantments are then reduced via the inverse old average curve followed by the new curve, never upgraded. A version marker prevents repeat conversion. Login repairs inventory and ender-chest contents; loaded dropped items and changed menu/cursor stacks repair on access. Nested native containers, bundles and charged payloads are copied without losing slots, counts or bundle selection. Traversal is bounded per event; deeply nested leftovers can repair when accessed separately. No global chest/world scan or chunk loading is needed. Verification: `python scripts/check-content-edges.py mob-enchants`.

Anvil combining consumes one item from stacked books/equipment while renaming preserves the whole stack. Jukebox automation admits one disc and preserves legacy stacked discs during extraction. New packager captures read only the clicked chest half; old double-chest packages remain unloadable. Laser observers are recreated after client-world changes without changing durable endpoint pairs.


Minecart impacts use the `minecart_collision` damage type from 0.5 blocks/tick (10 blocks/s at 20 TPS). Damage is `4 * speed?`, with speed in blocks/tick: 1 at 0.5, 4 at 1 and 16 at 2. Armor applies normally. Living targets receive an impulse with the cart speed magnitude and a 30-degree upward angle; the cart retains its incoming velocity. Own passengers, items, mannequins and armor stands are excluded.

Living-drill and steel-furnace outputs first insert into a loaded container at the output face, then drop any remainder. Conveyor insertion sweeps the next movement step, including upward and downward ports, and stops a remaining stack at a full port. Living conveyor riders stop horizontal steering against solid walls. Native crafter ejection velocity and random spread are halved; ordinary dispenser output is unchanged.

Unloading frames create drops at rest inside their occupied cell. Furnace recipe-use XP is cleared after the native XP payout, so later frame extractions, manual extraction or furnace destruction cannot award the same completed recipes again.

Steel tools and armor use their native item categories, including sword sweeps and full amethyst-cluster harvesting for steel pickaxes. Blood Wand retains its specific enchantment allow-list. Dragon chestplate exhaust uses 26.3 power-bearing dragon-breath particle options at the existing paired jet positions.

Laser displays remain in the viewer?s loaded entity section while the mesh is translated into world coordinates. Shift-breaking an exchanger selects its intact former partner as the pending endpoint; cancelled and ordinary breaks retain the previous pending choice.

Each worn steel armor piece separately reduces remaining projectile damage by 10%, linearly up to 40% for four pieces, after native armor, enchantments and resistance. Generic/fall damage and steel armor held in hand receive no bonus.

Vanilla melee equipment now draws from swords, axes, pickaxes, shovels, hoes and spears of all seven materials, with occasional utility tools and tridents. Maces and custom items are excluded. Native ranged roles keep their working bow/crossbow/trident AI; equipment-based XP and enchantment selection use the same tool pool.

The steel bow keeps its 30-tick draw and 7.5-block/tick maximum launch speed. Partial-draw speed follows the square of normalized draw time; half draw launches at 1.875 blocks/tick. Native ammo consumption, base arrow damage, critical threshold and enchantments remain in the vanilla pipeline.

Phaseleon zombies move 30% faster through one persistent attribute modifier. Their client equipment clears beyond seven blocks or under invisibility and returns nearby or for a lifescoper. Crimson cosmetics occupy only client-visible empty head/chest slots; real server armor is saved and dropped normally.

Legacy resource-pack enchantment level labels 11-255 are copied unchanged, including their original colors, into both resource-pack locales.


## Silicon and microprocessor factories

The silicon smelter consumes one coal-family item and two sand-tag blocks for one silicon ball in 60 continuously paid ticks at 300 energy/tick. The microprocessor factory has four parallel production lanes (200/400/1200/12000 ticks, 100/600/1200/12000 energy per tick). Input quantities are reserved between lanes and consumed only on successful completion; interrupted power resets progress. All factories share the steel factory's inventory, native hopper/conveyor routing and face output. Both new blocks are insulated copper conductors.

The supplied ASML template is packaged with steel blocks replaced by smart mechanisms. Template format, guide behavior and asset path are documented in [microprocessor-factory.md](docs/microprocessor-factory.md). Native checks validate the actual structure in all four orientations and all four concurrent recipes.

The lost engineer spawns in the supplied Nether house and is summonable with `/summon gv2:lost_engineer`. His five native datapack trade sets contain 17 offers; profession persistence and restocking work without a workstation. Saved offers refresh their definitions without resetting used stock. Written development books describe the processing recipes. His factory unlock books use native recipe-book components and do not enter the ordinary smith's pool.
On entity load he restores the ordinary villager pickup setting, including old
saved engineers, so native dispensers can equip every empty armor slot.

Phaseleon fading at five to seven blocks no longer sets vanilla glowing. Real-client captures behind a stone wall verify normal occlusion while the lifescoper still reveals the same entity.


## Advanced armor and concurrent creeper attacks

Advanced helmet, chestplate, leggings, boots and the configurator unlock together through the excellent-microcircuit discovery advancement. Armor retains steel defense, toughness, knockback resistance, durability, repair material, fire resistance and projectile reduction, with gold armor enchantability. Native table selection and anvil equal-level upgrades use twice each enchantment's normal cap only for these pieces. All anvil inputs, including ordinary gear and books, preserve already higher enchantment levels.

Magic Protection I–IV uses Projectile Protection's native weight, costs, armor slots and acquisition pools, including mob equipment. It conflicts with Protection, Fire Protection, Blast Protection and Projectile Protection. Each worn level removes 10% of enchantment-added combat values; level IV removes 40%, nine total levels remove 90%, and ten total levels remove the whole enchantment contribution while preserving the unenchanted base. Advanced armor receives this resistance only from the enchantment itself. Held armor does not contribute.

Beyond 10,000 blocks, newly generated mob armor samples native enchanting costs from 1 to 30
before applying the existing distance-based level curve. A fixed level-30 selection almost
excluded both Magic Protection and Projectile Protection because of their narrow native cost
windows. Near-origin generation and already generated equipment retain their existing rolls.

The native configurator dialog only shows worn pieces. It stores switches in a persistent server-only Polymer data component on the armor. All switches initially remain off. Helmet switches enable hidden 15-second night vision and recipient-only passive lifescoper highlighting without zoom. Chest armor reuses dragon-flight input, particles, protection and charge logic. Leggings toggle the native glider component. Their flight wear evaluates native Unbreaking as elytra; ordinary armor wear retains the armor rule. Other enchantments, the native wear cadence, last usable durability point and creative exemption remain unchanged. `scripts/check-content-edges.py glider-wear` compares native flight and ordinary armor wear at Unbreaking 0/I/III/VI with reproducible random seeds.

Dragon flight reads the native input packet's sprint-key flag, rather than the player's sprinting movement state. Holding sprint and a fresh airborne jump therefore continues to boost against walls, for both dragon and enabled advanced chestplates. Releasing the key stops spending charge even if the native sprinting state lingers.

Boots hold two independent reincarnation cooldowns, each 36000 overworld game ticks (30 server minutes). They recharge while the owner is offline or the item is unloaded, provided server time advances. Two available charges give a free native totem protection; spending the last available charge also uses the native respawn route to teleport the living player to bed/anchor/world spawn, preserving inventory and XP without entering the death/corpse path. This transfer runs after the current server tick, so an explosion finishes its player-list iteration before the survivor changes dimensions. Additional lethal damage before that transfer does not consume another charge. Cooldowns persist in the item. HUD channels combine dragon charge and reincarnation count/nearest mm:ss timer with a separator.

Native held totems take priority over armor reincarnation. A successful use in
either hand consumes that totem and leaves both armor recharge deadlines unchanged.
Armor protection runs only when native death protection has not saved the player.

Damage-transfer switches contribute 3/8/7/2 percent by slot, up to 20 percent. A successful native hit on a nearby living recipient cancels the owner's hit, retains the original damage source/attacker and runs native melee post-attack enchantment effects on the recipient. Items, armor stands and corpse mannequins are excluded; recursive transfers are blocked. No recipient or a rejected recipient hit leaves the original damage intact.

Resonant creepers use a 64-block native follow range and independent movement/casting logic. Their five-sphere waves start exactly 50 ticks apart, with a fixed five-tick interval between neighboring spheres; individual warnings still detonate after 40 ticks. Their six display parts rotate together for a native-style death tilt. Already emitted spheres remain owned by the world after the caster dies or changes target. Recipient scope projection also processes nested entity metadata bundles, preventing initial pairing data from clearing its private glow flag.

The Scepter of Goodwill marks the nearest other mob/player within five blocks of the loaded ray's aim point. Its 10-tick cooldown and 250 durability use native item components; a successful cast costs one durability. One mark lasts 1200 ticks, with 60 extra ticks per Efficiency level. Fortune independently rolls a 50% bonus mark for each level; remaining marks prevent recasting. Each cyan translucent cube sits on an inner bounding-box face and measures half its shortest edge. A physical melee ray or direct projectile trajectory must cross a cube to multiply raw damage by 2 (+0.3 per Power level); only the closest qualifying cube is spent after accepted damage. Sweeps, spell circles and explosions cannot trigger it. The spent cube flashes white with bloom over three ticks.

The resulting stun lasts 20 ticks (+20 per Knockback level). It blocks mob AI/targeting and voluntary movement without disabling gravity or external velocity; players lose movement, attack and jump attributes and receive blindness. Attribute modifiers are transient and cleaned on expiry, unload and shutdown; no persistent NoAI flag is changed. Custom casters stop preparing new attacks while their previously launched attacks continue. The native table offers Unbreaking, Efficiency, Power, Fortune and Knockback; Mending remains anvil-only. The recipe is native advancement-gated on obtaining either the lens or crystal.

## Moving block entities with pistons

Pistons push and sticky pistons pull single-block block entities through native `moving_piston` animation. Normal, trapped and all copper chests remain immovable, including single chests. Beds and other multi-part blocks keep their native behavior. Ender chests and technical single-block entities are included. The existing 256-block limit and refusal to move into unloaded chunks remain in force.

The move serializes and validates every source before detaching any of them. A private snapshot belongs to exactly one moving block entity, persists through chunk saves/restarts, and is omitted from client update tags. Native restoration installs the fully loaded entity before placement callbacks. Pending block ticks follow the block to its destination, and source inventory menus close before the handoff. Interrupted movement uses native drops with the carried data; player breaking first finishes the native movement so survival and creative shulker behavior retain their normal inventory rules. Carpet's optional movable-block-entities placement path uses the same restoration handoff.

Regression reports in `validation/piston-block-entities-*.json` cover 29 native block-entity types, populated containers with named/enchanted items, all six push/pull directions, adjacent containers, blocked movement, all chest exclusions, rapid pulses, queued/current-tick dispenser and dropper activation, menu closure, destruction during movement and an actual two-process restart across a chunk boundary. Both default and enabled Carpet movement matrices pass 166 checks; the timing/destruction suite passes 76, and restart preparation/recovery pass 4/7. A real vanilla-renderer client also observed interpolated furnace extension and sticky retraction; its report/frame are `validation/piston-block-entity-render.json` and `validation/piston-be-piston-motion-active.png`.

## Manual .tools cleanup

Run `powershell -NoProfile -File scripts/clean-tools.ps1` to remove archives of already installed tools, the completed hosting comparison, and regenerable test jars/classes. Compiler arguments, dependencies, tools, sources, worlds, images and credentials are preserved.

Add `-WhatIf` to preview without deletion. Stop the local server, builds and checks first: the script detects running tools and never stops processes itself. It deletes individually validated files inside `.tools`, without recursively deleting directories.

Конфигуратор показывает все надетые элементы в одном окне: переключатели -
иконки с зелёной/красной рамкой и подсказками. Общая кнопка переноса урона
включает способность на всех элементах, если хотя бы один был выключен.
Камера слежения показывает рядом с каждой целью иконки наблюдения и экспорта карточки.
Жучок выдаёт карточку цели с именем и временем установки. Карточка расходуется
при вставке в камеру; извлечение возвращает её и удаляет цель из этой камеры.
Выдача использует звук и анимацию подбора, при заполненном инвентаре карточка выпадает.
Карточки в инвентаре и камерах добавляют личные зелёные стрелки целей на карты,
включая карты сумки и её проекцию. Эти стрелки не записываются в данные карты.

Скипетр доброй воли оглушает на 40 тиков без изменения сохраняемого NoAI:
цели, воспоминания об атаке и злость вардена очищаются; гравитация и отдача сохраняются.
Луч обычного удара проходит через весь хитбокс выбранной цели, включая дальнюю метку,
но сохраняет проверку дальности до самой цели и препятствий. Куб метки использует
трёхтиковую интерполяцию положения и размера, полное освещение и слабое голубое свечение.
Наложение, применение и попадание
озвучены отдельно; список зачарований в описании выделен жёлтым без пояснений.

## Проверки отображения

Лазеры используют однотонные спрайты и одну плоскость для каждого наблюдателя.
Сердцевину рассчитывает шейдер; снаружи неё нет непрозрачной цветной полосы.
Цветное свечение проходит через плотное гауссово размытие и screen blending.
Ширина дальних сегментов согласована на общих концах. Проверка в отдельном
клиенте: `python scripts/check-laser-bloom.py final-check --nvidium`;
без Sodium/Nvidium: `--vanilla-renderer`. Клиент работает на отдельном рабочем столе.

Карты в обычных рамках отправляют изменившиеся значки раз в два тика,
не дожидаясь ванильного опроса карты. Личные стрелки сохраняют проверку карточек;
неизменные значки повторно не отправляются. Проверка:
`python scripts/check-content-edges.py tracking-maps`.

Стоимость нестакуемой ванильной еды передаётся с явным размером стака
после преобразования Polymer. Проверка настоящего торгового окна:
`python scripts/check-laser-bloom.py engineer-trade --trade`.

Резонатор учитывает пересечение конуса с объёмом блока, а не только его центром.
Проверки ближней подсветки и зачарований: `--resonator` в проверке клиента
и `python scripts/check-content-edges.py resonator-enchants`.

Броня багрового скелета получает составное отображение только в пакетах зрителя:
кастомная модель остаётся под бронёй, настоящая экипировка не меняется.
Проверки: `--crimson` в проверке клиента и
`python scripts/check-content-edges.py mob-equipment`.

## Nexus worlds

Nexus keys connect strongholds to persistent procedural dimensions. The Java
generator uses current 26.3 registries and native codecs. Its custom terrain palette
includes steel, four sky blocks, Serenotenous ore and unreachable shale. Rare sky-framed End gateways return
players one branch level, to exposed safe ground near the exact parent portal;
only a first-level Nexus returns to the Overworld. Far Overworld stronghold rings continue to the world
boundary with constant density after 30,000 blocks.

Nexus strongholds join `#minecraft:stronghold`; every generated structure has
shared ordinal and profile-specific tags. Relics can locate structures by tag,
travel toward them or travel directly to safe ground/rooms nearby. Searches use
the existing asynchronous locator. See [structure tags](docs/nexus-structure-tags.md).

New dimensions combine the original geometric fields with 100 fractal formula
families and 200 source-inspired volume recipes. These recipes adapt geometric
ideas using native density fields; they do not bundle the external generators.
Bad Apple silhouettes and logarithmic spirals change terrain density itself.
The 80% Overworld-style selection preserves biome palettes without restricting
geometry. Ninety percent of new worlds have a total height of 384 blocks.
Arrivals find an exposed surface asynchronously; saved terrain definitions
remain stable across restarts. Legacy density versions keep their old formulas.

Biome transitions blend within a narrow boundary band. Cave tests compare the
raw terrain and carved density before features, so decorations cannot conceal
flat horizontal cuts. See the [fractal catalogue](docs/nexus-fractal-catalog.md)
and [generator sources](docs/nexus-generator-sources.md) for formulas and origins.

New Atlas v3 caves use three-dimensional tunnels, chambers and warped domain
envelopes. Eight geological styles keep rock palettes from becoming universal
horizontal stripes. Cave-domain water tables are removed; surface water is
limited to shallow basins with a solid generated floor. Existing saved terrain
definitions retain their previous version.

Ordinary mobs retain their original loot. Each world selects one or two special
species with bounded attribute bonuses and a small shared resource pool. The
registered custom Mob variants can also enter its seed-stable ecology pool,
without their usual biome, dimension or light restrictions. Supplementary spawns
use loaded collision checks and bounded player-local caps; non-mob entity spawn
rules await the user's selection from the [26.3 catalogue](docs/nexus-entity-types-26.3.md).

Generated bonus items carry an Artifact lore marker and a quality score based on
bonus count, levels and utility. New artifact loot has count and stack size one.
Saved native programs also drive per-world right-click and attack artifacts, with
native cooldowns; normal block interactions retain priority. Unopened loot tables
migrate without rewriting terrain, and old generated enchanted items refresh
when their inventory/menu is used. First portal travel awards a Nexus milestone.

The portal's monochrome Mandelbrot spirals zoom and rotate strongly with camera
turning and also respond to distance, FOV and time. The shared cache contains 64
offline double-precision boundary fields; runtime drawing uses eight texel reads
without escape iterations or double arithmetic. Fine patterns are filtered, and
adjacent zoom levels blend smoothly. See `scripts/check-nexus-portal-performance.py`
for the original-versus-cached completed GPU draw comparison.
Dynamic registry reconfiguration
refreshes Fabric's connection registry context before Grim inventory conversion.
Grim's native ItemStack conversion also decodes enchantment IDs against the same
immutable native registry snapshot used by its encoder; ordinary and generated
enchantment keys/levels are retained. The sky block recipe combines day and night
sky blocks into two blocks that track the current clock.

Arrival uses physical empty space rather than requiring air block IDs. Thin
non-colliding snow or plants over solid terrain no longer reject every column.

See [Nexus worlds](docs/nexus-worlds.md) for storage, client synchronization and
the isolated runtime/client validation scripts.

## Relic descriptions and contextual abilities

Enchantment tooltip ordering compares saved and current holders by registry key.
Old books, existing villager offers and applied enchantments keep their visible
enchantment lines after Nexus registry publications, without rewriting item data.

Relic tooltips describe every saved action: activation chance, cooldown, carrier,
conditions, recipient, search range, point/offset, actual damage, effect level,
duration and attribute operation. The 200 active combinations expose their
delivery and payload numbers. Generated enchantments include their own effect
descriptions, including stored-book applicability. Polymer rebuilds only the
transmitted lore, so existing relics gain descriptions without rerolling; repeated
updates replace previous generated rows instead of appending duplicates.

Login and respawn are excluded from new trigger rolls. Rare utility triggers draw curated
self-benefits: powder snow clears freezing, Riptide supplies air/protection or
safe landing, sleep restores or grants waking buffs, broken/removed equipment
grants temporary protection, and anvil/repair/smithing/enchanting grant XP or
repair the damageable relic. These events cannot acquire unrelated attacks,
random recipients or additional rare state requirements. Saved respawn relics
cannot activate and show a disabled-trigger tooltip. There is no respawn program
snapshot or queued bonus application.

`scripts/check-content-edges.py relic-lore` checks production loot samples,
all active descriptions, actual Polymer conversion of generated enchanted books,
both languages, native freezing/XP execution, and rejection of saved respawn programs.
It does not replace a framebuffer/client readability check.

Quality calibration preserves useful power floors for active damage, motion,
healing, repair and attribute payloads, including beneficial combinations. It
cannot buy a low displayed quality by turning a component into a zero bonus.
Saved relics and the nine-relic artifact recipe use the same live appraisal.
Renewable healing counts actual restored HP per five-second reference encounter;
absorption counts its protected HP and uptime. Execution, native armor and damage
immunity have explicit practical floors. Permanent and temporary attributes use
native flat/base/total modifier composition; each additional melee HP contributes
at least one quality point at full uptime. Compound attribute actions use the
same runtime formulas, with repeated fixed-ID modifiers counted once.
Oxygen bonuses use diminishing, unbounded utility: every fivefold increase in
expected underwater breathing time contributes one quality point. The native
air-loss probability remains `1 / (1 + oxygen_bonus)`. This avoids treating
extended diving time as an equal amount of combat damage or protected HP.
Saved zero numerical parts are omitted from compound descriptions; a wholly
inactive effect is identified honestly. Zero-based native potion amplifiers are
still shown as level I. Small positive values keep significant digits rather
than rounding into zero.

Passive artifact numbers use significant digits too: a real per-level increase
such as 0.0012 to 0.001392 is no longer hidden behind the same 0.001 tooltip.
The passive-artifact native fixture checks 6,400 displayed level transitions,
anvil pickup, bag projection invalidation and the resulting player attribute.

Artifact upgrades add 16–24% of the original main bonus per level, averaging
five times the starting bonus at level20. Every fourth level opens a missing
substat (up to four), then adds 80–120% of one substat's original bonus. Rolls
remain seed-stable, independent of donor grouping or preview retries. Existing
levels and initial rolls are retained; their bonuses use the stronger curve.

Original values above64 receive an additional `(value / 64)^0.15` stat multiplier.
Saved sealed rolls migrate once without changing their identities or level.
Donor progress receives `sqrt(max(1, original / 64))` credit; the next-level tooltip
shows the raw donor value needed. At39600 this means 2.623 times stronger bonuses,
24.875 times the progress and about1512.38 raw donor value for the first level.
Conserved invested value travels with donors separately from credited progress,
so recipient swaps cannot multiply previously granted bonus credit. Native anvil
pickup still charges its ordinary one-level-equivalent point price.

Passive artifact tooltips combine flat and percentage bonuses into one row per
attribute. Names are white; each number uses the relic rarity palette against
practical bonus units for that attribute, recalculated after upgrades. Item value
and small generation coefficients no longer make ordinary bonuses red. Explanatory
paragraphs and repeated bag instructions are omitted. Crafting previews still
show only value and maximum value.

Chance criticals start at 100% of ordinary attack damage. Their percentage
modifiers add linearly to that multiplier; flat critical bonuses add HP after
the multiplication. Ten damage with +20% and +3 HP therefore becomes fifteen.
Native jumping criticals remain separate. Existing flat rolls convert once from
their former multiplier units using a seven-damage reference.

Artifact bags retain native client wheel selection between unchanged owner
projections. Selection alone neither rewrites contents nor sends a full menu
reset. Periodic relic headings show their actual timer interval instead of a
one-second heading followed by a contradictory cooldown. Action text and gray
recipient/context rows do not repeat one another; enchantment books append an
indented explanation for each stored enchantment.

Electricity preserves native health mitigation without consuming equipment
durability, including body armor. Other damage retains native armor wear.
Shulker boxes use their native piston destruction and intact-container drops;
other supported single-block inventories remain movable.

Opposite-time day/night sky blocks place the opposite celestial body at the
current body's direction rather than relying on a half-day time shift. Native
celestial angles are nonlinear. A real Sodium client compares morning/evening
sun and moon positions with normal and zoomed FOVs.

Multishot retains its native level-one cone at every level: higher levels add
arrows between the same endpoints. Independent spread effects remain effective.
New Nexus ground mobs settle onto loaded collision surfaces after their final
size is known, including native biome spawns and chunk-generation spawns.
Flying mobs, mounted passengers, aquatic placement and nonliving entities keep
their separate placement rules. Pending chunk publication uses a bounded queue,
without generating or loading additional chunks.

Generic relic attributes and temporary player attribute abilities exclude
`flying_speed` (flight AI, not survival-player movement) and `max_absorption`
(only a cap, without granting yellow hearts). Mob ability generation keeps its
own native attribute applicability; the passive artifact catalogue already
excludes both stats and Frost Walker. The fifteen unused `artifact.stat.*`
names are removed from both languages. Saved retired rolls remain decodable
and migrate to active stats before their tooltips are rebuilt.

The extra-block mining bonus supports any matching block ID in resident terrain,
including bare-hand mining and blocks with different facing/axis states. Native
breaking decides drops, wear, permissions and container contents. An unsuitable
tool can break blocks without loot, as usual. Unbreakable neighbors are skipped;
tool changes or breakage cancel the batch, including breakage on the first block.
Each stat unit grants one additional successful break, without the former
eight-block radius limit. A lazy spherical search examines loaded sections;
each tick spends at most 256 search steps and 32 successful native breaks.
Only loaded chunks are inspected. The native fixture checks ordinary blocks,
glass, rotated logs, chest contents and tool transitions alongside ore mining.

Harmful-effect-duration bonuses show a minus sign in both main and substat rows,
including relative modifiers. Their stored rating and duration-reduction
calculation remain positive; other beneficial ratings retain their plus sign.

Polymer's final item-modification event refreshes saved artifact tooltips; its
base-stack hook runs before Polymer replaces lore and cannot retain these rows.
Only the transmitted copy is rebuilt, preserving sealed rolls and native anvil
price hints. Relic descriptions put carrier conditions before the trigger and
the recipient before the action. Compound enchantments announce their event
once while retaining every child effect.

Damageable relics use native singleton stacks and transmit their real
`max_damage`/`damage` components; durability is not added to lore. Other relics
retain stack size64. Legacy equipment piles remain readable in saved containers
and bundles, with their previous bundle weight, but cannot be inserted into a new
bundle as a pile. Login, menu opening and native inventory clicks unpack them
into free main-inventory slots without drops or overwriting occupied slots.
Any remainder stays in its source until space is available. Compatibility for
old counts is limited to saved-data validation, bundle weight and the temporary
client projection of an unsplit legacy pile; runtime equipment stack limits stay1.

## Nexus generation and persistence checks

New relics and generated mob gear now check the complete practical bonus against
their sampled strength budget. Calibration includes native item components,
attributes, enchantment levels and both ability formats. Unaffordable generated
minimums are retried; exhaustion retains an ordinary item, with plain books
instead of empty enchanted books. Found relics retain their bonuses. See
[quality rules](docs/nexus-artifact-quality.md) and
[native generation results](validation/nexus-relic-budget.json).

Spawn selection uses a persisted dimension pool and per-biome subsets, including
distinct variants of repeated entity types. Meaningful native mob properties and
equipment coverage are listed in [the mob audit](docs/nexus-mob-nbt-coverage.md).

Registry publication preserves other players' play sessions. A recipient catches
up when it actually needs new registry entries; its biome packets retain native
block bytes and AntiXray readiness. LSS marks changed loaded chunks for native
asynchronous LOD updates, including already cached chunks.

Unconnected copper property updates no longer register terrain as a network.
Oversized legacy caches proven to have no heart are read with native streaming
NBT visitors, preserving device state while skipping conductor/ticket caches.
Heart-connected saved topology is validated in bounded steps before restoration.

Long relic teleports queue asynchronous destination loads instead of rejecting
unloaded terrain. Each entity retains one chosen destination, with at most two
active requests and nine loading-only chunk tickets per request. Landing checks
resident collision, fluids and safe ground; completion, timeout, removal,
disconnect and server shutdown release owned tickets. Short resident-only
teleport preflight remains available without generating terrain. The native
regression exercises an actual relic-use callback over 5000 blocks, repeated
activation and cancellation while loading.
