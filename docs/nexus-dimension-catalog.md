# Nexus command dimension catalogue

Nexus IDs are stored in base 36 and do not encode branch depth. Saved worlds
remain in `gv2_nexus/chains.json` while their live `ServerLevel` objects can be
closed after an idle period. Native dimension completion previously used only
the currently loaded level keys, so a client could list one world even when
many deeper worlds remained saved.

Login packets and server command suggestions now merge loaded dimension keys
with the active saved Nexus catalogue. Retired `registry_only` definitions are
excluded. Listing neither opens worlds nor generates chunks. The global
`MinecraftServer.levelKeys()`, ticking-level map and idle-unload policy are
unchanged. A client's native dimension list refreshes on login/reconfiguration;
newly compiled Nexus worlds already trigger the existing registry refresh.

The `nexus-dimension-catalog` native fixture verifies `/execute in` completion,
the native login packet codec, deduplication and archived-world exclusion,
while checking that neither its two saved fixture worlds nor any other level
is opened. The temporary metadata is removed before the fixture returns.
