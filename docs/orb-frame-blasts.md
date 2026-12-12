# Orb and unloading-frame blasts

Unloading frames ignore explosion damage and the explosion interaction that
could otherwise apply knockback or remove their filter. Ordinary frames and
manual attacks retain native behavior. Native attachment checks still require
a supporting block.

The obscene ball keeps the thrown item and its thrower as the native explosion
source. On impact its current body center moves toward the center of the cell
occupied immediately before movement, by at most 0.15 block per axis. The
explosion origin has no random jitter; random rebound behavior remains.

At most eight loaded fluid cells are checked against the current item bounds
and actual water height. Water contact, including partial contact at a cell
boundary or waterlogged slab, vetoes terrain destruction through the explosion
calculator. Native entity damage, explosion visuals and rebound continue.
Nearby shallow water that does not touch the item cannot veto the blast.
