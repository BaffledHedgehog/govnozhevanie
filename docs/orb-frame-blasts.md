# Orb and unloading-frame blasts

Unloading frames ignore explosion damage and the explosion interaction that
could otherwise apply knockback or remove their filter. Ordinary frames and
manual attacks retain native behavior. Native attachment checks still require
a supporting block.

The obscene ball keeps the thrown item and its thrower as the native explosion
source. On impact its current body center moves toward the center of the cell
occupied immediately before movement, normally by at most 0.15 block per axis. The
explosion origin has no random jitter; random rebound behavior remains.

At most sixteen loaded fluid cells are checked against the current and incoming
item bounds and actual water height. Water contact, including partial contact at a cell
boundary or waterlogged slab, vetoes terrain destruction through the explosion
calculator. Native entity damage, explosion visuals and rebound continue.
Nearby shallow water that does not touch the item cannot veto the blast.

When the incoming item bounds touched water, the blast point is clamped inside
that actual water volume. This can move it farther than 0.15 block: a hopper's
dry internal bowl can put the entire item below the water cell in one tick.
Water at the corrected blast point retains terrain shielding. No wet state is
carried to later dry ticks, and the item movement/rebound itself is unchanged.
The dry bowl of a hopper directly below water uses that same water cell even
when slow entry takes several ticks. Other dry hoppers retain blast vulnerability.
