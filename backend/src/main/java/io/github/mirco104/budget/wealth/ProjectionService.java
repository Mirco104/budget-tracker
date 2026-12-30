package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.SavingsPlanService.PlanResponse;
import io.github.mirco104.budget.wealth.SavingsPlanService.ShareResponse;
import io.github.mirco104.budget.wealth.WealthItemService.ItemResponse;
import io.github.mirco104.budget.wealth.WealthService.WealthResponse;
import io.github.mirco104.budget.wealth.quote.QuoteRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R66: the forecast and goals. The assumptions are a view only and are never stored. */
@Service
public class ProjectionService {

    private final WealthService wealthService;
    private final SavingsPlanService savingsPlanService;
    private final AssetRepository assetRepository;
    private final AssetPriceRepository priceRepository;
    private final SecurityTradeRepository tradeRepository;
    private final io.github.mirco104.budget.transaction.TransactionRepository transactionRepository;
    private final QuoteRepository quoteRepository;
    private final CurrentUser currentUser;
    private final Clock clock;

    public ProjectionService(WealthService wealthService, SavingsPlanService savingsPlanService,
            AssetRepository assetRepository, AssetPriceRepository priceRepository,
            SecurityTradeRepository tradeRepository,
            io.github.mirco104.budget.transaction.TransactionRepository transactionRepository,
            QuoteRepository quoteRepository, CurrentUser currentUser, Clock clock) {
        this.wealthService = wealthService;
        this.savingsPlanService = savingsPlanService;
        this.assetRepository = assetRepository;
        this.priceRepository = priceRepository;
        this.tradeRepository = tradeRepository;
        this.transactionRepository = transactionRepository;
        this.quoteRepository = quoteRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** One asset or real asset: ticked or not, with an own return or null for its suggestion. */
    public record ItemChoice(String key, Boolean selected,
            @DecimalMin(value = "-50", message = "Die Rendite liegt zwischen −50 und 50 %.")
            @DecimalMax(value = "50", message = "Die Rendite liegt zwischen −50 und 50 %.")
            @Digits(integer = 2, fraction = 20, message = "Die Rendite liegt zwischen −50 und 50 %.")
            BigDecimal rate) {
    }

    public record ProjectionRequest(Boolean startWithWealth, List<@Valid ItemChoice> items,
            @DecimalMin(value = "-50", message = "Die Rendite liegt zwischen −50 und 50 %.")
            @DecimalMax(value = "50", message = "Die Rendite liegt zwischen −50 und 50 %.")
            @Digits(integer = 2, fraction = 20, message = "Die Rendite liegt zwischen −50 und 50 %.")
            BigDecimal wealthRate,
            @DecimalMin(value = "-50", message = "Die Rendite liegt zwischen −50 und 50 %.")
            @DecimalMax(value = "50", message = "Die Rendite liegt zwischen −50 und 50 %.")
            @Digits(integer = 2, fraction = 20, message = "Die Rendite liegt zwischen −50 und 50 %.")
            BigDecimal planRate,
            @PositiveOrZero(message = "Die Rate darf nicht negativ sein.")
            @Digits(integer = 10, fraction = 20, message = "Die Rate ist zu groß.")
            BigDecimal monthly,
            @Min(value = 1, message = "Mindestens 1 Jahr.") @Max(value = 50, message = "Höchstens 50 Jahre.") Integer years,
            Boolean todaysMoney,
            @PositiveOrZero(message = "Das Ziel darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 20, message = "Das Ziel ist zu groß.")
            BigDecimal wish,
            @PositiveOrZero(message = "Der Ertrag darf nicht negativ sein.")
            @Digits(integer = 10, fraction = 20, message = "Der Ertrag ist zu groß.")
            BigDecimal incomePerMonth) {
    }

    /** planMonthly: what the savings plans put into the asset per month (only to show, R66), null for none. */
    public record ItemLine(String key, String name, boolean real, BigDecimal value, BigDecimal suggestion,
            BigDecimal history, boolean capped, boolean fallback, BigDecimal rate, boolean selected,
            BigDecimal planMonthly) {
    }

    public record ProjectionResponse(boolean startWithWealth, List<ItemLine> items, BigDecimal start,
            BigDecimal wealthRateSuggestion, BigDecimal wealthRate, BigDecimal planRateSuggestion, BigDecimal planRate,
            BigDecimal monthlySuggestion, BigDecimal monthly, boolean todaysMoney, List<WealthProjection.Year> years,
            BigDecimal wish, Integer wishYear, BigDecimal incomePerMonth, BigDecimal needed, Integer neededYear) {
    }

    @Transactional(readOnly = true)
    public ProjectionResponse project(ProjectionRequest request) {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        WealthResponse wealth = wealthService.today();
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);
        Map<String, ItemChoice> choices = new HashMap<>();
        if (request.items() != null) {
            request.items().forEach(c -> choices.put(c.key(), c));
        }

        // R81: with Gesamtwert a savings plan ends in its depot, so it counts without a split
        boolean total = owner.getWealthLevel() == WealthLevel.TOTAL;
        List<PlanResponse> plans = savingsPlanService.list().stream().filter(p -> total || !p.split().isEmpty()).toList();
        // R66 (mockup): the column "Sparplan im Monat" per asset, the split of each plan as monthly amounts
        Map<Long, BigDecimal> planMonthly = new HashMap<>();
        for (PlanResponse plan : plans) {
            List<BigDecimal> parts = SavingRateFlow.monthlyParts(plan.rate(), plan.monthly(),
                    plan.split().stream().map(ShareResponse::amount).toList());
            for (int i = 0; i < parts.size(); i++) {
                planMonthly.merge(plan.split().get(i).assetId(), parts.get(i), BigDecimal::add);
            }
        }

        List<ItemLine> items = new ArrayList<>();
        Map<Long, BigDecimal> assetRates = new HashMap<>();
        // Decision 127: an asset in two depots is one line with its value over both
        Map<Long, Position> held = new java.util.LinkedHashMap<>();
        Map<Long, BigDecimal> values = new HashMap<>();
        for (WealthService.Depot depot : wealth.depotList()) {
            // R83: a depot as one value counts like a real asset, with 5 % suggested
            if (depot.whole() && depot.value().signum() != 0) {
                items.add(line("D:" + depot.accountId(), depot.name(), false, depot.value(), HistoricReturn.fallbackRate(),
                        choices, true, null));
            }
            for (WealthService.DepotPosition dp : depot.positions()) {
                held.putIfAbsent(dp.position().id(), dp.position());
                values.merge(dp.position().id(), dp.position().value(), BigDecimal::add);
            }
        }
        for (Position p : held.values()) {
            HistoricReturn suggestion = HistoricReturn.suggest(positions.prices(p.id()), today);
            ItemLine line = line("A:" + p.id(), p.name(), false, values.get(p.id()), suggestion, choices, true,
                    planMonthly.get(p.id()));
            assetRates.put(p.id(), line.rate());
            items.add(line);
        }
        for (ItemResponse r : wealth.realAssetList()) {
            items.add(line("R:" + r.id(), r.name(), true, r.value(), HistoricReturn.fallbackRate(), choices, false, null));
        }

        boolean start = request.startWithWealth() == null || request.startWithWealth();
        List<ItemLine> ticked = items.stream().filter(ItemLine::selected).toList();
        BigDecimal startValue = start ? sum(ticked.stream().map(ItemLine::value).toList()) : BigDecimal.ZERO;
        BigDecimal wealthSuggestion = weighted(ticked.stream().map(i -> new BigDecimal[] {i.value(), i.rate()}).toList());

        BigDecimal monthlySuggestion = sum(plans.stream().map(PlanResponse::monthly).toList());
        List<BigDecimal[]> planWeights = new ArrayList<>();
        for (PlanResponse plan : plans) {
            for (ShareResponse s : plan.split()) {
                planWeights.add(new BigDecimal[] {s.amount(), assetRates.getOrDefault(s.assetId(), HistoricReturn.DEFAULT)});
            }
        }
        BigDecimal planSuggestion = weighted(planWeights);

        BigDecimal wealthRate = start && !ticked.isEmpty()
                ? (request.wealthRate() != null ? request.wealthRate() : wealthSuggestion) : null;
        BigDecimal planRate = request.planRate() != null ? request.planRate()
                : planSuggestion != null ? planSuggestion : HistoricReturn.DEFAULT;
        BigDecimal monthly = request.monthly() != null ? request.monthly() : monthlySuggestion;
        boolean todaysMoney = request.todaysMoney() != null && request.todaysMoney();
        int years = request.years() == null ? 30 : request.years();

        List<WealthProjection.Year> points = WealthProjection.years(startValue, wealthRate, monthly, planRate, years,
                todaysMoney);
        Integer wishYear = request.wish() == null ? null : WealthProjection.firstYear(points, request.wish());
        BigDecimal neededRate = wealthRate != null ? wealthRate : planRate;
        BigDecimal needed = request.incomePerMonth() == null ? null
                : WealthProjection.needed(request.incomePerMonth(), neededRate);
        Integer neededYear = needed == null ? null : WealthProjection.firstYear(points, needed);
        return new ProjectionResponse(start, items, startValue, wealthSuggestion, wealthRate, planSuggestion, planRate,
                monthlySuggestion, monthly, todaysMoney, points, request.wish(), wishYear, request.incomePerMonth(),
                needed, neededYear);
    }

    private static ItemLine line(String key, String name, boolean real, BigDecimal value, HistoricReturn suggestion,
            Map<String, ItemChoice> choices, boolean selectedByDefault, BigDecimal planMonthly) {
        ItemChoice choice = choices.get(key);
        boolean selected = choice == null || choice.selected() == null ? selectedByDefault : choice.selected();
        BigDecimal rate = choice != null && choice.rate() != null ? choice.rate() : suggestion.rate();
        return new ItemLine(key, name, real, value, suggestion.rate(), suggestion.history(), suggestion.capped(),
                suggestion.fallback(), rate, selected, planMonthly);
    }

    /** The mean of the rates weighted by their amounts; null without any weight. */
    private static BigDecimal weighted(List<BigDecimal[]> weights) {
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal[] w : weights) {
            if (w[0].signum() > 0) {
                total = total.add(w[0]);
                sum = sum.add(w[0].multiply(w[1]));
            }
        }
        return total.signum() == 0 ? null : sum.divide(total, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }
}
