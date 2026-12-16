# Nexus gateway frames

The dedicated Nexus gateway decorator already used the day sky block. A second
path remained: biome compilation samples vanilla placed features, including the
native End gateway feature. That feature hardcodes bedrock in its placement code,
so changing generated feature JSON materials cannot replace its frame.

The native feature now chooses the day sky block in Nexus dimensions. Its native
gateway center, exit data, geometry and ordinary-world bedrock behavior remain
unchanged. This also covers native runtime placements through that feature.

Existing gateways enqueue frame repair when their native block entity loads.
The queue has one position per loaded gateway, removes unloaded gateways, and
processes at most eight gateway positions per level tick. Only the twelve native
frame cells are inspected and only bedrock is replaced. Player edits using other
blocks and bedrock outside those frame cells survive. Repair waits for the full
footprint to be loaded and never loads a neighboring chunk. Level unload releases
its queue. There is no world/chunk/block scan and no retained generation state.

`NexusGatewayChecks` exercises actual native feature placement and exact-frame
legacy repair, including preserved player edits and unrelated bedrock. It restores
every modified fixture cell afterward.
