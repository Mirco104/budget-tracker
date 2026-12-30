package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountRepository;
import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.transaction.SavingFlow;
import io.github.mirco104.budget.transaction.SavingFlow.Side;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Buys and sales of an asset with their money side (R57, R58), the suggestion of saved bookings (R70) and income that
 * belongs to an asset (R59).
 */
@Service
public class TradeService {

    /** Digits of the amount of a booking, with 2 decimals. */
    private static final int BOOKING_DIGITS = 12;

    private final AssetRepository assetRepository;
    private final SecurityTradeRepository tradeRepository;
    private final TransactionRepository transactionRepository;
    private final BankAccountRepository accountRepository;
    private final CurrentUser currentUser;
    private final SavingsPlanRunRepository runRepository;
    private final Clock clock;

    public TradeService(AssetRepository assetRepository, SecurityTradeRepository tradeRepository,
            TransactionRepository transactionRepository, BankAccountRepository accountRepository,
            CurrentUser currentUser, SavingsPlanRunRepository runRepository, Clock clock) {
        this.runRepository = runRepository;
        this.assetRepository = assetRepository;
        this.tradeRepository = tradeRepository;
        this.transactionRepository = transactionRepository;
        this.accountRepository = accountRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * R57: a buy or sale in a depot (decision 127). The money side is a saved booking (transactionId, R70), a new
     * booking on accountId, or none ("nicht in der App") without both. A holding (HOLDING, R72) has no
     * money side; only it may have 0 units ("no longer in the depot"), then also without a price.
     */
    public record TradeRequest(
            @NotNull(message = "Bitte eine Anlage wählen.")
            Long assetId,
            @NotNull(message = "Bitte Kauf oder Verkauf wählen.")
            TradeKind kind,
            @NotNull(message = "Bitte ein Datum wählen.")
            LocalDate date,
            @NotNull(message = "Bitte die Stück eintragen.")
            @PositiveOrZero(message = "Die Stückzahl darf nicht negativ sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal units,
            @NotNull(message = "Bitte den Kurs eintragen.")
            @PositiveOrZero(message = "Der Kurs darf nicht negativ sein.")
            @Digits(integer = 13, fraction = SecurityTrade.PRICE_SCALE, message = "Der Kurs hat höchstens 12 Nachkommastellen.")
            BigDecimal price,
            @PositiveOrZero(message = "Die Gebühr darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Die Gebühr hat höchstens 2 Nachkommastellen.")
            BigDecimal fee,
            @NotNull(message = "Bitte ein Depot wählen.")
            Long depotAccountId,
            Long accountId,
            Long transactionId) {
    }

    public enum Effect {
        SAVING, NEUTRAL, WITHDRAWAL
    }

    public record Match(long id, LocalDate date, BigDecimal amount, String description, long accountId,
            String accountName) {
    }

    /**
     * The money side of a planned trade: cash (signed, − for a buy), its effect on Sparen (R58) and the saved bookings
     * that may be it (R70), the best first.
     */
    public record Preview(BigDecimal cash, Effect effect, BigDecimal saving, List<Match> matches) {
    }

    /** amountMismatch: a saved booking taken as the money side differs by more than 1,00 € (decision 127). */
    public record TradeResponse(long id, long assetId, long depotAccountId, LocalDate date, TradeKind kind,
            BigDecimal units, BigDecimal price, BigDecimal amount, BigDecimal fee, Long transactionId, Effect effect,
            boolean amountMismatch) {
    }

    @Transactional(readOnly = true)
    public Preview preview(long assetId, TradeKind kind, LocalDate date, BigDecimal units, BigDecimal price,
            BigDecimal fee, Long depotAccountId, Long accountId) {
        asset(assetId, false);
        BankAccount account = accountId == null ? null : account(accountId);
        BigDecimal cash = cash(kind, units, price, fee);
        BigDecimal saving = SavingFlow.tradeSaving(kind == TradeKind.BUY, side(account), cash);
        Set<Long> accounts = new LinkedHashSet<>();
        if (depotAccountId != null) {
            accounts.add(depot(depotAccountId).getId());
        }
        if (account != null) {
            accounts.add(account.getId());
        }
        User owner = currentUser.get();
        Set<Long> linked = tradeRepository.findLinkedTransactionIds(owner);
        List<Transaction> found = transactionRepository.findOnAccountsBetween(owner, accounts,
                date.minusDays(TradeMatcher.MAX_DAYS), date.plusDays(TradeMatcher.MAX_DAYS));
        List<TradeMatcher.Booking> bookings = found.stream()
                .map(t -> new TradeMatcher.Booking(t.getId(), t.getAccount().getId(), t.getDate(), t.getAmount(),
                        t.getAsset() != null || linked.contains(t.getId())))
                .toList();
        List<Match> matches = TradeMatcher.matches(bookings, accounts, cash, date).stream()
                .map(b -> found.stream().filter(t -> t.getId() == b.id()).findFirst().orElseThrow())
                .map(t -> new Match(t.getId(), t.getDate(), t.getAmount(), t.getDescription(), t.getAccount().getId(),
                        t.getAccount().getName()))
                .toList();
        return new Preview(cash, effect(saving), saving, matches);
    }

    /** A buy, a sale or a holding (HOLDING, without money) of an existing asset in a depot (decision 127). */
    @Transactional
    public TradeResponse create(TradeRequest request) {
        return save(null, request);
    }

    /**
     * Decision 127: every value of a trade can be changed, also its kind, depot and money side. The old money side is
     * taken back as on delete, the new one is set as on create; the trade keeps its id, and a booking it created stays
     * when the money is still booked by the trade.
     */
    @Transactional
    public TradeResponse update(long id, TradeRequest request) {
        return save(trade(id), request);
    }

    private TradeResponse save(SecurityTrade existing, TradeRequest request) {
        if (request.date().isAfter(LocalDate.now(clock))) {
            throw new InvalidFieldException("date", "Das Datum darf nicht in der Zukunft liegen.");
        }
        User owner = currentUser.get();
        Asset asset = asset(request.assetId(), true);
        BankAccount depot = depot(request.depotAccountId());
        boolean holding = request.kind() == TradeKind.HOLDING;
        if (!holding && request.units().signum() == 0) {
            throw new InvalidFieldException("units", "Die Stückzahl muss größer als 0 sein.");
        }
        if (request.price().signum() == 0 && !(holding && request.units().signum() == 0)) {
            throw new InvalidFieldException("price", "Der Kurs muss größer als 0 sein.");
        }
        BigDecimal fee = holding || request.fee() == null ? BigDecimal.ZERO : request.fee().setScale(2, RoundingMode.HALF_UP);
        Long existingId = existing == null ? null : existing.getId();

        // A trade may not leave a negative holding in its depot, neither on its day nor later
        if (Holdings.negative(with(others(asset, depot, existingId), existingId,
                new Holdings.Trade(request.date(), request.kind(), request.units(), request.price(), fee)))) {
            throw new InvalidFieldException("units", "So viele Stück sind an dem Tag nicht im Bestand.");
        }
        if (existing != null && (!existing.getAsset().getId().equals(asset.getId())
                || !existing.getDepot().getId().equals(depot.getId()))
                && Holdings.negative(trades(others(existing.getAsset(), existing.getDepot(), existingId)))) {
            throw new ConflictException("Ohne diese Buchung wäre der Bestand später negativ. Lösche erst den Verkauf.");
        }

        BigDecimal cash = cash(request.kind(), request.units(), request.price(), fee);
        // A new booking on an account holds less than a trade
        boolean booked = !holding && request.transactionId() == null && request.accountId() != null;
        if (!SecurityTrade.amountFits(request.units(), request.price()) || (booked && cash.precision() > BOOKING_DIGITS)) {
            throw new InvalidFieldException("units", "Stück × Kurs ist zu groß.");
        }
        Transaction saved = null;
        BankAccount account = null;
        if (!holding && request.transactionId() != null) {
            // R57, R70: a saved booking becomes the money side; its sign sets buy or sale
            saved = transactionRepository.findByIdAndOwner(request.transactionId(), owner)
                    .orElseThrow(() -> new InvalidFieldException("transactionId", "Die Buchung existiert nicht."));
            boolean own = existing != null && existing.getTransaction() != null
                    && existing.getTransaction().getId().equals(saved.getId());
            if (!own && (saved.getAsset() != null
                    || tradeRepository.findLinkedTransactionIds(owner).contains(saved.getId()))) {
                throw new InvalidFieldException("transactionId", "Diese Buchung gehört schon zu einer Anlage.");
            }
            if (request.kind() == TradeKind.SELL && saved.getAmount().signum() < 0) {
                throw new InvalidFieldException("kind",
                        "Die zugeordnete Buchung ist eine Abbuchung. Für einen Verkauf bitte eine andere Buchung wählen.");
            }
            if (request.kind() == TradeKind.BUY && saved.getAmount().signum() > 0) {
                throw new InvalidFieldException("kind",
                        "Die zugeordnete Buchung ist eine Gutschrift. Für einen Kauf bitte eine andere Buchung wählen.");
            }
        } else if (!holding && request.accountId() != null) {
            account = account(request.accountId());
        }

        SecurityTrade trade = existing;
        // R109: an edit keeps the booking the trade created and so its place before or after a balance of its day
        Transaction kept = existing != null && account != null && existing.isMoneyCreated() ? existing.getTransaction() : null;
        if (trade == null) {
            trade = new SecurityTrade(owner, asset, depot, request.date(), request.kind(), request.units(),
                    request.price(), fee);
        } else {
            if (kept == null) {
                detachMoney(trade, saved);
            }
            trade.setAsset(asset);
            trade.setDepot(depot);
            trade.set(request.date(), request.kind(), request.units(), request.price(), fee);
        }
        Side side = Side.OUTSIDE;
        boolean mismatch = false;
        if (saved != null) {
            saved.setAsset(asset, request.units());
            trade.setTransaction(saved, false);
            side = side(saved.getAccount());
            mismatch = saved.getAmount().subtract(cash).abs().compareTo(BigDecimal.ONE) > 0;
        } else if (account != null) {
            side = side(account);
            BigDecimal saving = SavingFlow.tradeSaving(request.kind() == TradeKind.BUY, side, cash);
            // R58: a transfer into or out of the asset; from or to available money it counts as Sparen or Entsparen
            String description = (request.kind() == TradeKind.BUY ? "Kauf " : "Verkauf ") + asset.getName();
            Transaction booking = kept;
            if (booking == null) {
                booking = new Transaction(owner, cash, description, request.date(), null, account, true);
            } else {
                booking.update(cash, description, request.date(), booking.getCategory(), account, true);
            }
            booking.markSaving(saving.signum() != 0);
            booking.setSavingWithdrawal(saving.signum() == 0 ? null : saving.signum() < 0);
            booking.setSavingCategory(booking.getCategory());
            booking.setAsset(asset, request.units());
            transactionRepository.save(booking);
            trade.setTransaction(booking, true);
        }
        tradeRepository.save(trade);
        if (trade.getKind() != TradeKind.BUY) {
            leaveRun(trade);
        }
        return response(trade, side, mismatch);
    }

    /** A trade goes with the booking it created; a saved booking it took stays, without asset (R70). */
    @Transactional
    public void delete(long id) {
        SecurityTrade trade = trade(id);
        if (Holdings.negative(trades(others(trade.getAsset(), trade.getDepot(), trade.getId())))) {
            throw new ConflictException("Ohne diese Buchung wäre der Bestand später negativ. Lösche erst den Verkauf.");
        }
        Transaction booking = trade.getTransaction();
        boolean created = trade.isMoneyCreated();
        leaveRun(trade);
        tradeRepository.delete(trade);
        if (booking != null) {
            if (created) {
                transactionRepository.delete(booking);
            } else {
                booking.setAsset(null, null);
            }
        }
    }

    /** R79: the trade is no purchase of its run any more; without the last one the run is open again. */
    private void leaveRun(SecurityTrade trade) {
        SavingsPlanRun run = trade.getSavingsPlanRun();
        if (run == null) {
            return;
        }
        trade.setSavingsPlanRun(null);
        tradeRepository.saveAndFlush(trade);
        if (!tradeRepository.existsBySavingsPlanRun(run)) {
            runRepository.delete(run);
        }
    }

    /**
     * Takes the money side of a trade back before an edit: a booking it created is deleted, a saved booking loses its
     * asset unless it stays the money side (keep).
     */
    private void detachMoney(SecurityTrade trade, Transaction keep) {
        Transaction booking = trade.getTransaction();
        if (booking == null) {
            return;
        }
        boolean created = trade.isMoneyCreated();
        trade.setTransaction(null, false);
        tradeRepository.saveAndFlush(trade);
        if (created) {
            transactionRepository.delete(booking);
            transactionRepository.flush();
        } else if (keep == null || !keep.getId().equals(booking.getId())) {
            booking.setAsset(null, null);
        }
    }

    /** The trades of an asset in a depot without the one with id skip. */
    private List<SecurityTrade> others(Asset asset, BankAccount depot, Long skip) {
        return tradeRepository.findByAssetOrderByDateAscIdAsc(asset).stream()
                .filter(t -> t.getDepot().getId().equals(depot.getId()))
                .filter(t -> skip == null || !t.getId().equals(skip))
                .toList();
    }

    private static List<Holdings.Trade> trades(List<SecurityTrade> trades) {
        return trades.stream().map(SecurityTrade::toTrade).toList();
    }

    /** The trades with the changed one at its place in the order of entry (R72), a new one (id null) last. */
    private static List<Holdings.Trade> with(List<SecurityTrade> others, Long id, Holdings.Trade changed) {
        List<Holdings.Trade> result = new java.util.ArrayList<>();
        others.stream().filter(t -> id == null || t.getId() < id).forEach(t -> result.add(t.toTrade()));
        result.add(changed);
        others.stream().filter(t -> id != null && t.getId() > id).forEach(t -> result.add(t.toTrade()));
        return result;
    }

    private SecurityTrade trade(long id) {
        return tradeRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Buchung " + id + " wurde nicht gefunden."));
    }

    /** R59: an income booking belongs to an asset (or to none with assetId null), for return, tax and Erträge. */
    @Transactional
    public void assignIncome(long transactionId, Long assetId) {
        User owner = currentUser.get();
        Transaction booking = transactionRepository.findByIdAndOwner(transactionId, owner)
                .orElseThrow(() -> new NotFoundException("Buchung " + transactionId + " wurde nicht gefunden."));
        if (tradeRepository.findLinkedTransactionIds(owner).contains(booking.getId())) {
            throw new ConflictException("Diese Buchung ist Geldseite eines Kaufs oder Verkaufs.");
        }
        if (assetId == null) {
            booking.setAsset(null, null);
            return;
        }
        if (booking.getAmount().signum() <= 0 || booking.isTransfer()) {
            throw new InvalidFieldException("assetId", "Nur ein Ertrag kann zu einer Anlage gehören.");
        }
        booking.setAsset(asset(assetId, true), null);
    }

    /** R57: the signed money of a trade: − (units × price + fee) for a buy, + (units × price − fee) for a sale. */
    static BigDecimal cash(TradeKind kind, BigDecimal units, BigDecimal price, BigDecimal fee) {
        BigDecimal amount = units.multiply(price).setScale(2, RoundingMode.HALF_UP);
        BigDecimal f = fee == null ? BigDecimal.ZERO : fee;
        return kind == TradeKind.SELL ? amount.subtract(f) : amount.add(f).negate();
    }

    private static Side side(BankAccount account) {
        return account == null ? Side.OUTSIDE : SavingFlow.side(account.getRole());
    }

    private static Effect effect(BigDecimal saving) {
        return saving.signum() > 0 ? Effect.SAVING : saving.signum() < 0 ? Effect.WITHDRAWAL : Effect.NEUTRAL;
    }

    private TradeResponse response(SecurityTrade trade, Side side, boolean mismatch) {
        BigDecimal cash = cash(trade.getKind(), trade.getUnits(), trade.getPrice(), trade.getFee());
        return new TradeResponse(trade.getId(), trade.getAsset().getId(), trade.getDepot().getId(), trade.getDate(),
                trade.getKind(), trade.getUnits(), trade.getPrice(), trade.getAmount(), trade.getFee(),
                trade.getTransaction() == null ? null : trade.getTransaction().getId(),
                effect(trade.getKind() == TradeKind.HOLDING ? BigDecimal.ZERO
                        : SavingFlow.tradeSaving(trade.getKind() == TradeKind.BUY, side, cash)),
                mismatch);
    }

    /** In the URL an unknown asset is 404; in the body it is 400 on assetId (R15). */
    private Asset asset(long id, boolean body) {
        return assetRepository.findByIdAndOwner(id, currentUser.get()).orElseThrow(() -> body
                ? new InvalidFieldException("assetId", "Die Anlage existiert nicht.")
                : new NotFoundException("Anlage " + id + " wurde nicht gefunden."));
    }

    /** Decision 127: the depot of a trade is an account of the role Depot. */
    private BankAccount depot(long id) {
        BankAccount depot = accountRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException("depotAccountId", "Das Depot existiert nicht."));
        if (depot.getRole() != io.github.mirco104.budget.bankaccount.AccountRole.DEPOT) {
            throw new InvalidFieldException("depotAccountId", "Bitte ein Depot wählen.");
        }
        return depot;
    }

    private BankAccount account(long id) {
        return accountRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException("accountId", "Das Konto existiert nicht."));
    }
}
