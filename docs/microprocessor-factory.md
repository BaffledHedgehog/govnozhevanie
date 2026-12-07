# Microprocessor factory template

Put the actual ASML build at
`src/main/resources/data/govnoshevanie2/structure/microprocessor_factory.nbt`.
It must be a vanilla structure-block NBT containing exactly one
`govnoshevanie2:microprocessor_factory` controller. That block defines the
placement anchor and initial horizontal facing. Placing the controller rotates
the template around this anchor to match its facing. Air and structure-void cells
are ignored; other blocks and their rotated states must match. Decorative block
entity contents are not required for assembly. Maximum template size is 16384
saved cells. The supplied 8×4×3 template is packaged with all steel blocks replaced
by `govnoshevanie2:smart_mechanisms`. The original world structure file is untouched.

The guide uses small, shadowless Polymer block displays only in air cells.
An occupied cell hides its guide even when the placed block is wrong. Completing
the structure clears all displays, plays level-up once and emits 500 happy
villager particles over the structure's bounds enlarged by one block. Completion
state survives reloads, avoiding repeated celebrations on every restart. Block
changes invalidate only structures watching that position. No terrain scan or
chunk loading is used for construction checks.

All three factories use the existing steel-furnace block/entity implementation,
input routing, face output, containers and copper energy reservations. They have
no GUI and are insulated mechanical conductors. The microprocessor controller
has nine input slots. Four lanes can run concurrently; stock is reserved logically
across lanes and consumed only when their outputs complete. A missing paid tick
resets that lane's progress without consuming inputs. No unpaid offline time
produces items. Clocks save per recipe ID; old steel-furnace clocks remain valid.

Processing definitions live in `data/govnoshevanie2/factory_recipe/*.json`.
Crafting definitions remain native datapack recipes. Factory recipe books come
only from the lost engineer, independently of the smith's existing book pool.
The engineer is a persistent native villager variant, explicitly summonable with
`/summon gv2:lost_engineer`, and appears in one Nether roof house per 512×512 region.
Five native trade sets use native
villager progression, restocking, usage limits and XP. Only the workstation
dependency is removed. Future component trades belong in its level-5 trade tag.

The engineer's journal currently contains practical factory instructions. Its
story text can be replaced using the existing RU/EN page translation keys.
