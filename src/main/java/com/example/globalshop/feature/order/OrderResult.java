package com.example.globalshop.feature.order;

import java.util.Locale;

/**
 * What happened when something was asked of the order board.
 *
 * <p>Its own enum, like every other feature's. "That order is already taken" has nothing to do with
 * buying an item, and sharing one enum would mean adding an outcome here changes what another feature
 * means.
 */
public enum OrderResult {

    SUCCESS,
    /** The reward is zero, negative, or more than the poster has. */
    INVALID_REWARD,
    INSUFFICIENT_FUNDS,
    /** The item is missing, or the count is zero or negative. */
    INVALID_ITEM,
    INVALID_COUNT,
    /** This player already has as many orders open as they may. */
    TOO_MANY_ORDERS,
    /** No order with that id, or it was delivered or cancelled while the screen was open. */
    ORDER_NOT_FOUND,
    /** Somebody else accepted or cancelled this first. */
    ALREADY_TAKEN,
    /** Nobody has accepted it yet, so there is nothing to deliver or give up. */
    NOT_TAKEN,
    /** Somebody else accepted it. */
    NOT_YOURS,
    /** A player cannot accept the order they posted. */
    OWN_ORDER,
    /** The acceptor's inventory does not hold the whole amount. */
    NOT_ENOUGH_ITEMS,
    /** A number would overflow. */
    OVERFLOW;

    public String translationKey() {
        return "globalshop.order.result." + name().toLowerCase(Locale.ROOT);
    }

    public boolean isSuccess() {
        return this == SUCCESS;
    }
}
