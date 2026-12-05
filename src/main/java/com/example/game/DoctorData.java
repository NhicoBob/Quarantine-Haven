package com.example.game;

import java.util.Random;

import static com.example.game.ShelterBase.*;

/** A doctor: target patient and treatment timing. */
class DoctorData extends NavActor {
    float targetX, targetY;
    int state = 0;
    boolean entering = false;     // a new hire walking in through the gate
    boolean sendInside = false;   // ...and then straight into the ward
    int facing = FACE_DOWN;
    long lastMoveNanos = 0L;
    long walkStartNanos = 0L;
    long treatStartMillis = 0L;   // != 0 while the doctor is standing with a patient, treating them
    long waitStartMillis = 0L;    // when the doctor started waiting in a room for the patient to arrive
    PatientData targetPatient = null;
    long treatLength = 2000L;        // normal treatment; critical patients get longer intensive care
    boolean treatIntensive = false;
    long calledStartMillis = 0L;     // state 3 = called to the overseer
    long calledUntilMillis = 0L;
    boolean calledReported = false;
    boolean trailing = false;        // currently walking after the overseer
    long roamTimer = System.currentTimeMillis();
    Random rand = new Random();

    public DoctorData(float startX, float startY, boolean isInside, int floor) {
        this.posX = startX;
        this.currentY = startY;
        this.targetX = startX;
        this.targetY = startY;
        this.isInside = isInside;
        this.floor = floor;
    }
}
