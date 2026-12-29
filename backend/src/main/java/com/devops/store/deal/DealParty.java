package com.devops.store.deal;

/** Who is acting on a deal. SYSTEM is the timer, or money arriving. */
public enum DealParty {
    BUYER,
    SELLER,
    MODERATOR,
    SYSTEM
}
