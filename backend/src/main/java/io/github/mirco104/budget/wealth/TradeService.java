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
import jakarta.validation.constraints.Positive;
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

    private final AssetRepository assetRepository;
    private final SecurityTradeRepository tradeRepository;
    private final TransactionRepository transactionRepository;
    private final BankAccountRepository accountRepository;
    private final CurrentUser currentUser;
    private final Clock clock;

    public TradeService(AssetRepository assetRepository, SecurityTradeRepository tradeRepository,
            TransactionRepository transactionRepository, BankAccountRepository accountRepository,
            CurrentUser currentUser, Clock clock) {
        this.assetRepository = assetRepository;
        this.tradeRepository = tradeRepository;
        this.transactionRepository = transactionRepository;
        this.accountRepository = accountRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * R57: a buy or sale. The money side is a saved booking (transactionId, R70), a new booking on accountId, or none
     * ("nicht in der App") without both.
     */
    public record TradeRequest(
            @NotNull(message = "Bitte eine Anlage wählen.")
            Long assetId,
            @NotNull(message = "Bitte Kauf oder Verkauf wählen.")
            TradeKind kind,
            @NotNull(message = "Bitte ein Datum wählen.")
            LocalDate date,
            @NotNull(message = "Bitte die Stück eintragen.")
            @Positive(message = "Die Stückzahl muss größer als 0 sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal units,
            @NotNull(message = "Bitte den Kurs eintragen.")
            @Positive(message = "Der Kurs muss größer als 0 sein.")
            @Digits(integer = 13, fraction = 6, message = "Der Kurs hat höchstens 6 Nachkommastellen.")
            BigDecimal price,
            @PositiveOrZero(message = "Die Gebühr darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Die Gebühr hat höchstens 2 Nachkommastellen.")
            BigDecimal fee,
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

    public record TradeResponse(long id, long assetId, LocalDate date, TradeKind kind, BigDecimal units,
            BigDecimal price, BigDecimal amount, BigDecimal fee, Long transactionId, Effect effect) {
    }

    @Transactional(readOnly = true)
    public Preview preview(long assetId, TradeKind kind, LocalDate date, BigDecimal units, BigDecimal price,
            BigDecimal fee, Long accountId) {
        Asset asset = asset(assetId, false);
        BankAccount account = accountId == null ? null : account(accountId);
        BigDecimal cash = cash(kind, units, price, fee);
        BigDecimal saving = SavingFlow.tradeSaving(kind == TradeKind.BUY, side(account), cash);
        Set<Long> accounts = new LinkedHashSet<>();
        accounts.add(asset.getDepot().getId());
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

    @Transactional
    public TradeResponse create(TradeRequest request) {
        if (request.kind() == TradeKind.OPENING) {
            throw new InvalidFieldException("kind", "Bitte Kauf oder Verkauf wählen.");
        }
        if (request.date().isAfter(LocalDate.now(clock))) {
            throw new InvalidFieldException("date", "Das Datum darf nicht in der Zukunft liegen.");
        }
        User owner = currentUser.get();
        Asset asset = asset(request.assetId(), true);
        BigDecimal fee = request.fee() == null ? BigDecimal.ZERO : request.fee().setScale(2, RoundingMode.HALF_UP);
        if (request.kind() == TradeKind.SELL) {
            List<Holdings.Trade> trades = tradeRepository.findByAssetOrderByDateAscIdAsc(asset).stream()
                    .map(SecurityTrade::toTrade)
                    .toList();
            // A sale may not leave a negative holding, neither on its day nor later
            List<Holdings.Trade> after = new java.util.ArrayList<>(trades);
            after.add(new Holdings.Trade(request.date(), TradeKind.SELL, request.units(), request.price(), fee));
            boolean negative = after.stream().map(Holdings.Trade::date).distinct()
                    .anyMatch(day -> holding(after, day).signum() < 0)
                    || Holdings.of(trades, request.date()).units().compareTo(request.units()) < 0;
            if (negative) {
                throw new InvalidFieldException("units", "So viele Stück sind an dem Tag nicht im Bestand.");
            }
        }
        SecurityTrade trade = new SecurityTrade(owner, asset, request.date(), request.kind(), request.units(),
                request.price(), fee);
        BigDecimal cash = cash(request.kind(), request.units(), request.price(), fee);
        Side side = Side.OUTSIDE;
        if (request.transactionId() != null) {
            // R57, R70: a saved booking becomes the money side; it gets asset and units and stays as it is otherwise
            Transaction booking = transactionRepository.findByIdAndOwner(request.transactionId(), owner)
                    .orElseThrow(() -> new InvalidFieldException("transactionId", "Die Buchung existiert nicht."));
            if (booking.getAsset() != null
                    || tradeRepository.findLinkedTransactionIds(owner).contains(booking.getId())) {
                throw new InvalidFieldException("transactionId", "Diese Buchung gehört schon zu einer Anlage.");
            }
            booking.setAsset(asset, request.units());
            trade.setTransaction(booking, false);
            side = side(booking.getAccount());
        } else if (request.accountId() != null) {
            BankAccount account = account(request.accountId());
            side = side(account);
            BigDecimal saving = SavingFlow.tradeSaving(request.kind() == TradeKind.BUY, side, cash);
            // R58: a transfer into or out of the asset; from or to available money it counts as Sparen or Entsparen
            Transaction booking = new Transaction(owner, cash,
                    (request.kind() == TradeKind.BUY ? "Kauf " : "Verkauf ") + asset.getName(), request.date(), null,
                    account, true);
            booking.markSaving(saving.signum() != 0);
            booking.setSavingWithdrawal(saving.signum() == 0 ? null : saving.signum() < 0);
            booking.setAsset(asset, request.units());
            transactionRepository.save(booking);
            trade.setTransaction(booking, true);
        }
        tradeRepository.save(trade);
        return response(trade, side);
    }

    /** A trade goes with the booking it created; a saved booking it took stays, without asset (R70). */
    @Transactional
    public void delete(long id) {
        SecurityTrade trade = tradeRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Buchung " + id + " wurde nicht gefunden."));
        Transaction booking = trade.getTransaction();
        if (trade.getKind() != TradeKind.SELL) {
            List<Holdings.Trade> rest = tradeRepository.findByAssetOrderByDateAscIdAsc(trade.getAsset()).stream()
                    .filter(t -> !t.getId().equals(trade.getId()))
                    .map(SecurityTrade::toTrade)
                    .toList();
            if (rest.stream().map(Holdings.Trade::date).distinct().anyMatch(day -> holding(rest, day).signum() < 0)) {
                throw new ConflictException("Ohne diese Buchung wäre der Bestand später negativ. Lösche erst den Verkauf.");
            }
        }
        tradeRepository.delete(trade);
        if (booking != null) {
            if (trade.isMoneyCreated()) {
                transactionRepository.delete(booking);
            } else {
                booking.setAsset(null, null);
            }
        }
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

    private static BigDecimal holding(List<Holdings.Trade> trades, LocalDate day) {
        BigDecimal units = BigDecimal.ZERO;
        for (Holdings.Trade t : trades) {
            if (!t.date().isAfter(day)) {
                units = t.kind() == TradeKind.SELL ? units.subtract(t.units()) : units.add(t.units());
            }
        }
        return units;
    }

    /** R57: the signed money of a trade: − (units × price + fee) for a buy, + (units × price − fee) for a sale. */
    static BigDecimal cash(TradeKind kind, BigDecimal units, BigDecimal price, BigDecimal fee) {
        BigDecimal amount = units.multiply(price).setScale(2, RoundingMode.HALF_UP);
        BigDecimal f = fee == null ? BigDecimal.ZERO : fee;
        return kind == TradeKind.SELL ? amount.subtract(f) : amount.add(f).negate();
    }

    private static Side side(BankAccount account) {
        return account == null ? Side.OUTSIDE : SavingFlow.side(account.getRole(), false);
    }

    private static Effect effect(BigDecimal saving) {
        return saving.signum() > 0 ? Effect.SAVING : saving.signum() < 0 ? Effect.WITHDRAWAL : Effect.NEUTRAL;
    }

    private TradeResponse response(SecurityTrade trade, Side side) {
        BigDecimal cash = cash(trade.getKind(), trade.getUnits(), trade.getPrice(), trade.getFee());
        return new TradeResponse(trade.getId(), trade.getAsset().getId(), trade.getDate(), trade.getKind(),
                trade.getUnits(), trade.getPrice(), trade.getAmount(), trade.getFee(),
                trade.getTransaction() == null ? null : trade.getTransaction().getId(),
                effect(SavingFlow.tradeSaving(trade.getKind() == TradeKind.BUY, side, cash)));
    }

    /** In the URL an unknown asset is 404; in the body it is 400 on assetId (R15). */
    private Asset asset(long id, boolean body) {
        return assetRepository.findByIdAndOwner(id, currentUser.get()).orElseThrow(() -> body
                ? new InvalidFieldException("assetId", "Die Anlage existiert nicht.")
                : new NotFoundException("Anlage " + id + " wurde nicht gefunden."));
    }

    private BankAccount account(long id) {
        return accountRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException("accountId", "Das Konto existiert nicht."));
    }
}
