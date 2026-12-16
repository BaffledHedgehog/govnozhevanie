# Native effect amplifiers

Server-side native effect instances retain nonnegative integer amplifiers through
`Integer.MAX_VALUE`. Constructors, copies, hidden effects, entity NBT and native
potion custom-effect codecs use the same value. Amplifier zero is effect level one.
Negative constructor input retains vanilla's zero clamp.

The native status-update packet and native effect stream use a VarInt amplifier.
No additional client protocol is introduced. An unmodified client still clamps
its own effect instance to amplifier 255; its HUD and local effect state therefore
cannot represent the full server value. Server persistence and execution do not
depend on that client state. Packet codec checks alone do not verify a real
client connection or client gameplay.

Poison, Wither and Regeneration keep native low-level cadence. Amplifiers above
31 no longer wrap Java's shift distance and always reach the one-tick cadence.
Through amplifier 255 their native one-point tick power is retained. Above 255,
power doubles for each additional amplifier level; only the floating-point
representation saturates at `Float.MAX_VALUE`. Poison damage remains nonlethal.

Instant Health/Harming use floating-point exponential power from amplifier 29,
where vanilla's signed integer shift first overflows. Undead inversion, splash
proximity and indirect damage ownership remain native. Attribute modifiers,
Absorption, Hunger and Saturation widen arithmetic before an integer addition or
multiplication can overflow. Ordinary modifiers retain native attribute limits.
Procedural `govnoshevanie2:artifact/*` and `govnoshevanie2:ability/*` modifiers
bypass the server attribute upper range, while retaining its minimum and a finite
representation. Attributes exposed through native float getters (maximum health,
scale and maximum absorption) saturate at `Float.MAX_VALUE`; double-valued
attributes retain `Double.MAX_VALUE`. These are representation limits rather than
gameplay quality tiers. Native `minecraft:effect.*` bonuses above their attribute's
ordinary maximum receive the same upper-range exception.

Native food nutrition also widens its addition only when the integer sum would
overflow. An item with `Integer.MAX_VALUE` nutrition therefore fills hunger up
to the native 20 instead of wrapping to zero. Ordinary food arithmetic is unchanged.

Native XP total and score additions saturate only when their integer representation
would overflow. XP progress and native level growth still receive the original
amount. Ordinary negative XP and score changes retain native behavior.

Positive native item cooldowns whose deadline would overflow the tick counter use
modular elapsed ticks on the server. Their original duration and cooldown-start/end
notifications remain intact. Ordinary deadlines use the original implementation.
An unmodified client's own deadline arithmetic can still overflow for an extreme
duration, so its cooldown overlay may clear early even while server use remains
blocked. No client HUD or prediction compatibility is implied.

Unmodified clients still apply their own native attribute limits. Large health,
attack, movement or effect values can therefore have client display/prediction
limits even when the server correctly executes and saves them. These server
changes do not establish client movement or anticheat compatibility.

`NativeAmplifierChecks` supplies serial native-server checks for constructors,
copies, potion/effect/entity persistence, packet round trips, periodic effects,
instant healing and undead inversion, and high-level attribute/food arithmetic.
