package com.example.game;

import static com.example.game.ShelterBase.*;

/** The walkable grid used by the A* pathfinding. */
class NavGrid {
    int cols, rows;
    boolean[][] walkable;
}
