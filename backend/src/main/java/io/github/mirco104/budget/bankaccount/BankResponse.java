package io.github.mirco104.budget.bankaccount;

/** shortName and color as in R112; used is true when an account or an exemption order refers to the bank, which then cannot be deleted. */
public record BankResponse(long id, String name, String shortName, int color, boolean used) {
}
