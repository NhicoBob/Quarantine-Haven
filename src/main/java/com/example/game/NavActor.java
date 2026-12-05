package com.example.game;

import static com.example.game.ShelterBase.*;

/** Base class of every person who walks around (doctor, patient, guard, receptionist): position, floor, ward, path agent. */
class NavActor {
    float posX, currentY;
    boolean isInside = false;
    int floor = 1;
    int ward = 0;                // which patient ward building (0 / 1) they are in or belong to
    NavAgent nav = new NavAgent();
    String name = "";            // see nameOf(): handed out lazily from NPC_NAMES
    String likes = "";           // see likesOf()
    long chatCooldownUntil = 0L; // patients enjoy a chat only now and then
    long doorHideUntil = 0L;     // stepping out of a ward door: the door animation draws them until then
}
