package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.pot.PotLedger.Pot;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R97: the take-over of the data of before section 30, before a page reads anything (DueEntries). The stand version 50
 * remembered becomes the difference to the calculated one on its day, and a Sparrate that is invested leaves its saving
 * goal. Afterwards there is nothing left to do; books nothing, so also in stage 1.
 */
@Service
public class PotConversion {

    private final PotService potService;
    private final PotAdjustmentRepository adjustmentRepository;
    private final PlanService planService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PotConversion(PotService potService, PotAdjustmentRepository adjustmentRepository, PlanService planService,
            CurrentUser currentUser, Clock clock) {
        this.potService = potService;
        this.adjustmentRepository = adjustmentRepository;
        this.planService = planService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional
    public void run() {
        if (adjustmentRepository.existsByOwnerAndAmountIsNull(currentUser.get())) {
            takeOverStands();
        }
        leaveInvested();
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

    // Decision 164: a Sparrate to a depot is a savings plan, also when its savings account became a depot later
    private void leaveInvested() {
        YearMonth month = YearMonth.now(clock);
        planService.findAll().stream()
                .filter(v -> v.getSavingGoal() != null && (v.getValidTo() == null || !v.getValidTo().isBefore(month))
                        && planService.invested(v))
                .forEach(planService::leaveGoal);
    }
}
