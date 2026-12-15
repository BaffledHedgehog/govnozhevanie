# Nexus Key assets

The initial placeholder was generated with the built-in `image_gen.imagegen` tool.
The user subsequently edited the shipped textures; those edits are preserved.

Prompt:

> Use case: game-asset. Asset type: Minecraft inventory item sprite, later resampled to a native pixel grid. Create a single readable magical key sprite for a mod item called Nexus Key. Transparent background. A vertical antique key with a large eye-shaped bow at the top and a short toothed shaft below. The bow is warm golden-orange eternal-source metal; inside it is a luminous pale pink-white distorted eye with a tiny cyan pupil. The shaft continues the same warm metal with two blocky teeth. Strict 32-by-32 pixel-art sprite, hard pixel clusters, no antialiasing, crisp classic Minecraft item art. Centered, front-facing, vertical, visible transparent margins. Restrained magical glow represented only by adjacent pixels. Muted warm gold, amber, pale pink-white, tiny cyan accent, dark brown outlines; 2–3 shade steps. Exact square canvas, transparent background, opaque sprite pixels only. Avoid text, symbols, watermark, background, checkerboard, realistic 3D rendering, soft edges, antialiasing, excessive tiny detail.

The inserted-eye model uses the vanilla 8×8 footprint and 3-pixel height.
`textures/block/nexus_key_inserted.png` is the user's 8×8 insert texture.
The top maps the complete image; sides map only its first three rows, with no
vertical squeezing of the complete eye graphic. The item's texture is separate.
