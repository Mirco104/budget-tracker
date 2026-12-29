package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.category.CategoryService;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.dashboard.IncomeAverage;
import io.github.mirco104.budget.goal.SavingGoalRepository;
import io.github.mirco104.budget.importer.ImportBatch;
import io.github.mirco104.budget.notification.DismissedNotificationRepository;
import io.github.mirco104.budget.notification.NotificationService;
import io.github.mirco104.budget.plan.PlanCalculator.Group;
import io.github.mirco104.budget.plan.PlanCalculator.ItemData;
import io.github.mirco104.budget.pot.PotLedger;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.UUID;
import io.github.mirco104.budget.closing.ClosedMonth;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.closing.LeftoverMoveRepository;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.wealth.SavingsPlan;
import io.github.mirco104.budget.wealth.SavingsPlanSplit;
import io.github.mirco104.budget.wealth.SavingsPlanSplitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Planned items of the signed-in user (R15) and the plan of a month (P2–P4, P9, section 19). */
@Service
public class PlanService {

    private static final DateTimeFormatter MONTH_NAME = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.GERMAN);

    private final PlannedItemRepository itemRepository;
    private final ItemTermRepository termRepository;
    private final TermService termService;
    private final CategoryService categoryService;
    private final BankAccountService bankAccountService;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final SavingGoalRepository goalRepository;
    private final DismissedNotificationRepository dismissedRepository;
    private final SavingsPlanSplitRepository splitRepository;
    private final TransactionRepository transactionRepository;
    private final ClosedMonthRepository closedMonthRepository;
    private final LeftoverMoveRepository leftoverMoveRepository;

    public PlanService(
            PlannedItemRepository itemRepository, ItemTermRepository termRepository, TermService termService,
            CategoryService categoryService,
            BankAccountService bankAccountService, CurrentUser currentUser, Clock clock,
            SavingGoalRepository goalRepository, DismissedNotificationRepository dismissedRepository,
            SavingsPlanSplitRepository splitRepository, TransactionRepository transactionRepository,
            ClosedMonthRepository closedMonthRepository, LeftoverMoveRepository leftoverMoveRepository) {
        this.closedMonthRepository = closedMonthRepository;
        this.leftoverMoveRepository = leftoverMoveRepository;
        this.splitRepository = splitRepository;
        this.transactionRepository = transactionRepository;
        this.dismissedRepository = dismissedRepository;
        this.clock = clock;
        this.goalRepository = goalRepository;
        this.itemRepository = itemRepository;
        this.termRepository = termRepository;
        this.termService = termService;
        this.categoryService = categoryService;
        this.bankAccountService = bankAccountService;
        this.currentUser = currentUser;
    }

    /** All versions of all items of the user. */
    @Transactional(readOnly = true)
    public List<PlannedItem> findAll() {
        return itemRepository.findAllOf(currentUser.get());
    }

    /** P3, P4, P9 for the month, without the average (for the dashboard). */
    @Transactional(readOnly = true)
    public PlanCalculator.Result calculate(YearMonth month) {
        return PlanCalculator.of(findAll().stream().map(PlannedItem::data).toList(), month);
    }

    /** The plan page of a month; average is Ē(M) and Emin(M) for orientation (R23). */
    @Transactional(readOnly = true)
    public PlanResponse plan(YearMonth month, IncomeAverage.Result average) {
        List<PlannedItem> items = findAll();
        List<ItemData> data = items.stream().map(PlannedItem::data).toList();
        PlanCalculator.Result result = PlanCalculator.of(data, month);

        List<PlanResponse.CategoryTotal> categories = new ArrayList<>();
        Map<Long, Category> categoryById = new java.util.HashMap<>();
        items.stream().filter(i -> i.getCategory() != null)
                .map(i -> i.getCategory().getCalculationCategory())
                .forEach(category -> categoryById.put(category.getId(), category));
        for (Group group : List.of(Group.INCOME, Group.FIXED, Group.BUDGET)) {
            PlanCalculator.categoryTotals(data, month, group).forEach((id, total) -> categories.add(
                    new PlanResponse.CategoryTotal(group, id, categoryById.get(id).getName(), total)));
        }
        categories.sort(Comparator.comparing(PlanResponse.CategoryTotal::group)
                .thenComparing(PlanResponse.CategoryTotal::categoryName, String.CASE_INSENSITIVE_ORDER));

        List<PlannedItemResponse> valid = items.stream()
                .filter(item -> PlanCalculator.validIn(item.data(), month))
                .map(PlannedItemResponse::from)
                .toList();
        return new PlanResponse(
                month.toString(),
                result.income(),
                result.fixed(),
                result.budgets(),
                result.saving(),
                result.unplanned(),
                result.savingRate(),
                result.planTotal(),
                money(average.average()),
                money(average.minimum()),
                average.months(),
                average.from() == null ? null : average.from().toString(),
                average.to() == null ? null : average.to().toString(),
                categories,
                valid);
    }

    /**
     * What saving would do, for the hints in the item dialog: validFrom is the month from which it applies (P14), count
     * the past terms the app enters at once (27f2).
     */
    public record Preview(int count, YearMonth validFrom) {
    }

    /** The preview for a new item, or for the change of the item version with the given id. */
    @Transactional(readOnly = true)
    public Preview preview(Long itemId, PlannedItemRequest request) {
        if (itemId == null) {
            return new Preview(pastTerms(request, request.validFrom(), Set.of()), request.validFrom());
        }
        PlannedItem item = find(itemId);
        Set<LocalDate> done = termService.doneTerms(item);
        YearMonth from = effectiveFrom(item, request, done);
        return new Preview(pastTerms(request, from, done), from);
    }

    // 27f2: only an automatic item enters past terms; the done ones are not entered again
    private int pastTerms(PlannedItemRequest request, YearMonth from, Set<LocalDate> done) {
        if (request.entryMode() != null && request.entryMode() != EntryMode.AUTO) {
            return 0;
        }
        // R35: stage 1 enters nothing; decision 90: not before the day chosen when leaving stage 1
        var user = currentUser.get();
        if (user.getIstStage() == 1) {
            return 0;
        }
        return TermService.pastTerms(request.rhythmUnit(), request.rhythmCount(), request.anchorDate(),
                from, Boolean.TRUE.equals(request.workdaysOnly()), LocalDate.now(clock),
                user.getAutoEntriesFrom(), done);
    }

    @Transactional
    public PlannedItemResponse create(PlannedItemRequest request) {
        PlannedItem item = new PlannedItem(currentUser.get(), UUID.randomUUID(), LocalDate.now(clock));
        apply(item, request, request.validFrom(), null);
        return PlannedItemResponse.from(itemRepository.save(item));
    }

    /**
     * R31: a monthly item from a series found in an import, ticked off like every new item (decision 70); in stage 1
     * entered by the user (decision 89, decision 106). Without a batch (no row was stored) it is not undone with an import.
     */
    @Transactional
    public PlannedItem createMonthlyForImport(
            String name, BigDecimal amount, long categoryId, BankAccount account, LocalDate anchor,
            ImportBatch batch) {
        PlannedItem item = new PlannedItem(currentUser.get(), UUID.randomUUID(), LocalDate.now(clock));
        item.update(name.trim(), amount.setScale(2, RoundingMode.HALF_UP), false, categoryService.findBookable(categoryId),
                account, RhythmUnit.MONTH, 1, anchor, importEntryMode(), false, YearMonth.from(anchor));
        if (batch != null) {
            item.markImported(batch);
        }
        return itemRepository.save(item);
    }

    /**
     * Decision 67: a monthly saving item created by the import, without category and entered when ticked off (decision
     * 51; in stage 1 by the user, decision 106); the rows of the import fulfil its terms, and their other side is its target.
     */
    @Transactional
    public PlannedItem createMonthlySavingForImport(
            String name, BigDecimal amount, BankAccount account, Long targetAccountId, LocalDate anchor,
            ImportBatch batch) {
        PlannedItem item = new PlannedItem(currentUser.get(), UUID.randomUUID(), LocalDate.now(clock));
        item.update(name.trim(), amount.setScale(2, RoundingMode.HALF_UP), true, null, account, RhythmUnit.MONTH, 1,
                anchor, importEntryMode(), false, YearMonth.from(anchor));
        item.setTargetAccount(target(targetAccountId, true, account));
        giveGoal(item, null, null);
        if (batch != null) {
            item.markImported(batch);
        }
        return itemRepository.save(item);
    }

    // R35, decision 89: in stage 1 the app enters nothing, so an item is entered by the user
    private EntryMode importEntryMode() {
        return currentUser.get().getIstStage() == 1 ? EntryMode.MANUAL : EntryMode.TICK;
    }

    /**
     * "Gilt ab" (section 19.3): a change from the month of the version changes it; a later month ends the version in
     * the previous month and starts a new version with the same item key. A month before the version is only allowed
     * when no earlier version of the item exists. Another day or rhythm applies only after the months with a done term
     * (P14).
     */
    @Transactional
    public PlannedItemResponse update(long id, PlannedItemRequest request) {
        PlannedItem item = find(id);
        if (PotLedger.hasReserve(item)
                && !item.getAccount().getId().equals(bankAccountService.findBookable(request.accountId()).getId())) {
            reserveLeaves(item);
        }
        YearMonth from = effectiveFrom(item, request, termService.doneTerms(item));
        if (from.equals(item.getValidFrom())) {
            apply(item, request, from, item);
            return PlannedItemResponse.from(item);
        }
        if (from.isBefore(item.getValidFrom())) {
            boolean earlierVersion = itemRepository.findByItemKeyAndOwner(item.getItemKey(), currentUser.get())
                    .stream().anyMatch(other -> other.getValidFrom().isBefore(item.getValidFrom()));
            if (earlierVersion) {
                throw new InvalidFieldException("validFrom",
                        "„Gilt ab“ darf nicht vor dem Beginn dieser Fassung liegen.");
            }
            apply(item, request, from, item);
            return PlannedItemResponse.from(item);
        }
        if (item.getValidTo() != null && from.isAfter(item.getValidTo())) {
            throw new InvalidFieldException("validFrom", "Der Posten endet vor diesem Monat.");
        }
        YearMonth end = item.getValidTo();
        item.endWith(from.minusMonths(1));
        PlannedItem next = new PlannedItem(currentUser.get(), item.getItemKey(), item.getAutoFrom());
        apply(next, request, from, item);
        // R52: a new version keeps how the item sets its share aside
        next.copyReserveFrom(item);
        next.endWith(end);
        return PlannedItemResponse.from(itemRepository.save(next));
    }

    /**
     * R87: the Sparrate of a saving goal is changed there: the new values hold from the month on and replace later
     * versions and an end. Returns the month from which they really hold (P14).
     */
    @Transactional
    public YearMonth changeFrom(UUID itemKey, PlannedItemRequest request) {
        YearMonth from = request.validFrom();
        List<PlannedItem> versions = itemRepository.findByItemKeyAndOwner(itemKey, currentUser.get()).stream()
                .sorted(Comparator.comparing(PlannedItem::getValidFrom)).toList();
        PlannedItem at = versions.stream().filter(v -> v.getValidTo() == null || !v.getValidTo().isBefore(from))
                .findFirst().orElse(versions.get(versions.size() - 1));
        for (PlannedItem later : versions.subList(versions.indexOf(at) + 1, versions.size())) {
            keepGoal(later, later.getSavingGoal(), later.getValidFrom(), later.getValidTo(), null);
            itemRepository.delete(later);
        }
        at.endWith(null);
        itemRepository.flush();
        PlannedItemRequest checked = at.getValidFrom().isAfter(from) ? request.from(at.getValidFrom()) : request;
        return update(at.getId(), checked).validFrom();
    }

    // P14; the values without a complete rhythm are rejected when they are applied
    private YearMonth effectiveFrom(PlannedItem item, PlannedItemRequest request, Set<LocalDate> done) {
        YearMonth wanted = request.validFrom();
        if (request.rhythmUnit() != null && (request.rhythmCount() == null || request.anchorDate() == null)) {
            return wanted;
        }
        TermSchedule after = request.rhythmUnit() == null ? null
                : new TermSchedule(request.rhythmUnit(), request.rhythmCount(), request.anchorDate(), wanted, null);
        YearMonth from = TermChange.effectiveFrom(item.schedule(), after, wanted, done);
        if (from.isAfter(wanted) && item.getValidTo() != null && from.isAfter(item.getValidTo())) {
            boolean laterVersion = itemRepository.findByItemKeyAndOwner(item.getItemKey(), currentUser.get())
                    .stream().anyMatch(other -> other.getValidFrom().isAfter(item.getValidTo()));
            throw new InvalidFieldException("validFrom", laterVersion
                    ? "Ab " + from.format(MONTH_NAME) + " gilt schon ein neuer Stand. Ändere den Posten dort."
                    : "Der Posten endet, bevor ein neuer Tag oder Rhythmus gelten kann.");
        }
        return from;
    }

    /**
     * Ends the item from a month on: the version in that month ends in the previous month, later versions are
     * deleted. Without a month the item is deleted with all versions and handled terms; its bookings stay.
     */
    @Transactional
    public void delete(long id, YearMonth from) {
        PlannedItem item = find(id);
        List<PlannedItem> versions = itemRepository.findByItemKeyAndOwner(item.getItemKey(), currentUser.get());
        // R88: a saving goal keeps what the Sparrate brought it
        versions.forEach(version -> keepGoal(version, version.getSavingGoal(), version.getValidFrom(),
                version.getValidTo(), from));
        if (from == null) {
            termRepository.deleteByItemKey(currentUser.get(), item.getItemKey());
            // 27h: the dismissed price change of the item goes with it
            dismissedRepository.deleteByOwnerAndKey(currentUser.get(), NotificationService.PRICE_PREFIX + item.getItemKey());
            itemRepository.deleteAll(versions);
            return;
        }
        for (PlannedItem version : versions) {
            if (!version.getValidFrom().isBefore(from)) {
                itemRepository.delete(version);
            } else if (version.getValidTo() == null || !version.getValidTo().isBefore(from)) {
                version.endWith(from.minusMonths(1));
            }
        }
    }

    // before is the version the request changes, the item itself or the one it follows; null for a new item
    private void apply(PlannedItem item, PlannedItemRequest request, YearMonth validFrom, PlannedItem before) {
        if (request.amount().signum() == 0) {
            throw new InvalidFieldException("amount", "Der Betrag darf nicht 0 sein.");
        }
        boolean saving = Boolean.TRUE.equals(request.saving());
        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        if (saving) {
            amount = amount.abs().negate();
        }
        Category category = null;
        if (request.categoryId() != null) {
            category = categoryService.findBookable(request.categoryId());
        } else if (!saving) {
            throw new InvalidFieldException("categoryId", "Die Kategorie ist Pflicht.");
        }
        RhythmUnit unit = request.rhythmUnit();
        if (unit != null) {
            if (request.rhythmCount() == null) {
                throw new InvalidFieldException("rhythmCount", "Wie oft ist Pflicht.");
            }
            if (request.anchorDate() == null) {
                throw new InvalidFieldException("anchorDate", "Das Datum ist Pflicht.");
            }
        }
        EntryMode mode = request.entryMode() != null ? request.entryMode() : defaultMode(saving, amount, unit);
        if (unit == null && mode == EntryMode.AUTO) {
            // Without a date there is no term to enter automatically
            mode = EntryMode.MANUAL;
        }
        SavingGoal goalBefore = before == null ? null : before.getSavingGoal();
        BankAccount targetBefore = before == null ? null : before.getTargetAccount();
        YearMonth startBefore = before == null ? null : before.getValidFrom();
        YearMonth endBefore = before == null ? null : before.getValidTo();
        item.update(request.name().trim(), amount, saving, category,
                bankAccountService.findBookable(request.accountId()), unit, request.rhythmCount(),
                request.anchorDate(), mode, Boolean.TRUE.equals(request.workdaysOnly()), validFrom);
        item.setTargetAccount(target(request.targetAccountId(), saving, item.getAccount()));
        if (!saving) {
            if (request.savingGoalId() != null) {
                throw new InvalidFieldException("savingGoalId", "Nur eine Sparrate gehört zu einem Sparziel.");
            }
            item.setSavingGoal(null);
            return;
        }
        SavingGoal wanted = goalBefore;
        if (request.savingGoalId() != null && (goalBefore == null || !goalBefore.getId().equals(request.savingGoalId()))) {
            wanted = goalRepository.findByIdAndOwner(request.savingGoalId(), currentUser.get())
                    .filter(goal -> !goal.isArchived())
                    .orElseThrow(() -> new InvalidFieldException("savingGoalId", "Das Sparziel gibt es nicht."));
            if (invested(item)) {
                throw new InvalidFieldException("savingGoalId",
                        "Eine Sparrate auf ein Depot ist ein Sparplan und gehört zu keinem Sparziel.");
            }
            if (hasRate(wanted, item)) {
                throw new InvalidFieldException("savingGoalId", "Dieses Sparziel hat schon eine Sparrate.");
            }
            if (item.getTargetAccount() == null && wanted.getAccount() != null && !canReceive(item, wanted.getAccount())) {
                throw new InvalidFieldException("savingGoalId",
                        "Das Geld dieses Sparziels liegt auf keinem anderen Sparkonto. Ändere zuerst sein Konto.");
            }
        }
        giveGoal(item, wanted, goalBefore != null && wanted == goalBefore ? targetBefore : null);
        SavingGoal now = item.getSavingGoal();
        if (goalBefore != null && (now == null || !now.getId().equals(goalBefore.getId()))) {
            keepGoal(before, goalBefore, startBefore, before == item ? endBefore : null, validFrom);
        }
    }

    /** R80: whether the money of the item buys something: it goes to a depot, lies on one or has a split. */
    @Transactional(readOnly = true)
    public boolean invested(PlannedItem item) {
        if (item.planDepot() != null) {
            return true;
        }
        YearMonth now = YearMonth.now(clock);
        return !item.setsAside() && !SavingsPlan.splitAt(
                SavingsPlanSplit.versions(splitRepository.findOf(currentUser.get(), item.getItemKey())),
                item.getValidFrom().isAfter(now) ? item.getValidFrom() : now).isEmpty();
    }

    /**
     * R87: every Sparrate that is not invested belongs to a saving goal, the wanted one, else one of its name without a
     * Sparrate, else a new one; an invested one belongs to none. "Auf Konto" is the account of the goal: a changed one
     * moves the goal, a Sparrate without one takes that of the goal. targetBefore is the account before with the same
     * goal, null for a new one.
     */
    @Transactional
    public void giveGoal(PlannedItem item, SavingGoal wanted, BankAccount targetBefore) {
        if (invested(item)) {
            item.setSavingGoal(null);
            return;
        }
        SavingGoal goal = wanted != null ? wanted : goalRepository.findByOwnerOrderByNameAsc(currentUser.get()).stream()
                .filter(g -> !g.isArchived() && g.getName().equalsIgnoreCase(item.getName())
                        && !hasRate(g, item)
                        && (g.getAccount() == null || canReceive(item, g.getAccount())))
                .findFirst()
                .orElseGet(() -> {
                    SavingGoal created = new SavingGoal(currentUser.get());
                    created.update(item.getName(), null, null);
                    return goalRepository.save(created);
                });
        boolean kept = item.getSavingGoal() != null && item.getSavingGoal().getId().equals(goal.getId());
        item.setSavingGoal(goal);
        BankAccount target = item.getTargetAccount();
        if (target != null) {
            if (targetBefore == null || !targetBefore.getId().equals(target.getId())) {
                moveGoal(goal, target);
            }
        } else if (targetBefore != null) {
            moveGoal(goal, null);
        } else if (!kept && goal.getAccount() != null && canReceive(item, goal.getAccount())) {
            item.setTargetAccount(goal.getAccount());
        }
    }

    /** R87, R95: the money of the goal lies on another account now; what it already paid is still owed by the one before. */
    @Transactional
    public void moveGoal(SavingGoal goal, BankAccount account) {
        BankAccount before = goal.getAccount();
        if (Objects.equals(before == null ? null : before.getId(), account == null ? null : account.getId())) {
            return;
        }
        transactionRepository.findPaidFrom(goal).forEach(t -> t.potLeaves(before));
        Set<LocalDate> months = closedMonthRepository.findBySavingGoal(goal).stream().map(ClosedMonth::getMonth)
                .collect(Collectors.toSet());
        leftoverMoveRepository.findByOwnerOrderById(goal.getOwner()).stream()
                .filter(m -> months.contains(m.getMonth())
                        && Objects.equals(m.getAccountId(), before == null ? null : before.getId()))
                .forEach(m -> m.setAccountId(account == null ? null : account.getId()));
        goal.setAccount(account);
    }

    /** R87: whether the goal has another Sparrate that goes on in the months of the item, from this month on. */
    private boolean hasRate(SavingGoal goal, PlannedItem item) {
        YearMonth now = YearMonth.now(clock);
        YearMonth from = item.getValidFrom().isAfter(now) ? item.getValidFrom() : now;
        return findAll().stream().anyMatch(i -> i.isSaving() && !i.getItemKey().equals(item.getItemKey())
                && i.getSavingGoal() != null && i.getSavingGoal().getId().equals(goal.getId())
                && (i.getValidTo() == null || !i.getValidTo().isBefore(from)));
    }

    // R69, R87: a Sparrate brings money only to another account that is a savings account
    public static boolean canReceive(PlannedItem item, BankAccount account) {
        return account.getRole() == AccountRole.SAVINGS && !account.isArchived()
                && !account.getId().equals(item.getAccount().getId());
    }

    /**
     * R87, R88: the Sparrate leaves its goal or ends; the bookings of the terms between the months keep the goal, so its
     * stand stays. from is null for all of them.
     */
    private void keepGoal(PlannedItem version, SavingGoal goal, YearMonth start, YearMonth end, YearMonth from) {
        if (goal == null) {
            return;
        }
        termRepository.findByOwner(currentUser.get()).stream()
                .filter(row -> row.getItemKey().equals(version.getItemKey()) && row.getTransaction() != null)
                .filter(row -> {
                    YearMonth month = YearMonth.from(row.getTermDate());
                    return !month.isBefore(start) && (end == null || !month.isAfter(end))
                            && (from == null || !month.isBefore(from));
                })
                .map(row -> row.getTransaction())
                .map(t -> t.getTransferPeer() != null && t.getAmount().signum() > 0 ? t.getTransferPeer() : t)
                .filter(t -> t.getSavingGoal() == null)
                .forEach(t -> t.assignTo(null, goal));
    }

    /** R87: a Sparrate that is invested now leaves its goal, which keeps its stand. */
    @Transactional
    public void leaveGoal(PlannedItem version) {
        keepGoal(version, version.getSavingGoal(), version.getValidFrom(), version.getValidTo(), null);
        version.setSavingGoal(null);
    }

    // R69: only a saving item has a target account, one of the role Sparen or Depot; on its own account nothing moves
    private BankAccount target(Long id, boolean saving, BankAccount source) {
        if (id == null) {
            return null;
        }
        if (!saving) {
            throw new InvalidFieldException("targetAccountId", "Nur ein Sparposten hat ein Zielkonto.");
        }
        BankAccount target;
        try {
            target = bankAccountService.findBookable(id);
        } catch (InvalidFieldException e) {
            throw new InvalidFieldException("targetAccountId", e.getMessage());
        }
        if (target.getRole() != AccountRole.SAVINGS && target.getRole() != AccountRole.DEPOT) {
            throw new InvalidFieldException("targetAccountId", "Bitte ein Spar- oder Depotkonto wählen.");
        }
        return target.getId().equals(source.getId()) ? null : target;
    }

    /** P8: links the pot of a rare item (all versions) to an account (27f4: of any role), or unlinks it. */
    @Transactional
    public PlannedItemResponse linkReserve(long id, Long accountId, ReserveMode mode) {
        PlannedItem item = find(id);
        if (item.getRhythmUnit() != RhythmUnit.MONTH || item.getRhythmCount() < 2 || item.isSaving()) {
            throw new InvalidFieldException("accountId", "Nur ein seltener Posten hat eine Rücklage.");
        }
        // R52: without a mode the account decides as before; ACCOUNT needs one, the other modes have none
        ReserveMode chosen = mode != null ? mode : accountId != null ? ReserveMode.ACCOUNT : ReserveMode.IN_APP;
        if (chosen == ReserveMode.ACCOUNT && accountId == null) {
            throw new InvalidFieldException("accountId", "Wähle das Konto, auf das du das Geld überweist.");
        }
        if (chosen != ReserveMode.ACCOUNT) {
            accountId = null;
        }
        BankAccount account = null;
        if (accountId != null) {
            // 27f4 (decision 60): any account, also an everyday one, may hold a reserve
            account = bankAccountService.findBookable(accountId);
        }
        reserveLeaves(item);
        for (PlannedItem version : itemRepository.findByItemKeyAndOwner(item.getItemKey(), currentUser.get())) {
            version.setReserveAccount(account);
            version.setReserveMode(chosen);
        }
        return PlannedItemResponse.from(item);
    }

    // R95: before the reserve moves, what it already paid is still owed by the account it lay on that day
    private void reserveLeaves(PlannedItem item) {
        PotLedger.Reserve reserve = new PotLedger.Reserve(item.getItemKey(),
                itemRepository.findByItemKeyAndOwner(item.getItemKey(), currentUser.get()).stream()
                        .sorted(Comparator.comparing(PlannedItem::getValidFrom)).toList(), item);
        paidFromReserve(item).forEach(t -> t.potLeaves(reserve.at(YearMonth.from(t.getDate())).reserveLocation()));
    }

    private Stream<Transaction> paidFromReserve(PlannedItem item) {
        return Stream.concat(
                termRepository.findByOwner(currentUser.get()).stream()
                        .filter(row -> row.getItemKey().equals(item.getItemKey()) && row.getTransaction() != null)
                        .map(row -> row.getTransaction()),
                transactionRepository.findByOwnerAndReserveItemKey(currentUser.get(), item.getItemKey()).stream());
    }

    // Decision 51: income and fixed costs automatically, saving when ticked off, budgets by the user
    static EntryMode defaultMode(boolean saving, BigDecimal amount, RhythmUnit unit) {
        return switch (PlanCalculator.groupOf(saving, amount, unit)) {
            // Decision 70 (ticket #163): entering automatically is a deliberate choice, a dated item is ticked off
            case INCOME, FIXED -> unit == null ? EntryMode.MANUAL : EntryMode.TICK;
            case SAVING -> EntryMode.TICK;
            case BUDGET -> EntryMode.MANUAL;
        };
    }

    // Another user's item is 404 like an unknown one (R15)
    private PlannedItem find(long id) {
        return itemRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Posten " + id + " wurde nicht gefunden."));
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
