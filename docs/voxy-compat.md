# Optional Voxy client compatibility

This client-only module adapts Voxy's distant terrain shader reads so the
server resource pack can carry Nexus sky markers into the existing sky
post-process. Vanilla and Sodium clients do not need this module. The main
Govnoshevanie2 server mod does not depend on it, and clients do not need the
server mod JAR installed.

## Supported client

- Minecraft 26.3, Java 25, Fabric Loader 0.19.5 or newer.
- Voxy 0.2.20-beta exactly. Its shader loader and patch anchors are private to
  that version; other Voxy versions are not claimed compatible.
- Fabric API for Minecraft 26.3 (tested with `0.161.0+26.3`).
- The default Voxy renderer with Sodium, also checked with enabled
  Nvidium `0.4.4-beta7-26.3`; Iris shader-pack rendering is outside
  this adapter's verified scope.

The optional artifact is built separately with
`scripts/build-voxy-compat.ps1 -Offline`. The server resource pack supplies
`assets/govnoshevanie2/shaders/voxy/sky_lod.glsl`. The client module does not
bundle or redistribute Voxy shaders; it reads Voxy's installed shader and
applies small anchored source transforms at load time.

Without the server-pack include, no sky-marker or dual-source transformations
are applied; any other selected Voxy shader resources remain subject to normal
resource-pack priority. The custom blend path activates only on a render-pipeline
instance whose final-blit shader was successfully transformed. Unsupported
shader anchors leave that pipeline on stock blend factors. Resource-pack reloads
rebuild an active Voxy renderer when the adapter is present or has just been
removed, so shader reads use the newly active pack.

The bridge maps the server's day, night, End and current-sky texture markers to
the existing scene sentinels. It preserves those sentinels through Voxy's SSAO
and fog/fade stages, while ordinary pixels retain the native blend behavior.
The SSAO path treats a full sentinel as non-occluding and preserves its color
and alpha. These changes do not replace the ordinary near-rendering path.

The adapter also handles unused biome ID slots in Voxy's model bakery. After
dynamic dimension registry changes, its indexed biome list can contain null
entries. Voxy 0.2.20-beta already skips these slots in one update path, but its
texture-baking path dereferences them while computing grass/foliage tints. The
adapter supplies Voxy's own fallback biome for those slots, preserving all IDs
and every non-null biome. This client crash cannot be fixed by a server shader.

## Verification

Both the server mod and optional module passed their full offline builds. The
OpenGL 4.6 blend readback preserves all 24 sentinel/background combinations and
matches stock blending for all 30 ordinary cases; all 24 stock negative controls
reproduce the original sentinel corruption.

The real Voxy 0.2.20-beta client check passed with four-chunk native view and
64-chunk LOD range. Four thick sky-material panels at 15.8–16.4 chunks were first
visited, then verified absent from the native client chunk cache. All day,
night, current and End sky crops matched same-ray native references exactly at
both clock phases. Resource-pack reload preserved the output exactly. Raw
controller data matches the frozen server snapshot; only the cloud clock has
the measured one-tick holder publication delay. The fixture restored its
blocks, player, clocks and force tickets, and stopped with Ledger drained.

Both the Sodium and enabled-Nvidium clients passed the sparse-biome crash
regression: each injected two null biome slots across a resource-pack reload,
and both real grass-model bakes completed. Two direct calls to the original
unsafe helper reproduced the NPE in each client, confirming the fixture reaches
the failing case. The tests preserve the biome list's indexed positions.

Reports: [client captures](../validation/voxy-sky-client.json),
[blend readback](../validation/voxy-blending.json). The tested artifact is
`voxy-compat/build/libs/govnoshevanie2-voxy-compat-0.1.0.jar`; install it only in
the client `mods` folder of players using this Voxy version. The server must
also use the updated resource pack containing the adapter include.

Crash diagnosis and installed artifact: [crash report](../validation/voxy-client-crash.json).
The second renderer check is recorded in
[Nvidium client captures](../validation/voxy-sky-client-nvidium.json).
