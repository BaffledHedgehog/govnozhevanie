// Written after the opaque item's cutout test, then restored by the final pass.
// Tags are below the item's cutout range. Post passes must also require scene depth:
// ordinary sky/horizon blending can produce the same low alpha values.
const int RED_LASER_SCENE_TAG = 1;
const int CYAN_LASER_SCENE_TAG = 2;
const int ABSORPTION_LASER_SCENE_TAG = 16;
const int ABSORPTION_LASER_LAST_TAG = 35;
const int YELLOW_LASER_SCENE_TAG = 4;
