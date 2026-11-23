# Govnoshevanie2

Fabric 26.3 dedicated server, vanilla clients, Polymer. Java 25 is local in `.tools`.

- Use small independent subagents for assets, server configuration and code review when useful. The user explicitly requests cheap models and economical context; prefer `gpt-6-luna` for these delegated tasks.
- Read `README.md` and relevant sources; do not ingest `.tools`, `upstream`, world files or all dependency sources into context.
- Use the project MCP `serenoteny_code` for bounded search/read. Its project configuration is `.codex/config.toml`; reconnect Codex after changing MCP configuration.
- Register content through `Content` helpers. Reuse item/block classes and helpers instead of duplicating implementations. Use Polymer models and resource-pack assets; ordinary full cubes must not create display entities or block entities. Only blocks with an explicit random-tick mechanic may opt into vanilla random ticks; never add a global per-tick block scan.
- Every new mob or mob variant must have a `/summon gv2:<name>` entry with tab completion, optional vanilla coordinates/NBT and guaranteed selection of that variant. Register it with `Content.summonMob`; reuse `MobSummons` and vanilla summon processing rather than duplicating spawn logic.
- All player-facing translatable text must use translation keys with `en_us` and `ru_ru` resource-pack entries, including command results and failures.
- Keep CPU, RAM and disk usage bounded. Avoid unnecessary scans, allocations, background processes, caches and retained builds. Do not load chunks for ore movement. Keep only a bounded deployment backup outside `server/mods`.
- No reflection in our mod. No shared mutable state or cross-chunk writes in world generation. `SurfaceProfile` and `OrePlacementPlan` are shared generation helpers.
- Minecraft 26.3 uses unobfuscated names, `Identifier`, feature `MapCodec`s in `FEATURE_TYPE`, singular `recipe`/`loot_table`/`tags/block` paths, and singular loot `condition`/`modifier` fields. Verify new data against this version, not old tutorials.
- Vanilla harvesting tags belong in `data/minecraft/tags/block`. Content biome tags belong in `data/govnoshevanie2/tags/worldgen/biome`.
- Build with `powershell -File scripts/build.ps1 -Offline`. `build` includes `generationRulesTest`; do not replace it with `assemble` to bypass a failure.
- Deploy only after `stop` and completion of world/ledger saves. Use `scripts/deploy-mod.ps1`; backups belong outside `server/mods`.
- The user starts the server with root `start.bat`. Do not start a server (foreground or background) unless the user explicitly authorizes it in a later instruction. Do not leave background servers or test worlds running.
- Every complete patch must pass the full offline build and applicable server checks. Verification commands/scripts are the agent's internal tools: do not add more player-facing test commands or ask the user to run technical checks. The user checks final gameplay. Never claim runtime checks passed if the server was not run. The existing scan inspects only loaded chunks; natural-generation limits do not apply to ore subsequently moved by random ticks. Remove temporary forceloads before shutdown.
- Do not claim gameplay/client movement verification from status or HTTP checks. Test vanilla mounts, elytra and riptide with a real client before asserting absence of anticheat false positives.
- C2ME currently has only alpha releases for 26.3. It parallelizes chunk tasks, not region ticks. Ledger is a maintained logging/rollback alternative, not a promise of every CoreProtect feature. These limitations must remain explicit.
- Maintain this Git repository and commit completed changes with short, simple commit messages. Never commit worlds, downloaded tools, binary dependencies, runtime credentials, caches or temporary artifacts.
- When adapting explicitly requested older mechanics/assets, consult only relevant bounded files in `E:\servers_mew\skywars2_last\luckywars-mod`, `C:\Users\yarik_temp\AppData\Roaming\FreesmLauncher\instances\26.3\minecraft\resourcepacks\all_in_one_1.21.8`, `https://github.com/baffledgensokyo/gonvozhevanie`, or `E:\servers_mew\cringe1_21_4_govnozhevanie\world\datapacks`. Adapt them to this version and Polymer instead of copying obsolete implementations.
