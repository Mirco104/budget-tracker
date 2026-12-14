package io.github.mirco104.budget.closing;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.common.BadRequestException;
import io.github.mirco104.budget.dashboard.DashboardResponse;
import io.github.mirco104.budget.dashboard.DashboardService;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.goal.SavingGoalService;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** P10 and decision 65: the leftover of a month, closing it with or without a saving goal, and the past-month view. */
@Service
public class MonthClosingService {

    private final ClosedMonthRepository closedMonthRepository;
    private final DashboardService dashboardService;
    private final TransactionRepository transactionRepository;
    private final io.github.mirco104.budget.transaction.SavingService savingService;
    private final SavingGoalService savingGoalService;
    private final BankAccountService bankAccountService;
    private final AccountOverviewService accountOverviewService;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final io.github.mirco104.budget.transaction.TransactionService transactionService;

    public MonthClosingService(
            ClosedMonthRepository closedMonthRepository, DashboardService dashboardService,
            TransactionRepository transactionRepository, SavingGoalService savingGoalService,
            BankAccountService bankAccountService, AccountOverviewService accountOverviewService,
            CurrentUser currentUser, Clock clock,
            io.github.mirco104.budget.transaction.SavingService savingService,
            io.github.mirco104.budget.transaction.TransactionService transactionService) {
        this.savingService = savingService;
        this.transactionService = transactionService;
        this.closedMonthRepository = closedMonthRepository;
        this.dashboardService = dashboardService;
        this.transactionRepository = transactionRepository;
        this.savingGoalService = savingGoalService;
        this.bankAccountService = bankAccountService;
        this.accountOverviewService = accountOverviewService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** The change of an account's app balance (P11) in the month. */
    public record AccountChange(long accountId, String name, BigDecimal change) {
    }

    /**
     * A past month (decision 59): what was left (P10, negative is a shortfall), whether it is closed and to which
     * goal, and per account the change of its balance.
     */
    public record MonthView(
            String month, BigDecimal leftover, boolean closed, Long savingGoalId, String savingGoalName,
            List<AccountChange> accounts) {
    }

    /** P10: income − expenses − saving of the month (actuals, P1). */
    @Transactional(readOnly = true)
    public BigDecimal leftover(YearMonth month) {
        DashboardResponse actuals = dashboardService.actuals(month);
        // R49: Sparen netto
        BigDecimal saving = savingService.totalBetween(currentUser.get(), month.atDay(1), month.atEndOfMonth());
        return MonthClosing.leftover(actuals.incomeTotal(), actuals.expenses().actual(), saving);
    }

    @Transactional(readOnly = true)
    public Optional<ClosedMonth> find(YearMonth month) {
        return closedMonthRepository.findByOwnerAndMonth(currentUser.get(), month.atDay(1));
    }

    @Transactional(readOnly = true)
    public MonthView view(YearMonth month) {
        checkPast(month);
        Optional<ClosedMonth> closed = find(month);
        List<AccountChange> accounts = bankAccountService.findAllOrdered().stream()
                .filter(account -> !account.isArchived())
                .map(account -> new AccountChange(account.getId(), account.getName(), change(account, month)))
                .toList();
        // Section 27: a closed month shows the amount it was closed with; its transfer into the goal leaves 0 € over
        return new MonthView(month.toString(), closed.map(ClosedMonth::getAmount).orElseGet(() -> leftover(month)),
                closed.isPresent(),
                closed.map(c -> c.getSavingGoal() == null ? null : c.getSavingGoal().getId()).orElse(null),
                closed.map(c -> c.getSavingGoal() == null ? null : c.getSavingGoal().getName()).orElse(null),
                accounts);
    }

    /** P10: closes a past month with its leftover; with a goal the amount counts to it. A second close replaces. */
    @Transactional
    public MonthView close(YearMonth month, Long savingGoalId, Long accountId) {
        checkPast(month);
        SavingGoal goal = savingGoalService.findUsable(savingGoalId, "savingGoalId");
        // A second close replaces the first, with its transfer, before the leftover is calculated again
        find(month).ifPresent(this::remove);
        BigDecimal amount = leftover(month);
        ClosedMonth closed = new ClosedMonth(currentUser.get(), month.atDay(1), amount, goal);
        // Section 27 (P10 changed): the leftover goes into the goal by a transfer without account movement on the
        // account at the end of the month, as Sparen (Entsparen out of the goal when it is negative). E39: the account
        // of the goal; a goal without one takes the chosen account, else the default account
        if (goal != null && amount.signum() != 0) {
            long account = goal.getAccount() != null ? goal.getAccount().getId()
                    : bankAccountService.findBookable(accountId).getId();
            String pot = "G:" + goal.getId();
            boolean out = amount.signum() < 0;
            long id = transactionService.create(new io.github.mirco104.budget.transaction.TransactionRequest(
                    amount.abs().negate(), "Übrig " + MONTH_NAME.format(month), month.atEndOfMonth(), null, account,
                    true, null, null, null, true, account, null, out ? pot : null, out ? null : pot, out)).id();
            closed.setTransaction(transactionRepository.findById(id).orElseThrow());
        }
        closedMonthRepository.save(closed);
        return view(month);
    }

    /** P10: "Rückgängig"; the month is open again. */
    @Transactional
    public void undo(YearMonth month) {
        find(month).ifPresent(this::remove);
    }

    // P10: a closing goes with its transfer into the goal
    private void remove(ClosedMonth closed) {
        io.github.mirco104.budget.transaction.Transaction transfer = closed.getTransaction();
        closed.setTransaction(null);
        closedMonthRepository.delete(closed);
        closedMonthRepository.flush();
        if (transfer != null && transactionRepository.existsById(transfer.getId())) {
            transactionService.delete(transfer.getId());
        }
    }

    private static final java.time.format.DateTimeFormatter MONTH_NAME =
            java.time.format.DateTimeFormatter.ofPattern("LLLL yyyy", java.util.Locale.GERMAN);

    private BigDecimal change(BankAccount account, YearMonth month) {
        return accountOverviewService.balance(account, month.atEndOfMonth())
                .subtract(accountOverviewService.balance(account, month.minusMonths(1).atEndOfMonth()))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private void checkPast(YearMonth month) {
        if (!month.isBefore(YearMonth.now(clock))) {
            throw new BadRequestException("Nur ein vergangener Monat kann abgeschlossen werden.");
        }
    }
}
