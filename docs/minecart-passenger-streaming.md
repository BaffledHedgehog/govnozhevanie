# Fast minecart passenger streaming

Minecraft 26.3's experimental minecart movement packets append interpolation
steps. A cart whose interpolated chunk stops ticking cannot consume those steps;
its local passenger also stops advancing. Ordinary entity position packets have
a native recovery path for non-ticking entities, but minecart step packets do not.

`MinecartPassengerSync` switches a ridden experimental cart to native absolute
position and velocity packets at eight blocks per tick. The switch recreates
only that rider's client copy, once, with the same entity ID and UUID, metadata,
velocity and passenger list in a bundle. This clears both interpolation lists.
Subsequent special minecart packets for that rider become absolute position
packets, and the server sends position plus velocity each tick. The authoritative
entity, inventory, momentum and speed gamerule do not change. Other observers
retain the native minecart stream.

The mode lasts until dismount, including when the server cart stops: a frozen
client cannot report its position while mounted, and stopping does not make an
old frozen client catch up. Velocity updates also clear rolling audio and motion
at rest. Ordinary rides below the threshold retain native interpolation; injecting
periodic absolute snaps into them would cause backward jumps through their queues.

The helper iterates connected players only and does not load or retain chunks.
Connection removal and server shutdown clear its per-rider state.

The real-client regression is `scripts/check-minecart-client.py`: the default
case covers native mounting, dismounting and walking; `--high-speed` covers a
4096-block track at 40 blocks per tick and braking; `--induce-freeze` additionally
sends native cache-center and chunk-unload packets. Clients run on a private,
non-input desktop. Reports include backward steps, braking velocity, client/server
position error and clean world/Ledger shutdown.
