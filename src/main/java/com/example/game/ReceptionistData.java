package com.example.game;

import static com.example.game.ShelterBase.*;

/** A receptionist at a ward desk (and Jenny at the storage room). */
class ReceptionistData extends NavActor {
    boolean storage = false;        // Jenny, at the storage room desk
    ReceptionistData(float x, float y, int floor, int ward) {
        this.posX = x;
        this.currentY = y;
        this.isInside = true;
        this.floor = floor;
        this.ward = ward;
    }
}
