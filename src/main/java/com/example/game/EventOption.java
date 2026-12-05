package com.example.game;

import static com.example.game.ShelterBase.*;

/** One choice on a Dawn Decision card. */
class EventOption { String label, detail; Runnable effect; boolean enabled = true; String disabledReason = ""; }
