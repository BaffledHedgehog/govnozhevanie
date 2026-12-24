# Optional sky-block and Voxy client compatibility

This client-only module adds transparent foreground support for day, night,
current and End sky blocks on vanilla and Sodium renderers. It also adapts
Voxy's distant terrain shader reads. Voxy is optional. The main server mod
does not depend on this module, and clients do not install the server mod JAR.
Without this module the resource pack retains its original sky rendering;
its sky markers can still be altered by stained glass or other transparency.

For native terrain, the module closes the opaque main render pass, copies its
color once, and clears only the four existing sky color markers to zero
RGB/alpha in a color-only fullscreen pass. It then resumes the same main
color/depth attachments before transparency. The final sky pass reads the
saved color to identify the sky type; native depth keeps its normal occlusion
behavior. Foreground RGB and
coverage compose natively, and the final pass adds sky color multiplied by
remaining transmittance. This applies before both classic and improved
transparency. The module supplies the extra sampler directly to the native
post pipeline; clients without it use the original shader branch.

The color copy uses one full-resolution texture (four bytes per pixel), reused
between frames and released on resize/reload/renderer shutdown. World terrain
shaders and native depth values retain their original behavior. No entities,
block scans or additional chunk requests are involved. Real private-desktop
clients checked all four sky kinds behind green stained glass: vanilla classic,
Sodium classic and Sodium improved transparency. Each run captures the same
camera with bare sky blocks, glass in front, and ordinary stone behind glass.
The original unmodified-client negative control still reproduces the failure.

Version 0.1.1 uses exact sky signatures: type in red, zero green/blue and alpha
253. Face UVs are no longer carried in those channels because the sky is evaluated
from the camera ray. Pale sun/moon pixels with the same red/alpha values must
remain ordinary scene pixels. The shipped mask is checked with real GPU readback
against those colors and against the older, ambiguous mask.

A fixed 80-byte client buffer supplies vanilla's extracted cloud camera, mode,
range, fog distance, color, height and fractional world time. The resource-pack shader respects
clouds OFF and the flat FAST mode, and wraps the split clock against the actual
cloud texture width. Both native include-loading paths enable this shader branch.
Scene depth separates clouds already drawn in front of a distant sky block from
clouds reconstructed behind a nearby block, avoiding a second cloud layer.
Update the client module and server resource pack together.
The analysis subtracts the same-frame foreground and verifies one physically
valid transmittance per pixel shared by RGB; glass decoration has variable
alpha and therefore cannot be tested with one constant for the entire crop.

Reports: [vanilla](../validation/phantom-sky-glass-all-compat-all-vanilla.json),
[Sodium](../validation/phantom-sky-glass-sodium-all-compat-all-classic.json),
[Sodium improved transparency](../validation/phantom-sky-glass-sodium-all-compat-all-improved.json).

## Supported client

- Minecraft 26.3, Java 25, Fabric Loader 0.19.5 or newer.
- Optional Voxy 0.2.20-beta exactly. Its shader loader and patch anchors are private to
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

The Voxy bridge maps the server's day, night, End and current-sky texture markers to
the existing scene sentinels. It preserves those sentinels through Voxy's SSAO
and fog/fade stages, while ordinary pixels retain the native blend behavior.
The SSAO path treats a full sentinel as non-occluding and preserves its color
and alpha. These changes do not replace the ordinary near-rendering path.

The adapter also handles unused biome ID slots in Voxy's model bakery. Voxy
assigns its own local IDs and invokes new-biome callbacks after releasing the
mapper lock, so concurrent registrations can publish callbacks out of ID order.
Its bakery explicitly fills intervening slots with null. This does not require
invalid server biome IDs. Voxy 0.2.20-beta skips these slots in one update path, but its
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
`voxy-compat/build/libs/govnoshevanie2-voxy-compat-0.1.2.jar`; install it in
the client `mods` folder. Voxy users must use the version above. The server must
also use the updated resource pack containing the adapter include.

Crash diagnosis and installed artifact: [crash report](../validation/voxy-client-crash.json).
The second renderer check is recorded in
[Nvidium client captures](../validation/voxy-sky-client-nvidium.json).

## December 23 Nexus client crash

`crash-2026-12-23_23.48.04-client.txt` has the same null-biome tint failure:
`ModelFactory$1.getBlockTint:826`, called through `captureColourConstant:858`
and `processTextureBakeResult:666`. The client was in `nexus/18/world`, with
Voxy `0.2.20-beta`, Sodium and Nvidium; Iris was installed with shaders off.
The compatibility module is absent from that report's loaded-mod list.

Give the affected player the client JAR above, keep only one version of this
module in their client `mods` folder, and fully restart Minecraft. Installing
it on the dedicated server or reloading a resource pack does not install a
client mixin. No world or Voxy-cache deletion is required. This diagnoses the
reported stack; it does not claim that unrelated client crashes are fixed.

Server-side packet ordering cannot guarantee the order in which Voxy's client
workers invoke those callbacks. Replacing Nexus biomes with a restricted vanilla
palette or withholding LOD data would change rendering/content and would not be
an equivalent fix for the client's null handling. No such restriction is applied.

Evidence: [December 23 crash diagnosis](../validation/voxy-nexus-crash-2026-12-23.json).
