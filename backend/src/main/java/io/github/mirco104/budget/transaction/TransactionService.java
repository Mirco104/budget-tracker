package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.plan.ItemTermRepository;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.category.CategoryService;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

    private final io.github.mirco104.budget.closing.ClosedMonthRepository closingRepository;

    public TransactionService(
            TransactionRepository transactionRepository, CategoryService categoryService,
            BankAccountService bankAccountService, ItemTermRepository termRepository, TermService termService,
            CurrentUser currentUser, io.github.mirco104.budget.plan.PlannedItemRepository itemRepository,
            io.github.mirco104.budget.goal.SavingGoalRepository goalRepository,
            io.github.mirco104.budget.closing.ClosedMonthRepository closingRepository) {
        this.closingRepository = closingRepository;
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
        // P5: an expense that fulfils a term is fix
        Set<Long> fix = termService.fixIds(from, to);
        Map<Long, java.util.UUID> reserves = termService.reserveTerms(from, to);
        return transactions.stream()
                .map(transaction -> TransactionResponse.from(transaction, fix.contains(transaction.getId()),
                        reserves.get(transaction.getId())))
                .toList();
    }

    /** Ticket #238: one booking, e.g. the counterpart of a transfer opened from the dialog; another user's is 404. */
    @Transactional(readOnly = true)
    public TransactionResponse find(long id) {
        Transaction transaction = findTransaction(id);
        LocalDate date = transaction.getDate();
        return TransactionResponse.from(transaction, termService.fixIds(date, date).contains(id),
                termService.reserveTerms(date, date).get(id));
    }

    @Transactional
    public TransactionResponse create(TransactionRequest request) {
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
        // R48: checked before anything is saved; the same account is a transfer from one pot into another
        if (request.targetAccountId() != null && transferOf(request)
                && request.targetAccountId().equals(bankAccountService.findBookable(request.accountId()).getId())
                && java.util.Objects.equals(request.potFrom(), request.potTo())) {
            throw new InvalidFieldException("targetAccountId",
                    "Quell- und Zielkonto müssen verschieden sein, außer du buchst in einen Spartopf oder aus einem.");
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
        payFrom(transaction, request);
        Transaction saved = transactionRepository.save(transaction);
        if (request.targetAccountId() != null) {
            pair(saved, request);
        }
        setPots(saved, request);
        if (request.replaces() != null) {
            // Decision E43: the term of a saving rate goes on the carrying booking of the transfer, the outflow
            Transaction carrier = saved.isTransfer() && saved.getAmount().signum() > 0 && saved.getTransferPeer() != null
                    ? saved.getTransferPeer() : saved;
            termService.link(request.replaces().itemId(), request.replaces().date(), carrier, "replaces");
        }
        return TransactionResponse.from(saved, request.replaces() != null && saved.getAmount().signum() < 0);
    }

    @Transactional
    public TransactionResponse update(long id, TransactionRequest request) {
        Transaction transaction = findTransaction(id);
        checkAmount(request.amount());
        transaction.update(
                request.amount().setScale(2, RoundingMode.HALF_UP),
                request.description().trim(),
                request.date(),
                categoryOf(request),
                bankAccountService.findBookable(request.accountId()),
                transferOf(request));
        payFrom(transaction, request);
        // R53: "Geplante Ausgabe" links a saved expense to the chosen term, in place of the term it fulfilled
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
        // R48 to R50: Sparen, its category and the pots belong to the carrying booking, the outflow of a pair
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
            other.setPots(null, null, null, null);
        }
        setPots(carrier, request);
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
        return TransactionResponse.from(transaction, termService.fixIds(transaction.getDate(), transaction.getDate()).contains(id));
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
        Set<Long> fix = termService.fixIds(from, to);
        return transactions.stream()
                .map(transaction -> TransactionResponse.from(transaction, fix.contains(transaction.getId())))
                .toList();
    }

    /**
     * Deletes the booking. A term it was linked to keeps its row without a booking, so a deleted automatic entry is
     * not entered again (P6, section 19.6).
     */
    @Transactional
    public void delete(long id) {
        Transaction transaction = findTransaction(id);
        // R53: the silent transfer out of a reserve goes with its expense
        List<Transaction> silent = transactionRepository.findByPotSource(transaction);
        silent.forEach(s -> {
            s.setPotSource(null);
            s.setTransferPeer(null);
        });
        transactionRepository.flush();
        transactionRepository.deleteAll(silent);
        termRepository.findByTransaction(transaction).ifPresent(term -> term.link(null));
        // P10 (section 27): deleting the transfer of a month closing opens the month again
        closingRepository.findByTransaction(transaction).forEach(closingRepository::delete);
        if (transaction.getTransferPeer() != null) {
            closingRepository.findByTransaction(transaction.getTransferPeer()).forEach(closingRepository::delete);
        }
        // R52: a deleted rate stays deleted for its month
        transactionRepository.findRatesOf(transaction).forEach(io.github.mirco104.budget.reserve.ReserveRate::clearTransaction);
        if (transaction.getTransferPeer() != null) {
            transactionRepository.findRatesOf(transaction.getTransferPeer())
                    .forEach(io.github.mirco104.budget.reserve.ReserveRate::clearTransaction);
        }
        // Decision E41: a deleted opening of a pot is not booked again
        transactionRepository.findOpeningsOf(transaction).forEach(io.github.mirco104.budget.reserve.PotOpening::clearTransaction);
        if (transaction.getTransferPeer() != null) {
            transactionRepository.findOpeningsOf(transaction.getTransferPeer())
                    .forEach(io.github.mirco104.budget.reserve.PotOpening::clearTransaction);
        }
        unlinkCounterpart(transaction);
        // 27f3: both sides of a transfer pair go together
        Transaction peer = transaction.getTransferPeer();
        if (peer != null) {
            transaction.setTransferPeer(null);
            peer.setTransferPeer(null);
            transactionRepository.flush();
            transactionRepository.delete(peer);
        }
        transactionRepository.delete(transaction);
    }

    // Ticket #238: the pointers between a booking and the counterpart of an import go on both sides
    private void unlinkCounterpart(Transaction transaction) {
        transactionRepository.findByTransferCounterpart(transaction).forEach(t -> t.setTransferCounterpart(null));
        transaction.setTransferCounterpart(null);
        transactionRepository.flush();
    }

    // P8: an expense may be paid from the reserve pot of a rare item or from a saving goal, not from both
    private void payFrom(Transaction transaction, TransactionRequest request) {
        if (request.reserveItemKey() == null && request.savingGoalId() == null) {
            transaction.payFrom(null, null);
            transaction.setNoReserve(Boolean.TRUE.equals(request.noReserve()));
            return;
        }
        transaction.setNoReserve(false);
        if (transaction.isTransfer() || transaction.getAmount().signum() > 0) {
            throw new InvalidFieldException("reserveItemKey", "Nur eine Ausgabe kann aus einer Rücklage bezahlt werden.");
        }
        if (request.reserveItemKey() != null && request.savingGoalId() != null) {
            throw new InvalidFieldException("reserveItemKey", "Bitte nur eine Rücklage oder ein Sparziel wählen.");
        }
        if (request.reserveItemKey() != null) {
            boolean rare = itemRepository.findByItemKeyAndOwner(request.reserveItemKey(), currentUser.get()).stream()
                    .anyMatch(item -> item.getRhythmUnit() == io.github.mirco104.budget.plan.RhythmUnit.MONTH
                            && item.getRhythmCount() > 1 && !item.isSaving());
            if (!rare) {
                throw new InvalidFieldException("reserveItemKey", "Diese Rücklage gibt es nicht.");
            }
        }
        transaction.payFrom(request.reserveItemKey(), request.savingGoalId() == null ? null
                : goalRepository.findByIdAndOwner(request.savingGoalId(), currentUser.get())
                        .orElseThrow(() -> new InvalidFieldException("savingGoalId", "Das Sparziel gibt es nicht.")));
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
        // R48: the same account is a transfer within the app, from one pot into another
        boolean samePots = java.util.Objects.equals(request.potFrom(), request.potTo());
        if (target.getId().equals(saved.getAccount().getId()) && samePots) {
            throw new InvalidFieldException("targetAccountId",
                    "Quell- und Zielkonto müssen verschieden sein, außer du buchst in einen Spartopf oder aus einem.");
        }
        BigDecimal outflow = saved.getAmount().abs().negate();
        saved.update(outflow, saved.getDescription(), saved.getDate(), saved.getCategory(), saved.getAccount(), true);
        Transaction inflow = transactionRepository.save(new Transaction(
                currentUser.get(), outflow.negate(), saved.getDescription(), saved.getDate(), null, target, true));
        saved.setTransferPeer(inflow);
        inflow.setTransferPeer(saved);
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

    /**
     * R48: the pots of a transfer on its carrying booking. A reserve is "R:<item key>" of a rare expense item, a saving
     * goal "G:<id>"; another user's or an unknown pot is 400. Only a transfer has pots, the inflow from outside the app
     * none to take from.
     */
    private void setPots(Transaction carrier, TransactionRequest request) {
        if (request.potFrom() == null && request.potTo() == null) {
            carrier.setPots(null, null, null, null);
            return;
        }
        if (!carrier.isTransfer()) {
            throw new InvalidFieldException("potTo", "Nur eine Umbuchung bucht in einen Spartopf oder aus einem.");
        }
        if (request.potFrom() != null && carrier.getAmount().signum() > 0) {
            throw new InvalidFieldException("potFrom", "Von außerhalb der App kommt kein Geld aus einem Spartopf.");
        }
        java.util.UUID fromKey = reserveKey(request.potFrom(), "potFrom");
        java.util.UUID toKey = reserveKey(request.potTo(), "potTo");
        carrier.setPots(fromKey, goal(request.potFrom(), "potFrom"), toKey, goal(request.potTo(), "potTo"));
    }

    private java.util.UUID reserveKey(String pot, String field) {
        if (pot == null || !pot.startsWith("R:")) {
            return null;
        }
        try {
            java.util.UUID key = java.util.UUID.fromString(pot.substring(2));
            boolean rare = itemRepository.findByItemKeyAndOwner(key, currentUser.get()).stream()
                    .anyMatch(item -> item.getRhythmUnit() == io.github.mirco104.budget.plan.RhythmUnit.MONTH
                            && item.getRhythmCount() > 1 && !item.isSaving());
            if (rare) {
                return key;
            }
        } catch (IllegalArgumentException e) {
            // reported below
        }
        throw new InvalidFieldException(field, "Diese Rücklage gibt es nicht.");
    }

    private io.github.mirco104.budget.goal.SavingGoal goal(String pot, String field) {
        if (pot == null || pot.startsWith("R:")) {
            return null;
        }
        try {
            if (pot.startsWith("G:")) {
                return goalRepository.findByIdAndOwner(Long.parseLong(pot.substring(2)), currentUser.get())
                        .orElseThrow(() -> new InvalidFieldException(field, "Das Sparziel gibt es nicht."));
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new InvalidFieldException(field, "Diesen Spartopf gibt es nicht.");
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
