# Multiple wireless redstone links

Each transmitter keeps a list of bound compasses. A compass adds one receiver;
inserting another compass for the same receiver does not consume it. Receivers
take the strongest input among all linked transmitters. A newly added receiver
immediately receives the existing input even when that input has not changed.

Empty-hand right click returns the last inserted compass and removes only its
link. Breaking the transmitter drops every stored compass once. Native piston
movement preserves all slots and retargets compasses when receivers move,
including a single push that moves both ends.

The saved format remains a flat list of compass slots, so previous one-compass
records load without conversion. Runtime lookup groups those slots by sender.
No periodic scan is added for idle links.

`python scripts/check-content-edges.py wireless-multi` exercises fan-out,
maximum input, duplicate insertion, extraction, saved-data codec round trips,
native piston moves and item conservation.
