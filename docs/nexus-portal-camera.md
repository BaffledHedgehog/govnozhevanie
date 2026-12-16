# Nexus portal camera

The shader derives yaw from the view-space X components of both horizontal
surface axes. It does not divide by pitch or switch formulas at a pitch threshold.
The model's bottom UV reverses V so both faces share the same world axes.

Native item displays add a 180-degree Y rotation even in NONE context. The shader
undoes that rotation before matching the per-viewer winding anchor. Without this,
yaw zero lay on the opposite branch cut: neighboring fragments selected opposite
turns and produced horizontal noise and whole-field jumps.

The server communicates only coarse winding. Live camera orientation supplies the
sub-turn, so ordinary delayed quarter-turn packets do not step the view. Distance
and actual projection/FOV also affect zoom. Game time now changes zoom, rotation,
pan and grayscale bands more visibly. Its periodic terms remain continuous over
the native 1200-second uniform rollover.

GPU checks cover both precisions, delayed anchors, small yaw/pitch deltas and both
projected faces. A private Sodium diagnostic compares actual camera inputs with
fixed inputs in the same framebuffer. The ordinary client fixture also captures
fixed-camera timed frames, a 44.999/45.001-degree anchor crossing, FOV changes and
multiple full turns. Diagnostic pack overrides belong only to the fixture.
