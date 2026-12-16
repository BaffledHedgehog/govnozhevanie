# Nexus material domains

Newly compiled Nexus terrain uses version 2 material rules. Common material
styles describe three-dimensional bodies: massive rock, patches, veins, breccia,
inclusions, geodes and faulted bodies. Deliberate tilted strata now occupy one
out of 128 seeded style rolls, rather than one out of eight. This is a material
domain choice, independent of the world's geometric terrain family.

The seven common styles classify an orthonormally rotated 3-D domain, so every
common boundary depends on all world axes. Faults use folded noise bodies rather
than an indefinitely repeated planar sequence. The rotation needs no additional
noise calls, chunk scans, caches or writes to neighboring chunks. Rock palettes
remain unchanged; Overworld forks retain their familiar biome surface materials.

Saved version 1 `nexus_strata` rules intentionally still evaluate their original
tilted horizontal formula. Deleting region files without deleting saved Nexus
metadata therefore does not upgrade those compiled definitions. No migration of
intermediate test worlds is introduced by this patch.

`NexusGeologyRulesTest` checks 4096 seeded style selections, 256 raw 32×32×32
material masks and world-border samples. Common-style masks must vary along all
axes and cannot predominantly transition along Y while remaining horizontally
uniform. The bounded check finds 23 stratified selections out of 4096, zero
accidental horizontal cakes, and a worst common-style Y/(X+Z) transition ratio
of 0.529 (an isotropic field is approximately 0.5). These are raw material masks,
not an assertion that every possible terrain family is unlayered.

Representative material seeds for a visual fixture are 0 (geodes), 1 (breccia),
4 (inclusions), 5 (patches), 6 (faults), 10 (massive), 25 (veins) and 249 (intentional
strata). A real biome's material seed is its saved landform seed, so a whole
world's seed alone is not the selected style.
