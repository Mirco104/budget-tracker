package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.closing.ClosedMonth;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.goal.SavingGoalRepository;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.plan.TermSchedule;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.pot.PotCalculator.Entry;
import io.github.mirco104.budget.pot.PotCalculator.Kind;
import io.github.mirco104.budget.pot.PotLedger.Payment;
import io.github.mirco104.budget.pot.PotLedger.Pot;
import io.github.mirco104.budget.pot.PotLedger.PotKind;
import io.github.mirco104.budget.pot.PotLedger.Reserve;
import io.github.mirco104.budget.transaction.SavingService;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads the saving goals and reserves of the signed-in user with their entries (R88, R89), one query per table. */
@Service
public class PotService {

    private final SavingGoalRepository goalRepository;
    private final PlannedItemRepository itemRepository;
    private final TransactionRepository transactionRepository;
    private final ClosedMonthRepository closedMonthRepository;
    private final PotAdjustmentRepository adjustmentRepository;
    private final TermService termService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PotService(SavingGoalRepository goalRepository, PlannedItemRepository itemRepository,
            TransactionRepository transactionRepository, ClosedMonthRepository closedMonthRepository,
            PotAdjustmentRepository adjustmentRepository, TermService termService, CurrentUser currentUser, Clock clock) {
        this.goalRepository = goalRepository;
        this.itemRepository = itemRepository;
        this.transactionRepository = transactionRepository;
        this.closedMonthRepository = closedMonthRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.termService = termService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** Up to today and at least to the last booking. */
    @Transactional(readOnly = true)
    public PotLedger load() {
        return load(LocalDate.now(clock), null);
    }

    /** Up to the day, at least to today and to the last booking; without is a booking to leave out, or null. */
    @Transactional(readOnly = true)
    public PotLedger load(LocalDate until, Long without) {
        User owner = currentUser.get();
        List<SavingGoal> goals = goalRepository.findByOwnerOrderByNameAsc(owner);
        List<PlannedItem> items = itemRepository.findAllOf(owner);
        LocalDate last = latest(until, LocalDate.now(clock), transactionRepository.findLastBookingDate(owner));

        LocalDate first = items.stream().filter(i -> i.isSaving() || i.isRareExpense())
                .map(i -> i.getValidFrom().atDay(1)).min(LocalDate::compareTo).orElse(null);
        // P5: a booking may fulfil a term that lies a few days after it
        List<TermService.Evaluated> terms = first == null || first.isAfter(last) ? List.of()
                : termService.terms(first, last.plusDays(TermSchedule.EARLY_INCOME_DAYS));
        Map<Long, PlannedItem> itemOf = new HashMap<>();
        terms.stream().filter(e -> e.transactionId() != null && (e.item().isSaving() || e.item().isRareExpense()))
                .forEach(e -> itemOf.put(e.transactionId(), e.item()));

        Map<Long, Transaction> bookings = new LinkedHashMap<>();
        transactionRepository.findForPots(owner).forEach(t -> bookings.put(t.getId(), t));
        Set<Long> missing = new HashSet<>(itemOf.keySet());
        missing.removeAll(bookings.keySet());
        if (!missing.isEmpty()) {
            transactionRepository.findByIdInAndOwner(missing, owner).forEach(t -> bookings.put(t.getId(), t));
        }
        if (without != null) {
            Transaction left = bookings.remove(without);
            if (left != null && left.getTransferPeer() != null) {
                bookings.remove(left.getTransferPeer().getId());
            }
        }

        Map<Long, List<Entry>> goalEntries = new HashMap<>();
        Map<UUID, List<Entry>> reserveEntries = new HashMap<>();
        Map<Long, SavingGoal> goalOfTransfer = new HashMap<>();
        addSaved(bookings, itemOf, goalEntries, goalOfTransfer);
        for (ClosedMonth closed : closedMonthRepository.findByOwnerOrderByMonth(owner)) {
            if (closed.getSavingGoal() != null) {
                add(goalEntries, closed.getSavingGoal().getId(), new Entry(YearMonth.from(closed.getMonth()).atEndOfMonth(),
                        Kind.LEFTOVER, closed.getAmount(), null, null, closed.getId()));
            }
        }
        for (PotAdjustment a : adjustmentRepository.findByOwnerOrderById(owner)) {
            if (a.getAmount() != null) {
                Entry entry = new Entry(a.getDate(), Kind.valueOf(a.getKind().name()), a.getAmount(), null, null, a.getId());
                if (a.getSavingGoal() != null) {
                    add(goalEntries, a.getSavingGoal().getId(), entry);
                } else {
                    add(reserveEntries, a.getItemKey(), entry);
                }
            }
        }

        Map<UUID, Reserve> reserveOf = reserves(items);
        reserveOf.values().forEach(r -> r.versions().forEach(v -> addShares(reserveEntries, v, YearMonth.from(last))));
        Map<Long, UUID> paidByReserve = new HashMap<>();
        for (Transaction t : bookings.values()) {
            if (t.isTransfer() || t.getAmount().signum() >= 0) {
                continue;
            }
            Entry entry = new Entry(t.getDate(), Kind.PAYMENT, t.getAmount().abs(), t.getPotPaid(), t.getId(), t.getId());
            PlannedItem item = itemOf.get(t.getId());
            UUID key = t.reserveOf(item == null || !item.isRareExpense() ? null : item.getItemKey());
            if (key != null && reserveOf.containsKey(key)) {
                paidByReserve.put(t.getId(), key);
                add(reserveEntries, key, entry);
            } else if (t.getSavingGoal() != null) {
                add(goalEntries, t.getSavingGoal().getId(), entry);
            }
        }

        Map<Long, Pot> goalPots = new LinkedHashMap<>();
        for (SavingGoal goal : goals) {
            List<Entry> entries = goalEntries.getOrDefault(goal.getId(), List.of());
            goalPots.put(goal.getId(), new Pot(PotKind.GOAL, goal, null, entries, PotCalculator.of(entries)));
        }
        Map<UUID, Pot> reservePots = new LinkedHashMap<>();
        reserveOf.forEach((key, reserve) -> {
            List<Entry> entries = reserveEntries.getOrDefault(key, List.of());
            reservePots.put(key, new Pot(PotKind.RESERVE, null, reserve, entries, PotCalculator.of(entries)));
        });
        Map<Long, Payment> payments = new HashMap<>();
        for (Transaction t : bookings.values()) {
            Pot pot = paidByReserve.containsKey(t.getId()) ? reservePots.get(paidByReserve.get(t.getId()))
                    : t.isTransfer() || t.getSavingGoal() == null ? null : goalPots.get(t.getSavingGoal().getId());
            if (pot != null && t.getAmount().signum() < 0) {
                payments.put(t.getId(), new Payment(t, pot, pot.result().covered(t.getId())));
            }
        }
        return new PotLedger(goalPots, reservePots, payments, goalOfTransfer, terms);
    }

    /**
     * R88: what the bookings of the Sparraten and the transfers bring into the goals. A goal chosen on the booking goes
     * before the one of the Sparrate, so the past stays with it when the Sparrate changes; each booking counts once.
     */
    private static void addSaved(Map<Long, Transaction> bookings, Map<Long, PlannedItem> itemOf,
            Map<Long, List<Entry>> entries, Map<Long, SavingGoal> goalOfTransfer) {
        Set<Long> counted = new HashSet<>();
        itemOf.forEach((id, item) -> {
            Transaction t = bookings.get(id);
            if (t == null || !item.isSaving()) {
                return;
            }
            Transaction carrier = carrier(t);
            SavingGoal goal = carrier.getSavingGoal() != null ? carrier.getSavingGoal() : item.getSavingGoal();
            if (goal != null) {
                count(entries, goalOfTransfer, counted, t, goal, Kind.RATE, t.getAmount().abs());
            }
        });
        for (Transaction t : bookings.values()) {
            if (t.isTransfer() && t.isSaving() && t.getSavingGoal() != null && !counted.contains(t.getId())) {
                SavingService.Saved saved = SavingService.of(t);
                if (saved != null) {
                    count(entries, goalOfTransfer, counted, t, t.getSavingGoal(), Kind.TRANSFER, saved.amount());
                }
            }
        }
    }

    private static void count(Map<Long, List<Entry>> entries, Map<Long, SavingGoal> goalOfTransfer, Set<Long> counted,
            Transaction t, SavingGoal goal, Kind kind, BigDecimal amount) {
        add(entries, goal.getId(), new Entry(t.getDate(), kind, amount, null, t.getId(), t.getId()));
        for (Transaction side : new Transaction[] {t, t.getTransferPeer(), t.getTransferCounterpart()}) {
            if (side != null) {
                counted.add(side.getId());
                goalOfTransfer.put(side.getId(), goal);
            }
        }
    }

    /** R48: a transfer carries what it is for on its outflow. */
    static Transaction carrier(Transaction t) {
        return t.getTransferPeer() != null && t.getAmount().signum() > 0 ? t.getTransferPeer() : t;
    }

    private Map<UUID, Reserve> reserves(List<PlannedItem> items) {
        YearMonth month = YearMonth.now(clock);
        Map<UUID, Reserve> result = new LinkedHashMap<>();
        items.stream().collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()))
                .forEach((key, versions) -> {
                    if (versions.stream().anyMatch(PotLedger::hasReserve)) {
                        List<PlannedItem> ordered = versions.stream().sorted(PotLedger.BY_START).toList();
                        result.put(key, new Reserve(key, ordered, new Reserve(key, ordered, null).at(month)));
                    }
                });
        return result;
    }

    // R89: on the 1st of each month in which the version applies
    private static void addShares(Map<UUID, List<Entry>> entries, PlannedItem version, YearMonth last) {
        if (!PotLedger.hasReserve(version)) {
            return;
        }
        BigDecimal payment = version.getAmount().abs();
        BigDecimal monthly = PlanCalculator.exactShare(payment, version.getRhythmUnit(), version.getRhythmCount());
        YearMonth end = version.getValidTo() == null || version.getValidTo().isAfter(last) ? last : version.getValidTo();
        for (YearMonth m = version.getValidFrom(); !m.isAfter(end); m = m.plusMonths(1)) {
            add(entries, version.getItemKey(), Entry.share(m, monthly, payment));
        }
    }

    private static <K> void add(Map<K, List<Entry>> entries, K key, Entry entry) {
        entries.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
    }

    private static LocalDate latest(LocalDate... days) {
        LocalDate latest = days[0];
        for (LocalDate day : days) {
            latest = day != null && day.isAfter(latest) ? day : latest;
        }
        return latest;
    }
}
