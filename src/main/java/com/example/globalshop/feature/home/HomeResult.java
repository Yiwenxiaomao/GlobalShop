package com.example.globalshop.feature.home;

import java.util.Locale;

/**
 * What happened when something was asked of the homes.
 *
 * <p>Its own enum, like every other feature's: "you have no home called that" has nothing to do with
 * buying an item or taking out a loan, and sharing an enum between features means adding an outcome
 * to one changes what another means.
 */
public enum HomeResult {

    SUCCESS,
    /** The player has no homes at all. */
    NO_HOMES,
    /** No home with that name. */
    HOME_NOT_FOUND,
    /** Setting another would go past the limit. */
    TOO_MANY_HOMES,
    /** A name that is blank, too long, or contains something that would break a command. */
    INVALID_NAME,
    /** The name is taken by another home and this was a rename rather than a move. */
    NAME_TAKEN,
    /** This player is already counting down to a teleport. */
    ALREADY_PENDING,
    /** There is no countdown to cancel. */
    NO_PENDING,
    /** The dimension the home is in is not loaded, so it cannot be reached. */
    DIMENSION_MISSING,
    /** The home's recorded position is outside the world. */
    POSITION_INVALID;

    public String translationKey() {
        return "globalshop.home.result." + name().toLowerCase(Locale.ROOT);
    }

    public boolean isSuccess() {
        return this == SUCCESS;
    }
}
