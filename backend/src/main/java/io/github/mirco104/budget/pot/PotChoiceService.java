package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.bankaccount.AccountForecastService;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.pot.PotLedger.Pot;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What "Bezahlt aus" and "Für" offer (R90, R91). */
@Service
public class PotChoiceService {

    private final PotService potService;
    private final AccountForecastService forecastService;
    private final TermService termService;
    private final TransactionRepository transactionRepository;
    private final CurrentUser currentUser;

    public PotChoiceService(PotService potService, AccountForecastService forecastService, TermService termService,
            TransactionRepository transactionRepository, CurrentUser currentUser) {
        this.potService = potService;
        this.forecastService = forecastService;
        this.termService = termService;
        this.transactionRepository = transactionRepository;
        this.currentUser = currentUser;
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

    /**
     * R90, R91: the open expense terms of the month of the date and the month before (R53), every reserve and every
     * saving goal with its stand on the day, without the booking to edit, if any, whose own term is offered too.
     * A goal offers at most what it shows (R102).
     */
    @Transactional
    public Choices choices(LocalDate date, Long transactionId) {
        Transaction edited = transactionId == null ? null : transactionRepository
                .findByIdAndOwner(transactionId, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Transaktion " + transactionId + " wurde nicht gefunden."));
        AccountForecastService.State state = edited == null || edited.isTransfer() ? forecastService.load()
                : forecastService.loadWithout(edited);
        YearMonth month = YearMonth.from(date);
        // The ledger of the forecast goes to the end of this month, so for a new booking up to then it is the same
        PotLedger ledger = transactionId == null && !month.isAfter(state.month()) ? state.ledger()
                : potService.load(date, transactionId);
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
                ledger.goals().stream().map(pot -> new GoalChoice(pot.goal().getId(), pot.name(),
                        pot.standAt(date).min(state.goal(pot.goal().getId()).shown()),
                        pot.goal().getAccount() == null ? null : pot.goal().getAccount().getId())).toList());
    }
}
