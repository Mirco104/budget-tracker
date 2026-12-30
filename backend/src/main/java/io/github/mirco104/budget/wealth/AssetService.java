package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountRepository;
import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Assets of the signed-in user (R56, R57 opening holding, R61 prices by hand). */
@Service
public class AssetService {

    private final AssetRepository assetRepository;
    private final AssetPriceRepository priceRepository;
    private final SecurityTradeRepository tradeRepository;
    private final BankAccountRepository accountRepository;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final TradeService tradeService;
    private final io.github.mirco104.budget.transaction.TransactionRepository transactionRepository;
    private final io.github.mirco104.budget.wealth.quote.QuoteRepository quoteRepository;
    private final io.github.mirco104.budget.wealth.quote.QuoteService quoteService;
    private final io.github.mirco104.budget.wealth.quote.QuoteHistoryService historyService;
    private final TransactionTemplate transaction;

    public AssetService(AssetRepository assetRepository, AssetPriceRepository priceRepository,
            SecurityTradeRepository tradeRepository, BankAccountRepository accountRepository, CurrentUser currentUser,
            Clock clock, TradeService tradeService,
            io.github.mirco104.budget.transaction.TransactionRepository transactionRepository,
            io.github.mirco104.budget.wealth.quote.QuoteRepository quoteRepository,
            io.github.mirco104.budget.wealth.quote.QuoteService quoteService,
            io.github.mirco104.budget.wealth.quote.QuoteHistoryService historyService,
            PlatformTransactionManager transactionManager) {
        this.transaction = new TransactionTemplate(transactionManager);
        this.historyService = historyService;
        this.transactionRepository = transactionRepository;
        this.quoteRepository = quoteRepository;
        this.quoteService = quoteService;
        this.tradeService = tradeService;
        this.assetRepository = assetRepository;
        this.priceRepository = priceRepository;
        this.tradeRepository = tradeRepository;
        this.accountRepository = accountRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * R56, R57: a new asset; ISIN and symbol are optional (decision 126), it belongs to no depot (decision 127). With
     * openingUnits the user already holds it in depotAccountId ("Bestand übernehmen"): units and average price on
     * openingDate (today without one). price is the current
     * price by hand (R61), optional. sourceKey is the hit the user chose in the search of a quote source.
     */
    public record CreateAssetRequest(
            @NotBlank(message = "Der Name ist Pflicht.")
            @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
            String name,
            @Pattern(regexp = "[A-Za-z]{2}[A-Za-z0-9]{9}[0-9]", message = "Die ISIN hat 12 Zeichen, z. B. IE00B4L5Y983.")
            String isin,
            @Size(max = 20, message = "Das Symbol darf höchstens 20 Zeichen lang sein.")
            String symbol,
            @NotNull(message = "Bitte eine Klasse wählen.")
            AssetClass assetClass,
            @Min(value = 1, message = "Die Risikoklasse liegt zwischen 1 und 7.")
            @Max(value = 7, message = "Die Risikoklasse liegt zwischen 1 und 7.")
            Integer sri,
            SriSource sriSource,
            PriceMode priceMode,
            Long depotAccountId,
            @Positive(message = "Die Stückzahl muss größer als 0 sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal openingUnits,
            @PositiveOrZero(message = "Der Kurs darf nicht negativ sein.")
            @Digits(integer = 13, fraction = SecurityTrade.PRICE_SCALE, message = "Der Kurs hat höchstens 12 Nachkommastellen.")
            BigDecimal openingPrice,
            LocalDate openingDate,
            @Positive(message = "Der Kurs muss größer als 0 sein.")
            @Digits(integer = 13, fraction = 6, message = "Der Kurs hat höchstens 6 Nachkommastellen.")
            BigDecimal price,
            @Size(max = 120, message = "Der Schlüssel der Kursquelle ist zu lang.")
            String sourceKey) {
    }

    /**
     * R56: name, ISIN or symbol (decision 126), class, SRI and price mode; sriSource KID takes the SRI back from the
     * key information document. Without an SRI the asset has no risk class (decision 141).
     */
    public record UpdateAssetRequest(
            @NotBlank(message = "Der Name ist Pflicht.")
            @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
            String name,
            @Pattern(regexp = "[A-Za-z]{2}[A-Za-z0-9]{9}[0-9]", message = "Die ISIN hat 12 Zeichen, z. B. IE00B4L5Y983.")
            String isin,
            @Size(max = 20, message = "Das Symbol darf höchstens 20 Zeichen lang sein.")
            String symbol,
            @NotNull(message = "Bitte eine Klasse wählen.")
            AssetClass assetClass,
            @Min(value = 1, message = "Die Risikoklasse liegt zwischen 1 und 7.")
            @Max(value = 7, message = "Die Risikoklasse liegt zwischen 1 und 7.")
            Integer sri,
            @NotNull(message = "Bitte die Herkunft der Risikoklasse wählen.")
            SriSource sriSource,
            @NotNull(message = "Bitte die Kursquelle wählen.")
            PriceMode priceMode,
            @Size(max = 120, message = "Der Schlüssel der Kursquelle ist zu lang.")
            String sourceKey) {
    }

    /** R61: a price by hand on a day; a second price on the same day replaces the first. */
    public record PriceRequest(
            @NotNull(message = "Bitte ein Datum wählen.")
            LocalDate date,
            @NotNull(message = "Bitte einen Kurs eintragen.")
            @Positive(message = "Der Kurs muss größer als 0 sein.")
            @Digits(integer = 13, fraction = 6, message = "Der Kurs hat höchstens 6 Nachkommastellen.")
            BigDecimal price) {
    }

    public record PriceLine(long id, LocalDate date, BigDecimal price) {
    }

    /**
     * Decision 128: a price of the chart, from the quote source or by hand (R61: by hand wins on its day); history
     * names the source of a past price (e.g. Kraken), else null.
     */
    public record QuoteLine(LocalDate date, BigDecimal price, String history) {
    }

    /** A trade with its depot and money side: accountId of the booking, moneyCreated when the trade made it (R57). */
    public record TradeLine(long id, LocalDate date, TradeKind kind, BigDecimal units, BigDecimal price,
            BigDecimal amount, BigDecimal fee, Long transactionId, long depotAccountId, String depotName,
            Long accountId, boolean moneyCreated) {
    }

    /** An asset with its position (R60) and, for the asset dialog, its prices and trades. */
    public record AssetDetail(Position position, List<PriceLine> prices, List<QuoteLine> quotes, List<TradeLine> trades) {
    }

    @Transactional(readOnly = true)
    public List<Position> findAll() {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository, assetRepository, quoteRepository);
        return assetRepository.findByOwnerOrderByNameAsc(owner).stream()
                .map(asset -> positions.of(asset, today))
                .toList();
    }

    @Transactional(readOnly = true)
    public AssetDetail find(long id) {
        Asset asset = load(id);
        LocalDate today = LocalDate.now(clock);
        Positions positions = Positions.load(currentUser.get(), priceRepository, tradeRepository, transactionRepository, assetRepository, quoteRepository);
        List<PriceLine> prices = priceRepository.findByAssetOrderByDateAsc(asset).stream()
                .map(p -> new PriceLine(p.getId(), p.getDate(), p.getPrice()))
                .toList();
        List<TradeLine> trades = tradeRepository.findByAssetOrderByDateAscIdAsc(asset).stream()
                .map(t -> new TradeLine(t.getId(), t.getDate(), t.getKind(), t.getUnits(), t.getPrice(),
                        t.getAmount(), t.getFee(), t.getTransaction() == null ? null : t.getTransaction().getId(),
                        t.getDepot().getId(), t.getDepot().getName(),
                        t.getTransaction() == null ? null : t.getTransaction().getAccount().getId(),
                        t.isMoneyCreated()))
                .toList();
        java.util.TreeMap<LocalDate, QuoteLine> chart = new java.util.TreeMap<>();
        if (asset.getPriceMode() == PriceMode.AUTO && asset.getSourceKey() != null) {
            quoteRepository.findByKeys(List.of(asset.getSourceKey())).stream()
                    .filter(q -> !q.getDate().isAfter(today))
                    .forEach(q -> chart.put(q.getDate(), new QuoteLine(q.getDate(), q.getPrice(),
                            q.getOrigin() == null ? null : historyService.nameOf(q.getOrigin()))));
        }
        prices.forEach(p -> chart.put(p.date(), new QuoteLine(p.date(), p.price(), null)));
        List<QuoteLine> quotes = List.copyOf(chart.values());
        return new AssetDetail(positions.of(asset, today), prices, quotes, trades);
    }

    /** The quote source is asked before the transaction, so a slow one holds no connection to the database. */
    public AssetDetail create(CreateAssetRequest request) {
        String sourceKey = request.priceMode() != PriceMode.AUTO ? null
                : findSource(request.assetClass(), code(request.isin()), code(request.symbol()), request.sourceKey());
        return transaction.execute(status -> create(request, sourceKey));
    }

    private AssetDetail create(CreateAssetRequest request, String sourceKey) {
        User owner = currentUser.get();
        Asset asset = new Asset(owner, code(request.isin()), code(request.symbol()));
        // F3: without a key information document (e.g. crypto) the user chose the SRI
        SriSource source = request.sri() == null ? SriSource.OWN
                : request.sriSource() == null
                        ? (request.assetClass() == AssetClass.CRYPTO ? SriSource.OWN : SriSource.KID)
                        : request.sriSource();
        asset.update(request.name().trim(), request.assetClass(), request.sri(),
                source == SriSource.KID ? request.sri() : null, source,
                request.priceMode() == null ? PriceMode.MANUAL : request.priceMode());
        asset.setSourceKey(sourceKey);
        rejectDuplicate(asset, null);
        BankAccount openingDepot = request.openingUnits() == null ? null
                : depot(request.depotAccountId(), "depotAccountId");
        assetRepository.save(asset);

        LocalDate today = LocalDate.now(clock);
        if (request.price() != null) {
            priceRepository.save(new AssetPrice(owner, asset, today, request.price()));
        }
        if (request.openingUnits() != null) {
            // Decision 126: the average price is required, today's price is no stand-in
            BigDecimal average = request.openingPrice();
            if (average == null) {
                throw new InvalidFieldException("openingPrice", "Bitte den Ø Kaufkurs eintragen.");
            }
            LocalDate date = request.openingDate() == null ? today : request.openingDate();
            if (date.isAfter(today)) {
                throw new InvalidFieldException("openingDate", "Das Datum darf nicht in der Zukunft liegen.");
            }
            if (!SecurityTrade.amountFits(request.openingUnits(), average)) {
                throw new InvalidFieldException("openingUnits", "Stück × Ø Kaufkurs ist zu groß.");
            }
            tradeRepository.save(new SecurityTrade(owner, asset, openingDepot, date, TradeKind.HOLDING,
                    request.openingUnits(), average, BigDecimal.ZERO));
        }
        return find(asset.getId());
    }

    /** Like create, with the source asked first; an automatic asset keeps its key while class and code stay the same. */
    public AssetDetail update(long id, UpdateAssetRequest request) {
        Asset asset = load(id);
        String isin = code(request.isin());
        String symbol = code(request.symbol());
        String key = blankToNull(request.sourceKey());
        boolean same = asset.getPriceMode() == PriceMode.AUTO && asset.getAssetClass() == request.assetClass()
                && Objects.equals(isin, asset.getIsin()) && Objects.equals(symbol, asset.getSymbol())
                && asset.getSourceKey() != null && (key == null || key.equals(asset.getSourceKey()));
        String sourceKey = request.priceMode() != PriceMode.AUTO || same ? asset.getSourceKey()
                : findSource(request.assetClass(), isin, symbol, key);
        return transaction.execute(status -> update(id, request, sourceKey));
    }

    private AssetDetail update(long id, UpdateAssetRequest request, String sourceKey) {
        Asset asset = load(id);
        Integer sri = request.sri();
        Integer kidSri = asset.getKidSri();
        if (request.sriSource() == SriSource.KID) {
            // R56: "zurück" to the value from the key information document
            if (kidSri == null && asset.getSri() == null) {
                // Decision 141: the asset had none, the user adds the one from the document
                kidSri = sri;
            }
            if (kidSri == null) {
                throw new InvalidFieldException("sriSource", "Für diese Anlage gibt es keinen Wert aus dem Basisinformationsblatt.");
            }
            sri = kidSri;
        }
        asset.setCode(code(request.isin()), code(request.symbol()));
        asset.update(request.name().trim(), request.assetClass(), sri, kidSri, request.sriSource(),
                request.priceMode());
        asset.setSourceKey(sourceKey);
        rejectDuplicate(asset, asset.getId());
        return find(id);
    }

    /** R56: only an asset without holding can be removed; its prices and trades go with it. */
    @Transactional
    public void delete(long id) {
        Asset asset = load(id);
        if (hasHolding(asset)) {
            throw new ConflictException("Eine Anlage mit Bestand lässt sich nicht entfernen.");
        }
        // hasHolding loaded the trades, so Hibernate needs them removed before the asset
        tradeRepository.deleteAll(tradeRepository.findByAssetOrderByDateAscIdAsc(asset));
        assetRepository.delete(asset);
    }

    @Transactional
    public AssetDetail addPrice(long id, PriceRequest request) {
        Asset asset = load(id);
        if (request.date().isAfter(LocalDate.now(clock))) {
            throw new InvalidFieldException("date", "Das Datum darf nicht in der Zukunft liegen.");
        }
        priceRepository.findByAssetAndDate(asset, request.date()).ifPresentOrElse(
                price -> price.setPrice(request.price()),
                () -> priceRepository.save(new AssetPrice(currentUser.get(), asset, request.date(), request.price())));
        return find(id);
    }

    @Transactional
    public AssetDetail deletePrice(long id, long priceId) {
        Asset asset = load(id);
        AssetPrice price = priceRepository.findByIdAndAsset(priceId, asset)
                .orElseThrow(() -> new NotFoundException("Kurs " + priceId + " wurde nicht gefunden."));
        priceRepository.delete(price);
        return find(id);
    }

    /** R57: a trade of the asset goes again, with the money side it created (TradeService). */
    @Transactional
    public AssetDetail deleteTrade(long id, long tradeId) {
        Asset asset = load(id);
        tradeRepository.findById(tradeId)
                .filter(t -> t.getAsset().getId().equals(asset.getId()))
                .orElseThrow(() -> new NotFoundException("Buchung " + tradeId + " wurde nicht gefunden."));
        tradeService.delete(tradeId);
        return find(id);
    }

    /**
     * R61, decision 126: an automatic asset needs a source that knows its class, a key (the chosen hit, else found by
     * ISIN or symbol) and today's price from it; otherwise 400 on priceMode and nothing is saved.
     */
    private String findSource(AssetClass assetClass, String isin, String symbol, String requestedKey) {
        if (!quoteService.supports(assetClass)) {
            throw new InvalidFieldException("priceMode",
                    "Für diese Anlage gibt es keine Kursquelle. Bitte Kurse von Hand eintragen.");
        }
        String key = blankToNull(requestedKey);
        if (key == null) {
            key = quoteService.keyFor(assetClass, isin, symbol)
                    .orElseThrow(() -> new InvalidFieldException("priceMode",
                            "Die Kursquelle kennt diese Anlage nicht. Bitte Kurse von Hand eintragen."));
        }
        if (quoteService.lookup(key).isEmpty()) {
            throw new InvalidFieldException("priceMode",
                    "Für diese Anlage ist gerade kein Kurs abrufbar. Bitte Kurse von Hand eintragen.");
        }
        return key;
    }

    private static String code(String value) {
        String code = blankToNull(value);
        return code == null ? null : code.toUpperCase(Locale.ROOT);
    }

    /**
     * Decision 127: one asset per security; another asset with the same ISIN, symbol or source key is 409 with its id,
     * so the client can take it.
     */
    private void rejectDuplicate(Asset asset, Long self) {
        for (Asset other : assetRepository.findByOwnerOrderByNameAsc(currentUser.get())) {
            if (other.getId().equals(self)) {
                continue;
            }
            boolean same = (asset.getIsin() != null && asset.getIsin().equals(other.getIsin()))
                    || (asset.getSymbol() != null && asset.getSymbol().equals(other.getSymbol()))
                    || (asset.getSourceKey() != null && asset.getSourceKey().equals(other.getSourceKey()));
            if (same) {
                throw new ConflictException("Diese Anlage gibt es schon: " + other.getName() + ".", other.getId());
            }
        }
    }

    private boolean hasHolding(Asset asset) {
        // R72: per depot, since a holding sets only the units of its own
        return tradeRepository.findByAssetOrderByDateAscIdAsc(asset).stream()
                .collect(java.util.stream.Collectors.groupingBy(t -> t.getDepot().getId(),
                        java.util.stream.Collectors.mapping(SecurityTrade::toTrade, java.util.stream.Collectors.toList())))
                .values().stream().anyMatch(trades -> Holdings.of(trades, LocalDate.MAX).units().signum() > 0);
    }

    private Asset load(long id) {
        return assetRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Anlage " + id + " wurde nicht gefunden."));
    }

    private BankAccount depot(Long accountId, String field) {
        if (accountId == null) {
            throw new InvalidFieldException(field, "Bitte ein Depot wählen.");
        }
        BankAccount account = accountRepository.findByIdAndOwner(accountId, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException(field, "Das Depot existiert nicht."));
        if (account.getRole() != AccountRole.DEPOT) {
            throw new InvalidFieldException(field, "Bitte ein Konto der Rolle Depot wählen.");
        }
        return account;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        if (whole == null || whole.signum() == 0) {
            return null;
        }
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, 2, RoundingMode.HALF_UP);
    }
}
