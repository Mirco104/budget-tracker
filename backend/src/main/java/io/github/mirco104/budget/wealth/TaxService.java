package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountRepository;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R67: allowance, exemption orders per bank and year with the estimate or the value from the broker. */
@Service
public class TaxService {

    /** The Sparer-Pauschbetrag of a single person, the default until the user sets another. */
    public static final BigDecimal DEFAULT_ALLOWANCE = new BigDecimal("1000.00");

    private final TaxAllowanceRepository allowanceRepository;
    private final ExemptionOrderRepository orderRepository;
    private final BankAccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final AssetRepository assetRepository;
    private final SecurityTradeRepository tradeRepository;
    private final CurrentUser currentUser;

    public TaxService(TaxAllowanceRepository allowanceRepository, ExemptionOrderRepository orderRepository,
            BankAccountRepository accountRepository, TransactionRepository transactionRepository,
            AssetRepository assetRepository, SecurityTradeRepository tradeRepository, CurrentUser currentUser) {
        this.allowanceRepository = allowanceRepository;
        this.orderRepository = orderRepository;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.assetRepository = assetRepository;
        this.tradeRepository = tradeRepository;
        this.currentUser = currentUser;
    }

    public record TaxResponse(int year, BigDecimal allowance, List<AllowanceEstimate.Bank> banks, BigDecimal orders,
            boolean aboveAllowance, boolean accountsWithoutBank) {
    }

    public record OrderRequest(@NotBlank(message = "Bitte die Bank angeben.") String bank,
            @PositiveOrZero(message = "Der Auftrag darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Höchstens 2 Nachkommastellen.") BigDecimal amount,
            @PositiveOrZero(message = "Der Wert darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Höchstens 2 Nachkommastellen.") BigDecimal brokerUsed,
            LocalDate brokerDate) {
    }

    public record TaxRequest(@NotNull(message = "Bitte den Pauschbetrag eintragen.")
            @PositiveOrZero(message = "Der Pauschbetrag darf nicht negativ sein.")
            @Digits(integer = 17, fraction = 2, message = "Höchstens 2 Nachkommastellen.") BigDecimal allowance,
            @NotNull List<@Valid OrderRequest> orders) {
    }

    @Transactional(readOnly = true)
    public TaxResponse year(int year) {
        check(year);
        User owner = currentUser.get();
        BigDecimal allowance = allowanceRepository.find(owner, year).map(TaxAllowance::getAmount).orElse(DEFAULT_ALLOWANCE);
        List<BankAccount> accounts = accountRepository.findAllOrdered(owner).stream().filter(a -> !a.isArchived()).toList();
        Map<String, ExemptionOrder> orders = orderRepository.findOfYear(owner, year).stream()
                .collect(Collectors.toMap(ExemptionOrder::getBank, o -> o));
        TreeSet<String> names = accounts.stream().map(BankAccount::getBank).filter(b -> b != null)
                .collect(Collectors.toCollection(TreeSet::new));
        names.addAll(orders.keySet());

        LocalDate from = LocalDate.of(year, 1, 1);
        LocalDate to = LocalDate.of(year, 12, 31);
        Map<String, BigDecimal> income = new HashMap<>();
        for (Transaction t : transactionRepository.findWealthIncomeBetween(owner, from, to)) {
            String bank = t.getAccount().getBank();
            if (bank != null) {
                income.merge(bank, t.getAmount(), BigDecimal::add);
            }
        }
        Map<String, BigDecimal> gains = new HashMap<>();
        for (Asset asset : assetRepository.findByOwnerOrderByNameAsc(owner)) {
            // Decision 127: a position per depot; its bank is the bank of the depot
            Map<io.github.mirco104.budget.bankaccount.BankAccount, List<Holdings.Trade>> byDepot = new java.util.LinkedHashMap<>();
            for (SecurityTrade trade : tradeRepository.findByAssetOrderByDateAscIdAsc(asset)) {
                byDepot.computeIfAbsent(trade.getDepot(), d -> new ArrayList<>()).add(trade.toTrade());
            }
            for (Map.Entry<io.github.mirco104.budget.bankaccount.BankAccount, List<Holdings.Trade>> entry : byDepot.entrySet()) {
                String bank = entry.getKey().getBank();
                if (bank == null) {
                    continue;
                }
                List<Holdings.Trade> trades = entry.getValue();
                // K3: the gain of the sales of the year at average cost
                BigDecimal gain = Holdings.of(trades, to).realized().subtract(Holdings.of(trades, from.minusDays(1)).realized());
                gains.merge(bank, gain, BigDecimal::add);
            }
        }

        List<AllowanceEstimate.Bank> banks = new ArrayList<>();
        for (String name : names) {
            ExemptionOrder order = orders.get(name);
            banks.add(AllowanceEstimate.bank(name, order == null ? null : order.getAmount(),
                    income.getOrDefault(name, BigDecimal.ZERO), gains.getOrDefault(name, BigDecimal.ZERO),
                    order == null ? null : order.getBrokerUsed(), order == null ? null : order.getBrokerDate()));
        }
        boolean withoutBank = accounts.stream().anyMatch(a -> a.getBank() == null
                && a.getRole() != io.github.mirco104.budget.bankaccount.AccountRole.EVERYDAY);
        return new TaxResponse(year, allowance.setScale(2, RoundingMode.HALF_UP), banks, AllowanceEstimate.orders(banks),
                AllowanceEstimate.aboveAllowance(banks, allowance), withoutBank);
    }

    @Transactional
    public TaxResponse save(int year, TaxRequest request) {
        check(year);
        User owner = currentUser.get();
        allowanceRepository.find(owner, year).ifPresentOrElse(a -> a.setAmount(request.allowance()),
                () -> allowanceRepository.save(new TaxAllowance(owner, year, request.allowance())));
        Map<String, ExemptionOrder> orders = orderRepository.findOfYear(owner, year).stream()
                .collect(Collectors.toMap(ExemptionOrder::getBank, o -> o));
        for (OrderRequest o : request.orders()) {
            String bank = o.bank().trim();
            if (bank.length() > 50) {
                throw new InvalidFieldException("orders", "Die Bank darf höchstens 50 Zeichen haben.");
            }
            if (o.brokerUsed() != null && o.brokerDate() == null) {
                throw new InvalidFieldException("orders", "Bitte das Datum des Werts aus dem Broker angeben.");
            }
            ExemptionOrder order = orders.computeIfAbsent(bank, b -> orderRepository.save(new ExemptionOrder(owner, year, b)));
            order.update(o.amount(), o.brokerUsed(), o.brokerDate());
        }
        orderRepository.flush();
        return year(year);
    }

    private static void check(int year) {
        if (year < 2000 || year > 2100) {
            throw new io.github.mirco104.budget.common.NotFoundException("Jahr " + year + " wurde nicht gefunden.");
        }
    }
}
