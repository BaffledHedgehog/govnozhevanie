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
and actual projection/FOV also affect zoom. Game time continuously increases zoom
instead of oscillating between zooming in and out. Rotation, pan and grayscale
bands retain their continuous animation.

The viewer color word combines winding with sixteen full clock turns per native
1200-second shader cycle, relative to entering the dimension. A half-cycle hint
lets the shader recover the correct cycle when clock and metadata packets arrive
on opposite sides of rollover. The server refreshes viewer state once per second;
the native shader clock supplies smooth frame-by-frame motion. GPU checks cover
40 minutes of monotonic zoom and early/late metadata at rollover in both precisions.

GPU checks cover both precisions, delayed anchors, small yaw/pitch deltas and both
projected faces. A private Sodium diagnostic compares actual camera inputs with
fixed inputs in the same framebuffer. The ordinary client fixture also captures
fixed-camera timed frames, a 44.999/45.001-degree anchor crossing, FOV changes and
multiple full turns. Diagnostic pack overrides belong only to the fixture.
