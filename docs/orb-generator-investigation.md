# Orb generator lifecycle investigation

The reported machine is near Overworld `-592 65 1420`. Its two chambers use
waterlogged bottom oak slabs over intake hoppers, with a 320-item hopper clock.
The native nine-chunk snapshot preserves block entities and pending block ticks.
The fixture starts two new orbs through native dropper behavior.

The current artifact was checked for 12,000 ticks after removing fixture
forceloads, then 12,000 ticks after a clean restart with only CopperNetworks
restoring its saved tickets. A second restart forced the nine fixture chunks
only for the final inventory audit: **two orbs, zero suspensions**. All four
machine chunks had the same initial 11-tick loading gap after restart, then
both clock hoppers transitioned four times. The observation retains its raw
`INCOMPLETE` status for that initial gap; it is not an uninterrupted-clock pass.
The maximum sampled orb age was 5,094 ticks, below the 6,000-tick lifetime.

The native hopper/dropper recycling check independently verifies that a new
item entity starts at age zero; entity age is not carried through its ItemStack.
The older 125,000-tick continuous-loading report is tagged with its own artifact
hash and must not be presented as a test of a different build.

**The reported conversion has not been reproduced and is not marked fixed.**
Whether other players remain online when the owner leaves is still unknown.
No production orb behavior was changed during this investigation.

Internal tools: `inspect-orb-generator.py` reads only bounded saved SFTP records;
`check-orb-generator-lifecycle.py --run` uses the current build by default,
verifies its SHA-256, copies it into the private check server for all phases,
and restores the previous check-server JAR after clean shutdown. It never
updates a normal gameplay server. `--prepare` and `--cleanup` operate only on
the exact marked fixture world. Temporary snapshots and worlds are not tracked.

Compact evidence: [lifecycle](../validation/orb-generator-lifecycle.json),
[recycling](../validation/content-edge-orb-recycle.json),
[older continuous run](../validation/orb-generator-snapshot.json).
