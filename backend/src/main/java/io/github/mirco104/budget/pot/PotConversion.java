package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.pot.PotLedger.Pot;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R97: the take-over of the data of before section 30, before a page reads anything (DueEntries). The stand version 50
 * remembered becomes the difference to the calculated one on its day, and every Sparrate that is not invested gets its
 * saving goal (R87). Afterwards there is nothing left to do; books nothing, so also in stage 1.
 */
@Service
public class PotConversion {

    private final PotService potService;
    private final PotAdjustmentRepository adjustmentRepository;
    private final PlanService planService;
    private final AccountOverviewService accountOverviewService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PotConversion(PotService potService, PotAdjustmentRepository adjustmentRepository, PlanService planService,
            AccountOverviewService accountOverviewService, CurrentUser currentUser, Clock clock) {
        this.potService = potService;
        this.adjustmentRepository = adjustmentRepository;
        this.planService = planService;
        this.accountOverviewService = accountOverviewService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional
    public void run() {
        if (adjustmentRepository.existsByOwnerAndAmountIsNull(currentUser.get())) {
            takeOverStands();
        }
        giveGoals();
    }

    private void takeOverStands() {
        PotLedger ledger = potService.load();
        for (PotAdjustment a : adjustmentRepository.findByOwnerOrderById(currentUser.get())) {
            if (a.getAmount() != null) {
                continue;
            }
            Pot pot = a.getSavingGoal() != null ? ledger.goal(a.getSavingGoal().getId()) : ledger.reserve(a.getItemKey());
            if (pot == null) {
                adjustmentRepository.delete(a);
                continue;
            }
            // Decision 165: a goal starts with the difference, so what it paid in past months stays paid. The start of a
            // reserve would lower the monthly shares after it (R89), so there it counts from the day itself
            BigDecimal start = a.getSavingGoal() == null ? null
                    : PotCalculator.start(pot.entries(), a.getDate(), a.getPendingStand());
            BigDecimal difference = start != null ? start
                    : PotCalculator.difference(pot.entries(), a.getDate(), a.getPendingStand());
            if (difference.signum() == 0) {
                adjustmentRepository.delete(a);
            } else {
                a.takeOver(start == null ? a.getDate() : pot.entries().stream().map(PotCalculator.Entry::date)
                        .filter(day -> day.isBefore(a.getDate())).min(LocalDate::compareTo).orElse(a.getDate()), difference);
            }
        }
        adjustmentRepository.flush();
    }

    // Also when a savings account became a depot or the other way round later
    private void giveGoals() {
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        Map<UUID, List<PlannedItem>> rates = planService.findAll().stream().filter(PlannedItem::isSaving)
                .collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()));
        for (List<PlannedItem> versions : rates.values()) {
            List<PlannedItem> going = versions.stream()
                    .filter(v -> v.getValidTo() == null || !v.getValidTo().isBefore(month)).toList();
            going.stream().filter(v -> v.getSavingGoal() != null && planService.invested(v)).forEach(planService::leaveGoal);
            PlannedItem without = going.stream().filter(v -> v.getSavingGoal() == null && !planService.invested(v))
                    .findFirst().orElse(null);
            if (without == null) {
                continue;
            }
            planService.giveGoal(without, null, null);
            SavingGoal goal = without.getSavingGoal();
            versions.stream().filter(v -> v.getSavingGoal() == null && !planService.invested(v))
                    .forEach(v -> v.setSavingGoal(goal));
            capStand(goal, today);
        }
    }

    // Decision 162: the former saving bookings, at most what is still free on the account
    private void capStand(SavingGoal goal, LocalDate today) {
        BankAccount account = goal.getAccount();
        if (account == null) {
            return;
        }
        PotLedger ledger = potService.load();
        Pot pot = ledger.goal(goal.getId());
        BigDecimal stand = pot.standAt(today);
        BigDecimal free = accountOverviewService.balance(account, today)
                .subtract(ledger.setAsideOn(account.getId(), today)).add(stand).max(BigDecimal.ZERO);
        if (stand.compareTo(free) > 0) {
            adjustmentRepository.save(new PotAdjustment(currentUser.get(), goal, today, PotAdjustment.Kind.TAKEN_OVER,
                    PotCalculator.difference(pot.entries(), today, free)));
        }
    }
}
