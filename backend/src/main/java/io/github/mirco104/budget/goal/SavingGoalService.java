package io.github.mirco104.budget.goal;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.plan.EntryMode;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRequest;
import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.pot.PotAdjustment;
import io.github.mirco104.budget.pot.PotAdjustmentRepository;
import io.github.mirco104.budget.pot.PotCalculator;
import io.github.mirco104.budget.pot.PotLedger;
import io.github.mirco104.budget.pot.PotService;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.wealth.SavingsPlanService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saving goals of the signed-in user with their Sparrate, stand and history (R87, R88, R96). */
@Service
public class SavingGoalService {

    // What the columns hold
    private static final String MOST = "9999999999.99";

    // Decision 183: a month further away says nothing
    private static final int MOST_MONTHS = 50 * 12;

    private static final DateTimeFormatter MONTH_NAME = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.GERMAN);

    private final SavingGoalRepository goalRepository;
    private final PotAdjustmentRepository adjustmentRepository;
    private final TransactionRepository transactionRepository;
    private final ClosedMonthRepository closedMonthRepository;
    private final PotService potService;
    private final PlanService planService;
    private final SavingsPlanService savingsPlanService;
    private final BankAccountService bankAccountService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public SavingGoalService(SavingGoalRepository goalRepository, PotAdjustmentRepository adjustmentRepository,
            TransactionRepository transactionRepository, ClosedMonthRepository closedMonthRepository,
            PotService potService, PlanService planService, SavingsPlanService savingsPlanService,
            BankAccountService bankAccountService, CurrentUser currentUser, Clock clock) {
        this.goalRepository = goalRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.transactionRepository = transactionRepository;
        this.closedMonthRepository = closedMonthRepository;
        this.potService = potService;
        this.planService = planService;
        this.savingsPlanService = savingsPlanService;
        this.bankAccountService = bankAccountService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** The Sparrate: monthly on the day, from the account (null for the default account). */
    public record RateRequest(
            @NotNull(message = "Bitte einen Betrag eintragen.")
            @Positive(message = "Der Betrag muss größer als 0 sein.")
            @DecimalMax(value = MOST, message = "Der Betrag ist zu groß.")
            @Digits(integer = 100, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal amount,
            @NotNull(message = "Bitte einen Tag wählen.")
            @Min(value = 1, message = "Der Tag liegt zwischen 1 und 31.")
            @Max(value = 31, message = "Der Tag liegt zwischen 1 und 31.")
            Integer day,
            Long fromAccountId) {
    }

    /** opening, the stand to start with, only counts for a new goal; rate null means without a Sparrate. */
    public record GoalRequest(
            @NotBlank(message = "Der Name ist Pflicht.")
            @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
            String name,
            @PositiveOrZero(message = "Der Betrag darf nicht negativ sein.")
            @DecimalMax(value = MOST, message = "Der Betrag ist zu groß.")
            @Digits(integer = 100, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal targetAmount,
            LocalDate targetDate,
            Long accountId,
            @PositiveOrZero(message = "Der Betrag darf nicht negativ sein.")
            @DecimalMax(value = MOST, message = "Der Betrag ist zu groß.")
            @Digits(integer = 100, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal opening,
            @Valid RateRequest rate) {
    }

    public record StandRequest(
            @NotNull(message = "Bitte einen Betrag eintragen.")
            @PositiveOrZero(message = "Der Betrag darf nicht negativ sein.")
            @DecimalMax(value = MOST, message = "Der Betrag ist zu groß.")
            @Digits(integer = 100, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal amount) {
    }

    /**
     * The Sparrate. amount, day and account are those of its last version, which a change waits for; changesFrom is the
     * month from which they hold, null when they do already. monthly is the share of the current month. investedFrom: the
     * later month from which it is a savings plan (R80), null without one. editable only for a single monthly item that
     * stays with the goal; with several items amount is the sum of their monthly shares and the other fields are those of
     * the first one.
     */
    public record RateResponse(long itemId, UUID itemKey, BigDecimal amount, BigDecimal monthly, RhythmUnit rhythmUnit,
            Integer rhythmCount, Integer day, long fromAccountId, boolean editable, YearMonth changesFrom,
            YearMonth investedFrom) {
    }

    /**
     * saved is the stand today (R88); neededMonthly what the goal needs per month to be reached in time, null when the
     * Sparrate is enough; reachedMonth when it is reached with the Sparrate, null after its end, when it is
     * invested later or in more than 50 years; rateFrom, only after saving, the later month
     * from which the changed Sparrate counts (R80).
     */
    public record GoalResponse(
            long id, String name, BigDecimal targetAmount, LocalDate targetDate, Long accountId, String accountName,
            BigDecimal saved, RateResponse rate, BigDecimal neededMonthly, YearMonth reachedMonth, boolean reached,
            YearMonth rateFrom) {
    }

    /** One entry of the history, amount with sign; transactionId the booking behind it, null without one. */
    public record HistoryLine(LocalDate date, PotCalculator.Kind kind, String text, BigDecimal amount,
            Long transactionId) {
    }

    /** R96: the money that is free again and the account it lies on, null for none in the app. */
    public record DeletedResponse(BigDecimal freed, String accountName) {
    }

    @Transactional(readOnly = true)
    public List<GoalResponse> findAll() {
        PotLedger ledger = ledger();
        Rates rates = rates();
        return ledger.goals().stream()
                .map(pot -> response(pot, ledger, rates, null))
                .toList();
    }

    @Transactional
    public GoalResponse create(GoalRequest request) {
        SavingGoal goal = new SavingGoal(currentUser.get());
        updateFields(goal, request);
        goal.setAccount(account(request.accountId()));
        goalRepository.save(goal);
        if (request.opening() != null && request.opening().signum() > 0) {
            adjustmentRepository.save(new PotAdjustment(currentUser.get(), goal, LocalDate.now(clock),
                    PotAdjustment.Kind.OPENING, scale(request.opening())));
        }
        YearMonth rateFrom = request.rate() == null ? null : createRate(goal, request.rate());
        return response(goal.getId(), rateFrom);
    }

    /** Goal and Sparrate together; a Sparrate that is not editable stays as it is, whatever rate says; only an editable one ends without rate. */
    @Transactional
    public GoalResponse update(long id, GoalRequest request) {
        SavingGoal goal = find(id);
        String nameBefore = goal.getName();
        BankAccount account = account(request.accountId());
        Rates rates = rates();
        List<PlannedItem> versions = rates.of(id);
        updateFields(goal, request);
        YearMonth rateFrom = null;
        if (versions.isEmpty()) {
            planService.moveGoal(goal, account);
            rateFrom = request.rate() == null ? null : createRate(goal, request.rate());
        } else {
            // The Sparrate has the name of its goal, unless the user named it differently
            versions.stream().filter(v -> v.getName().equals(nameBefore)).forEach(v -> v.rename(goal.getName()));
            if (rates.editable(versions)) {
                if (request.rate() == null) {
                    endRate(versions);
                    planService.moveGoal(goal, account);
                } else {
                    rateFrom = changeRate(goal, versions, request.rate(), account);
                }
            } else {
                Long before = goal.getAccount() == null ? null : goal.getAccount().getId();
                if (!Objects.equals(before, account == null ? null : account.getId())) {
                    versions.forEach(v -> {
                        checkTarget(v.getAccount(), account);
                        v.setTargetAccount(account);
                    });
                    planService.moveGoal(goal, account);
                }
            }
        }
        return response(id, rateFrom);
    }

    /** "Stand ändern" (R88): stores the difference to the stand of today. */
    @Transactional
    public GoalResponse changeStand(long id, BigDecimal amount) {
        SavingGoal goal = find(id);
        LocalDate today = LocalDate.now(clock);
        BigDecimal difference = PotCalculator.difference(potService.load().goal(id).entries(), today, amount);
        if (difference.signum() != 0) {
            adjustmentRepository.save(
                    new PotAdjustment(currentUser.get(), goal, today, PotAdjustment.Kind.MANUAL, difference));
        }
        return response(id, null);
    }

    @Transactional(readOnly = true)
    public List<HistoryLine> history(long id) {
        find(id);
        LocalDate today = LocalDate.now(clock);
        List<PotCalculator.Line> lines = new ArrayList<>(potService.load().goal(id).result().lines());
        Collections.reverse(lines);
        lines.removeIf(line -> line.amount().signum() == 0 || line.entry().date().isAfter(today));
        Map<Long, String> texts = transactionRepository.findAllById(lines.stream()
                        .map(line -> line.entry().transactionId()).filter(Objects::nonNull).toList()).stream()
                .collect(Collectors.toMap(Transaction::getId, Transaction::getDescription));
        return lines.stream().map(line -> {
            PotCalculator.Entry entry = line.entry();
            String text = switch (entry.kind()) {
                case OPENING -> "Anfangsstand";
                case MANUAL -> "Von Hand geändert";
                case TAKEN_OVER -> "Übernommen";
                case LEFTOVER -> "Rest " + MONTH_NAME.format(entry.date());
                default -> texts.get(entry.transactionId());
            };
            return new HistoryLine(entry.date(), entry.kind(), text, line.amount(), entry.transactionId());
        }).toList();
    }

    /** R96: deletes a goal without history, archives any other; its Sparrate ends. */
    @Transactional
    public DeletedResponse delete(long id) {
        SavingGoal goal = find(id);
        PotLedger.Pot pot = potService.load().goal(id);
        DeletedResponse response = new DeletedResponse(pot.standAt(LocalDate.now(clock)),
                goal.getAccount() == null ? null : goal.getAccount().getName());
        boolean used = !pot.entries().isEmpty() || transactionRepository.existsBySavingGoalId(id)
                || closedMonthRepository.existsBySavingGoalId(id);
        List<PlannedItem> all = planService.findAll().stream()
                .filter(v -> v.getSavingGoal() != null && v.getSavingGoal().getId() == id).toList();
        if (used) {
            byKey(rates().of(id)).forEach(this::endRate);
            goal.archive();
        } else {
            // Without a booking there is no past month to keep; a version that was invested before stays in the plan
            all.stream().map(PlannedItem::getItemKey).distinct().toList().forEach(key -> endUnused(key, id));
            goalRepository.delete(goal);
        }
        goalRepository.flush();
        return response;
    }

    private void endUnused(UUID itemKey, long goalId) {
        List<PlannedItem> versions = planService.findAll().stream().filter(v -> v.getItemKey().equals(itemKey)).toList();
        if (versions.stream().allMatch(v -> v.getSavingGoal() != null && v.getSavingGoal().getId() == goalId)) {
            planService.delete(versions.get(0).getId(), null);
            return;
        }
        YearMonth first = versions.stream()
                .filter(v -> v.getSavingGoal() != null && v.getSavingGoal().getId() == goalId)
                .map(PlannedItem::getValidFrom).min(YearMonth::compareTo).orElseThrow();
        versions.stream().filter(v -> v.getSavingGoal() != null && v.getSavingGoal().getId() == goalId)
                .forEach(v -> v.setSavingGoal(null));
        planService.delete(versions.get(0).getId(), first);
    }

    /** The goal for a month closing; null without an id, 400 on the field for another user's (R15) or an archived one. */
    @Transactional(readOnly = true)
    public SavingGoal findUsable(Long id, String field) {
        if (id == null) {
            return null;
        }
        return goalRepository.findByIdAndOwner(id, currentUser.get())
                .filter(goal -> !goal.isArchived())
                .orElseThrow(() -> new InvalidFieldException(field, "Das Sparziel gibt es nicht."));
    }

    // --- the Sparrate ---

    /** Per goal the versions of its saving items that count now or later, by month; per item when it is invested later. */
    private record Rates(Map<Long, List<PlannedItem>> byGoal, Map<UUID, YearMonth> investedFrom) {

        List<PlannedItem> of(long goalId) {
            return byGoal.getOrDefault(goalId, List.of());
        }

        boolean editable(List<PlannedItem> versions) {
            PlannedItem last = versions.get(versions.size() - 1);
            return versions.stream().allMatch(v -> v.getItemKey().equals(last.getItemKey())
                            && v.getRhythmUnit() == RhythmUnit.MONTH && v.getRhythmCount() == 1)
                    && !investedFrom.containsKey(last.getItemKey());
        }
    }

    private Rates rates() {
        YearMonth month = YearMonth.now(clock);
        Rates rates = new Rates(new HashMap<>(), new HashMap<>());
        planService.findAll().stream()
                .filter(v -> v.isSaving() && (v.getValidTo() == null || !v.getValidTo().isBefore(month)))
                .sorted(java.util.Comparator.comparing(PlannedItem::getValidFrom))
                .forEach(v -> {
                    if (v.getSavingGoal() != null) {
                        rates.byGoal().computeIfAbsent(v.getSavingGoal().getId(), key -> new ArrayList<>()).add(v);
                    } else if (v.getValidFrom().isAfter(month)) {
                        rates.investedFrom().putIfAbsent(v.getItemKey(), v.getValidFrom());
                    }
                });
        // Decision 179: a Sparrate in its last month is over, unless it goes on as a savings plan
        rates.byGoal().values().forEach(versions -> {
            Map<UUID, PlannedItem> last = new HashMap<>();
            versions.forEach(v -> last.put(v.getItemKey(), v));
            versions.removeIf(v -> month.equals(last.get(v.getItemKey()).getValidTo())
                    && !rates.investedFrom().containsKey(v.getItemKey()));
        });
        return rates;
    }

    private static java.util.Collection<List<PlannedItem>> byKey(List<PlannedItem> versions) {
        return versions.stream().collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new,
                Collectors.toList())).values();
    }

    /** From the next time its day comes, after a Sparrate that is over (decision 179); returns that month when it is a later one. */
    private YearMonth createRate(SavingGoal goal, RateRequest rate) {
        BankAccount from = bankAccountService.findBookable(rate.fromAccountId());
        checkTarget(from, goal.getAccount());
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        YearMonth next = Math.min(rate.day(), month.lengthOfMonth()) >= today.getDayOfMonth() ? month : month.plusMonths(1);
        YearMonth start = goal.getId() == null ? next : planService.findAll().stream()
                .filter(v -> v.getSavingGoal() != null && v.getSavingGoal().getId().equals(goal.getId())
                        && v.getValidTo() != null)
                .map(v -> v.getValidTo().plusMonths(1)).filter(after -> after.isAfter(next))
                .max(YearMonth::compareTo).orElse(next);
        planService.create(new PlannedItemRequest(goal.getName(), rate.amount(), true, null, from.getId(),
                RhythmUnit.MONTH, 1, anchor(rate.day(), start),
                // R35: in stage 1 the app enters nothing; null takes the default of a saving item
                currentUser.get().getIstStage() == 1 ? EntryMode.MANUAL : null, false, start, goal.getId(),
                goal.getAccount() == null ? null : goal.getAccount().getId()));
        return start.equals(month) ? null : start;
    }

    /** R80: another amount, day or account counts from the month after the last answered term; null when at once. */
    private YearMonth changeRate(SavingGoal goal, List<PlannedItem> versions, RateRequest rate, BankAccount account) {
        BankAccount from = bankAccountService.findBookable(rate.fromAccountId());
        checkTarget(from, account);
        Long target = account == null ? null : account.getId();
        // What the page showed, also when it waits for a later month
        PlannedItem shown = versions.get(versions.size() - 1);
        if (shown.getAmount().abs().compareTo(rate.amount()) == 0
                && shown.getAnchorDate().getDayOfMonth() == rate.day() && shown.getAccount().getId().equals(from.getId())
                && Objects.equals(shown.getTargetAccount() == null ? null : shown.getTargetAccount().getId(), target)) {
            planService.moveGoal(goal, account);
            return null;
        }
        YearMonth month = savingsPlanService.changeMonth(shown.getItemKey());
        LocalDate anchor = shown.getAnchorDate().getDayOfMonth() == rate.day() ? shown.getAnchorDate()
                : anchor(rate.day(), month);
        YearMonth held = planService.changeFrom(shown.getItemKey(), new PlannedItemRequest(shown.getName(),
                rate.amount(), true, shown.getCategory() == null ? null : shown.getCategory().getId(), from.getId(),
                RhythmUnit.MONTH, 1, anchor, shown.getEntryMode(), shown.isWorkdaysOnly(), month, goal.getId(), target));
        planService.moveGoal(goal, account);
        return held.isAfter(YearMonth.now(clock)) ? held : null;
    }

    private void endRate(List<PlannedItem> versions) {
        PlannedItem first = versions.get(0);
        YearMonth from = savingsPlanService.changeMonth(first.getItemKey());
        boolean started = planService.findAll().stream()
                .anyMatch(v -> v.getItemKey().equals(first.getItemKey()) && v.getValidFrom().isBefore(from));
        planService.delete(first.getId(), started ? from : null);
    }

    // A day the month does not have (31) starts from an earlier month that has it
    private static LocalDate anchor(int day, YearMonth month) {
        YearMonth start = month;
        while (start.lengthOfMonth() < day) {
            start = start.minusMonths(1);
        }
        return start.atDay(day);
    }

    // Decision 164: a Sparrate to a depot is a savings plan (R80), so a goal with one lies on a savings account or none
    private static void checkTarget(BankAccount from, BankAccount target) {
        if (target != null && (target.getRole() != io.github.mirco104.budget.bankaccount.AccountRole.SAVINGS
                || target.getId().equals(from.getId()))) {
            throw new InvalidFieldException("accountId",
                    "Mit Sparrate liegt das Geld auf einem anderen Sparkonto oder nicht in der App.");
        }
    }

    // --- responses ---

    private GoalResponse response(long id, YearMonth rateFrom) {
        // The bulk loads read the database, so what was changed must be there
        goalRepository.flush();
        PotLedger ledger = ledger();
        return response(ledger.goal(id), ledger, rates(), rateFrom);
    }

    // The whole month, for what it still brings
    private PotLedger ledger() {
        return potService.load(YearMonth.now(clock).atEndOfMonth(), null);
    }

    /** Decision 188: what the goal has at the end of the month: with the bookings and the open terms still to come. */
    private BigDecimal standAtMonthEnd(PotLedger.Pot pot, PotLedger ledger, List<PlannedItem> versions) {
        LocalDate today = LocalDate.now(clock);
        LocalDate end = YearMonth.from(today).atEndOfMonth();
        Set<UUID> keys = versions.stream().map(PlannedItem::getItemKey).collect(Collectors.toSet());
        return ledger.terms().stream()
                .filter(e -> e.open() && keys.contains(e.item().getItemKey()) && !e.term().date().isBefore(today)
                        && !e.term().date().isAfter(end))
                .map(e -> e.item().getAmount().abs()).reduce(pot.standAt(end), BigDecimal::add);
    }

    private GoalResponse response(PotLedger.Pot pot, PotLedger ledger, Rates rates, YearMonth rateFrom) {
        SavingGoal goal = pot.goal();
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        BigDecimal saved = pot.standAt(today);
        List<PlannedItem> versions = rates.of(goal.getId());
        RateResponse rate = versions.isEmpty() ? null : rate(versions, rates, month);
        BigDecimal target = goal.getTargetAmount() == null || goal.getTargetAmount().signum() == 0 ? null
                : goal.getTargetAmount();
        BigDecimal missing = target == null ? BigDecimal.ZERO : target.subtract(saved);
        // What the Sparrate brings per month from now on, a waiting change included; an invested one leaves the goal
        BigDecimal monthly = byKey(versions).stream()
                .filter(v -> !rates.investedFrom().containsKey(v.get(0).getItemKey())).map(v -> share(v.get(v.size() - 1)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal needed = null;
        YearMonth reachedMonth = null;
        if (missing.signum() > 0) {
            long months = goal.getTargetDate() == null ? 0
                    : ChronoUnit.MONTHS.between(month, YearMonth.from(goal.getTargetDate()));
            if (months > 0) {
                BigDecimal each = missing.divide(BigDecimal.valueOf(months), 2, RoundingMode.CEILING);
                needed = each.compareTo(monthly) > 0 ? each : null;
            }
            if (monthly.signum() > 0) {
                BigDecimal count = target.subtract(standAtMonthEnd(pot, ledger, versions)).max(BigDecimal.ZERO).divide(monthly, 0, RoundingMode.CEILING);
                YearMonth reached = count.compareTo(BigDecimal.valueOf(MOST_MONTHS)) > 0 ? null
                        : month.plusMonths(count.longValueExact());
                // One that ends before does not reach it
                reachedMonth = reached == null || byKey(versions).stream().map(v -> v.get(v.size() - 1).getValidTo())
                        .anyMatch(end -> end != null && end.isBefore(reached)) ? null : reached;
            }
        }
        BankAccount account = goal.getAccount();
        return new GoalResponse(goal.getId(), goal.getName(), target, goal.getTargetDate(),
                account == null ? null : account.getId(), account == null ? null : account.getName(), saved, rate,
                needed, reachedMonth, target != null && missing.signum() <= 0, rateFrom);
    }

    private static RateResponse rate(List<PlannedItem> versions, Rates rates, YearMonth month) {
        java.util.Collection<List<PlannedItem>> items = byKey(versions);
        List<PlannedItem> last = items.stream().map(v -> v.get(v.size() - 1)).toList();
        PlannedItem first = last.get(0);
        BigDecimal monthly = versions.stream().filter(v -> !v.getValidFrom().isAfter(month))
                .map(SavingGoalService::share).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        return new RateResponse(first.getId(), first.getItemKey(), last.size() == 1 ? first.getAmount().abs()
                        : last.stream().map(SavingGoalService::share).reduce(BigDecimal.ZERO, BigDecimal::add),
                monthly, first.getRhythmUnit(), first.getRhythmCount(),
                first.getAnchorDate() == null ? null : first.getAnchorDate().getDayOfMonth(),
                first.getAccount().getId(), rates.editable(versions),
                last.stream().map(PlannedItem::getValidFrom).filter(from -> from.isAfter(month))
                        .min(YearMonth::compareTo).orElse(null),
                items.stream().map(v -> rates.investedFrom().get(v.get(0).getItemKey())).filter(Objects::nonNull)
                        .min(YearMonth::compareTo).orElse(null));
    }

    private static BigDecimal share(PlannedItem item) {
        return PlanCalculator.monthlyShare(item.getAmount(), item.getRhythmUnit(), item.getRhythmCount()).abs()
                .setScale(2, RoundingMode.HALF_UP);
    }

    private void updateFields(SavingGoal goal, GoalRequest request) {
        // Decision 189: an old date may stay
        if (request.targetDate() != null && !request.targetDate().equals(goal.getTargetDate())
                && request.targetDate().isBefore(LocalDate.now(clock))) {
            throw new InvalidFieldException("targetDate", "Das Datum liegt in der Vergangenheit.");
        }
        goal.update(request.name().trim(), scale(request.targetAmount()), request.targetDate());
    }

    // R87: any account of the user (also an archived one, so an old goal can be saved); 400 for another user's
    private BankAccount account(Long accountId) {
        return accountId == null ? null : bankAccountService.findBookable(accountId);
    }

    private SavingGoal find(long id) {
        return goalRepository.findByIdAndOwner(id, currentUser.get())
                .filter(goal -> !goal.isArchived())
                .orElseThrow(() -> new NotFoundException("Sparziel " + id + " wurde nicht gefunden."));
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
