# Extended light and sky-block reloads

Electric lamps, Sun cubes and Moon cubes keep detached light fields. Native
chunk lighting remains unchanged. Outgoing full-chunk and partial light packets
compose the fields after Polymer's native carrier-light adjustment.

The chunk sender now schedules a fresh field correction after the actual full
chunk payload is sent. This closes the gap where a correction was discarded
before a joining viewer started tracking that chunk. Delivery uses the existing
two-chunk-per-tick budget; there is no per-tick world scan.

Reloading an unchanged source chunk reconciles its index without removing and
reinserting every Sun/Moon position. Terrain edits queue another solve without
invalidating an already running snapshot. Source removal or a power-source
change still invalidates stale work. Continuous building or piston motion can
therefore no longer indefinitely prevent a lamp's first field publication.

End-sky blocks use the existing private sky-material pipeline. A camera world
ray samples the original Minecraft End texture with its native rotations,
repetition and tint. The inventory artwork remains separate. Ordinary sky,
celestial bodies and unrelated bloom materials retain their previous paths.

## Validation

- Full offline build, including content and generation rules.
- `content-edge-phantom-light-baseline.json`: the previous local server JAR
  fails source reindexing at tick 44; the updated JAR passes all 26 checks.
- `content-edge-electric-lamp.json`: 46 checks, including continuous terrain
  changes, radius-200 falloff, cold terrain, opacity and exact power reservations.
- `electric-lamp-client.json` and `electric-lamp-client-sodium.json`: real
  private-desktop clients reconnect with an active lamp, then reconnect under
  Moon darkening. The distant sample remains block light 15, then 0 under the
  Moon, and returns to native glowstone light 14 when the Moon is removed.
  An edit and lamp power-off are also checked. Worlds and force-loads are restored.
- `sky-block-client.json` and `sky-block-client-sodium.json`: 23 framebuffer
  captures per renderer, including an actual native End-sky reference at the
  same camera pose, day/night counterparts, orbit stability and ordinary blocks.
  Only two representative captures per renderer are retained.

These are isolated fixture checks; the normal local gameplay server is not
restarted or modified by the test runners. Every fixture server stops cleanly
and drains the Ledger save queue. Nvidium's material path is updated but this
patch's actual client runs cover vanilla rendering and Sodium.
