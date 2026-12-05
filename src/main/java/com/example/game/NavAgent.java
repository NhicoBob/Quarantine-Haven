package com.example.game;

import java.util.List;

import static com.example.game.ShelterBase.*;

/** Per-person pathfinding state (current route and progress). */
class NavAgent {
    List<int[]> path = null;
    int pathIndex = 0;
    boolean hasGoal = false;
    boolean goalInside = false;
    float goalX, goalY;
    boolean unreachable = false;
    boolean placed = false;       // spawn point validated?
    long planNanos = 0L;
    long holdUntilMillis = 0L;    // brief pause after taking stairs
}
