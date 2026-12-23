# Nexus boss spawn rate

Warden, Wither and Ender Dragon ambient spawn attempts receive one admission
roll with a probability of 1/10. Species resolution includes custom aliases,
phantom dragons and each world's special mob slots.

The ecology director rolls after choosing a species and before retrying
positions. This also reduces boss-only pools, without accidentally multiplying
the probability through placement retries. Native natural biome spawning uses
the same rule. Configured Nexus block and minecart spawners roll once when
ready; rejection consumes a normal native delay cycle.

The rule applies to existing dimensions and configured spawners without a data
migration. Existing entities, ordinary dimensions, explicit commands and
ability summons remain unchanged.

The registry-backed `nexus-boss-rate` server probe checks exact scripted draws,
seeded native RNG, ordinary species, dimension guards and boss aliases.
