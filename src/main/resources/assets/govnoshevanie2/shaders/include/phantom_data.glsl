#ifndef GV2_PHANTOM_DATA_GLSL
#define GV2_PHANTOM_DATA_GLSL

// Framebuffer pixels, independent of resolution and GUI scale. Allocate each
// field consecutively from the bottom-left; wrap only when the row is full.
const int GV2_PHANTOM_CONTROL = 0;
const int GV2_PHANTOM_OUTLINE = 7;
const int GV2_PHANTOM_CAMERA = 16;
const int GV2_PHANTOM_ENVIRONMENT = 25;
const int GV2_PHANTOM_OUTLINE_DEPTH = 108;
const int GV2_PHANTOM_PIXELS = 116;
const int GV2_PHANTOM_PACKET_COPIES = 3;

int phantomPacketCopies(ivec2 size) {
    return clamp(size.x / GV2_PHANTOM_PIXELS, 1, GV2_PHANTOM_PACKET_COPIES);
}

ivec2 phantomDataPixel(int index, ivec2 size) {
    int width = max(size.x, 1);
    return ivec2(index % width, index / width);
}

bool phantomDataRange(ivec2 pixel, ivec2 size, int first, int count) {
    int index = pixel.y * max(size.x, 1) + pixel.x;
    return index >= first && index < first + count;
}

ivec2 phantomPacketPixel(int copy, int index, ivec2 size) {
    // The middle record starts at the crosshair, rather than extending left
    // into the raised shield. Clamp it before the right record on narrow views.
    int right = max(size.x - GV2_PHANTOM_PIXELS, 0);
    if (size.x < GV2_PHANTOM_PIXELS) return phantomDataPixel(index, size);
    int copies = phantomPacketCopies(size);
    int start = copies == 1 ? 0 : copies == 2 ? (copy == 0 ? 0 : right)
            : copy == 0 ? 0 : copy == 1 ? min(size.x / 2, right - GV2_PHANTOM_PIXELS) : right;
    return ivec2(start + index, 0);
}

bool phantomPacketRange(ivec2 pixel, ivec2 size, int first, int count) {
    if (size.x < GV2_PHANTOM_PIXELS)
        return phantomDataRange(pixel, size, first, count);
    int copies = phantomPacketCopies(size);
    for (int copy = 0; copy < copies; ++copy) {
        int right = max(size.x - GV2_PHANTOM_PIXELS, 0);
        int start = copies == 1 ? 0 : copies == 2 ? (copy == 0 ? 0 : right)
                : copy == 0 ? 0 : copy == 1 ? min(size.x / 2, right - GV2_PHANTOM_PIXELS) : right;
        if (pixel.y == 0 && pixel.x >= start + first && pixel.x < start + first + count) return true;
    }
    return false;
}
#endif
