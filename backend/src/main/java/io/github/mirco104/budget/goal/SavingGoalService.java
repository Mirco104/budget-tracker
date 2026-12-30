package io.github.mirco104.budget.goal;

import io.github.mirco104.budget.bankaccount.AccountForecastService;
import io.github.mirco104.budget.bankaccount.AccountForecastService.GoalState;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.common.GermanAmount;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.pot.PotAdjustment;
import io.github.mirco104.budget.pot.PotAdjustmentRepository;
import io.github.mirco104.budget.pot.PotCalculator;
import io.github.mirco104.budget.pot.PotLedger;
import io.github.mirco104.budget.pot.PotService;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saving goals of the signed-in user: how much of an account is reserved for what (R98, R99, R102). */
@Service
public class SavingGoalService {

    // What the columns hold
    private static final String MOST = "9999999999.99";

    private final SavingGoalRepository goalRepository;
    private final PotAdjustmentRepository adjustmentRepository;
    private final TransactionRepository transactionRepository;
    private final ClosedMonthRepository closedMonthRepository;
    private final PotService potService;
    private final PlanService planService;
    private final AccountForecastService forecastService;
    private final BankAccountService bankAccountService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public SavingGoalService(SavingGoalRepository goalRepository, PotAdjustmentRepository adjustmentRepository,
            TransactionRepository transactionRepository, ClosedMonthRepository closedMonthRepository,
            PotService potService, PlanService planService, AccountForecastService forecastService,
            BankAccountService bankAccountService, CurrentUser currentUser, Clock clock) {
        this.goalRepository = goalRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.transactionRepository = transactionRepository;
        this.closedMonthRepository = closedMonthRepository;
        this.potService = potService;
        this.planService = planService;
        this.forecastService = forecastService;
        this.bankAccountService = bankAccountService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** reserved is "Heute reserviert"; null leaves it as it is, 0 for a new goal. */
    public record GoalRequest(
            @NotBlank(message = "Der Name ist Pflicht.")
            @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
            String name,
            Long accountId,
            @PositiveOrZero(message = "Der Betrag darf nicht negativ sein.")
            @DecimalMax(value = MOST, message = "Der Betrag ist zu groß.")
            @Digits(integer = 100, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal reserved,
            @PositiveOrZero(message = "Der Betrag darf nicht negativ sein.")
            @DecimalMax(value = MOST, message = "Der Betrag ist zu groß.")
            @Digits(integer = 100, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal targetAmount,
            LocalDate targetDate) {
    }

    /** The values of the dialog before saving; id null for a new goal, an empty amount counts as 0. */
    public record PreviewRequest(Long id, Long accountId,
            @Digits(integer = 10, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal reserved,
            @Digits(integer = 10, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal targetAmount,
            LocalDate targetDate) {
    }

    /**
     * R102: free is what is left on the account at the end of the month with these values, most what can be reserved at
     * most, both null without a limit; neededMonthly as in the forecast.
     */
    public record PreviewResponse(BigDecimal free, BigDecimal most, BigDecimal neededMonthly, boolean reached) {
    }

    /** reserved is what is reserved today (R99, R102). */
    public record GoalResponse(long id, String name, BigDecimal targetAmount, LocalDate targetDate, Long accountId,
            String accountName, BigDecimal reserved) {
    }

    /** The money that is free again and the account it lies on, null for none in the app. */
    public record DeletedResponse(BigDecimal freed, String accountName) {
    }

    @Transactional(readOnly = true)
    public List<GoalResponse> findAll() {
        AccountForecastService.State state = forecastService.load();
        return goalRepository.findByOwnerAndArchivedFalseOrderByNameAsc(currentUser.get()).stream()
                .map(goal -> response(state.goal(goal.getId()))).toList();
    }

    @Transactional
    public GoalResponse create(GoalRequest request) {
        BankAccount account = account(request.accountId());
        BigDecimal reserved = scale(Objects.requireNonNullElse(request.reserved(), BigDecimal.ZERO));
        checkMost(forecastService.load().most(account, null), reserved, account);
        SavingGoal goal = new SavingGoal(currentUser.get());
        updateFields(goal, request);
        goal.setAccount(account);
        goalRepository.save(goal);
        if (reserved.signum() > 0) {
            adjust(goal, PotAdjustment.Kind.OPENING, reserved);
        }
        return response(goal.getId());
    }

    /** Another amount is stored as the difference to the calculated one of today (R99). */
    @Transactional
    public GoalResponse update(long id, GoalRequest request) {
        SavingGoal goal = find(id);
        BankAccount account = account(request.accountId());
        AccountForecastService.State state = forecastService.load();
        BigDecimal before = state.goal(id).reserved();
        BigDecimal reserved = request.reserved() == null ? before : scale(request.reserved());
        boolean moved = !Objects.equals(idOf(goal.getAccount()), idOf(account));
        // What does not fit any more may stay or shrink, but not grow
        if (moved || reserved.compareTo(before) > 0) {
            checkMost(state.most(account, id), reserved, account);
        }
        updateFields(goal, request);
        if (reserved.compareTo(before) != 0) {
            LocalDate today = LocalDate.now(clock);
            adjust(goal, PotAdjustment.Kind.MANUAL,
                    PotCalculator.difference(potService.load().goal(id).entries(), today, reserved));
        }
        planService.moveGoal(goal, account);
        return response(id);
    }

    @Transactional(readOnly = true)
    public PreviewResponse preview(PreviewRequest request) {
        AccountForecastService.State state = forecastService.load();
        GoalState before = request.id() == null ? null : state.goal(find(request.id()).getId());
        BigDecimal reserved = scale(Objects.requireNonNullElse(request.reserved(), BigDecimal.ZERO));
        BigDecimal most = state.most(account(request.accountId()), request.id());
        BigDecimal target = target(request.targetAmount());
        BigDecimal atMonthEnd = before == null ? reserved : reserved.add(before.stillThisMonth());
        return new PreviewResponse(most == null ? null : most.subtract(reserved), most,
                SavingGoalNeed.monthly(target, atMonthEnd, request.targetDate(), YearMonth.now(clock)),
                target != null && atMonthEnd.compareTo(target) >= 0);
    }

    /** R98: deletes a goal without history, hides any other; its Sparraten go on without a goal. */
    @Transactional
    public DeletedResponse delete(long id) {
        SavingGoal goal = find(id);
        PotLedger.Pot pot = potService.load().goal(id);
        DeletedResponse response = new DeletedResponse(forecastService.load().goal(id).reserved(),
                goal.getAccount() == null ? null : goal.getAccount().getName());
        planService.withoutGoal(goal);
        boolean used = !pot.entries().isEmpty() || transactionRepository.existsBySavingGoalId(id)
                || closedMonthRepository.existsBySavingGoalId(id)
                || planService.findAll().stream().anyMatch(v -> isFor(v, goal));
        if (used) {
            goal.archive();
        } else {
            goalRepository.delete(goal);
        }
        goalRepository.flush();
        return response;
    }

    private static boolean isFor(PlannedItem item, SavingGoal goal) {
        return item.getSavingGoal() != null && item.getSavingGoal().getId().equals(goal.getId());
    }

    private void checkMost(BigDecimal most, BigDecimal reserved, BankAccount account) {
        if (most != null && reserved.compareTo(most) > 0) {
            throw new InvalidFieldException("reserved",
                    "Höchstens " + GermanAmount.format(most) + " auf " + account.getName() + " frei.");
        }
    }

    private void adjust(SavingGoal goal, PotAdjustment.Kind kind, BigDecimal difference) {
        if (difference.signum() != 0) {
            adjustmentRepository.save(new PotAdjustment(currentUser.get(), goal, LocalDate.now(clock), kind, difference));
        }
    }

    private GoalResponse response(long id) {
        // The bulk loads read the database, so what was changed must be there
        goalRepository.flush();
        return response(forecastService.load().goal(id));
    }

    private static GoalResponse response(GoalState state) {
        SavingGoal goal = state.goal();
        BankAccount account = goal.getAccount();
        return new GoalResponse(goal.getId(), goal.getName(), goal.getTargetAmount(), goal.getTargetDate(), idOf(account),
                account == null ? null : account.getName(), state.reserved());
    }

    private void updateFields(SavingGoal goal, GoalRequest request) {
        // Decision 189: an old date may stay
        if (request.targetDate() != null && !request.targetDate().equals(goal.getTargetDate())
                && request.targetDate().isBefore(LocalDate.now(clock))) {
            throw new InvalidFieldException("targetDate", "Das Datum liegt in der Vergangenheit.");
        }
        goal.update(request.name().trim(), target(request.targetAmount()), request.targetDate());
    }

    // 0 is the same as no target
    private static BigDecimal target(BigDecimal amount) {
        return amount == null || amount.signum() == 0 ? null : scale(amount);
    }

    private static Long idOf(BankAccount account) {
        return account == null ? null : account.getId();
    }

    // Any account of the user (also an archived one, so an old goal can be saved); 400 for another user's
    private BankAccount account(Long accountId) {
        return accountId == null ? null : bankAccountService.findBookable(accountId);
    }

    private SavingGoal find(long id) {
        return goalRepository.findByIdAndOwner(id, currentUser.get())
                .filter(goal -> !goal.isArchived())
                .orElseThrow(() -> new NotFoundException("Sparziel " + id + " wurde nicht gefunden."));
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
