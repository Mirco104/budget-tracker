package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountService;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.pot.PotLedger.Pot;
import io.github.mirco104.budget.pot.PotLedger.PotKind;
import io.github.mirco104.budget.pot.PotRefundService.Kind;
import io.github.mirco104.budget.pot.PotRefundService.Refund;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.transaction.TransactionRequest;
import io.github.mirco104.budget.transaction.TransactionService;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What "Bezahlt aus" and "Für" offer (R90, R91), where the money lies (R94) and bringing it back (R95). */
@Service
public class PotOverviewService {

    private final PotService potService;
    private final PotRefundService refundService;
    private final TermService termService;
    private final TransactionService transactionService;
    private final TransactionRepository transactionRepository;
    private final BankAccountService bankAccountService;
    private final AccountOverviewService accountOverviewService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PotOverviewService(PotService potService, PotRefundService refundService, TermService termService,
            TransactionService transactionService, TransactionRepository transactionRepository,
            BankAccountService bankAccountService, AccountOverviewService accountOverviewService,
            CurrentUser currentUser, Clock clock) {
        this.potService = potService;
        this.refundService = refundService;
        this.termService = termService;
        this.transactionService = transactionService;
        this.transactionRepository = transactionRepository;
        this.bankAccountService = bankAccountService;
        this.accountOverviewService = accountOverviewService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** An open term with the planned amount, without sign; reserve is the stand of its reserve, null without one. */
    public record TermChoice(long itemId, UUID itemKey, LocalDate date, String name, BigDecimal amount,
            BigDecimal reserve) {
    }

    public record ReserveChoice(UUID itemKey, String name, BigDecimal available, BigDecimal monthly, Long accountId) {
    }

    public record GoalChoice(long id, String name, BigDecimal available, Long accountId) {
    }

    public record Choices(List<TermChoice> terms, List<ReserveChoice> reserves, List<GoalChoice> goals) {
    }

    /** kind GOAL with the id of the saving goal, or RESERVES (all of the account together) without one. */
    public record Part(PartKind kind, Long id, String name, BigDecimal amount) {
    }

    public enum PartKind {
        GOAL, RESERVES
    }

    public record RefundHint(long toAccountId, String toName, BigDecimal amount) {
    }

    /** R95: assigned leftovers that still lie on the everyday account. */
    public record MoveHint(long fromAccountId, String fromAccountName, BigDecimal amount) {
    }

    public record AccountParts(long accountId, String name, BigDecimal balance, List<Part> parts, BigDecimal setAside,
            BigDecimal free, BigDecimal missing, RefundHint refund, MoveHint toMove) {
    }

    public enum MoveAction {
        TRANSFER, KEEP
    }

    /**
     * kind REFUND (also when it is missing) names both accounts, book enters the transfer. LEFTOVER names the account of
     * the goals and the action.
     */
    public record RefundRequest(Kind kind, Long fromAccountId, Long toAccountId, Boolean book, Long accountId,
            MoveAction action) {
    }

    /**
     * R90, R91: the open expense terms of the month of the date and the month before (R53), every reserve and every
     * saving goal with its stand on the day, without the booking to edit, if any, whose own term is offered too.
     */
    @Transactional(readOnly = true)
    public Choices choices(LocalDate date, Long transactionId) {
        if (transactionId != null && transactionRepository.findByIdAndOwner(transactionId, currentUser.get()).isEmpty()) {
            throw new NotFoundException("Transaktion " + transactionId + " wurde nicht gefunden.");
        }
        PotLedger ledger = potService.load(date, transactionId);
        YearMonth month = YearMonth.from(date);
        List<TermChoice> terms = termService.terms(month.minusMonths(1).atDay(1), month.atEndOfMonth()).stream()
                .filter(e -> !e.item().isSaving() && e.item().getAmount().signum() < 0)
                .filter(e -> e.open() || (transactionId != null && transactionId.equals(e.transactionId())))
                .map(e -> {
                    PlannedItem item = e.item();
                    Pot reserve = PotLedger.hasReserve(item) ? ledger.reserve(item.getItemKey()) : null;
                    return new TermChoice(item.getId(), item.getItemKey(), e.term().date(), item.getName(),
                            item.getAmount().abs(), reserve == null ? null : reserve.standAt(date));
                }).toList();
        return new Choices(terms,
                ledger.reservesIn(month).stream().map(pot -> {
                    PlannedItem item = pot.reserve().at(month);
                    return new ReserveChoice(item.getItemKey(), item.getName(), pot.standAt(date),
                            PlanCalculator.monthlyShare(item.getAmount(), item.getRhythmUnit(), item.getRhythmCount()),
                            item.reserveLocation().getId());
                }).toList(),
                ledger.goals().stream().map(pot -> new GoalChoice(pot.goal().getId(), pot.name(), pot.standAt(date),
                        pot.goal().getAccount() == null ? null : pot.goal().getAccount().getId())).toList());
    }

    /** R94: every account money is set aside on, or that owes another one (R95). */
    @Transactional(readOnly = true)
    public List<AccountParts> accounts() {
        LocalDate today = LocalDate.now(clock);
        PotLedger ledger = potService.load();
        List<Refund> refunds = refundService.open(ledger);
        Map<Long, BigDecimal> balances = new HashMap<>();
        accountOverviewService.groups().stream().flatMap(g -> g.accounts().stream())
                .forEach(line -> balances.put(line.id(), line.balance()));
        List<AccountParts> result = new ArrayList<>();
        for (BankAccount account : bankAccountService.findAllOrdered()) {
            Map<Boolean, List<Pot>> pots = ledger.onAccount(account.getId(), today)
                    .filter(pot -> pot.standAt(today).signum() > 0)
                    .collect(Collectors.partitioningBy(pot -> pot.kind() == PotKind.GOAL));
            Refund refund = refunds.stream()
                    .filter(r -> r.kind() == Kind.REFUND && r.from().getId().equals(account.getId())).findFirst().orElse(null);
            Refund toMove = refunds.stream()
                    .filter(r -> r.kind() == Kind.LEFTOVER && r.to().getId().equals(account.getId())).findFirst().orElse(null);
            List<Part> parts = new ArrayList<>(pots.get(true).stream()
                    .sorted(Comparator.comparing((Pot pot) -> pot.standAt(today)).reversed().thenComparing(Pot::name))
                    .map(pot -> new Part(PartKind.GOAL, pot.goal().getId(), pot.name(), pot.standAt(today))).toList());
            if (!pots.get(false).isEmpty()) {
                parts.add(new Part(PartKind.RESERVES, null, "Rücklagen",
                        PotLedger.sum(pots.get(false).stream().map(pot -> pot.standAt(today)))));
            }
            if (parts.isEmpty() && refund == null && toMove == null) {
                continue;
            }
            BigDecimal balance = Objects.requireNonNullElseGet(balances.get(account.getId()),
                    () -> accountOverviewService.balance(account, today));
            BigDecimal setAside = PotLedger.sum(parts.stream().map(Part::amount));
            BigDecimal free = balance.subtract(setAside);
            BigDecimal zero = BigDecimal.ZERO.setScale(2);
            result.add(new AccountParts(account.getId(), account.getName(), balance, parts, setAside, free.max(zero),
                    free.negate().max(zero), refund == null ? null
                            : new RefundHint(refund.to().getId(), refund.to().getName(), refund.amount()),
                    toMove == null ? null : new MoveHint(toMove.from().getId(), toMove.from().getName(), toMove.amount())));
        }
        return result;
    }

    /** R95: "Umbuchung eintragen" books the transfer of today over the open sum, "Nicht nötig" only settles it. */
    @Transactional
    public List<AccountParts> refund(RefundRequest request) {
        boolean leftover = request.kind() == Kind.LEFTOVER;
        if (leftover ? request.accountId() == null : request.fromAccountId() == null || request.toAccountId() == null) {
            throw new InvalidFieldException(leftover ? "accountId" : request.fromAccountId() == null ? "fromAccountId"
                    : "toAccountId", "Das Konto fehlt.");
        }
        if (leftover && request.action() == null) {
            throw new InvalidFieldException("action", "Bitte „Umbuchung eintragen“ oder „Nicht nötig“ wählen.");
        }
        Refund refund = refundService.open().stream()
                .filter(r -> leftover ? r.kind() == Kind.LEFTOVER && r.to().getId().equals(request.accountId())
                        : r.kind() == Kind.REFUND && r.between(request.fromAccountId(), request.toAccountId()))
                .findFirst()
                .orElseThrow(() -> leftover
                        ? new InvalidFieldException("accountId", "Für dieses Konto ist nichts offen.")
                        : new InvalidFieldException("fromAccountId", "Zwischen diesen Konten ist nichts offen."));
        if (leftover ? request.action() == MoveAction.TRANSFER : Boolean.TRUE.equals(request.book())) {
            // The transfer settles what is behind it itself (PotRefundService.settle)
            String names = (leftover ? refund.leftovers().stream().map(c -> c.getSavingGoal().getName())
                    : refund.payments().stream().map(p -> p.pot().name())).distinct().collect(Collectors.joining(", "));
            String text = (leftover ? "Rest für " : "Zurück für ") + names;
            transactionService.create(new TransactionRequest(refund.amount().negate(),
                    text.length() > 100 ? text.substring(0, 99) + "…" : text, LocalDate.now(clock), null,
                    refund.from().getId(), true, null, null, null, false, refund.to().getId(), null, null));
        } else {
            refund.settle();
            transactionRepository.flush();
        }
        return accounts();
    }
}
