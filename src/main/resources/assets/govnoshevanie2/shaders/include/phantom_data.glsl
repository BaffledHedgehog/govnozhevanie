#ifndef GV2_PHANTOM_DATA_GLSL
#define GV2_PHANTOM_DATA_GLSL

// Framebuffer pixels, independent of resolution and GUI scale. Allocate each
// field consecutively from the bottom-left; wrap only when the row is full.
const int GV2_PHANTOM_CONTROL = 0;
const int GV2_PHANTOM_OUTLINE = 7;
const int GV2_PHANTOM_CAMERA = 16;
const int GV2_PHANTOM_ENVIRONMENT = 25;
const int GV2_PHANTOM_OUTLINE_DEPTH = 73;
const int GV2_PHANTOM_PIXELS = 81;

ivec2 phantomDataPixel(int index, ivec2 size) {
    int width = max(size.x, 1);
    return ivec2(index % width, index / width);
}

bool phantomDataRange(ivec2 pixel, ivec2 size, int first, int count) {
    int index = pixel.y * max(size.x, 1) + pixel.x;
    return index >= first && index < first + count;
}

#endif
