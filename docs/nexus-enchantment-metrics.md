# Native enchantment appraisal

Native effects are evaluated at their actual level, then composed in registry
iteration order for the carrier before appraisal. SET replaces earlier values;
probability reductions multiply and immunity rolls combine as a union.

Reference cases are an 8 HP ordinary hit, a three-block mace fall, a 25-tick
crossbow charge, a 20-second fishing wait and a ten-second status encounter.
One utility point corresponds to four additional HP per hit, 16 percentage points of
protection, or 20% movement speed in the respective reference case. These are
explicit comparison weights, not a claim that every situation is interchangeable.

Charge time is rated by firing-rate gain with a one-tick native minimum;
projectile count starts at one and integral count is respected. Damage, count
and charge rate receive a throughput interaction term. Native protection,
conservation probabilities, fishing wait and armor ranges saturate where the
mechanic stops improving; artifact quality itself has no cap.

Attribute modifiers are composed using additive, base-multiplied and
total-multiplied operations against explicit player/equipment baselines.
Reduction of fall-damage multiplier and burning time is useful; increasing them
is not. Cosmetic/ambiguous gravity, scale and waypoint modifiers add no value.

Periodic native events include cadence and requirements probability. Status
buff appraisal uses specific speed, regeneration and resistance mechanics;
long durations refresh rather than being valued as unlimited simultaneous buffs.
The estimator remains a reference model: it does not simulate pathfinding,
player aim, every enemy armor configuration or every battle.
