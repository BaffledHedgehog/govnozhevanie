# Copper comparator voltage

A comparator directly facing a conductor in a Mechanism Heart circuit reads
`floor(voltage * 15 / 1000)`, clamped to 0–15. This includes vanilla copper and
its waxed and partially oxidized forms, as well as custom mechanical members.
Ordinary electrical redstone output remains 15 whenever the circuit has power.
The network tracks analog readings separately so changes between two positive
voltages update the comparator even when that redstone output stays at 15.
Directly facing comparators are indexed as analog samplers independently of
contact-shape overlap. Horizontal chains and top slabs therefore update their
readings even though their shapes do not touch the comparator's thin base;
ordinary electrical connections retain their existing face-contact checks.

Electrical redstone output uses those same contact masks for dust as well as
other redstone inputs. A chain exposes only its two axis ends; slabs, trapdoors
and stairs expose their actual boundary faces. Dust no longer bypasses this
test when queried, first indexed or attached to an existing circuit. Analog
comparator sampling remains independent of electrical shape contact.
Attaching or changing a receiver also queues its native neighbor update when
voltage stays constant, so a newly placed lamp or wire sees the existing power.

The override belongs to `ComparatorBlock.getInputSignal`, which supplies world
and position context. Globally setting `BlockState.hasAnalogOutputSignal()` on
copper would also intercept native solid-block comparator behavior outside
circuits. The contextual hook leaves those inputs unchanged, including lit
copper bulbs. Copper chests remain inventory terminals and retain their native
fullness output. Fully oxidized copper remains an electrical nonconductor.

No chunks are loaded by a voltage query. Updates reuse indexed circuit
comparator endpoints and the existing bounded notification queue.

The `copper-comparator` content-edge fixture measures native comparator block
entity output through actual scheduled ticks. It covers conducting oxidation
stages, wax, six copper families (including horizontal chains and top slabs)
and positive-to-positive voltage changes,
plus oxidized-block, chest-fullness and disconnected-bulb controls.

The separate `copper-direction` fixture checks native weak, strong and control
input queries, live dust and lamps, all chain axes and wax/oxidation forms, and
the analog comparator exception.
