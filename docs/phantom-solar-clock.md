# Solar night after registry publication

Nexus creation republishes registry snapshots. The world then exposes new
`Holder.Reference` objects for the same clock keys, while `ServerClockManager`
continues to use its original references in time packets. References compare
by identity. The old solar-night rewrite looked up the new holder in that map,
found no entry, and sent normal daylight to the client.

The sky presentation already assumed artificial midnight. Its hidden-Moon patch
therefore appeared as a black oval at the zenith, while the actual Sun remained
visible elsewhere. The same issue could persist without entering a Nexus: any
player's Nexus creation publishes the shared registry snapshot.

The rewrite now locates `WorldClocks.OVERWORLD` by key and updates the packet's
original holder entry. Other clock states, game time and the input packet are
preserved. Artificial night changes only the player's displayed Overworld clock.

The real-client regression republishes existing clock entries through the same
`NexusRegistries` batch API, retaining their keys, values and numeric IDs. It
then mines the Sun at time 1000, rather than noon, where the misplaced mask can
coincide with the Sun and conceal the defect.

```
python scripts/check-phantom-sky-client.py --sodium --registry-refresh --expect-clock-fixed --sun-time 1000
```

On the old JAR the client retained time 1000 and the captured framebuffer showed
both the Sun and the black oval. With the fix it receives paused time 18000,
the Sun disappears, and the night sky contains stars and clouds. Full Sun/Moon
mining, recovery times, input, sound cadence and framebuffer checks pass with
Sodium, Nvidium, Voxy, Sodium Extra and the installed 0.1.0 compatibility addon.
The same registry-refresh case also passes with rain and night vision.

No shader or client-mod update is required for this repair. The before/after
frames and clock telemetry are retained in `validation/sun-holder-mismatch-*`.
