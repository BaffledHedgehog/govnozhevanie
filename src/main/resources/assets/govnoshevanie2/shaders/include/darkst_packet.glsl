// RGB is never overwritten. Alpha packets avoid every existing private material tag.
const int GV2_HOLE_PIXELS = 57 * 16 * 6;
ivec2 holePacketAddress(int index, ivec2 size, int copy) {
    int span = size.x - 8;
    ivec2 point = ivec2(4 + index % span, index / span);
    if (copy == 1) {
        point.x = 4 + (index + span / 2) % span;
        point.y = size.y - 1 - point.y;
    }
    return point;
}
int holePacketIndex(ivec2 pixel, ivec2 size) {
    if (size.x <= 8 || pixel.x < 4 || pixel.x >= size.x - 4) return -1;
    int row = min(pixel.y, size.y - 1 - pixel.y);
    int span = size.x - 8;
    int x = pixel.x - 4;
    if (pixel.y >= size.y / 2) x = (x - span / 2 + span) % span;
    int index = row * span + x;
    return index < GV2_HOLE_PIXELS ? index : -1;
}
