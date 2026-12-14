package io.github.mirco104.budget.reserve;

import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.plan.ReserveMode;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.transaction.TransactionRequest;
import io.github.mirco104.budget.transaction.TransactionService;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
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

/**
 * R52, R53: books the automatic rates into the reserves of the items with "Ja, das Geld bleibt auf dem Konto" (IN_APP)
 * and the silent transfers out of them for the payments of the items, as ReserveRates plans them. A reserve on a savings
 * account (ACCOUNT, decision E41) gets no rates, only the silent transfers on its account once it is taken over. Runs before a page
 * reads bookings, like the automatic entries (P6); the first run replays every month from "Gilt ab" on (decision
 * E33), so the reserves of older data become bookings without a migration.
 */
@Service
public class ReserveSync {

    private final PlannedItemRepository itemRepository;
    private final ReserveRateRepository rateRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionService transactionService;
    private final TermService termService;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final PotOpeningRepository openingRepository;

    public ReserveSync(PlannedItemRepository itemRepository, ReserveRateRepository rateRepository,
            TransactionRepository transactionRepository, TransactionService transactionService,
            TermService termService, CurrentUser currentUser, Clock clock, PotOpeningRepository openingRepository) {
        this.openingRepository = openingRepository;
        this.itemRepository = itemRepository;
        this.rateRepository = rateRepository;
        this.transactionRepository = transactionRepository;
        this.transactionService = transactionService;
        this.termService = termService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional
    public void sync() {
        User user = currentUser.get();
        // R35: in stage 1 the app enters no bookings
        if (user.getIstStage() == 1) {
            return;
        }
        Map<UUID, List<PlannedItem>> byKey = itemRepository.findAllOf(user).stream()
                .collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()));
        Map<String, PotOpening> openings = openingRepository.findByOwner(user).stream()
                .collect(Collectors.toMap(PotOpening::getPot, o -> o));
        // Decision E41: a reserve on a savings account has no rates, but its payments use it up silently as well
        List<List<PlannedItem>> reserves = byKey.values().stream()
                .filter(versions -> {
                    PlannedItem item = latest(versions);
                    return item.getReserveMode() == ReserveMode.IN_APP
                            || item.getReserveMode() == ReserveMode.ACCOUNT && item.getReserveAccount() != null
                                    && openings.containsKey("R:" + item.getItemKey());
                })
                .toList();
        if (reserves.isEmpty()) {
            return;
        }
        LocalDate today = LocalDate.now(clock);
        YearMonth current = YearMonth.from(today);
        LocalDate first = reserves.stream().flatMap(List::stream).map(item -> item.getValidFrom().atDay(1))
                .min(Comparator.naturalOrder()).orElse(today);
        // The payments: a booking that fulfils a term of the item or was paid from its reserve, unless taken out
        Map<Long, UUID> termOf = first.isAfter(today) ? Map.of() : termService.reserveTerms(first, today);
        Map<Long, Transaction> termBookings = new HashMap<>();
        transactionRepository.findByIdInAndOwner(termOf.keySet(), user).forEach(t -> termBookings.put(t.getId(), t));

        for (List<PlannedItem> versions : reserves) {
            PotOpening opening = openings.get("R:" + latest(versions).getItemKey());
            if (opening != null && opening.getTransaction() == null) {
                opening = null;
            }
            sync(user, versions, current, today, termOf, termBookings,
                    opening == null ? null : YearMonth.from(opening.getOpenedOn()));
        }
    }

    private void sync(User user, List<PlannedItem> versions, YearMonth current, LocalDate today,
            Map<Long, UUID> termOf, Map<Long, Transaction> termBookings, YearMonth openedIn) {
        PlannedItem item = latest(versions);
        UUID key = item.getItemKey();
        boolean onAccount = item.getReserveMode() == ReserveMode.ACCOUNT;
        List<ReserveRates.Month> months = new ArrayList<>();
        for (PlannedItem version : versions) {
            if (!version.isRareExpense() || onAccount) {
                continue;
            }
            YearMonth end = version.getValidTo() == null || version.getValidTo().isAfter(current) ? current
                    : version.getValidTo();
            BigDecimal monthly = PlanCalculator.monthlyShare(version.getAmount(), version.getRhythmUnit(),
                    version.getRhythmCount()).abs();
            // Decision E41: a reserve that was on a savings account before has its stand up to then in its opening
            YearMonth from = openedIn != null && !openedIn.isBefore(version.getValidFrom()) ? openedIn.plusMonths(1)
                    : version.getValidFrom();
            for (YearMonth m = from; !m.isAfter(end); m = m.plusMonths(1)) {
                months.add(new ReserveRates.Month(m, monthly, version.getAmount().abs()));
            }
        }
        Map<YearMonth, BigDecimal> booked = new HashMap<>();
        Set<Long> rateIds = new HashSet<>();
        for (ReserveRate rate : rateRepository.findByOwnerAndItemKey(user, key)) {
            Transaction t = rate.getTransaction();
            booked.put(YearMonth.from(rate.getRateMonth()), t == null ? BigDecimal.ZERO : t.getAmount().abs());
            if (t != null) {
                rateIds.add(t.getId());
            }
        }
        List<ReserveRates.Flow> flows = new ArrayList<>();
        Map<Long, Transaction> silentBySource = new HashMap<>();
        for (Transaction t : transactionRepository.findPotFlows(user, key)) {
            if (t.getPotSource() != null) {
                silentBySource.put(t.getPotSource().getId(), t);
            } else if (!rateIds.contains(t.getId()) && !t.getDate().isAfter(today)) {
                boolean into = key.equals(t.getPotToItemKey());
                flows.add(new ReserveRates.Flow(t.getDate(), into ? t.getAmount().abs() : t.getAmount().abs().negate()));
            }
        }
        Map<Long, Transaction> paying = new LinkedHashMap<>();
        termBookings.values().stream()
                .filter(t -> key.equals(t.reserveOf(termOf.get(t.getId()))))
                .forEach(t -> paying.put(t.getId(), t));
        transactionRepository.findByOwnerAndReserveItemKey(user, key).stream()
                .filter(t -> t.getAmount().signum() < 0)
                .forEach(t -> paying.put(t.getId(), t));
        List<ReserveRates.Payment> payments = paying.values().stream()
                .filter(t -> !t.getDate().isAfter(today))
                .map(t -> new ReserveRates.Payment(t.getId(), t.getDate(), t.getAmount().abs()))
                .toList();

        ReserveRates.Result result = ReserveRates.plan(months, booked, flows, payments);
        BankAccount account = onAccount ? item.getReserveAccount() : item.getAccount();
        boolean everyday = account.getRole() == null || account.getRole() == AccountRole.EVERYDAY;
        result.rates().forEach((month, amount) -> {
            Transaction rate = amount.signum() > 0
                    ? book(amount.negate(), "Rücklage " + item.getName(), month.atDay(1), item, account, everyday, false,
                            key)
                    : null;
            rateRepository.save(new ReserveRate(user, key, month.atDay(1), rate));
        });
        // R53: the silent transfer of each payment follows what the reserve pays of it
        for (ReserveRates.Payment payment : payments) {
            BigDecimal amount = result.silent().getOrDefault(payment.id(), BigDecimal.ZERO);
            Transaction existing = silentBySource.remove(payment.id());
            if (existing != null && existing.getAmount().abs().compareTo(amount) == 0) {
                continue;
            }
            if (existing != null) {
                transactionService.delete(existing.getId());
            }
            if (amount.signum() > 0) {
                Transaction silent = book(amount.negate(), "Aus Rücklage " + item.getName(), payment.date(), item,
                        account, everyday, true, key);
                Transaction source = paying.get(payment.id());
                silent.setPotSource(source);
                if (silent.getTransferPeer() != null) {
                    silent.getTransferPeer().setPotSource(source);
                }
            }
        }
        // A silent transfer whose expense no longer pays from the reserve goes
        for (Transaction orphan : silentBySource.values()) {
            if (transactionRepository.existsById(orphan.getId())) {
                transactionService.delete(orphan.getId());
            }
        }
    }

    /**
     * A transfer without account movement on the item's account into (rate) or out of (silent) the reserve, marked
     * automatic. On an everyday account it counts as Sparen or Entsparen (R49), with the item's category (R50).
     */
    private Transaction book(BigDecimal amount, String description, LocalDate date, PlannedItem item,
            BankAccount account, boolean saving, boolean out, UUID key) {
        Long accountId = account.getId();
        Long categoryId = saving && item.getCategory() != null ? item.getCategory().getId() : null;
        String pot = "R:" + key;
        long id = transactionService.create(new TransactionRequest(amount, description, date, categoryId, accountId,
                true, null, null, null, saving, accountId, null, out ? pot : null, out ? null : pot,
                saving ? out : null)).id();
        Transaction carrier = transactionRepository.findById(id).orElseThrow();
        carrier.markAuto();
        if (carrier.getTransferPeer() != null) {
            carrier.getTransferPeer().markAuto();
        }
        return carrier;
    }

    private static PlannedItem latest(List<PlannedItem> versions) {
        return versions.stream().max(Comparator.comparing(PlannedItem::getValidFrom)).orElseThrow();
    }
}
