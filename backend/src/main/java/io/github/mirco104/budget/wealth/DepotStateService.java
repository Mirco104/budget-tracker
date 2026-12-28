package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.AccountOverviewService.AccountLine;
import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountRepository;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import io.github.mirco104.budget.wealth.quote.QuoteRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The state of the depots that are not archived: the last one to fill in (R78) and saving holdings (R74), total values
 * (R75) or deviating units (R77). Every save is all or nothing.
 */
@Service
public class DepotStateService {

    private final BankAccountRepository accountRepository;
    private final AccountOverviewService accountOverviewService;
    private final AssetRepository assetRepository;
    private final AssetPriceRepository priceRepository;
    private final SecurityTradeRepository tradeRepository;
    private final DepotValueRepository valueRepository;
    private final TransactionRepository transactionRepository;
    private final QuoteRepository quoteRepository;
    private final CurrentUser currentUser;
    private final Clock clock;

    public DepotStateService(BankAccountRepository accountRepository, AccountOverviewService accountOverviewService,
            AssetRepository assetRepository, AssetPriceRepository priceRepository,
            SecurityTradeRepository tradeRepository, DepotValueRepository valueRepository,
            TransactionRepository transactionRepository, QuoteRepository quoteRepository, CurrentUser currentUser,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.accountOverviewService = accountOverviewService;
        this.assetRepository = assetRepository;
        this.priceRepository = priceRepository;
        this.tradeRepository = tradeRepository;
        this.valueRepository = valueRepository;
        this.transactionRepository = transactionRepository;
        this.quoteRepository = quoteRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** averagePrice is exact to 12 decimals, so saving it unchanged keeps the cost; price is null without one. */
    public record HoldingLine(long assetId, String name, AssetClass assetClass, PriceMode priceMode, BigDecimal units,
            BigDecimal averagePrice, BigDecimal price) {
    }

    /**
     * total is the last total value with its day, cash the balance of the account today (P11), stateDate the day of the
     * last holding; a depot without assets has the day of its last balance from the bank instead.
     */
    public record DepotLine(long accountId, String name, BigDecimal total, LocalDate totalDate, BigDecimal cash,
            LocalDate stateDate, List<HoldingLine> holdings) {
    }

    /** due and lastDate as in R78 for the precision of the user. */
    public record StateResponse(List<DepotLine> depots, boolean due, LocalDate lastDate) {
    }

    public record HoldingInput(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @NotNull(message = "Bitte die Stück eintragen.")
            @PositiveOrZero(message = "Die Stückzahl darf nicht negativ sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal units,
            @PositiveOrZero(message = "Der Kaufkurs darf nicht negativ sein.")
            @Digits(integer = 13, fraction = SecurityTrade.PRICE_SCALE, message = "Der Kaufkurs hat höchstens 12 Nachkommastellen.")
            BigDecimal averagePrice,
            @Positive(message = "Der Kurs muss größer als 0 sein.")
            @Digits(integer = 13, fraction = 6, message = "Der Kurs hat höchstens 6 Nachkommastellen.")
            BigDecimal price) {
    }

    public record DepotHoldings(@NotNull(message = "Bitte ein Depot wählen.") Long accountId,
            @Digits(integer = 10, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal cash,
            @NotNull(message = "Die Anlagen fehlen.") List<@NotNull @Valid HoldingInput> holdings) {
    }

    /** level switches the precision in the same step (R84), HOLDINGS or TRADES. */
    public record HoldingsRequest(@NotNull(message = "Bitte ein Datum wählen.") LocalDate date,
            @NotNull(message = "Die Depots fehlen.") List<@NotNull @Valid DepotHoldings> depots, WealthLevel level) {
    }

    public record DepotTotal(@NotNull(message = "Bitte ein Depot wählen.") Long accountId,
            @NotNull(message = "Bitte den Gesamtwert eintragen.")
            @PositiveOrZero(message = "Der Gesamtwert darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal total) {
    }

    public record TotalsRequest(@NotNull(message = "Bitte ein Datum wählen.") LocalDate date,
            @NotNull(message = "Die Depots fehlen.") List<@NotNull @Valid DepotTotal> depots) {
    }

    public record UnitsInput(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @NotNull(message = "Bitte die Stück eintragen.")
            @PositiveOrZero(message = "Die Stückzahl darf nicht negativ sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal units) {
    }

    public record DepotUnits(@NotNull(message = "Bitte ein Depot wählen.") Long accountId,
            @Digits(integer = 10, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
            BigDecimal cash,
            @NotNull(message = "Die Anlagen fehlen.") List<@NotNull @Valid UnitsInput> holdings) {
    }

    public record ReconcileRequest(@NotNull(message = "Die Depots fehlen.") List<@NotNull @Valid DepotUnits> depots) {
    }

    @Transactional(readOnly = true)
    public StateResponse state() {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);
        List<Asset> assets = assetRepository.findByOwnerOrderByNameAsc(owner);
        Map<Long, LocalDate> holdingDates = tradeRepository.findAllOf(owner).stream()
                .filter(t -> t.getKind() == TradeKind.HOLDING)
                .collect(Collectors.toMap(t -> t.getDepot().getId(), SecurityTrade::getDate, DepotStateService::later));
        Map<Long, NetWorth.Value> totals = valueRepository.findAllOf(owner).stream()
                .collect(Collectors.toMap(v -> v.getAccount().getId(), DepotValue::toValue, (a, b) -> b));
        List<DepotLine> depots = new ArrayList<>();
        for (AccountLine line : accountOverviewService.groups().stream().flatMap(g -> g.accounts().stream()).toList()) {
            if (line.role() != AccountRole.DEPOT || line.archived()) {
                continue;
            }
            List<HoldingLine> holdings = assets.stream().map(a -> positions.of(a, line.id(), today))
                    .filter(p -> p.units().signum() > 0)
                    .map(p -> new HoldingLine(p.id(), p.name(), p.assetClass(), p.priceMode(), p.units(),
                            Holdings.exactAverage(p.cost(), p.units()), p.price()))
                    .toList();
            LocalDate state = holdingDates.get(line.id());
            NetWorth.Value total = totals.get(line.id());
            depots.add(new DepotLine(line.id(), line.name(), total == null ? null : total.amount(),
                    total == null ? null : total.date(), line.balance(),
                    holdings.isEmpty() ? later(state, line.statementDate()) : state, holdings));
        }
        WealthLevel level = owner.getWealthLevel();
        DepotStates states = DepotStates.of(level, depots.stream()
                .map(d -> level == WealthLevel.TOTAL ? d.totalDate() : d.stateDate()).toList(), today);
        return new StateResponse(depots, states.due(), states.lastDate());
    }

    /**
     * R74: per asset a holding, per price by hand a price, per cash a balance of the account (P11). A second save on the
     * same day replaces the first for every asset it names. Assets that are left out stay as they are.
     */
    @Transactional
    public StateResponse saveHoldings(HoldingsRequest request) {
        User owner = currentUser.get();
        checkDate(request.date());
        if (request.level() == WealthLevel.TOTAL) {
            throw new InvalidFieldException("level", "Bitte „Bestand“ oder „Käufe“ wählen.");
        }
        Set<Long> seen = new HashSet<>();
        for (DepotHoldings input : request.depots()) {
            BankAccount depot = depot(input.accountId(), seen);
            Set<Long> assets = new HashSet<>();
            Set<Asset> changed = new HashSet<>();
            for (HoldingInput holding : input.holdings()) {
                Asset asset = asset(holding.assetId(), assets);
                if (holding.averagePrice() == null && holding.units().signum() > 0) {
                    throw new InvalidFieldException("depots", "Bitte den Ø Kaufkurs von " + asset.getName() + " eintragen.");
                }
                saveHolding(asset, depot, request.date(), holding.units(),
                        holding.averagePrice() == null ? BigDecimal.ZERO : holding.averagePrice());
                changed.add(asset);
                // R74: an automatic price is only shown
                if (holding.price() != null && asset.getPriceMode() == PriceMode.MANUAL) {
                    priceRepository.findByAssetAndDate(asset, request.date()).ifPresentOrElse(
                            price -> price.setPrice(holding.price()),
                            () -> priceRepository.save(new AssetPrice(owner, asset, request.date(), holding.price())));
                }
            }
            changed.forEach(asset -> checkSales(asset, depot));
            if (input.cash() != null) {
                accountOverviewService.reconcile(depot.getId(), request.date(), input.cash());
            }
        }
        if (request.level() != null) {
            owner.changeWealthLevel(request.level());
        }
        return state();
    }

    /** R75: a total value per depot; a second one on the same day replaces the first. */
    @Transactional
    public StateResponse saveTotals(TotalsRequest request) {
        User owner = currentUser.get();
        checkDate(request.date());
        Set<Long> seen = new HashSet<>();
        for (DepotTotal input : request.depots()) {
            BankAccount depot = depot(input.accountId(), seen);
            BigDecimal total = input.total().setScale(2, RoundingMode.HALF_UP);
            valueRepository.findByAccountAndDate(depot, request.date()).ifPresentOrElse(
                    value -> value.setAmount(total),
                    () -> valueRepository.save(new DepotValue(owner, depot, request.date(), total)));
        }
        return state();
    }

    /** R77: only for units that deviate a holding of today, with the last known average price, and only for deviating cash a balance. */
    @Transactional
    public StateResponse reconcile(ReconcileRequest request) {
        LocalDate today = LocalDate.now(clock);
        Map<Long, BigDecimal> balances = accountOverviewService.groups().stream().flatMap(g -> g.accounts().stream())
                .collect(Collectors.toMap(AccountLine::id, AccountLine::balance));
        Set<Long> seen = new HashSet<>();
        for (DepotUnits input : request.depots()) {
            BankAccount depot = depot(input.accountId(), seen);
            Set<Long> assets = new HashSet<>();
            for (UnitsInput line : input.holdings()) {
                Asset asset = asset(line.assetId(), assets);
                List<Holdings.Trade> trades = trades(asset, depot);
                if (Holdings.of(trades, today).units().compareTo(line.units()) == 0) {
                    continue;
                }
                BigDecimal average = Holdings.lastAverage(trades, today);
                if (average == null) {
                    throw new InvalidFieldException("depots",
                            asset.getName() + " hat noch keinen Kaufkurs. Bitte den fehlenden Kauf nachtragen.");
                }
                saveHolding(asset, depot, today, line.units(), average);
            }
            if (input.cash() != null && input.cash().compareTo(balances.get(depot.getId())) != 0) {
                accountOverviewService.reconcile(depot.getId(), today, input.cash());
            }
        }
        return state();
    }

    /** Replaces the holding of the asset in the depot on this day. */
    private void saveHolding(Asset asset, BankAccount depot, LocalDate date, BigDecimal units, BigDecimal average) {
        if (!SecurityTrade.amountFits(units, average) || !SecurityTrade.priceFits(average)) {
            throw new InvalidFieldException("depots", "Stück × Ø Kaufkurs von " + asset.getName() + " ist zu groß.");
        }
        tradeRepository.findHoldings(depot, date).stream().filter(t -> t.getAsset().getId().equals(asset.getId()))
                .forEach(tradeRepository::delete);
        tradeRepository.save(new SecurityTrade(currentUser.get(), asset, depot, date, TradeKind.HOLDING, units, average,
                BigDecimal.ZERO));
    }

    private void checkSales(Asset asset, BankAccount depot) {
        if (Holdings.negative(trades(asset, depot))) {
            throw new InvalidFieldException("depots",
                    "Später sind mehr Stück von " + asset.getName() + " verkauft, als an dem Tag im Bestand wären.");
        }
    }

    private List<Holdings.Trade> trades(Asset asset, BankAccount depot) {
        return tradeRepository.findByAssetOrderByDateAscIdAsc(asset).stream()
                .filter(t -> t.getDepot().getId().equals(depot.getId())).map(SecurityTrade::toTrade).toList();
    }

    private void checkDate(LocalDate date) {
        if (date.isAfter(LocalDate.now(clock))) {
            throw new InvalidFieldException("date", "Das Datum darf nicht in der Zukunft liegen.");
        }
    }

    /** R15: an unknown or foreign depot in the body is 400; also one that is archived or named twice. */
    private BankAccount depot(long id, Set<Long> seen) {
        BankAccount depot = accountRepository.findByIdAndOwner(id, currentUser.get())
                .filter(a -> a.getRole() == AccountRole.DEPOT && !a.isArchived())
                .orElseThrow(() -> new InvalidFieldException("depots", "Das Depot existiert nicht."));
        if (!seen.add(id)) {
            throw new InvalidFieldException("depots", "Jedes Depot nur einmal.");
        }
        return depot;
    }

    private Asset asset(long id, Set<Long> seen) {
        Asset asset = assetRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException("depots", "Die Anlage existiert nicht."));
        if (!seen.add(id)) {
            throw new InvalidFieldException("depots", "Jede Anlage nur einmal je Depot.");
        }
        return asset;
    }

    private static LocalDate later(LocalDate a, LocalDate b) {
        return a == null || (b != null && b.isAfter(a)) ? b : a;
    }
}
