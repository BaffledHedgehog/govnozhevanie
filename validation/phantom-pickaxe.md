# Phantom pickaxe validation

Full offline build passed, including content, generation and texture rules.
Final built jar SHA-256: `06939d4db372d7fdf0705aa47fa8ab2339618c8f70849a91dcbe62de2faca432`.

- Native server mining: 61 checks passed; all six drops, real-block protection,
  native packet-only target, 4/200-block drop distances, phase reset, durability 67.
- Native light composition: 21 checks passed; skylight packets, 100-block downward
  reach, radius boundaries, moon subtraction and a stronger electric lamp.
- Existing electric lamp regression: 40 checks passed (earlier build in this patch).
- Real clients on an isolated non-input Windows desktop: vanilla renderer and
  Sodium, native held attack for 60 ticks, durability 1 then 2, celestial hiding,
  phase return, framebuffer cracks, and ordinary marker-colored blocks.
- Laser regression: near, oblique and far captures passed; 130 continuous green
  columns, minimum core brightness 255, zero leaked red marker pixels.

The vanilla and laser reports identify the preceding build. The final build only
corrects additive sun/moon compositing in the opposite-time sky-cube fallback;
final native and Sodium reports identify the final jar. Each report retains its
actual tested jar hash. No diagnostic shader overrides were used in these runs.

All fixture servers stopped and drained Ledger. Temporary forceloads, player
state, world clock and blocks were restored. Tests used two processors per JVM,
2 GB server / 1200 MB client heaps, below-normal priority and serial execution.

## Limits

Day/night sky-block backgrounds are reconstructed from visible sky samples;
closed rooms, other dimensions and the opposite time use an approximate sky.
This is not an exact reproduction of every native sky/star/weather pixel.
Mining needs the collision-free target four blocks away inside the build height
and an already loaded chunk; the test does not claim mining above build height.

No remote hosting deployment was performed.
