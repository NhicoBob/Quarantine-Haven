package com.example.game;

import de.gurkenlabs.litiengine.Game;

/**
 * Starts Quarantine Haven.
 *
 * Where to find things (the game screen is built in layers, each file extends the one before it):
 *   ShelterBase      - constants and all shared game state (fields)
 *   ShelterPeople    - residents: arrivals, personalities, contagion, masks, isolation, canteen, social games
 *   ShelterStaff     - guards and doctors, call menu, trash runs, receptionists (Jenny)
 *   ShelterMovement  - A* pathfinding, gate, ward doors, road traffic and pedestrians
 *   ShelterStorage   - the storage room: racks, inventory terminal
 *   ShelterGoals     - daily goals, dawn decisions, end screen, run report
 *   ShelterWorld     - weather, lamps, flashlights, follow camera, minimap
 *   ShelterMenus     - tutorial, pause and settings, hire menu, save / load
 *   ShelterShowcase  - sound, pop-ups, photo mode, day card, Demo Mode
 *   ShelterScreen    - the finished screen: constructor, update loop, main render
 * People and data: NavActor -> DoctorData, PatientData, GuardData, ReceptionistData (+ NavAgent, NavGrid),
 * EventCard / EventOption, DoorEvent, RoadTrafficCar, Pedestrian and a few small helper classes.
 * Menus and sound: MyGameScreen (title menu), Settings, Music, GateArt.
 */
public class Program {

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false");
        Game.info().setName("Quarantine Haven");
        Game.info().setVersion("1.7.0");
        Game.init(args);
        Game.screens().add(new MyGameScreen());
        Game.screens().add(new ShelterScreen());
        Game.start();
    }
}
