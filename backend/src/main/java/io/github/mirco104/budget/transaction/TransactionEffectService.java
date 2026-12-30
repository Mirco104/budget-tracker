package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.AccountForecastService;
import io.github.mirco104.budget.bankaccount.AccountForecastService.GoalState;
import io.github.mirco104.budget.goal.SavingGoalRepository;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** R102: what a booking takes from the saving goals, asked before it is saved. */
@Service
public class TransactionEffectService {

    private final TransactionService transactionService;
    private final AccountForecastService forecastService;
    private final SavingGoalRepository goalRepository;
    private final CurrentUser currentUser;
    private final TransactionTemplate dryRun;

    public TransactionEffectService(TransactionService transactionService, AccountForecastService forecastService,
            SavingGoalRepository goalRepository, CurrentUser currentUser,
            PlatformTransactionManager transactionManager) {
        this.transactionService = transactionService;
        this.forecastService = forecastService;
        this.goalRepository = goalRepository;
        this.currentUser = currentUser;
        this.dryRun = new TransactionTemplate(transactionManager);
    }

    /** A saving goal that gets smaller because the free money of its account is not enough. */
    public record GoalEffect(String name, BigDecimal amount) {
    }

    /** Saves the booking, compares and takes everything back; transactionId null for a new one. */
    public List<GoalEffect> effect(Long transactionId, TransactionRequest request) {
        return dryRun.execute(status -> {
            status.setRollbackOnly();
            List<GoalState> before = goalRepository.existsByOwnerAndArchivedFalse(currentUser.get()) ? goals() : List.of();
            if (transactionId == null) {
                transactionService.save(request);
            } else {
                transactionService.change(transactionId, request);
            }
            if (before.isEmpty()) {
                return List.of();
            }
            AccountForecastService.State after = forecastService.load();
            List<GoalEffect> effects = new ArrayList<>();
            for (GoalState goal : before) {
                BigDecimal less = goal.shown().subtract(after.goal(goal.goal().getId()).shown());
                // The one the booking is paid from gets smaller anyway
                if (less.signum() > 0 && !goal.goal().getId().equals(request.savingGoalId())) {
                    effects.add(new GoalEffect(goal.goal().getName(), less));
                }
            }
            return effects;
        });
    }

    private List<GoalState> goals() {
        return forecastService.load().accounts().stream().flatMap(a -> a.goals().stream()).toList();
    }
}
