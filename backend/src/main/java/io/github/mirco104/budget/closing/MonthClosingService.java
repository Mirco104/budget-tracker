package io.github.mirco104.budget.closing;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.common.BadRequestException;
import io.github.mirco104.budget.dashboard.DashboardService;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The view of a past month (decision 59): what was left of it (P10) and how its accounts changed. */
@Service
public class MonthClosingService {

    private final ClosedMonthRepository closedMonthRepository;
    private final DashboardService dashboardService;
    private final BankAccountService bankAccountService;
    private final AccountOverviewService accountOverviewService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public MonthClosingService(ClosedMonthRepository closedMonthRepository, DashboardService dashboardService,
            BankAccountService bankAccountService, AccountOverviewService accountOverviewService,
            CurrentUser currentUser, Clock clock) {
        this.closedMonthRepository = closedMonthRepository;
        this.dashboardService = dashboardService;
        this.bankAccountService = bankAccountService;
        this.accountOverviewService = accountOverviewService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** The change of an account's app balance (P11) in the month. */
    public record AccountChange(long accountId, String name, BigDecimal change) {
    }

    /**
     * What was left of a past month (P10, negative is a shortfall) and per account the change of its balance;
     * savingGoalName: the goal it was assigned to before section 31, else null.
     */
    public record MonthView(String month, BigDecimal leftover, String savingGoalName, List<AccountChange> accounts) {
    }

    @Transactional(readOnly = true)
    public MonthView view(YearMonth month) {
        if (!month.isBefore(YearMonth.now(clock))) {
            throw new BadRequestException("Diese Ansicht gibt es nur für einen vergangenen Monat.");
        }
        List<AccountChange> accounts = bankAccountService.findAllOrdered().stream()
                .filter(account -> !account.isArchived())
                .map(account -> new AccountChange(account.getId(), account.getName(), change(account, month)))
                .toList();
        // An assigned leftover counts as Gespart, so nothing would be left; the month shows what was assigned
        return closedMonthRepository.findByOwnerAndMonth(currentUser.get(), month.atDay(1))
                .map(c -> new MonthView(month.toString(), c.getAmount(), c.getSavingGoal().getName(), accounts))
                .orElseGet(() -> new MonthView(month.toString(), dashboardService.leftover(month), null, accounts));
    }

    private BigDecimal change(BankAccount account, YearMonth month) {
        return accountOverviewService.balance(account, month.atEndOfMonth())
                .subtract(accountOverviewService.balance(account, month.minusMonths(1).atEndOfMonth()))
                .setScale(2, RoundingMode.HALF_UP);
    }
}
