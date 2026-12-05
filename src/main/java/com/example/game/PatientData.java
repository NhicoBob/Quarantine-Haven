package com.example.game;

import java.util.Random;

import static com.example.game.ShelterBase.*;

/** A resident: HP, need, traits, friends, canteen/social state. */
class PatientData extends NavActor {
    int id;
    boolean vip = false;            // a VIP: big reward if they get home, penalty if they die
    boolean carryingLoot = false;   // runaway event: running off with a bag of medicine
    float targetX, targetY;
    boolean destInside;
    int destFloor;
    int facing = FACE_DOWN;
    long lastMoveNanos = 0L;
    long walkStartNanos = 0L;
    float roomX, roomY;          // where this patient stands in their ward room
    int roomFloor = 1;
    int roomIndex = -1;          // -1 = no bed assigned yet (see assignRoom)
    boolean orderedToRoom = false;
    int arrivalDay = 1;          // quarantine day 1 = the day they arrive
    boolean arriving = false;    // walking in through the gate
    boolean leaving = false;     // quarantine finished: heading for the gate
    boolean exiting = false;     // walking out through the gate
    RoadTrafficCar pickupCar;    // the car sent to collect them (not saved)
    long pickupWaitSince = 0L;   // when they started waiting at the gate for a ride (not saved)
    boolean isFemale;
    String need = "HEALTHY";
    float hp = 100.0f;
    long roamTimer = System.currentTimeMillis();
    long needTimer = System.currentTimeMillis();
    boolean traitsReady = false;
    boolean restless = false;        // some residents keep trying to slip out through the gate
    long nextEscapeMillis = 0L;
    boolean escaping = false;        // heading for the gate
    boolean escorted = false;        // caught: a guard is walking them back to their room
    long lastGuardCallMillis = 0L;
    boolean resting = false;         // very weak: lies in their own bed until recovered
    boolean lyingDown = false;
    boolean criticalNotified = false;
    String waitingFor = "";          // who they can't wait to see again once they're home
    int chatCount = 0;               // how often the overseer has chatted with them
    String farewell = "";            // what they say on the way out of the gate
    int canteenState = 0;            // 0 none, 1 walking to the canteen, 2 eating
    int canteenSpot = -1, canteenFloor = 1;
    float canteenX, canteenY;
    boolean canteenMeal = false;     // a social meal (not a cure)
    long canteenStartMillis = 0L, eatUntilMillis = 0L, nextCanteenMillis = 0L;
    long slipCooldownMillis = 0L;
    // social activities (games / chat with another resident)
    int playState = 0;               // 0 none, 1 walking to the spot, 2 playing
    PatientData playPartner = null;
    boolean playHost = false, playReady = false, playInside = false;
    int playKind = 0, playFloor = 1, playFacing = FACE_DOWN;
    float playX, playY;
    long playStartMillis = 0L, playUntilMillis = 0L, nextPlayMillis = 0L;
    // contagion, personality
    boolean masked = false, maskChecked = false;
    int friendId = -1;               // -1 not decided yet, 0 no friend, else the id of their friend
    long isoSince = 0L;              // when they entered the isolation ward
    int storyStage = 0;
    Random rand = new Random();

    public PatientData(int id, float startX, float startY, boolean isInside, int floor) {
        this.id = id;
        this.posX = startX;
        this.currentY = startY;
        this.isInside = isInside;
        this.floor = floor;
        this.isFemale = (id % 2 == 0);
        this.targetX = startX;
        this.targetY = startY;
        this.destInside = isInside;
        this.destFloor = floor;
    }
}
