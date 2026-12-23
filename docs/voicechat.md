# Simple Voice Chat

The main server runs the Fabric build `voicechat-fabric-2.6.28+26.3.jar`.
Its SHA-256 is `845938b6b9d6c73ecd97252fce303e1b30a883cee0fd1634681cff5a21c146f2`.
Download it from the [official Modrinth project](https://modrinth.com/mod/simple-voice-chat).

Voice uses the already allocated **UDP 25688** port. The advertised address is
`d12.joinserver.xyz:25688`; the server binds to the wildcard server IP.
Minecraft/query remains on 25916. No additional firewall rules were necessary.

The client needs Simple Voice Chat; joining without it remains allowed.
The user's existing `2.6.24+26.3` client and the `2.6.28+26.3` server both use
compatibility protocol 20. No client files or microphone settings were changed.
Voice range is 48 blocks, whisper range 24 blocks; groups remain enabled.

Validation uses the author's [official CLI utility](https://github.com/henkelmax/svc-cli-utils):

```text
svc ping d12.joinserver.xyz:25688 --attempts 3
```

The isolated startup check passed with the exact existing main-server mod JAR.
After clean world/Ledger saves, only Simple Voice Chat was installed and the server
restarted. External UDP ping succeeded; Minecraft status and voice startup logs
were also checked. This does not claim that anyone's microphone audio was recorded
or tested. See `validation/voicechat-startup.json` and `validation/voicechat-deployment.json`.

LSS/VSS `privacy.xray.mode` is set to `off` in its configuration. The ordinary
AntiXray mod is unchanged. No LOD cache files were manually cleared or rewritten.
This service installation does not publish the locally built armor/meteor patch.
