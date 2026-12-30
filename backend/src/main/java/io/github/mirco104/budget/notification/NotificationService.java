package io.github.mirco104.budget.notification;

import io.github.mirco104.budget.bankaccount.AccountForecastService;
import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.plan.PlanSuggestionService;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRequest;
import io.github.mirco104.budget.plan.PriceChange;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 27h (decision 65): the notifications of the bell. An
 * account that falls below its lower limit (P12), a price change of a planned item (P13) and an overplanned plan of the
 * current month (P4). The key of a notification names its subject (limit:<account>, price:<item_key>,
 * overplanned); "Erledigt" stores the subject with the value the notification had (month, amount), one row per
 * subject. A changed value brings the notification back.
 */
@Service
public class NotificationService {

    /** The subject keys of an account and of an item; their rows go when the account or the item is deleted. */
    public static final String LIMIT_PREFIX = "limit:";
    public static final String PRICE_PREFIX = "price:";

    /** How far back the price change looks for fulfilled terms. */
    private static final int PRICE_MONTHS = 13;

    private final DismissedNotificationRepository dismissedRepository;
    private final AccountForecastService forecastService;
    private final BankAccountService bankAccountService;
    private final AccountOverviewService accountOverviewService;
    private final TermService termService;
    private final PlanService planService;
    private final TransactionRepository transactionRepository;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final PlanSuggestionService suggestionService;

    public NotificationService(
            DismissedNotificationRepository dismissedRepository, AccountForecastService forecastService,
            BankAccountService bankAccountService,
            AccountOverviewService accountOverviewService, TermService termService, PlanService planService,
            TransactionRepository transactionRepository, CurrentUser currentUser, Clock clock,
            PlanSuggestionService suggestionService) {
        this.suggestionService = suggestionService;
        this.dismissedRepository = dismissedRepository;
        this.forecastService = forecastService;
        this.bankAccountService = bankAccountService;
        this.accountOverviewService = accountOverviewService;
        this.termService = termService;
        this.planService = planService;
        this.transactionRepository = transactionRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    public enum Kind {
        LOWER_LIMIT, PRICE_CHANGE, OVERPLANNED, BALANCE_DUE
    }

    /**
     * One notification; only the fields of its kind are set. LOWER_LIMIT: accountId, accountName, from (the first
     * day below the limit), lowest (the lowest balance then), limit (R103). PRICE_CHANGE: itemId, itemName,
     * oldAmount, newAmount (with sign). OVERPLANNED: month, amount (how much is overplanned). BALANCE_DUE (R36,
     * stage 2): month (the previous one), accountId and accountName of the first everyday account without a balance
     * on its last day.
     */
    public record Notification(
            String key, Kind kind, String month, BigDecimal amount, Long accountId, String accountName,
            LocalDate from, BigDecimal lowest, BigDecimal limit, Long itemId, String itemName,
            BigDecimal oldAmount, BigDecimal newAmount) {
    }

    /** A notification with the value that "Erledigt" stores for its subject. */
    private record Entry(Notification notification, String value) {
    }

    @Transactional(readOnly = true)
    public List<Notification> notifications() {
        Map<String, String> dismissed = dismissedRepository.findByOwner(currentUser.get()).stream()
                .collect(Collectors.toMap(DismissedNotification::getKey, DismissedNotification::getValue));
        return entries().stream()
                .filter(e -> !e.value().equals(dismissed.get(e.notification().key())))
                .map(Entry::notification)
                .toList();
    }

    /** "Erledigt": the notification does not come back while its value stays the same. */
    @Transactional
    public void dismiss(String key) {
        // 27i: "Ausblenden" of a suggestion on Planung
        if (key != null && key.startsWith(PlanSuggestionService.KEY_PREFIX)) {
            suggestionService.hide(key);
            return;
        }
        Entry entry = entries().stream()
                .filter(e -> e.notification().key().equals(key))
                .findFirst()
                .orElseThrow(() -> new InvalidFieldException("key", "Diese Benachrichtigung gibt es nicht."));
        remember(key, entry.value());
    }

    /** Stores the value for the subject, one row per subject. */
    private void remember(String key, String value) {
        dismissedRepository.findByOwnerAndKey(currentUser.get(), key).ifPresentOrElse(
                row -> row.setValue(value),
                () -> dismissedRepository.save(new DismissedNotification(currentUser.get(), key, value)));
    }

    private List<Entry> entries() {
        YearMonth current = YearMonth.now(clock);
        List<Entry> result = new ArrayList<>();
        result.addAll(lowerLimits(current));
        result.addAll(priceChanges(current));
        overplanned(current).ifPresent(result::add);
        balanceDue(current).ifPresent(result::add);
        return result;
    }

    // R36, US43: in stage 2 the bell asks for the balance on the last day of the previous month, but only for an account
    // that started before it and has no balance since (review 23.11.2026)
    private java.util.Optional<Entry> balanceDue(YearMonth current) {
        if (currentUser.get().getIstStage() != 2) {
            return java.util.Optional.empty();
        }
        YearMonth previous = current.minusMonths(1);
        java.time.LocalDate last = previous.atEndOfMonth();
        return bankAccountService.findAllOrdered().stream()
                .filter(account -> !account.isArchived()
                        && account.getRole() == io.github.mirco104.budget.bankaccount.AccountRole.EVERYDAY
                        && accountOverviewService.needsBalance(account, last))
                .findFirst()
                .map(account -> new Entry(new Notification("balance:" + previous, Kind.BALANCE_DUE, previous.toString(),
                        null, account.getId(), account.getName(), null, null, null, null, null, null, null),
                        previous.toString()));
    }

    /** P13 "Übernehmen": the item gets the new amount from the current month on. */
    @Transactional
    public void acceptPriceChange(long itemId, BigDecimal amount) {
        PlannedItem item = planService.findAll().stream()
                .filter(candidate -> candidate.getId() == itemId)
                .findFirst()
                .orElseThrow(() -> new InvalidFieldException("itemId", "Diesen Posten gibt es nicht."));
        PlannedItemRequest old = PlannedItemRequest.of(item, YearMonth.now(clock));
        planService.update(itemId, old.withAmount(amount));
    }

    // R103: the first shortage of an account with an own lower limit; after "Erledigt" it comes back in the next month
    private List<Entry> lowerLimits(YearMonth current) {
        return forecastService.load().accounts().stream()
                .filter(a -> a.shortage() != null && a.account().limit() != null)
                .map(a -> new Entry(new Notification(LIMIT_PREFIX + a.account().getId(), Kind.LOWER_LIMIT,
                        current.toString(), null, a.account().getId(), a.account().getName(), a.shortage().from(),
                        a.shortage().lowest(), a.account().limit().setScale(2, RoundingMode.HALF_UP), null, null, null,
                        null), current.toString()))
                .toList();
    }

    // P13: the last two booked terms of an item valid now have the same amount, other than the item's
    private List<Entry> priceChanges(YearMonth current) {
        List<PlannedItem> valid = planService.findAll().stream()
                .filter(item -> item.getRhythmUnit() != null && PlanCalculator.validIn(item.data(), current))
                .toList();
        if (valid.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<Long>> fulfilledBy = new LinkedHashMap<>();
        termService.terms(current.minusMonths(PRICE_MONTHS).atDay(1), LocalDate.now(clock)).stream()
                .filter(e -> e.transactionId() != null)
                .forEach(e -> fulfilledBy.computeIfAbsent(e.item().getItemKey(), key -> new ArrayList<>())
                        .add(e.transactionId()));
        Map<Long, BigDecimal> amounts = new HashMap<>();
        transactionRepository.findAllById(fulfilledBy.values().stream().flatMap(List::stream).toList())
                .forEach(t -> amounts.put(t.getId(), t.getAmount()));
        List<Entry> result = new ArrayList<>();
        for (PlannedItem item : valid) {
            List<BigDecimal> fulfilled = fulfilledBy.getOrDefault(item.getItemKey(), List.of()).stream()
                    .map(amounts::get)
                    .filter(java.util.Objects::nonNull)
                    .toList();
            BigDecimal newAmount = PriceChange.newAmount(item.getAmount(), fulfilled);
            if (newAmount != null) {
                BigDecimal scaled = newAmount.setScale(2, RoundingMode.HALF_UP);
                result.add(new Entry(new Notification(PRICE_PREFIX + item.getItemKey(), Kind.PRICE_CHANGE, null,
                        null, null, null, null, null, null, item.getId(), item.getName(),
                        item.getAmount().setScale(2, RoundingMode.HALF_UP), scaled), scaled.toPlainString()));
            }
        }
        return result;
    }

    // P4: the plan of the current month gives out more than the planned income
    private java.util.Optional<Entry> overplanned(YearMonth current) {
        BigDecimal unplanned = planService.calculate(current).unplanned();
        if (unplanned == null || unplanned.signum() >= 0) {
            return java.util.Optional.empty();
        }
        BigDecimal amount = unplanned.negate().setScale(2, RoundingMode.HALF_UP);
        return java.util.Optional.of(new Entry(new Notification("overplanned", Kind.OVERPLANNED, current.toString(),
                amount, null, null, null, null, null, null, null, null, null), current + ":" + amount.toPlainString()));
    }
}
