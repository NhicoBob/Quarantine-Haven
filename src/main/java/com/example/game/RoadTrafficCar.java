package com.example.game;

import java.awt.image.BufferedImage;

import static com.example.game.ShelterBase.*;

/** An ambient car on the road. */
class RoadTrafficCar {
    float x;
    int width;
    int laneY;
    boolean movingRight;
    BufferedImage sprite;
    long animOffsetNanos;        // random offset so cars don't bounce in sync
    boolean hire;                // the recruitment van (drives in the normal traffic flow)
    String label;                // small tag drawn above the van
    boolean pickup;              // a taxi collecting a discharged patient at the gate
    int pickupState;             // 0 = driving to the gate, 1 = waiting for the patient, 2 = driving off
    float stopX;                 // where it halts in front of the gate
    long waitSince;
}
