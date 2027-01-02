package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.bankaccount.BankStatementRepository;
import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.importer.ImportMatcher;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.SavingsPlan;
import io.github.mirco104.budget.wealth.SavingsPlanRun;
import io.github.mirco104.budget.wealth.SavingsPlanRunRepository;
import io.github.mirco104.budget.wealth.SavingsPlanSplit;
import io.github.mirco104.budget.wealth.SavingsPlanSplitRepository;
import io.github.mirco104.budget.wealth.SecurityTradeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Terms of the planned items of the signed-in user (P5), their status, automatic entries (P6), tick-off and skip (P7)
 * and the links to bookings (section 19.3).
 */
@Service
public class TermService {

    /**
     * Bookings this many days around a period can fulfil its terms: the early income of decision 78, which is more than
     * the largest tolerance plus a weekend.
     */
    private static final int MATCH_WINDOW_DAYS = TermSchedule.EARLY_INCOME_DAYS;

    /** R27: the two sides of a transfer lie at most this far apart. */
    private static final int TRANSFER_DAYS = 3;

    private final PlannedItemRepository itemRepository;
    private final ItemTermRepository termRepository;
    private final TransactionRepository transactionRepository;
    private final BankStatementRepository statementRepository;
    private final SavingsPlanSplitRepository splitRepository;
    private final SavingsPlanRunRepository runRepository;
    private final SecurityTradeRepository tradeRepository;
    private final CurrentUser currentUser;
    private final Clock clock;

    public TermService(
            PlannedItemRepository itemRepository, ItemTermRepository termRepository,
            TransactionRepository transactionRepository, SavingsPlanSplitRepository splitRepository,
            SavingsPlanRunRepository runRepository, SecurityTradeRepository tradeRepository, BankStatementRepository statementRepository,
            CurrentUser currentUser, Clock clock) {
        this.statementRepository = statementRepository;
        this.splitRepository = splitRepository;
        this.runRepository = runRepository;
        this.tradeRepository = tradeRepository;
        this.itemRepository = itemRepository;
        this.termRepository = termRepository;
        this.transactionRepository = transactionRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * A term with its item version and its status (P5). open: its money still has to leave or reach the account; every
     * sum over open terms uses it, not the status (decision 132). bookedAmount: the
     * amount of the booking that fulfils it, else null. inDepot: that booking brought its money to a depot (R79). run:
     * the run of a savings plan with a split, else null.
     */
    public record Evaluated(PlannedItem item, Fulfillment.Term term, Fulfillment.Status status, Long transactionId,
            BigDecimal bookedAmount, boolean inDepot, boolean open, SavingsPlan.RunState run) {
    }

    private record Evaluation(List<Evaluated> terms, Set<Long> fixIds) {
    }

    /** P5: every term with its planned date from and to inclusive, by due date, with status. */
    @Transactional(readOnly = true)
    public List<Evaluated> terms(LocalDate from, LocalDate to) {
        return evaluate(from, to).terms();
    }

    /** P5: every term whose due date lies from and to inclusive, by due date: a term moved to a working day counts there. */
    @Transactional(readOnly = true)
    public List<Evaluated> dueTerms(LocalDate from, LocalDate to) {
        return evaluate(from.minusDays(TermSchedule.MAX_SHIFT_DAYS), to).terms().stream()
                .filter(e -> !e.term().dueDate().isBefore(from) && !e.term().dueDate().isAfter(to)).toList();
    }

    /** P5: the ids of the bookings from and to inclusive that fulfil a term and are expenses (fix). */
    @Transactional(readOnly = true)
    public Set<Long> fixIds(LocalDate from, LocalDate to) {
        Set<Long> fix = new HashSet<>(
                evaluate(from.minusDays(MATCH_WINDOW_DAYS), to.plusDays(MATCH_WINDOW_DAYS)).fixIds());
        fix.addAll(termRepository.findLinkedExpenseIds(currentUser.get(), from, to));
        return fix;
    }

    /** The last term that can be fulfilled by a booking up to the day, also one ticked off long before (R104). */
    @Transactional(readOnly = true)
    public LocalDate lastTermFor(LocalDate day) {
        LocalDate near = day.plusDays(MATCH_WINDOW_DAYS);
        LocalDate linked = termRepository.findLastLinkedDate(currentUser.get());
        return linked != null && linked.isAfter(near) ? linked : near;
    }

    /**
     * R53 (E37): the term a new booking with these values would fulfil (P5), for the preselection of "Geplante Ausgabe";
     * empty without one. Only the open terms of the month of the date and the month before are looked at.
     */
    @Transactional(readOnly = true)
    public java.util.Optional<Evaluated> matchFor(LocalDate date, java.math.BigDecimal amount, String description,
            Long categoryId) {
        Fulfillment.Booking booking = new Fulfillment.Booking(PROBE_ID, date, amount, description, categoryId);
        LocalDate from = date.minusMonths(1).withDayOfMonth(1);
        LocalDate to = date.with(java.time.temporal.TemporalAdjusters.lastDayOfMonth());
        return evaluate(from, to, booking).terms().stream()
                .filter(e -> Long.valueOf(PROBE_ID).equals(e.transactionId()))
                .findFirst();
    }

    // The id of the booking matchFor tries; no stored booking has a negative id
    private static final long PROBE_ID = -1L;

    private Evaluation evaluate(LocalDate from, LocalDate to) {
        return evaluate(from, to, null);
    }

    private Evaluation evaluate(LocalDate from, LocalDate to, Fulfillment.Booking probe) {
        Map<String, ItemTerm> rows = new HashMap<>();
        termRepository.findBetween(currentUser.get(), from, to)
                .forEach(row -> rows.put(key(row.getItemKey(), row.getTermDate()), row));
        List<Fulfillment.Term> terms = new ArrayList<>();
        Map<String, PlannedItem> itemOf = new HashMap<>();
        // The bookings that can fulfil a term, for the amount shown and where the money is
        Map<Long, Transaction> saved = new HashMap<>();
        for (PlannedItem item : itemRepository.findAllOf(currentUser.get())) {
            TermSchedule schedule = item.schedule();
            if (schedule == null) {
                continue;
            }
            for (LocalDate date : schedule.termsBetween(from, to)) {
                ItemTerm row = rows.get(key(item.getItemKey(), date));
                Long linked = row == null || row.getTransaction() == null ? null : row.getTransaction().getId();
                Fulfillment.Term term = term(item, date, linked, row != null && linked == null);
                terms.add(term);
                if (linked != null) {
                    saved.put(linked, row.getTransaction());
                }
                itemOf.put(term.key(), item);
            }
        }
        List<Transaction> around = transactionRepository.findByOwnerAndDateBetweenOrderByDateDescIdDesc(
                currentUser.get(), from.minusDays(MATCH_WINDOW_DAYS), to.plusDays(MATCH_WINDOW_DAYS));
        around.forEach(t -> saved.put(t.getId(), t));
        // R104: ticked off for a term outside of the period, so it fulfils none in it
        Set<Long> elsewhere = new HashSet<>(termRepository.findLinkedTransactionIds(
                currentUser.get(), from.minusDays(MATCH_WINDOW_DAYS), to.plusDays(MATCH_WINDOW_DAYS)));
        terms.forEach(term -> elsewhere.remove(term.linkedTransactionId()));
        List<Fulfillment.Booking> bookings = around.stream()
                .filter(t -> !elsewhere.contains(t.getId()))
                // R91: a transfer for a reserve only says where the money lies, it fulfils no term
                .filter(t -> !t.isTransfer() || t.getReserveItemKey() == null)
                .map(t -> new Fulfillment.Booking(t.getId(), t.getDate(), t.getAmount(),
                        t.getCounterparty() != null ? t.getCounterparty() + " " + t.getDescription() : t.getDescription(),
                        t.getCategory() == null ? null : t.getCategory().getId()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        if (probe != null) {
            bookings.add(probe);
        }
        Fulfillment.Result result = Fulfillment.of(terms, bookings, LocalDate.now(clock));
        SavingsPlans plans = savingsPlans(itemOf.values());
        // R79: only with TRADES the user confirms the open runs, and only those whose purchase is in no holding yet
        boolean confirms = currentUser.get().getWealthLevel() == WealthLevel.TRADES;
        List<Evaluated> evaluated = terms.stream()
                .map(term -> {
                    PlannedItem item = itemOf.get(term.key());
                    SavingsPlanTerm plan = SavingsPlanTerm.of(result.status(term),
                            !plans.split(item, term.date()).isEmpty(),
                            SavingsPlan.answer(plans.answers().getOrDefault(term.itemKey(), List.of()), term.date()));
                    if (!confirms || (plan.run() == SavingsPlan.RunState.OPEN && plans.held(item, term.date()))) {
                        plan = plan.withoutConfirming();
                    }
                    Long booking = result.fulfilledBy(term);
                    BigDecimal amount = booking == null ? null
                            : booking == PROBE_ID ? probe.amount() : saved.get(booking).getAmount();
                    return new Evaluated(item, term, plan.status(), booking, amount, inDepot(saved.get(booking)),
                            plan.open(), plan.run());
                })
                .sorted(Comparator.comparing((Evaluated e) -> e.term().dueDate()).thenComparing(e -> e.item().getName()))
                .toList();
        return new Evaluation(evaluated, result.fixIds());
    }

    /** R79: whether the booking, one side of a transfer, brought its money to a depot of the app. */
    private static boolean inDepot(Transaction booking) {
        return booking != null && (booking.getAccount().getRole() == AccountRole.DEPOT
                || (booking.getTransferPeer() != null
                        && booking.getTransferPeer().getAccount().getRole() == AccountRole.DEPOT));
    }

    /** The splits (R65) and the answers to the runs (R79) per item, the days of the latest holdings per depot. */
    private record SavingsPlans(Map<UUID, List<SavingsPlan.Version>> splits, Map<UUID, List<SavingsPlan.Answer>> answers,
            Map<Long, Map<Long, LocalDate>> holdings) {

        List<SavingsPlan.Share> split(PlannedItem item, LocalDate term) {
            return !item.isSaving() || item.setsAside() ? List.of()
                    : SavingsPlan.splitAt(splits.getOrDefault(item.getItemKey(), List.of()), YearMonth.from(term));
        }

        /** R79: the purchase of the term is already in a holding. */
        boolean held(PlannedItem item, LocalDate term) {
            return item.planDepot() != null && SavingsPlan.held(split(item, term),
                    holdings.getOrDefault(item.planDepot().getId(), Map.of()), term);
        }
    }

    private SavingsPlans savingsPlans(Collection<PlannedItem> items) {
        if (items.stream().noneMatch(PlannedItem::isSaving)) {
            return new SavingsPlans(Map.of(), Map.of(), Map.of());
        }
        Map<UUID, List<SavingsPlan.Version>> splits = new HashMap<>();
        splitRepository.findAllOf(currentUser.get()).stream()
                .collect(java.util.stream.Collectors.groupingBy(SavingsPlanSplit::getItemKey))
                .forEach((key, rows) -> splits.put(key, SavingsPlanSplit.versions(rows)));
        return new SavingsPlans(splits, runRepository.findAllOf(currentUser.get()).stream()
                .collect(java.util.stream.Collectors.groupingBy(SavingsPlanRun::getItemKey,
                        java.util.stream.Collectors.mapping(SavingsPlanRun::toAnswer, java.util.stream.Collectors.toList()))),
                tradeRepository.lastHoldings(currentUser.get()));
    }

    /**
     * P6: enters every due term of an automatic item that is not fulfilled or handled yet, from the month "Gilt ab" of
     * the item on (27f2; before, from the day it was created). Saving items are entered as a transfer until the kind Sparen exists (AP 27f).
     */
    @Transactional
    public int enterDue() {
        return enterDue(Map.of());
    }

    /** The place of an automatic entry in the order of entering (R109); target is the one of its other side, or null. */
    public record Place(long own, Long target) {
    }

    /** R109: the places of the automatic entries the import replaced, for entering them again after it is undone. */
    @Transactional(readOnly = true)
    public Map<String, Place> replacedBy(io.github.mirco104.budget.importer.ImportBatch batch) {
        Map<String, Place> places = new java.util.HashMap<>();
        for (ItemTerm term : termRepository.findReplacedByBatch(batch)) {
            Transaction booking = term.getTransaction();
            Transaction side = booking.getTransferPeer();
            places.put(key(term.getItemKey(), term.getTermDate()),
                    new Place(booking.getEntryOrder(), side == null ? null : side.balanceEntry().order()));
        }
        return places;
    }

    /** Enters again only the entries an undone import had replaced, each at its place (replacedBy). */
    @Transactional
    public void enterAgain(Map<String, Place> places) {
        if (!places.isEmpty()) {
            enterDue(places);
        }
    }

    // Without places every due term, else only theirs: the others wait for the take-over of R97 (decision 234)
    private int enterDue(Map<String, Place> places) {
        LocalDate today = LocalDate.now(clock);
        var user = currentUser.get();
        // R35: in stage 1 the app enters no bookings
        if (user.getIstStage() == 1) {
            return 0;
        }
        List<PlannedItem> automatic = itemRepository.findAllOf(user).stream()
                .filter(item -> item.getEntryMode() == EntryMode.AUTO && item.schedule() != null)
                .toList();
        // 27f2: from the month "Gilt ab" of the item on; terms fulfilled by a booking are not entered again
        LocalDate first = automatic.stream().map(item -> item.getValidFrom().atDay(1))
                .min(Comparator.naturalOrder()).orElse(null);
        // Decision 90: not before the day chosen when leaving stage 1
        LocalDate since = user.getAutoEntriesFrom();
        if (first != null && since != null && since.isAfter(first)) {
            first = since;
        }
        if (first == null || first.isAfter(today)) {
            return 0;
        }
        int entered = 0;
        for (Evaluated e : evaluate(first, today).terms()) {
            PlannedItem item = e.item();
            Place place = places.get(key(item.getItemKey(), e.term().date()));
            if (place == null && !places.isEmpty()) {
                continue;
            }
            // A deleted entry is not entered again, also when the purchase makes the term open (decision 132)
            if (e.open() && !e.term().skipped() && item.getEntryMode() == EntryMode.AUTO && !e.term().dueDate().isAfter(today)) {
                Transaction booking = book(item, item.getAmount(), e.term().dueDate());
                booking.markAuto();
                if (booking.getTransferPeer() != null) {
                    booking.getTransferPeer().markAuto();
                }
                if (place != null) {
                    booking.placeAt(place.own());
                    if (booking.getTransferPeer() != null && place.target() != null) {
                        booking.getTransferPeer().placeAt(place.target());
                    }
                }
                link(item.getItemKey(), e.term().date(), booking);
                entered++;
            }
        }
        return entered;
    }

    /**
     * 27f2: the days on which the app would enter an item with these values right away: its terms from validFrom up to
     * today without the done ones, for the hint in the item dialog.
     */
    public static List<LocalDate> pastTerms(RhythmUnit unit, Integer count, LocalDate anchor, YearMonth validFrom,
            boolean workdaysOnly, LocalDate today, LocalDate since, Set<LocalDate> done) {
        if (unit == null || count == null || anchor == null) {
            return List.of();
        }
        LocalDate from = since != null && since.isAfter(validFrom.atDay(1)) ? since : validFrom.atDay(1);
        return new TermSchedule(unit, count, anchor, validFrom, null)
                .termsBetween(from, today).stream()
                .filter(date -> !done.contains(date))
                .map(date -> workdaysOnly ? TermSchedule.nextWorkingDay(date) : date)
                .filter(date -> !date.isAfter(today))
                .toList();
    }

    /**
     * P14: the planned dates of the done terms of the item version: fulfilled, transferred or skipped, also ahead of
     * time.
     */
    @Transactional(readOnly = true)
    public Set<LocalDate> doneTerms(PlannedItem item) {
        if (item.schedule() == null) {
            return Set.of();
        }
        return done(item.getValidFrom().atDay(1)).filter(e -> e.item().getId().equals(item.getId()))
                .map(e -> e.term().date()).collect(java.util.stream.Collectors.toSet());
    }

    /** The planned dates of the done terms from a day on, also ahead of time, per item key. */
    @Transactional(readOnly = true)
    public Map<UUID, Set<LocalDate>> doneTermsFrom(LocalDate from) {
        return done(from).collect(java.util.stream.Collectors.groupingBy(e -> e.item().getItemKey(),
                java.util.stream.Collectors.mapping(e -> e.term().date(), java.util.stream.Collectors.toSet())));
    }

    private java.util.stream.Stream<Evaluated> done(LocalDate from) {
        // A booking up to today fulfils terms at most EARLY_INCOME_DAYS ahead; handled terms may lie further ahead
        LocalDate today = LocalDate.now(clock);
        LocalDate last = java.util.stream.Stream.concat(
                        java.util.stream.Stream.of(today.plusDays(MATCH_WINDOW_DAYS), YearMonth.from(today).atEndOfMonth()),
                        termRepository.findByOwner(currentUser.get()).stream().map(ItemTerm::getTermDate))
                .max(Comparator.naturalOrder()).orElseThrow();
        // Decision 132: money that is transferred but not bought with yet (TRANSFERRED) is done here as well
        return evaluate(from, last).terms().stream()
                .filter(e -> e.status() != Fulfillment.Status.EXPECTED && e.status() != Fulfillment.Status.MISSED);
    }

    /**
     * P7 "Ist bezahlt": books the term with the planned or the given amount and links it; returns the booking's id. R104:
     * without a given date it is booked today when ticked off before its day, else on its day.
     */
    @Transactional
    public long pay(
            long itemId, LocalDate date, BigDecimal amount, LocalDate bookingDate) {
        PlannedItem item = termItem(itemId, date, "date");
        ItemTerm handled = termRepository.findByOwnerAndItemKeyAndTermDate(currentUser.get(), item.getItemKey(), date)
                .orElse(null);
        if (handled != null && !transferMissing(handled)) {
            throw new ConflictException("Dieser Termin ist schon erledigt.");
        }
        if (amount != null && amount.signum() == 0) {
            throw new InvalidFieldException("amount", "Der Betrag darf nicht 0 sein.");
        }
        BigDecimal value = amount == null ? item.getAmount()
                : amount.abs().multiply(BigDecimal.valueOf(item.getAmount().signum())).setScale(2, RoundingMode.HALF_UP);
        LocalDate due = item.dueDate(date);
        LocalDate today = LocalDate.now(clock);
        Transaction booking = book(item, value, bookingDate != null ? bookingDate : today.isBefore(due) ? today : due);
        if (handled != null) {
            handled.link(booking);
        } else {
            link(item.getItemKey(), date, booking);
        }
        return booking.getId();
    }

    /** P7 "Rückgängig": deletes the booking of a paid term (both sides of a transfer) and the link; the term is expected again. */
    @Transactional
    public void unpay(long itemId, LocalDate date) {
        PlannedItem item = termItem(itemId, date, "date");
        ItemTerm row = termRepository.findByOwnerAndItemKeyAndTermDate(currentUser.get(), item.getItemKey(), date)
                .orElseThrow(() -> new NotFoundException("Der Termin ist nicht abgehakt."));
        Transaction booking = row.getTransaction();
        termRepository.delete(row);
        if (booking != null) {
            transactionRepository.deleteWithPeer(booking);
        }
    }

    /** P7 "Diesen Monat fällt es weg". */
    @Transactional
    public void skip(long itemId, LocalDate date) {
        PlannedItem item = termItem(itemId, date, "date");
        ItemTerm row = termRepository.findByOwnerAndItemKeyAndTermDate(currentUser.get(), item.getItemKey(), date)
                .orElseGet(() -> new ItemTerm(currentUser.get(), item.getItemKey(), date));
        if (row.getTransaction() != null) {
            throw new InvalidFieldException("date", "Der Termin ist schon bezahlt.");
        }
        if (runState(item.getItemKey(), date) == SavingsPlan.RunState.DONE) {
            throw new InvalidFieldException("date", "Der Kauf zu diesem Termin ist schon eingetragen.");
        }
        row.skip();
        termRepository.save(row);
    }

    /** Takes back a skip; a deleted automatic entry counts as skipped too and is entered again (P6). */
    @Transactional
    public void unskip(long itemId, LocalDate date) {
        PlannedItem item = termItem(itemId, date, "date");
        termRepository.findByOwnerAndItemKeyAndTermDate(currentUser.get(), item.getItemKey(), date)
                .filter(row -> row.getTransaction() == null)
                .ifPresent(termRepository::delete);
        // F5: a run skipped on the page Sparen is the same skip
        runRepository.find(currentUser.get(), item.getItemKey(), date)
                .filter(run -> run.getState() == SavingsPlan.RunState.SKIPPED)
                .ifPresent(runRepository::delete);
    }

    /** The dates of the terms of an item that are skipped, or whose booking was deleted (P6, P7). */
    @Transactional(readOnly = true)
    public Set<LocalDate> skippedDates(UUID itemKey) {
        return termRepository.findByOwner(currentUser.get()).stream()
                .filter(row -> row.getItemKey().equals(itemKey) && row.getTransaction() == null)
                .map(ItemTerm::getTermDate)
                .collect(java.util.stream.Collectors.toSet());
    }

    private SavingsPlan.RunState runState(UUID itemKey, LocalDate date) {
        return runRepository.find(currentUser.get(), itemKey, date).map(SavingsPlanRun::getState).orElse(null);
    }

    // Decision 132: bought, but the booking of the transfer was deleted; it can be booked again
    private boolean transferMissing(ItemTerm row) {
        return row.getTransaction() == null
                && runState(row.getItemKey(), row.getTermDate()) == SavingsPlan.RunState.DONE;
    }

    /** The ids among the given ones of bookings linked to a term. */
    @Transactional(readOnly = true)
    public Set<Long> linkedIds(Collection<Long> transactionIds) {
        return transactionIds.isEmpty() ? new HashSet<>() : new HashSet<>(termRepository.findLinkedTransactionIds(transactionIds));
    }

    /** R104: a booking by hand of a term, booked before its day; dueDate is the next working day of the term. */
    public record EarlyBooking(Transaction booking, LocalDate dueDate) {
    }

    /**
     * R104: the bookings of terms ticked off before their day, for the import: the line of the bank may come on any day
     * from the booking to the term. Those whose days touch the period from and to.
     */
    @Transactional(readOnly = true)
    public List<EarlyBooking> earlyBookings(LocalDate from, LocalDate to) {
        return termRepository.findBookedBefore(currentUser.get(), from, to).stream()
                .filter(row -> row.getTransaction().getImportBatch() == null)
                .map(row -> new EarlyBooking(row.getTransaction(), TermSchedule.nextWorkingDay(row.getTermDate())))
                .toList();
    }

    /** P5: open terms (not handled) with their planned date from and to inclusive, by due date. */
    @Transactional(readOnly = true)
    public List<TermMatcher.Planned> openBetween(LocalDate from, LocalDate to) {
        Set<String> handled = new HashSet<>();
        termRepository.findBetween(currentUser.get(), from, to)
                .forEach(term -> handled.add(key(term.getItemKey(), term.getTermDate())));
        List<TermMatcher.Planned> open = new ArrayList<>();
        for (PlannedItem item : itemRepository.findAllOf(currentUser.get())) {
            TermSchedule schedule = item.schedule();
            if (schedule == null) {
                continue;
            }
            for (LocalDate date : schedule.termsBetween(from, to)) {
                if (!handled.contains(key(item.getItemKey(), date))) {
                    Fulfillment.Term term = term(item, date, null, false);
                    open.add(new TermMatcher.Planned(item.getId(), item.getItemKey(), date, term.dueDate(),
                            item.getAmount(), item.getName(), term.categoryId(), term.toleranceDays(),
                            term.earlyDays(), null));
                }
            }
        }
        open.sort(Comparator.comparing(TermMatcher.Planned::dueDate).thenComparingLong(TermMatcher.Planned::itemId));
        return open;
    }

    /** A term the import can fulfil: open, or entered automatically (autoEntryId, P6). */
    public record ImportTerm(TermMatcher.Planned planned, Long autoEntryId) {
    }

    /** P6: open terms and terms with an automatic entry, planned date from and to, for the import. */
    @Transactional(readOnly = true)
    public List<ImportTerm> importTerms(LocalDate from, LocalDate to) {
        Map<String, ItemTerm> rows = new HashMap<>();
        termRepository.findBetween(currentUser.get(), from, to)
                .forEach(row -> rows.put(key(row.getItemKey(), row.getTermDate()), row));
        List<ImportTerm> terms = new ArrayList<>();
        for (PlannedItem item : itemRepository.findAllOf(currentUser.get())) {
            TermSchedule schedule = item.schedule();
            if (schedule == null) {
                continue;
            }
            for (LocalDate date : schedule.termsBetween(from, to)) {
                ItemTerm row = rows.get(key(item.getItemKey(), date));
                Long auto = row != null && row.getTransaction() != null && row.getTransaction().isAuto()
                        ? row.getTransaction().getId() : null;
                if (row == null || auto != null) {
                    Fulfillment.Term term = term(item, date, null, false);
                    terms.add(new ImportTerm(new TermMatcher.Planned(item.getId(), item.getItemKey(), date,
                            term.dueDate(), item.getAmount(), item.getName(), term.categoryId(), term.toleranceDays(),
                            term.earlyDays(), item.transferTarget() == null ? null : item.transferTarget().getId()),
                            auto));
                }
            }
        }
        return terms;
    }

    /**
     * Links the booking to the term of the item version on the planned date; an automatic entry of the term is
     * replaced: deleted, and the booking takes its place (P6). 400 on the field when the item is unknown or another
     * user's (R15), the date is no term of it, or the term is handled otherwise. Returns true for a replacement.
     */
    @Transactional
    public boolean link(long itemId, LocalDate date, Transaction transaction, String field) {
        PlannedItem item = termItem(itemId, date, field);
        // Decision E43: a transfer fulfils only the term of a saving item, and only as Sparen
        if (transaction.isTransfer() && (!item.isSaving() || !transaction.isSaving()
                || Boolean.TRUE.equals(transaction.getSavingWithdrawal()))) {
            throw new InvalidFieldException(field, "Eine Umbuchung erfüllt nur den Termin einer Sparrate, als Sparen.");
        }
        ItemTerm row = termRepository.findByOwnerAndItemKeyAndTermDate(currentUser.get(), item.getItemKey(), date)
                .orElse(null);
        if (row == null) {
            link(item.getItemKey(), date, transaction);
            return false;
        }
        Transaction previous = row.getTransaction();
        if (transferMissing(row)) {
            row.link(transaction);
            return false;
        }
        if (previous == null || !previous.isAuto()) {
            throw new InvalidFieldException(field, "Dieser Termin ist schon erledigt.");
        }
        row.link(transaction);
        termRepository.flush();
        takePlace(previous, transaction);
        keepTargetSide(previous, transaction);
        transactionRepository.deleteWithPeer(previous);
        return true;
    }

    // R109: what replaces an entry has its place in the order of entering, each side that of the same account
    private static void takePlace(Transaction previous, Transaction transaction) {
        transaction.takePlaceOf(previous);
        Transaction before = previous.getTransferPeer();
        Transaction side = transaction.getTransferPeer() != null ? transaction.getTransferPeer()
                : transaction.getTransferCounterpart();
        // A counterpart of an earlier import has nothing to do with the entry
        if (before != null && side != null && side.getAccount().getId().equals(before.getAccount().getId())
                && side.getImportBatch() == transaction.getImportBatch()) {
            side.takePlaceOf(before);
        }
    }

    // R69: the bank file brings only its own side, so an imported outflow takes over the target side of the automatic
    // entry with its amount and date; unless the target side came with the same file
    private static void keepTargetSide(Transaction previous, Transaction imported) {
        Transaction targetSide = previous.getTransferPeer();
        if (targetSide == null || imported.getImportBatch() == null || !imported.isTransfer()
                || imported.getAmount().signum() > 0 || imported.getAccount().getId().equals(targetSide.getAccount().getId())
                || (imported.getTransferCounterpart() != null
                        && imported.getTransferCounterpart().getAccount().getId().equals(targetSide.getAccount().getId()))) {
            return;
        }
        previous.setTransferPeer(null);
        targetSide.update(imported.getAmount().negate(), targetSide.getDescription(), imported.getDate(), null,
                targetSide.getAccount(), true);
        targetSide.setTransferPeer(imported);
        imported.setTransferPeer(targetSide);
    }

    /**
     * R111: an imported transfer that fulfils a term of a Sparrate gets its other side on the target account, unless that
     * came with the import or is booked already. The import of the target account finds it as a possible duplicate (R30).
     * R109: a balance contains it if the one of the other account contains the line, so the sum of both stays the same.
     */
    @Transactional
    public void bookTargetSide(PlannedItem item, Transaction imported) {
        if (item.transferTarget() == null || item.transferTarget().getId().equals(imported.getAccount().getId())
                || !imported.isSaving() || imported.getAmount().signum() > 0 || imported.getTransferPeer() != null
                || imported.getTransferCounterpart() != null
                || transactionRepository.existsUnpaired(item.transferTarget(), imported.getAmount().negate(),
                        imported.getDate().minusDays(TRANSFER_DAYS), imported.getDate().plusDays(ImportMatcher.TARGET_SIDE_DAYS))) {
            return;
        }
        Transaction side = transactionRepository.saveInflow(imported, item.transferTarget());
        if (statementRepository.findFirstByAccountOrderByDateDesc(imported.getAccount())
                .filter(newest -> newest.statement().contains(imported.balanceEntry())).isPresent()) {
            side.placeBeforeBalances();
        }
    }

    /** Links without checks, for terms just calculated by the caller. */
    @Transactional
    public void link(UUID itemKey, LocalDate date, Transaction transaction) {
        ItemTerm term = new ItemTerm(currentUser.get(), itemKey, date);
        term.link(transaction);
        // Flushed right away: a term entered by a parallel request fails here, not at commit (DueEntries)
        termRepository.saveAndFlush(term);
    }

    private PlannedItem termItem(long itemId, LocalDate date, String field) {
        PlannedItem item = itemRepository.findByIdAndOwner(itemId, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException(field, "Den Posten gibt es nicht."));
        if (item.schedule() == null || !item.schedule().isTerm(date)) {
            throw new InvalidFieldException(field, "Der Posten hat an diesem Tag keinen Termin.");
        }
        return item;
    }

    // A saving item has no category: its booking is the kind Sparen, a transfer that counts as saving (P1)
    private Transaction book(PlannedItem item, BigDecimal amount, LocalDate date) {
        Transaction booking = new Transaction(
                currentUser.get(), amount, item.getName(), date, item.getCategory(), item.getAccount(), item.isSaving());
        // P1: a saving item is booked as the kind Sparen
        booking.markSaving(item.isSaving());
        Transaction saved = transactionRepository.save(booking);
        // R69: a saving item with a target account is a transfer with both sides, like one of the booking dialog
        if (item.transferTarget() != null) {
            saved.setSavingWithdrawal(false);
            transactionRepository.saveInflow(saved, item.transferTarget());
        }
        return saved;
    }

    static Fulfillment.Term term(PlannedItem item, LocalDate date, Long linked, boolean skipped) {
        return new Fulfillment.Term(item.getId(), item.getItemKey(), date, item.dueDate(date), item.getAmount(), item.getName(),
                item.getCategory() == null ? null : item.getCategory().getId(),
                TermSchedule.toleranceDays(item.getRhythmUnit(), item.getRhythmCount()),
                TermSchedule.earlyDays(item.getRhythmUnit(), item.getRhythmCount(), item.getAmount().signum() > 0),
                linked, skipped);
    }

    private static String key(UUID itemKey, LocalDate date) {
        return itemKey + "|" + date;
    }
}
