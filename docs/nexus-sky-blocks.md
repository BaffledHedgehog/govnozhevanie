# Sky blocks viewed inside Nexus worlds

Current, daytime and nighttime sky blocks inside a Nexus now sample that
Nexus's native environment and default clock. Sky and fog colors include its
local biome attributes, cloud color and height come from its own environment,
and the alternative time remains exactly 12000 ticks ahead. Clock matching uses
the resource key, preserving behavior when dynamic registries replace holders.

The shader follows the Nexus dimension type's native skybox: an Overworld-style
sky includes its sun, moon and stars; an End-style sky uses the native End cube;
a skybox-less dimension uses its fog background. Native clouds remain a
separate composited layer. The explicitly named End Sky Block retains its End
cube in every dimension. Ordinary Overworld, Nether and End behavior is unchanged.
Overworld-only sun/moon removal does not hide celestial bodies in a Nexus.

The 83-byte environment packet reuses reserved byte 44 for Nexus skybox flags.
No packet-size or client-addon uniform-layout change is required. Native cloud
snapshots already describe the viewer's current level; their local-environment
selection now also includes Nexus worlds. Cached environment views are released
when a level unloads.

`nexus-sky-environment` checks all three skybox types, packet values, local and
opposite clock/cloud fields, read-only sampling and registry-holder replacement.
The existing real-client framebuffer comparison accepts
`--nexus-skybox overworld|end|none`. It uses a disposable native Nexus level with
controlled biome colors, cloud height and clock, while comparing against that
same level's ordinary native sky at both times. Temporary world folders have
an exact fixture marker and are removed after the isolated server stops.

Validation: the full offline build passed, the native environment fixture passed
113 checks, and all three Nexus skyboxes passed 23 framebuffer captures each on
Sodium, Nvidium, Voxy and Sodium Extra with compatibility addon 0.1.2. A separate
23-capture Overworld regression also passed. Native cloud boundaries must be
present in the tested crops; both their alignment and the ordinary terrain
outside sky blocks are compared. These captures test the steady End sky, not a
transient End flash.
