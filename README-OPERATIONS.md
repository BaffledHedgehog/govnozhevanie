# Эксплуатация Fabric-сервера

Сервер собран под Minecraft 26.3, Fabric Loader 0.20.1 и Java 25. В `server/mods` установлены мод Govnoshevanie2, Polymer 0.18.5, Fabric API, Lithium, FerriteCore, C2ME, Ledger, AntiXray, стабильный GrimAC 2.3.74 со встроенным PacketEvents, Fabric Language Kotlin и ServerCore. Точные версии и хеши зависимостей закреплены в `server/mods.lock.json`. Также установлен Carpet 26.3+v260915. Фейковые игроки подходят для серверных проверок механик, но не проверяют реальное TCP-подключение клиента и его движение, включая поведение античита. Конфликтующие Spark и отдельный PacketEvents, а также alpha-сборка Grim сохранены в `server/optional-mods` и не загружаются.

Polymer автоматически собирает обязательный ресурспак и отдаёт его на том же TCP-порту 25565. Клиентский мод не нужен. `server/config/polymer/auto-host.json` уже настроен; при прямом подключении `forced_address` оставьте пустым. Если будете ставить прокси, задайте публичный адрес хостинга по [документации Polymer](https://polymer.pb4.eu/latest/user/resource-pack-hosting/).

## Первый запуск

Запускайте `start.bat` из корня проекта: он вызывает `scripts/start-server.ps1` в интерактивном окне и передаёт ему аргументы. Скрипт использует локальную Java 25 из `.tools`; по умолчанию heap составляет 1–3 ГБ (`-Xms1G`, `-Xmx3G`). Другой максимум задаётся явно: `start.bat -MaxMemoryGb 4`. Дополнительные JVM-флаги можно передать через `-ExtraJvmArgs`, например `start.bat -ExtraJvmArgs "-XX:+UseG1GC"`. Пока запущен сервер, останавливайте его командой `stop` в его консоли и дождитесь сохранения миров. В `server.properties` настроены `view-distance=8` и `simulation-distance=5`, C2ME ограничен двумя параллельными задачами для снижения пикового расхода памяти.

Локальный `server/server.properties` исключён из Git, чтобы автосгенерированные секреты не попадали в историю. Шаблон настроек хранится в `server/server.properties.example`; launcher копирует его только при отсутствии локального файла и сохраняет существующие настройки.

EULA принята с вашего явного согласия в этом чате: `server/eula.txt` содержит `eula=true`. Bootstrap сам это значение не выставляет. Не удаляйте каталоги мира и `server/config` при обновлении.

Остановка — `stop` в консоли сервера с ожиданием сохранения мира и завершения очереди Ledger. RCON по умолчанию отключён.

## Развёртывание мода

Остановите сервер и сделайте резервную копию `server/world` и `server/config`. Затем выполните `powershell -File .\scripts\build.ps1 -Offline` и `powershell -File .\scripts\deploy-mod.ps1 -JarPath .\build\libs\govnoshevanie2-0.1.0.jar`. Старый jar сохраняется в `server/backups/mods/<время>` вне каталога загружаемых модов; по умолчанию хранится только последняя копия (`-KeepBackups 1`). Скрипт отказывается развёртывать мод при обнаружении процесса этого сервера. `-WhatIf` показывает план без развёртывания. Bootstrap восстанавливает сторонние зависимости, а собственный мод собирается отдельно.

## Защита и аудит

- AntiXray включён глобально и для overworld; там скрываются ванильные руды плюс `govnoshevanie2:serenotenous_ore` до высоты 320, engine mode 3. Конфиг находится в `server/config/antixray.toml`. Список применим только к блоку с указанным registry ID. Убедитесь, что мод регистрирует руду именно под этим ID. Если custom ore имеет частицы/особые визуальные эффекты, проверьте его в игре: AntiXray меняет отправляемые клиенту блоки, а не блоки в мире.
- Ledger keeps its SQLite history inside the world directory. At the damaged house, use `/ledger search range:30 after:2h`, then `/ledger preview rollback range:30 after:2h`. Apply with `/ledger preview apply` or cancel with `/ledger preview cancel`. Add `source:PlayerName` to select one player. `/ledger restore range:30 after:2h` reverses a rollback. Only previously logged changes can be restored. Actual server checks cover miner-core, suspension and obscene-ball block rollback, including player attribution and natural ore provenance. Ledger is a separate mod and does not implement every CoreProtect feature.
- GrimAC — обнаружение нарушений, а не безошибочная истина. В `server/config/GrimAC/punishments.yml` положена политика только с `[alert]` для `Simulation`; автоматического бана/кика нет. Просматривайте алерты и подтверждайте полёт другими данными; лаги, высокая задержка и необычная физика могут давать ложные срабатывания. Учитывайте разрешённые механики и операторские права.
- Перед обновлением или изменением конфигов делайте резервные копии. Не выполняйте резкие массовые откаты на единственном экземпляре мира.

## Authentication and skins

EasyAuth stores accounts in `server/config/EasyAuth/easyauth.db`. Players register with `/register <password> <password>` and subsequently use `/login <password>`. The password minimum is 0 and the maximum is 2147483647; there is no separate complexity check. Native command/protocol limits still apply. Before login, gameplay, movement, inventory actions and chat are blocked. Same-IP sessions are effectively permanent: `session-timeout=31536000000000` seconds (1,000,000 years; EasyAuth 3.5.2 has no infinite-timeout sentinel). Changing IP still requires authentication. Operator bypasses are disabled; login-attempt protection remains enabled.

SkinRestorer automatically fetches Mojang skins and stores its cache inside the world. Manual selection uses `/skin set mojang <name>`. A real non-operator client verified registration and login with a one-character password, pre-login movement/chat blocking and successful skin application. Password logging and DEBUG remain disabled. `/auth remove <name>` removes an account; it does not remove the player's world data.

## Производительность и региональные тики

Установленный C2ME параллелит задачи генерации, загрузки и I/O чанков; для Minecraft 26.3 в upstream-списке релизов есть только alpha-сборки C2ME (текущая — 0.4.2-alpha.0.114), стабильного релиза для этой версии нет. Если нужна стабильная сборка без alpha-зависимостей, удалите C2ME и откажитесь от его параллелизации чанков. Lithium и FerriteCore оптимизируют другие части сервера. Это не Paper/Folia region threading и не означает, что игровые тики областей мира безопасно обрабатываются на отдельных потоках. Для Minecraft 26.3 не найден поддерживаемый production-ready Fabric-аналог параллельных региональных тиков: DimensionalThreading заявляет отдельный поток на измерение, но его опубликованные релизы ограничены Minecraft 1.21–1.21.1; Ruthenium описывает Folia-подобные регионы, но заявляет экспериментальный, неполный статус и поддержку Minecraft 1.21. TickRate меняет частоту тиков регионов, а не распараллеливает их. Поэтому в этой сборке нет включённого безопасного аналога Folia. C2ME может выявить нарушения потокобезопасности сторонних модов, поэтому сначала прогоните тестовый мир и проверяйте логи, особенно при исследовании проблем custom content.

Для первичной диагностики используйте встроенные команды `/debug` и Java Flight Recorder (JFR). spark оставлен в `server/optional-mods`; включайте его только после исправления Adventure-зависимостей в upstream сборке. Не увеличивайте дальности прогрузки вслепую: они повышают нагрузку на CPU, память и диск. Храните мир на быстром локальном накопителе, следите за свободным местом и периодически проверяйте резервные копии.




## Проверки разработки

Служебные проверки выполняет агент; пользователь проверяет готовую игру. Offline build и компиляция GLSL не заменяют вход настоящим клиентом. Короткие серверные проверки разрешены пользователем; после них агент останавливает локальный сервер и дожидается сохранения мира и Ledger.

Внутренний `ProtocolProbe` подключается по TCP с ванильными кодеками 26.3, проходит login/configuration/play и сверяет типы тестовых сущностей по UUID. Это обнаруживает ошибки реестра и несовместимые данные сущностей, которые не видны проверке status или Carpet-ботам. Он не запускает рендерер и не подтверждает визуальные эффекты или клиентскую физику. Ванильный `EntityTypes.ZOMBIE` нельзя регистрировать как Polymer registry overlay: вариант назначает только индивидуальное оформление до первого пакета появления.

## Смена пространства имён

Текущий mod ID, Java-пакет и ресурсы используют `govnoshevanie2`. Старые сохранённые идентификаторы `serenoteny:*` при чтении переводятся в `govnoshevanie2:*` без создания дубликатов контента. Миграция односторонняя: после сохранения обновлённого мира старая сборка сама не знает новые ID. Скрипт развёртывания убирает старый `serenoteny*.jar` перед установкой новой сборки.
## Поиск структур и дальний ландшафт

Поиск структур для `/locate structure`, исследовательских карт из добычи и торговли, дельфинов и ока Эндера выполняется в отдельном потоке. Настройки находятся в `config/govnoshevanie2-async-structures.json`: по умолчанию один поток, максимум два; очередь ограничена 32 поисками, общий срок поиска — 60 секунд. Мир, инвентари и готовые карты изменяются на основном потоке. `/locate structure` возвращает результат позже сообщением, поэтому немедленное числовое значение команды для `execute store` равно 0. Поиск биомов этим изменением не затронут. Основа — [Async Locator 26](https://github.com/theluckystrike/async-locator-26), лицензия MIT включена в JAR.

Для Voxy установлен [LOD Server Support](https://github.com/VoX/lod-server-support) 0.24.0 под 26.3. Участвующему клиенту нужны Voxy и LSS; обычные клиенты подключаются без них. В локальный экземпляр Freesm 26.3 также добавлен LSS. Конфигурация `server/config/lss-server-config.yaml` разрешает передачу существующего ландшафта в пределах максимального радиуса LSS — 2048 чанков от игрока. Новая генерация отключена. Фоновое заполнение хранилища ограничено 25 колонками в секунду, размер производного хранилища LOD — 2048 МиБ. Это передача ландшафта по запросу клиента, она не загружает весь мир для игровых тиков. При C2ME LSS использует собственное ограничение фонового чтения вместо отсутствующего ванильного исполнителя I/O.

## Поршни и Grim

Совместимость с Grim 2.3.74 учитывает подвижный магнетит и предел поршней 256 блоков. При непосредственном толчке игрока поршнем применяется штатный допуск внешнего импульса на два тика; проверка столкновений остаётся включённой. Исправлено подавление обычного редстоун-сигнала при перестройке медной сети. Пыль получает от активных проводников сигнал 15, в том числе при оптимизациях Lithium.

Контактный урон проверяется по отдельному сроку каждой заряженной цепи. Пауза питания не переносит этот срок, поэтому пяти-тиковые импульсы магнетита не могут постоянно попадать между проверками. Между ударами по одной сущности проходит не меньше 10 тиков, в том числе при касании нескольких цепей и перестройках. Вощёная медь безопасна; после решётки напряжение может быть равно 1, даже когда редстоун-пыль горит на 15.

Раздатчик пытается установить обычный блок-предмет перед собой через ванильный `BlockItem.place`; невозможная установка возвращается к выбрасыванию предмета. Выбрасыватель и специальные ванильные действия раздатчика сохраняются.

## Передача ресурспака

Автохостинг Polymer `polymer:automatic` обслуживает HTTP-запросы через Netty. Для этих отдельных соединений установлен общий предел 2 МиБ/с и предел 512 КиБ/с на соединение; очереди записи ограничены обратным давлением Netty. Ограничитель расположен перед `ChunkedWriteHandler`, использует существующий сетевой исполнитель и не применяется к игровым соединениям. Это ограничение полосы передачи, а не обещание приоритета пакетов на уровне ОС или маршрутизатора. При `polymer:standalone` данный ограничитель не устанавливается.

Запись JFR локального входа и скачивания не выявила пауз основного потока в исследованном интервале; периодические средние значения тика были ниже 2 мс. Это не исключает редкие паузы: у EasyAuth есть синхронный путь чтения SQLite при холодном кеше. Диагностика сохранена в `validation/login-profile.json`.
