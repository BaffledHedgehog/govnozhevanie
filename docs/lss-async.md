# Loaded LOD columns

The optional bridge targets the pinned LSS 0.24.0 server API. It changes loaded
column probes; LSS keeps its existing protocol, disk reader, compression, store,
generation service and networking. Existing Voxy/LSS clients need no update for
this server change.

MAIN copies section palettes and light layers. One daemon worker with reduced
priority performs x-ray masking, native section serialization and v20 translation
using detached copies. Biome identities are copied into an immutable string table;
block-state IDs use Minecraft's startup-built registry. Workers never query a live
level or chunk. Masking and light/content-band rules match LSS's native encoder.

The capture budget is four columns per tick with a soft 1 ms capture deadline.
There are at most 32 queued encoder jobs, a conservative 32 MiB retained-data
reservation, and 8192 job metadata entries. Each declaration discovers at most
LSS's existing 512 eligible requests per player. Discovered loaded requests awaiting
capacity retain metadata without allocating section copies.

Native request handoff is enabled before player-state publication. MAIN discovers
loaded requests before releasing the exact declaration generation. The router
holds a pending request until its matching result is present in the routing
snapshot. This prevents an older snapshot from diverting an unsaved loaded column
to the disk reader. Ready results survive latest-wins snapshots until consumed.

Invalidation authority is captured before copying and checked again before use.
New declarations, dimension changes and disconnects cancel obsolete work. Native
registrations retire before their queues are released. A compatibility failure
restores the original contained serializer, retaining the gate until its exact
fallback row is available; a failed native serializer remains fail-closed for the
pending loaded request. Shutdown stops the native processor before releasing the
bridge's gates and worker.

Validation:

- `powershell -NoProfile -File scripts/build.ps1 -Offline`
- `python scripts/check-lss-async.py`: native byte parity including ores, sky and
  steel blocks; later live edits; stale invalidation; declaration handoff;
  reconnect/disconnect; a blocked encoder with 33 loaded requests; queue/memory
  limits and complete cancellation before the worker resumes; injected encoder
  failure, stable synchronous fallback rows and invalidation during fallback.
- `python scripts/check-lss-async-client.py`: actual Voxy/LSS wire delivery and
  framebuffer capture with fresh cache. Six target chunks stay absent from the
  vanilla client while the distant concrete wall appears.
- `python scripts/check-content-edges.py nether-roof-portal`: startup with LSS
  disabled, portal round trips and unrestricted roof entry.

Reports are `validation/content-edge-lss-async.json`,
`validation/lss-async-client.json` and `validation/lss-async-wire.png`.
The earlier live profile in `validation/remote-lag-profile.json` is a workload
baseline, not a post-deployment TPS measurement. Other native LSS MAIN work,
including dirty-content observation, is outside this loaded-probe bridge.

Wire-layout and biome-table adaptation credit: [LOD Server Support 0.24.0](https://github.com/VoX/lod-server-support/tree/5757ec2c60234d06324704195d20f3390f4972ce).
Its MIT notice is included in `META-INF/LICENSE-LSS-bridge.txt` in the built mod.
