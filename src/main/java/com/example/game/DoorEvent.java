package com.example.game;

import static com.example.game.ShelterBase.*;

/** Someone walking through a building door (drives the door animation). */
class DoorEvent {
    NavActor actor;
    int ward;
    boolean enter;
    long start;
    float x, y;           // where he stands on the pavement in front of the door
    boolean overseer;     // the player's own walk through the door (actor is null)
    float tx;             // the pavement spot right under the door
}
