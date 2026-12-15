package io.github.mirco104.budget.plan;

/**
 * R52: how a rare expense item sets its monthly share aside. IN_APP: the money stays on the item's account and the
 * app books a rate into the reserve each month; ACCOUNT: the user transfers it to the reserve account; NONE: no
 * reserve, the payment counts in full in its month.
 */
public enum ReserveMode {
    IN_APP, ACCOUNT, NONE
}
