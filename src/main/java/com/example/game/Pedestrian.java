package com.example.game;

import static com.example.game.ShelterBase.*;

/** A passer-by on the pavement. */
class Pedestrian {
    float x;
    int groundY;
    boolean movingRight;
    int variant;
    long animOffsetMillis;
    int umbrella;          // 0..UMBRELLA_COLORS.length-1 = umbrella colour, -1 = holds a newspaper over the head instead
    float pace;            // personal walking speed factor
}
