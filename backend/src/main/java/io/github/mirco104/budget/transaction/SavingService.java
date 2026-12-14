package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.transaction.SavingFlow.Side;
import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R49: Sparen of a period, netto with sign, from the transfers that count as Sparen. */
@Service
public class SavingService {

    /**
     * One transfer that counts as Sparen: its carrying booking, the saving amount with sign (R49) and whether it moves
     * money into or out of a pot (R54: Rücklagen und Sparziele) or builds wealth.
     */
    public record Saved(Transaction carrier, LocalDate date, BigDecimal amount, boolean pot) {
    }

    private final TransactionRepository transactionRepository;

    public SavingService(TransactionRepository transactionRepository) {
        this.transactionRepository = transactionRepository;
    }

    @Transactional(readOnly = true)
    public List<Saved> savedBetween(User owner, LocalDate from, LocalDate to) {
        return transactionRepository.findSavingBetween(owner, from, to).stream()
                .map(SavingService::of)
                .filter(Objects::nonNull)
                .toList();
    }

    /** R49: Sparen of a period, netto. */
    @Transactional(readOnly = true)
    public BigDecimal totalBetween(User owner, LocalDate from, LocalDate to) {
        return savedBetween(owner, from, to).stream()
                .map(Saved::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * R49, E23: the saving amount of a booking that counts as Sparen, or null when the other side of its transfer carries
     * it. The outflow carries a transfer, without one the inflow; the other side is the pair (27f3), else the
     * counterpart of an import (ticket #238), else unknown.
     */
    static Saved of(Transaction t) {
        if (!t.isSaving()) {
            return null;
        }
        Transaction other = t.getTransferPeer() != null ? t.getTransferPeer() : t.getTransferCounterpart();
        if (t.getAmount().signum() > 0 && (t.getTransferPeer() != null
                || (other != null && other.isSaving() && other.getAmount().signum() < 0))) {
            return null;
        }
        boolean pot = t.hasPotFrom() || t.hasPotTo();
        // E31: a chosen direction wins; older bookings follow the accounts
        if (t.getSavingWithdrawal() != null) {
            BigDecimal amount = t.getAmount().abs();
            return new Saved(t, t.getDate(), t.getSavingWithdrawal() ? amount.negate() : amount, pot);
        }
        Side from;
        Side to;
        if (t.getAmount().signum() < 0) {
            from = SavingFlow.side(role(t.getAccount()), t.hasPotFrom());
            to = other != null ? SavingFlow.side(role(other.getAccount()), t.hasPotTo())
                    : t.hasPotTo() ? Side.SET_ASIDE : SavingFlow.unknownTarget(from);
        } else {
            if (t.getTransferPeer() != null
                    || (other != null && other.isSaving() && other.getAmount().signum() < 0)) {
                return null;
            }
            to = SavingFlow.side(role(t.getAccount()), t.hasPotTo());
        }
        return new Saved(t, t.getDate(), SavingFlow.amount(t.getAmount(), to), t.hasPotFrom() || t.hasPotTo());
    }

    private static AccountRole role(BankAccount account) {
        return account == null ? null : account.getRole();
    }
}
