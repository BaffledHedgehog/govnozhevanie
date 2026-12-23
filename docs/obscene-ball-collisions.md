# Waterlogged launch chambers

Native default dispensing creates an item at the output cell's Y + 0.34375 for
horizontal launches. A waterlogged bottom slab occupies Y through Y + 0.5, so
the item starts embedded. Native item escape physics can then move the ball
through the chamber and allow a later dry explosion to damage the source.

Obscene balls now find the nearest collision-free item box inside that same
water cell during either stack constructor, with a first-tick fallback for
loaded entities. Collision-shape vertical edges provide candidate heights;
the item must fit fully within the cell. Stack count, motion and age are
preserved. The change does not add a per-tick world scan or load chunks.

Native checks:

```
python scripts/check-content-edges.py orb-waterlogged
python scripts/check-content-edges.py orb-chamber
python scripts/check-content-edges.py orb-recycle
```

The waterlogged test runs 96 deterministic launches for each of three hopper
states: locked, accepting items, and full. It includes the slab, obsidian sides
and ceiling, and a dense deepslate foundation matching the reported mechanism.
The old version produced 288 embedded launches, 10 escaped balls and one
destroyed source. The repaired version produced zero in all three categories.
The ordinary full-water chamber and 67 recycling checks also pass.
