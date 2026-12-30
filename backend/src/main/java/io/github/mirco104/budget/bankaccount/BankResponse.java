package io.github.mirco104.budget.bankaccount;

/** used is true when an account or an exemption order refers to the bank, which then cannot be deleted. */
public record BankResponse(long id, String name, boolean used) {
}
