package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.AccountForecastService;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.plan.ItemTermRepository;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.category.CategoryService;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.pot.PotLedger;
import io.github.mirco104.budget.pot.PotService;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionService {

    private final TransactionRepository transactionRepository;
    private final CategoryService categoryService;
    private final BankAccountService bankAccountService;
    private final ItemTermRepository termRepository;
    private final TermService termService;
    private final io.github.mirco104.budget.plan.PlannedItemRepository itemRepository;
    private final io.github.mirco104.budget.goal.SavingGoalRepository goalRepository;
    private final CurrentUser currentUser;

    private final PotService potService;
    private final AccountForecastService forecastService;
    private final Clock clock;

    public TransactionService(
            TransactionRepository transactionRepository, CategoryService categoryService,
            BankAccountService bankAccountService, ItemTermRepository termRepository, TermService termService,
            CurrentUser currentUser, io.github.mirco104.budget.plan.PlannedItemRepository itemRepository,
            io.github.mirco104.budget.goal.SavingGoalRepository goalRepository,
            PotService potService, AccountForecastService forecastService, Clock clock) {
        this.clock = clock;
        this.potService = potService;
        this.forecastService = forecastService;
        this.itemRepository = itemRepository;
        this.goalRepository = goalRepository;
        this.transactionRepository = transactionRepository;
        this.categoryService = categoryService;
        this.bankAccountService = bankAccountService;
        this.termRepository = termRepository;
        this.termService = termService;
        this.currentUser = currentUser;
    }

    /** The longest period of the list (US26): to must lie before from + 10 years. */
    static final int MAX_PERIOD_YEARS = 10;

    // Bookings with their date in the period, both days included, newest first. Planned items are no bookings (P1).
    /** 27f4: from the first to the last booking, both null without one. */
    public record Range(LocalDate from, LocalDate to) {
    }

    /**
     * 27f4: the whole period of the user's bookings for the quick choice "Gesamt" (US26); at most the last 10 years
     * of it, like every period of the list.
     */
    @Transactional(readOnly = true)
    public Range range() {
        LocalDate first = transactionRepository.findFirstBookingDate(currentUser.get());
        LocalDate last = transactionRepository.findLastBookingDate(currentUser.get());
        if (first == null || last == null) {
            return new Range(null, null);
        }
        LocalDate earliest = last.minusYears(MAX_PERIOD_YEARS).plusDays(1);
        return new Range(first.isBefore(earliest) ? earliest : first, last);
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> findBetween(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new InvalidFieldException("to", "„Bis“ darf nicht vor „Von“ liegen.");
        }
        // Ticket #102: nothing lies before the first booking, so a period like 2000 to today starts there
        LocalDate first = transactionRepository.findFirstBookingDate(currentUser.get());
        if (first == null || first.isAfter(to)) {
            return List.of();
        }
        if (from.isBefore(first)) {
            from = first;
        }
        if (!to.isBefore(from.plusYears(MAX_PERIOD_YEARS))) {
            throw new InvalidFieldException("to", "Der Zeitraum darf höchstens 10 Jahre lang sein.");
        }
        List<Transaction> transactions = transactionRepository
                .findByOwnerAndDateBetweenOrderByDateDescIdDesc(currentUser.get(), from, to);
        return responses(transactions, from, to);
    }

    /** Ticket #238: one booking, e.g. the counterpart of a transfer opened from the dialog; another user's is 404. */
    @Transactional(readOnly = true)
    public TransactionResponse find(long id) {
        return response(findTransaction(id));
    }

    private TransactionResponse response(Transaction transaction) {
        return responses(List.of(transaction), transaction.getDate(), transaction.getDate()).get(0);
    }

    // P5: an expense that fulfils a term is fix; R90, R91: what paid it or what a transfer is for
    private List<TransactionResponse> responses(List<Transaction> transactions, LocalDate from, LocalDate to) {
        if (transactions.isEmpty()) {
            return List.of();
        }
        Set<Long> fix = termService.fixIds(from, to);
        PotLedger ledger = potService.load(to, null);
        return transactions.stream()
                .map(transaction -> TransactionResponse.from(transaction, fix.contains(transaction.getId()), ledger))
                .toList();
    }

    @Transactional
    public TransactionResponse create(TransactionRequest request) {
        return response(save(request));
    }

    /** Saves a new booking like create, without working out what the list shows of it. */
    @Transactional
    Transaction save(TransactionRequest request) {
        checkAmount(request.amount());
        // Decision E43: a transfer fulfils only the term of a saving item, and only as Sparen; checked before saving
        if (request.replaces() != null && transferOf(request)) {
            boolean savingItem = itemRepository.findByIdAndOwner(request.replaces().itemId(), currentUser.get())
                    .map(io.github.mirco104.budget.plan.PlannedItem::isSaving).orElse(false);
            if (!savingItem || !Boolean.TRUE.equals(request.saving()) || Boolean.TRUE.equals(request.withdrawal())) {
                throw new InvalidFieldException("replaces",
                        "Eine Umbuchung erfüllt nur den Termin einer Sparrate, als Sparen.");
            }
        }
        if (request.targetAccountId() != null && transferOf(request)
                && request.targetAccountId().equals(bankAccountService.findBookable(request.accountId()).getId())) {
            throw new InvalidFieldException("targetAccountId", "Quell- und Zielkonto müssen verschieden sein.");
        }
        Transaction transaction = new Transaction(
                currentUser.get(),
                request.amount().setScale(2, RoundingMode.HALF_UP),
                request.description().trim(),
                request.date(),
                categoryOf(request),
                bankAccountService.findBookable(request.accountId()),
                transferOf(request));
        transaction.markSaving(Boolean.TRUE.equals(request.saving()));
        transaction.setSavingWithdrawal(request.withdrawal());
        if (transaction.isTransfer()) {
            transaction.setSavingCategory(savingCategoryOf(request));
        }
        assign(transaction, request);
        Transaction saved = transactionRepository.save(transaction);
        if (request.targetAccountId() != null) {
            pair(saved, request);
        }
        if (request.replaces() != null) {
            // Decision E43: the term of a saving rate goes on the carrying booking of the transfer, the outflow
            Transaction carrier = saved.isTransfer() && saved.getAmount().signum() > 0 && saved.getTransferPeer() != null
                    ? saved.getTransferPeer() : saved;
            termService.link(request.replaces().itemId(), request.replaces().date(), carrier, "replaces");
        }
        transactionRepository.flush();
        capPayment(saved);
        return saved;
    }

    @Transactional
    public TransactionResponse update(long id, TransactionRequest request) {
        return response(change(id, request));
    }

    /** Changes a booking like update, without working out what the list shows of it. */
    @Transactional
    Transaction change(long id, TransactionRequest request) {
        Transaction transaction = findTransaction(id);
        checkAmount(request.amount());
        BigDecimal amountBefore = transaction.getAmount();
        Pots potsBefore = Pots.of(transaction);
        LocalDate dateBefore = transaction.getDate();
        transaction.update(
                request.amount().setScale(2, RoundingMode.HALF_UP),
                request.description().trim(),
                request.date(),
                categoryOf(request),
                bankAccountService.findBookable(request.accountId()),
                transferOf(request));
        if (!transaction.isTransfer()) {
            assign(transaction, request);
        }
        // R90: "Bezahlt aus" links a saved expense to the chosen term, in place of the term it fulfilled
        if (request.replaces() != null && !transaction.isTransfer()) {
            termRepository.findByTransaction(transaction).ifPresent(term -> {
                termRepository.delete(term);
                termRepository.flush();
            });
            termService.link(request.replaces().itemId(), request.replaces().date(), transaction, "replaces");
        }
        // 27f3: amount and description apply to the other side too, with the opposite sign; the date stays per side
        Transaction peer = transaction.getTransferPeer();
        if (peer != null) {
            peer.update(transaction.getAmount().negate(), transaction.getDescription(), peer.getDate(),
                    peer.getCategory(), peer.getAccount(), true);
        }
        // R48 to R50: Sparen, its category and what it is for belong to the carrying booking, the outflow of a pair
        Transaction carrier = peer != null && transaction.getAmount().signum() > 0 ? peer : transaction;
        Transaction other = carrier == transaction ? peer : transaction;
        carrier.markSaving(Boolean.TRUE.equals(request.saving()));
        carrier.setSavingWithdrawal(request.withdrawal());
        if (carrier.isTransfer()) {
            carrier.setSavingCategory(carrier.isSaving() ? savingCategoryOf(request) : null);
        }
        if (other != null) {
            other.markSaving(false);
            other.setSavingCategory(null);
            other.assignTo(null, null);
        }
        if (carrier.isTransfer()) {
            assign(carrier, request);
        }
        // R27: a transfer fulfils no term; decision E43: except the term of a saving item, on its carrying booking
        if (transaction.isTransfer()) {
            boolean sparen = carrier.isSaving() && !Boolean.TRUE.equals(carrier.getSavingWithdrawal());
            if (other != null) {
                termRepository.findByTransaction(other).ifPresent(termRepository::delete);
            }
            if (request.replaces() != null || !sparen || Boolean.TRUE.equals(request.noReserve())) {
                termRepository.findByTransaction(carrier).ifPresent(termRepository::delete);
                termRepository.flush();
            }
            if (request.replaces() != null) {
                termService.link(request.replaces().itemId(), request.replaces().date(), carrier, "replaces");
            }
        } else {
            // Ticket #238: only a transfer shows a counterpart
            unlinkCounterpart(transaction);
        }
        transactionRepository.flush();
        if (!potsBefore.equals(Pots.of(transaction)) || request.replaces() != null
                || !dateBefore.equals(transaction.getDate()) || amountBefore.compareTo(transaction.getAmount()) != 0) {
            transaction.setPotPaid(null);
            capPayment(transaction);
        }
        return transaction;
    }

    /** R102: a saving goal pays at most what it shows, which may be less than its stand. */
    private void capPayment(Transaction expense) {
        // A month that is over does not follow what is there today
        if (expense.isTransfer() || expense.getSavingGoal() == null || expense.getSavingGoal().isArchived()
                || YearMonth.from(expense.getDate()).isBefore(YearMonth.now(clock))) {
            return;
        }
        long goalId = expense.getSavingGoal().getId();
        BigDecimal shown = forecastService.loadWithout(expense).goal(goalId).shown();
        if (shown.compareTo(expense.getAmount().abs()) >= 0) {
            return;
        }
        BigDecimal stand = potService.load(expense.getDate(), expense.getId()).goal(goalId).standAt(expense.getDate());
        if (shown.compareTo(stand) < 0) {
            expense.setPotPaid(shown);
        }
    }

    /** What a booking is paid from or for, to see whether an edit changed it. */
    private record Pots(java.util.UUID reserve, Long goal, boolean noReserve) {

        static Pots of(Transaction t) {
            return new Pots(t.getReserveItemKey(), t.getSavingGoal() == null ? null : t.getSavingGoal().getId(),
                    t.isNoReserve());
        }
    }

    /**
     * Ticket #136: gives several bookings of the user one category, all or none. An unknown or another user's booking
     * and a transfer or Sparen (no category, R27, P1) are 400 on field ids; amount, date, account and the term a
     * booking fulfils stay as they are, like a change of the category in the dialog.
     */
    @Transactional
    public List<TransactionResponse> categorize(List<Long> ids, long categoryId) {
        Category category = categoryService.findBookable(categoryId);
        List<Long> distinct = ids.stream().distinct().toList();
        List<Transaction> transactions = transactionRepository.findByIdInAndOwner(distinct, currentUser.get());
        if (transactions.size() != distinct.size()) {
            throw new InvalidFieldException("ids", "Eine der Buchungen wurde nicht gefunden.");
        }
        if (transactions.stream().anyMatch(Transaction::isTransfer)) {
            throw new InvalidFieldException("ids", "Eine Umbuchung hat keine Kategorie.");
        }
        for (Transaction transaction : transactions) {
            transaction.update(transaction.getAmount(), transaction.getDescription(), transaction.getDate(), category,
                    transaction.getAccount(), false);
        }
        LocalDate from = transactions.stream().map(Transaction::getDate).min(LocalDate::compareTo).orElseThrow();
        LocalDate to = transactions.stream().map(Transaction::getDate).max(LocalDate::compareTo).orElseThrow();
        return responses(transactions, from, to);
    }

    /**
     * Deletes the booking. A term it was linked to keeps its row without a booking, so a deleted automatic entry is
     * not entered again (P6, section 19.6).
     */
    @Transactional
    public void delete(long id) {
        Transaction transaction = findTransaction(id);
        termRepository.findByTransaction(transaction).ifPresent(term -> term.link(null));
        unlinkCounterpart(transaction);
        // 27f3: both sides of a transfer pair go together
        transactionRepository.deleteWithPeer(transaction);
    }

    // Ticket #238: the pointers between a booking and the counterpart of an import go on both sides
    private void unlinkCounterpart(Transaction transaction) {
        transactionRepository.findByTransferCounterpart(transaction).forEach(t -> t.setTransferCounterpart(null));
        transaction.setTransferCounterpart(null);
        transactionRepository.flush();
    }

    /**
     * R90, R91: what an expense is paid from, or on the carrying booking of a transfer what it is for: a saving goal, a
     * reserve or nothing. "Geplante Sparrate" (replaces) takes the goal of the Sparrate. An archived goal only stays.
     */
    private void assign(Transaction transaction, TransactionRequest request) {
        // "Budget des Monats" (noReserve) goes before everything else
        boolean budget = !transaction.isTransfer() && Boolean.TRUE.equals(request.noReserve());
        java.util.UUID key = budget ? null : request.reserveItemKey();
        Long goalId = budget || (request.replaces() != null && transaction.isTransfer()) ? null : request.savingGoalId();
        transaction.setNoReserve(budget);
        if (key == null && goalId == null) {
            transaction.assignTo(null, null);
            return;
        }
        String field = key != null ? "reserveItemKey" : "savingGoalId";
        if (key != null && goalId != null) {
            throw new InvalidFieldException(field, "Bitte nur eine Rücklage oder ein Sparziel wählen.");
        }
        if (transaction.isTransfer() && !Boolean.TRUE.equals(request.saving())) {
            throw new InvalidFieldException(field, "Nur eine Umbuchung, die als Sparen zählt, ist für ein Sparziel oder eine Rücklage.");
        }
        if (!transaction.isTransfer() && transaction.getAmount().signum() > 0) {
            throw new InvalidFieldException(field, "Nur eine Ausgabe kann aus einer Rücklage oder einem Sparziel bezahlt werden.");
        }
        if (key != null && itemRepository.findByItemKeyAndOwner(key, currentUser.get()).stream()
                .noneMatch(PotLedger::hasReserve)) {
            throw new InvalidFieldException(field, "Diese Rücklage gibt es nicht.");
        }
        SavingGoal before = transaction.getSavingGoal();
        transaction.assignTo(key, goalId == null ? null : goalRepository.findByIdAndOwner(goalId, currentUser.get())
                .filter(goal -> !goal.isArchived() || (before != null && before.getId().equals(goalId)))
                .orElseThrow(() -> new InvalidFieldException(field, "Das Sparziel gibt es nicht.")));
    }

    /**
     * 27f3: the other side of a transfer: the amount leaves the account of the booking and arrives on the target
     * account. The booking itself becomes the outflow.
     */
    private void pair(Transaction saved, TransactionRequest request) {
        if (!saved.isTransfer()) {
            throw new InvalidFieldException("targetAccountId", "Nur eine Umbuchung hat ein Zielkonto.");
        }
        io.github.mirco104.budget.bankaccount.BankAccount target = bankAccountService.findBookable(request.targetAccountId());
        if (target.getId().equals(saved.getAccount().getId())) {
            throw new InvalidFieldException("targetAccountId", "Quell- und Zielkonto müssen verschieden sein.");
        }
        BigDecimal outflow = saved.getAmount().abs().negate();
        saved.update(outflow, saved.getDescription(), saved.getDate(), saved.getCategory(), saved.getAccount(), true);
        transactionRepository.saveInflow(saved, target);
    }

    // R27, P1: a transfer and Sparen are transfers (Sparen with its own mark)
    private static boolean transferOf(TransactionRequest request) {
        return Boolean.TRUE.equals(request.transfer()) || Boolean.TRUE.equals(request.saving());
    }

    // R27: a transfer has no category (400 if one is sent), R50: unless it counts as Sparen; R37: every other booking
    // may be without one
    private Category categoryOf(TransactionRequest request) {
        if (Boolean.TRUE.equals(request.transfer()) || Boolean.TRUE.equals(request.saving())) {
            savingCategoryOf(request);
            return null;
        }
        if (request.categoryId() == null) {
            return null;
        }
        return categoryService.findBookable(request.categoryId());
    }

    // R50: the category of a transfer that counts as Sparen; any other transfer has none
    private Category savingCategoryOf(TransactionRequest request) {
        if (request.categoryId() == null) {
            return null;
        }
        if (!Boolean.TRUE.equals(request.saving())) {
            throw new InvalidFieldException("categoryId", "Eine Umbuchung hat keine Kategorie, außer sie zählt als Sparen.");
        }
        return categoryService.findBookable(request.categoryId());
    }

    // R11: the sign decides, so 0 is neither income nor expense
    private static void checkAmount(BigDecimal amount) {
        if (amount.signum() == 0) {
            throw new InvalidFieldException("amount", "Der Betrag darf nicht 0 sein.");
        }
    }

    // Another user's transaction is 404 like an unknown one (R15)
    private Transaction findTransaction(long id) {
        return transactionRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Transaktion " + id + " wurde nicht gefunden."));
    }
}
