package io.github.mirco104.budget.user;

/**
 * R71: how precisely a user follows the whole wealth: one value per depot (TOTAL), units and average price per asset
 * (HOLDINGS) or every buy and sale (TRADES). It only decides what the app asks for, shows and which basis counts (R76).
 */
public enum WealthLevel {
    TOTAL, HOLDINGS, TRADES
}
