package io.github.mirco104.budget.goal;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.plan.ItemTerm;
import io.github.mirco104.budget.plan.ItemTermRepository;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saving goals of the signed-in user (concept 3.6, AP 27e). */
@Service
public class SavingGoalService {

    private final SavingGoalRepository goalRepository;
    private final PlannedItemRepository itemRepository;
    private final ItemTermRepository termRepository;
    private final TransactionRepository transactionRepository;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final io.github.mirco104.budget.closing.ClosedMonthRepository closedMonthRepository;
    private final io.github.mirco104.budget.reserve.PotOpeningRepository openingRepository;
    private final BankAccountService bankAccountService;

    public SavingGoalService(
            SavingGoalRepository goalRepository, PlannedItemRepository itemRepository,
            ItemTermRepository termRepository, TransactionRepository transactionRepository, CurrentUser currentUser,
            Clock clock, io.github.mirco104.budget.closing.ClosedMonthRepository closedMonthRepository,
            BankAccountService bankAccountService,
            io.github.mirco104.budget.reserve.PotOpeningRepository openingRepository) {
        this.openingRepository = openingRepository;
        this.bankAccountService = bankAccountService;
        this.closedMonthRepository = closedMonthRepository;
        this.goalRepository = goalRepository;
        this.itemRepository = itemRepository;
        this.termRepository = termRepository;
        this.transactionRepository = transactionRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    public record GoalRequest(
            @NotBlank(message = "Der Name ist Pflicht.")
            @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
            String name,
            @PositiveOrZero(message = "Der Betrag darf nicht negativ sein.")
            @Digits(integer = 10, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal targetAmount,
            LocalDate targetDate,
            Long accountId) {
    }

    /**
     * saved: the ticked-off or entered saving bookings of its items, plus the amounts assigned at a month closing
     * (P10), minus what was paid from it; monthly: the monthly share of its saving items in the current month;
     * accountId and accountName the account it lies on (ticket #145), null without one.
     */
    public record GoalResponse(
            long id, String name, BigDecimal targetAmount, LocalDate targetDate, BigDecimal saved, BigDecimal monthly,
            Long accountId, String accountName) {
    }

    @Transactional(readOnly = true)
    public List<GoalResponse> findAll() {
        List<PlannedItem> items = itemRepository.findAllOf(currentUser.get());
        List<ItemTerm> terms = termRepository.findByOwner(currentUser.get());
        return goalRepository.findByOwnerOrderByNameAsc(currentUser.get()).stream()
                .map(goal -> response(goal, items, terms))
                .toList();
    }

    @Transactional
    public GoalResponse create(GoalRequest request) {
        SavingGoal goal = new SavingGoal(currentUser.get());
        goal.update(request.name().trim(), scale(request.targetAmount()), request.targetDate());
        goal.setAccount(account(request.accountId()));
        return response(goalRepository.save(goal), List.of(), List.of());
    }

    @Transactional
    public GoalResponse update(long id, GoalRequest request) {
        SavingGoal goal = find(id);
        goal.update(request.name().trim(), scale(request.targetAmount()), request.targetDate());
        goal.setAccount(account(request.accountId()));
        return response(goal, itemRepository.findAllOf(currentUser.get()), termRepository.findByOwner(currentUser.get()));
    }

    /** A goal with saving items or bookings cannot be deleted (409). */
    @Transactional
    public void delete(long id) {
        SavingGoal goal = find(id);
        boolean used = itemRepository.findAllOf(currentUser.get()).stream()
                .anyMatch(item -> item.getSavingGoal() != null && item.getSavingGoal().getId().equals(id))
                || transactionRepository.existsBySavingGoalId(id)
                || transactionRepository.existsPotOfGoal(id)
                || closedMonthRepository.existsBySavingGoalId(id);
        if (used) {
            throw new ConflictException(
                    "Das Sparziel hat Sparposten, Buchungen oder Monatsabschlüsse und kann nicht gelöscht werden.");
        }
        // Decision E41: a goal without bookings had an opening of 0 €
        openingRepository.findByOwnerAndPot(currentUser.get(), "G:" + id).ifPresent(openingRepository::delete);
        goalRepository.delete(goal);
    }

    /** The goal for a booking or an item; null without an id, 400 on the field for another user's (R15). */
    @Transactional(readOnly = true)
    public SavingGoal findUsable(Long id, String field) {
        if (id == null) {
            return null;
        }
        return goalRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException(field, "Das Sparziel gibt es nicht."));
    }

    /** P10 (27h): the leftovers of the months closed with a goal, per goal id. */
    protected java.util.Map<Long, BigDecimal> extraSaved() {
        java.util.Map<Long, BigDecimal> result = new java.util.HashMap<>();
        closedMonthRepository.findByOwner(currentUser.get()).stream()
                // Section 27: a newer closing moved the leftover by a transfer, which counts as such (E28)
                .filter(closed -> closed.getSavingGoal() != null && closed.getTransaction() == null)
                .forEach(closed -> result.merge(closed.getSavingGoal().getId(), closed.getAmount(), BigDecimal::add));
        return result;
    }

    /**
     * The stand of a goal by the calculation before section 27: the saving bookings of its items, plus the leftovers
     * of month closings without a transfer, minus what was paid from it. Decision E41 takes it over once as the opening
     * transfer of the pot.
     */
    @Transactional(readOnly = true)
    public BigDecimal legacySaved(SavingGoal goal) {
        return legacySaved(goal, itemRepository.findAllOf(currentUser.get()), termRepository.findByOwner(currentUser.get()));
    }

    private BigDecimal legacySaved(SavingGoal goal, List<PlannedItem> items, List<ItemTerm> terms) {
        if (goal.getId() == null) {
            return BigDecimal.ZERO;
        }
        Set<UUID> keys = itemsOf(goal, items).stream().map(PlannedItem::getItemKey).collect(Collectors.toSet());
        BigDecimal paidIn = terms.stream()
                .filter(term -> keys.contains(term.getItemKey()) && term.getTransaction() != null)
                .map(term -> term.getTransaction().getAmount().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paidOut = transactionRepository.sumPaidFromGoal(goal.getId()).abs();
        BigDecimal extra = extraSaved().getOrDefault(goal.getId(), BigDecimal.ZERO);
        return paidIn.add(extra).subtract(paidOut).setScale(2, RoundingMode.HALF_UP);
    }

    private static List<PlannedItem> itemsOf(SavingGoal goal, List<PlannedItem> items) {
        return items.stream()
                .filter(item -> item.getSavingGoal() != null && item.getSavingGoal().getId().equals(goal.getId()))
                .toList();
    }

    private GoalResponse response(SavingGoal goal, List<PlannedItem> items, List<ItemTerm> terms) {
        List<PlannedItem> ofGoal = itemsOf(goal, items);
        // R51: transfers into and out of the goal; decision E41: once taken over the stand is only these, before the
        // take-over (E28) they add to the calculation before section 27
        BigDecimal moved = goal.getId() == null ? BigDecimal.ZERO
                : transactionRepository.sumIntoGoal(goal.getId()).subtract(transactionRepository.sumOutOfGoal(goal.getId()));
        boolean opened = goal.getId() != null
                && openingRepository.findByOwnerAndPot(currentUser.get(), "G:" + goal.getId()).isPresent();
        BigDecimal legacy = opened ? BigDecimal.ZERO : legacySaved(goal, items, terms);
        YearMonth month = YearMonth.now(clock);
        BigDecimal monthly = ofGoal.stream()
                .filter(item -> PlanCalculator.validIn(item.data(), month))
                .map(item -> PlanCalculator.monthlyShare(item.getAmount(), item.getRhythmUnit(), item.getRhythmCount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BankAccount account = goal.getAccount();
        return new GoalResponse(goal.getId(), goal.getName(), goal.getTargetAmount(), goal.getTargetDate(),
                legacy.add(moved).setScale(2, RoundingMode.HALF_UP),
                monthly.setScale(2, RoundingMode.HALF_UP),
                account == null ? null : account.getId(), account == null ? null : account.getName());
    }

    // Ticket #145: any account of the user (also an archived one, so an old goal can be saved); 400 for another user's
    private BankAccount account(Long accountId) {
        return accountId == null ? null : bankAccountService.findBookable(accountId);
    }

    private SavingGoal find(long id) {
        return goalRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Sparziel " + id + " wurde nicht gefunden."));
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
