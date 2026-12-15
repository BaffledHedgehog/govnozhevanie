# Nexus / Grim registry-context regression

Run the executable regression with:

```powershell
python scripts/check-nexus-grim-registry-context.py
```

The runner starts an isolated server from `.tools/scanner-beam-check/server`, leaves its Grim mod enabled, and uses the private client desktop runner. It requires a built mod containing `NexusPacketContextRegistryMixin`; it refuses to start otherwise. It saves the compact report to `validation/nexus-grim-registry-context.json` and removes only its marked fixture world after the clean stop.

The probe compiles two actual generated Nexus worlds and enchantment registries, creates enchanted books and items in a native chest and player inventory, and generates a control chest from `minecraft:chests/simple_dungeon`.

The first real client session transfers the first world's generated enchantments, stays connected while the second registry is published, then tests again after configuration re-entry. The server checks old/new `RegistryAccess` identities and that the same per-connection context now references the new registry. The runner disconnects that client, starts a second session, and repeats transfers after login with the current registry.

The probe checks the context refresh at `ServerGamePacketListenerImpl.switchToConfig`, where the server player actually starts reconfiguration. The server compares every chest and inventory slot before and after each transfer round. The runner also requires zero Grim `Failed to encode ItemStack` errors and a clean server/Ledger stop. Both generated worlds' enchantment keys, levels, item counts, and vanilla loot stacks must remain present.

The current regression passed against build `c7239392a8db96f66f93c6cf20c4cbb2ca78cd4309357e446017b40d4dc2e19b`: 239 server assertions, both client sessions and reconfiguration passed, with zero Grim ItemStack encoding errors. World and Ledger saves completed; the owned fixture world and temporary force-load were removed.

Refreshing the Fabric context alone was insufficient: Grim's universal native-stack converter decodes enchantments without a PacketEvents user registry. The bridge scopes both encoding and decoding to the same immutable native registry snapshot, preserves vanilla enchantment metadata and generated keys/levels, and restores its thread-local scope in `finally`. This test covers inventory/equipment conservation; it does not assert anticheat movement compatibility.
