package io.github.mirco104.budget.bankaccount;

/** used is true when a transaction or series is booked on the account, which then can only be archived (R26). */
public record BankAccountResponse(
        Long id, String name, String iban, boolean defaultAccount, boolean archived, boolean used, AccountRole role,
        Long bankId, String bank, AccountIcon icon) {

    static BankAccountResponse from(BankAccount account, boolean used) {
        return new BankAccountResponse(account.getId(), account.getName(), account.getIban(),
                account.isDefaultAccount(), account.isArchived(), used, account.getRole(),
                account.getBank() == null ? null : account.getBank().getId(), account.getBankName(), account.getIcon());
    }
}
