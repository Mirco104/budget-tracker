package io.github.mirco104.budget.closing;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.common.BadRequestException;
import io.github.mirco104.budget.dashboard.DashboardService;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.goal.SavingGoalService;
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
    private final SavingGoalService savingGoalService;
    private final BankAccountService bankAccountService;
    private final AccountOverviewService accountOverviewService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public MonthClosingService(
            ClosedMonthRepository closedMonthRepository, DashboardService dashboardService,
            SavingGoalService savingGoalService,
            BankAccountService bankAccountService, AccountOverviewService accountOverviewService,
            CurrentUser currentUser, Clock clock) {
        this.closedMonthRepository = closedMonthRepository;
        this.dashboardService = dashboardService;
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

    /** P10, R92: what is left of the month. */
    @Transactional(readOnly = true)
    public BigDecimal leftover(YearMonth month) {
        return dashboardService.leftover(month);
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
        // Section 27: a closed month shows the amount it was closed with; assigned to a goal nothing is over
        return new MonthView(month.toString(), closed.map(ClosedMonth::getAmount).orElseGet(() -> leftover(month)),
                closed.isPresent(),
                closed.map(c -> c.getSavingGoal() == null ? null : c.getSavingGoal().getId()).orElse(null),
                closed.map(c -> c.getSavingGoal() == null ? null : c.getSavingGoal().getName()).orElse(null),
                accounts);
    }

    /**
     * P10, R93: closes a past month with its leftover; with a goal the amount counts there on the last day of the month
     * and as Gespart, nothing is booked. A second close replaces.
     */
    @Transactional
    public MonthView close(YearMonth month, Long savingGoalId) {
        checkPast(month);
        SavingGoal goal = savingGoalService.findUsable(savingGoalId, "savingGoalId");
        // A second close replaces the first before the leftover is calculated again
        Optional<ClosedMonth> before = find(month);
        undo(month);
        BigDecimal amount = leftover(month);
        ClosedMonth closed = new ClosedMonth(currentUser.get(), month.atDay(1), amount, goal);
        before.ifPresent(closed::keepMoveOf);
        closedMonthRepository.save(closed);
        return view(month);
    }

    /** P10: "Rückgängig"; the month is open again. */
    @Transactional
    public void undo(YearMonth month) {
        find(month).ifPresent(closed -> {
            closedMonthRepository.delete(closed);
            closedMonthRepository.flush();
        });
    }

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
