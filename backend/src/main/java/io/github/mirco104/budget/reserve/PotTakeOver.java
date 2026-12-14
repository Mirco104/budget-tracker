package io.github.mirco104.budget.reserve;

import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.goal.SavingGoalRepository;
import io.github.mirco104.budget.goal.SavingGoalService;
import io.github.mirco104.budget.plan.ItemTerm;
import io.github.mirco104.budget.plan.ItemTermRepository;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.plan.ReserveMode;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.transaction.TransactionRequest;
import io.github.mirco104.budget.transaction.TransactionService;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decision E41: takes the saving goals and the reserves on a savings account (ACCOUNT) over into pots, once each. The
 * stand of the old calculation becomes an opening transfer without account movement (a goal's on the day of the
 * take-over, a reserve's on the 1st of the month); from then on the stand comes only from transfers. A goal's stand is today's; a reserve's the stand of the old calculation
 * (P8) in the current month before its payments, which the silent transfers then take out (ReserveSync). A reserve that
 * comes to a savings account after the first take-over starts at 0 €. The saving bookings of a goal's items after the
 * take-over go into its pot. Runs before a page reads bookings, after the reserve rates.
 */
@Service
public class PotTakeOver {

    private final PotOpeningRepository openingRepository;
    private final SavingGoalRepository goalRepository;
    private final SavingGoalService goalService;
    private final PlannedItemRepository itemRepository;
    private final ItemTermRepository termRepository;
    private final ReserveRateRepository rateRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionService transactionService;
    private final BankAccountService bankAccountService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PotTakeOver(PotOpeningRepository openingRepository, SavingGoalRepository goalRepository,
            SavingGoalService goalService, PlannedItemRepository itemRepository, ItemTermRepository termRepository,
            ReserveRateRepository rateRepository, TransactionRepository transactionRepository,
            TransactionService transactionService, BankAccountService bankAccountService,
            CurrentUser currentUser, Clock clock) {
        this.openingRepository = openingRepository;
        this.goalRepository = goalRepository;
        this.goalService = goalService;
        this.itemRepository = itemRepository;
        this.termRepository = termRepository;
        this.rateRepository = rateRepository;
        this.transactionRepository = transactionRepository;
        this.transactionService = transactionService;
        this.bankAccountService = bankAccountService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional
    public void run() {
        User user = currentUser.get();
        // R35: in stage 1 the app enters no bookings
        if (user.getIstStage() == 1) {
            return;
        }
        LocalDate today = LocalDate.now(clock);
        Map<String, PotOpening> opened = openingRepository.findByOwner(user).stream()
                .collect(Collectors.toMap(PotOpening::getPot, o -> o));
        // The first run takes the data of before section 27 over; the marker tells later runs
        boolean first = !opened.containsKey(FIRST_RUN);
        if (first) {
            opened.put(FIRST_RUN, openingRepository.save(
                    new PotOpening(user, FIRST_RUN, today, transactionRepository.maxId(user), null)));
        }
        List<PlannedItem> items = itemRepository.findAllOf(user);
        for (SavingGoal goal : goalRepository.findByOwnerOrderByNameAsc(user)) {
            String pot = "G:" + goal.getId();
            if (!opened.containsKey(pot)) {
                long last = transactionRepository.maxId(user);
                BigDecimal amount = goalService.legacySaved(goal);
                long account = goal.getAccount() != null ? goal.getAccount().getId()
                        : bankAccountService.findBookable(null).getId();
                Transaction opening = amount.signum() == 0 ? null
                        : book(amount, "Anfangsstand " + goal.getName(), today, account, pot);
                opened.put(pot, openingRepository.save(new PotOpening(user, pot, today, last, opening)));
            }
        }
        intoGoals(user, items, opened);

        Map<UUID, List<PlannedItem>> byKey = items.stream()
                .collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()));
        for (List<PlannedItem> versions : byKey.values()) {
            PlannedItem item = versions.stream().max(Comparator.comparing(PlannedItem::getValidFrom)).orElseThrow();
            String pot = "R:" + item.getItemKey();
            if (item.getReserveMode() != ReserveMode.ACCOUNT || item.getReserveAccount() == null
                    || opened.containsKey(pot)) {
                continue;
            }
            long last = transactionRepository.maxId(user);
            // An item that had automatic rates (IN_APP before) has its stand in bookings already
            boolean hadRates = rateRepository.findByOwnerAndItemKey(user, item.getItemKey()).stream()
                    .anyMatch(rate -> rate.getTransaction() != null);
            BigDecimal amount = hadRates || !first ? BigDecimal.ZERO : legacyReserve(user, item, versions, today);
            Transaction opening = amount.signum() == 0 ? null
                    // On the 1st: it is the stand before the payments of the month, which use it up
                    : book(amount, "Anfangsstand Rücklage " + item.getName(), today.withDayOfMonth(1),
                            item.getReserveAccount().getId(), pot);
            opened.put(pot, openingRepository.save(new PotOpening(user, pot, today, last, opening)));
        }
    }

    // The saving bookings of a goal's items after its take-over go into its pot, on the carrier of the pair (R48)
    private void intoGoals(User user, List<PlannedItem> items, Map<String, PotOpening> opened) {
        Map<UUID, SavingGoal> goalOf = new HashMap<>();
        items.stream().filter(item -> item.getSavingGoal() != null)
                .forEach(item -> goalOf.put(item.getItemKey(), item.getSavingGoal()));
        if (goalOf.isEmpty()) {
            return;
        }
        for (ItemTerm term : termRepository.findByOwner(user)) {
            SavingGoal goal = goalOf.get(term.getItemKey());
            Transaction booking = term.getTransaction();
            PotOpening opening = goal == null ? null : opened.get("G:" + goal.getId());
            if (booking == null || opening == null || opening.getLastTransactionId() == null
                    || booking.getId() <= opening.getLastTransactionId()) {
                continue;
            }
            Transaction carrier = booking.getAmount().signum() < 0 || booking.getTransferPeer() == null ? booking
                    : booking.getTransferPeer();
            if (!carrier.hasPotFrom() && !carrier.hasPotTo()) {
                carrier.setPots(null, null, null, goal);
            }
        }
    }

    /** P8 before section 27: what the reserve holds in the current month before its payments (old calculation). */
    private BigDecimal legacyReserve(User user, PlannedItem item, List<PlannedItem> versions, LocalDate today) {
        YearMonth current = YearMonth.from(today);
        YearMonth first = versions.stream().map(PlannedItem::getValidFrom).min(Comparator.naturalOrder()).orElseThrow();
        if (current.isBefore(first) || !item.isRareExpense()) {
            return BigDecimal.ZERO;
        }
        ReserveCalculator.PotItem potItem = new ReserveCalculator.PotItem(item.getId(), item.getName(),
                item.getCategory().getCalculationCategory().getId(), item.getAmount().abs(), item.getRhythmCount(),
                item.schedule(), first);
        ReserveCalculator.Pot pot = ReserveCalculator.pot(potItem, current, BigDecimal.ZERO, null, BigDecimal.ZERO);
        return pot.balance().setScale(2, RoundingMode.HALF_UP);
    }

    // The marker of the first take-over of a user
    private static final String FIRST_RUN = "*";

    // The opening: a transfer without account movement into the pot (out of it when the stand is negative); no Sparen
    private Transaction book(BigDecimal amount, String description, LocalDate date, long accountId, String pot) {
        boolean out = amount.signum() < 0;
        long id = transactionService.create(new TransactionRequest(amount.abs().negate(), description, date, null,
                accountId, true, null, null, null, false, accountId, null, out ? pot : null, out ? null : pot, null))
                .id();
        Transaction carrier = transactionRepository.findById(id).orElseThrow();
        carrier.markAuto();
        if (carrier.getTransferPeer() != null) {
            carrier.getTransferPeer().markAuto();
        }
        return carrier;
    }
}
