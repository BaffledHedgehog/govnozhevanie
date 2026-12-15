# Nexus Bad Apple terrain masks

`src/main/resources/govnoshevanie2/nexus_badapple.bin` contains 48 binary masks
extracted from the exact frames in:

`E:\servers_mew\skywars2_last\luckywars-mod\src\main\resources\skywars2\badapple.baf2`

Source SHA-256: `e53daa853cc81ae7356e09f9757401ecefe9c5efb2c39b86448ca01281de23cb`.
The source is BAF2, big-endian header `(magic 0x42414632, width 228,
height 171, frames 2191)`, then LSB-first packed pixels. Frame zero is
absolute; later frames are XOR deltas. White pixels represent the figure.

The preparation script accepts the source and output paths as optional
arguments and verifies the source digest before decoding. It filters frames to
8–92% white occupancy, then chooses 48 evenly spaced frames from that ordered
set. Selected zero-based source frame indices:

`17, 56, 96, 151, 223, 262, 325, 364, 403, 467, 515, 554, 598, 637, 676, 727, 767, 806, 852, 892, 946, 985, 1025, 1064, 1103, 1163, 1204, 1243, 1291, 1331, 1377, 1424, 1466, 1511, 1554, 1593, 1644, 1705, 1750, 1793, 1859, 1898, 1938, 2014, 2053, 2092, 2132, 2171`.

Each source image is reduced to 76×57 by 3×3 majority sampling (five or more
white source pixels become white). The output header is big-endian
`(magic 0x4e584241, width 76, height 57, frames 48)`. It is followed by 48
absolute frames, each 542 bytes, row-major with LSB-first pixels. A set bit
means white. The 16-byte header plus pixel payload is 26,032 bytes.

Reproduce with `python scripts/prepare-nexus-badapple.py`.
