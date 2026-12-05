package com.example.game;

import java.util.Random;

import static com.example.game.ShelterBase.*;

/** A guard: patrol, flashlight, trash run and door state. */
class GuardData extends NavActor {
    float targetX, targetY;
    int taskState = 0;
    boolean entering = false;     // a new hire walking in through the gate
    int facing = FACE_DOWN;
    double flashlightAngle;       // direction the guard's night-time flashlight points (radians)
    long lastMoveNanos = 0L;
    long walkStartNanos = 0L;
    boolean roamPicked = false;
    boolean inStorage = false;    // inside building 3 (the storage room), bagging the trash
    boolean carrying = false;     // walking the bagged trash out to the pile
    long storageStartMillis = 0L;
    float storageX, storageY;     // where he is inside the storage room while on a trash run
    int storageBags = 3;          // bags still waiting on the floor
    int doorPhase = 0;            // 1 = stepping into the storage room door, 2 = stepping back out with the bag
    long doorPhaseStart = 0L;
    PatientData escortTarget = null;   // runaway being chased (taskState 6) / escorted (taskState 7)
    int duty = 0;                      // 0 patrol, 1 mop duty, 2 broom duty (set by talking to the guard)
    Object cleanTarget = null;         // the puddle / leaf pile being cleaned (taskState 8 / 9)
    long cleanStartMillis = 0L;
    // indoor patrols: guards now walk into the wards (to chase / escort residents, or just to look around)
    boolean wantsIn = false;           // on the way to a ward door for a patrol
    int patrolWard = 0, patrolFloor = 1;
    long indoorUntilMillis = 0L;       // patrol inside until then, afterwards walk back out
    boolean exitPicked = false;
    long calledUntilMillis = 0L;       // taskState 10: called to the overseer, stands by until then
    long roamTimer = System.currentTimeMillis();
    Random rand = new Random();

    public GuardData(float startX, float startY) {
        this.posX = startX;
        this.currentY = startY;
        this.targetX = startX;
        this.targetY = startY;
    }
}
