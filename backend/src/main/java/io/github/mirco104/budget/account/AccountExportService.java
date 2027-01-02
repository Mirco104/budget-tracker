package io.github.mirco104.budget.account;

import io.github.mirco104.budget.account.AccountExport.Account;
import io.github.mirco104.budget.account.AccountExport.AdjustmentExport;
import io.github.mirco104.budget.account.AccountExport.BalanceExport;
import io.github.mirco104.budget.account.AccountExport.BankAccountExport;
import io.github.mirco104.budget.account.AccountExport.BankExport;
import io.github.mirco104.budget.account.AccountExport.CategoryExport;
import io.github.mirco104.budget.account.AccountExport.ImportExport;
import io.github.mirco104.budget.account.AccountExport.InvitationExport;
import io.github.mirco104.budget.account.AccountExport.MonthClosingExport;
import io.github.mirco104.budget.account.AccountExport.NotificationExport;
import io.github.mirco104.budget.account.AccountExport.PlannedItemExport;
import io.github.mirco104.budget.account.AccountExport.ReserveAdjustmentExport;
import io.github.mirco104.budget.account.AccountExport.SavingGoalExport;
import io.github.mirco104.budget.account.AccountExport.SignInExport;
import io.github.mirco104.budget.account.AccountExport.TermExport;
import io.github.mirco104.budget.account.AccountExport.TransactionExport;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountRepository;
import io.github.mirco104.budget.bankaccount.BankAccountSource;
import io.github.mirco104.budget.bankaccount.BankAccountSourceRepository;
import io.github.mirco104.budget.bankaccount.BankRepository;
import io.github.mirco104.budget.bankaccount.BankStatementRepository;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.category.CategoryOrder;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.device.DeviceTokenRepository;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.goal.SavingGoalRepository;
import io.github.mirco104.budget.importer.ImportBatchRepository;
import io.github.mirco104.budget.invitation.InvitationRepository;
import io.github.mirco104.budget.notification.DismissedNotificationRepository;
import io.github.mirco104.budget.passkey.PasskeyRepository;
import io.github.mirco104.budget.plan.ItemTerm;
import io.github.mirco104.budget.plan.ItemTermRepository;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.pot.PotAdjustment;
import io.github.mirco104.budget.pot.PotAdjustmentRepository;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserRepository;
import io.github.mirco104.budget.wealth.WealthExporter;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** US16: everything the app stores about the signed-in user, for the export. */
@Service
public class AccountExportService {

    private final CurrentUser currentUser;
    private final UserRepository userRepository;
    private final BankRepository bankRepository;
    private final BankAccountRepository bankAccountRepository;
    private final BankAccountSourceRepository sourceRepository;
    private final BankStatementRepository statementRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;
    private final PlannedItemRepository itemRepository;
    private final ItemTermRepository termRepository;
    private final SavingGoalRepository goalRepository;
    private final PotAdjustmentRepository adjustmentRepository;
    private final ClosedMonthRepository closedMonthRepository;
    private final ImportBatchRepository importBatchRepository;
    private final PasskeyRepository passkeyRepository;
    private final DeviceTokenRepository deviceTokenRepository;
    private final InvitationRepository invitationRepository;
    private final DismissedNotificationRepository dismissedNotificationRepository;
    private final WealthExporter wealthExporter;
    private final Clock clock;

    public AccountExportService(
            CurrentUser currentUser, UserRepository userRepository,
            BankRepository bankRepository, BankAccountRepository bankAccountRepository,
            BankAccountSourceRepository sourceRepository, BankStatementRepository statementRepository,
            CategoryRepository categoryRepository, TransactionRepository transactionRepository,
            PlannedItemRepository itemRepository, ItemTermRepository termRepository,
            SavingGoalRepository goalRepository, PotAdjustmentRepository adjustmentRepository,
            ClosedMonthRepository closedMonthRepository, ImportBatchRepository importBatchRepository,
            PasskeyRepository passkeyRepository, DeviceTokenRepository deviceTokenRepository,
            InvitationRepository invitationRepository, DismissedNotificationRepository dismissedNotificationRepository,
            WealthExporter wealthExporter, Clock clock) {
        this.currentUser = currentUser;
        this.userRepository = userRepository;
        this.bankRepository = bankRepository;
        this.bankAccountRepository = bankAccountRepository;
        this.sourceRepository = sourceRepository;
        this.statementRepository = statementRepository;
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
        this.itemRepository = itemRepository;
        this.termRepository = termRepository;
        this.goalRepository = goalRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.closedMonthRepository = closedMonthRepository;
        this.importBatchRepository = importBatchRepository;
        this.passkeyRepository = passkeyRepository;
        this.deviceTokenRepository = deviceTokenRepository;
        this.invitationRepository = invitationRepository;
        this.dismissedNotificationRepository = dismissedNotificationRepository;
        this.wealthExporter = wealthExporter;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AccountExport export() {
        // US45: all data of the account, so a session from a device token confirms first
        currentUser.requireFullLogin();
        User user = userRepository.findById(currentUser.details().id()).orElseThrow();
        List<PotAdjustment> adjustments = adjustmentRepository.findByOwnerOrderById(user);
        return new AccountExport(
                Instant.now(clock),
                new Account(user.getEmail(), user.getDisplayName(), user.getRole(), user.getCreatedAt(),
                        user.getLastLoginAt(), user.getIstStage(), user.getAutoEntriesFrom(), user.getWealthLevel()),
                bankRepository.findAllOrdered(user).stream()
                        .map(b -> new BankExport(b.getName(), b.getShortName(), b.getColor())).toList(),
                bankAccounts(user), categories(user), transactions(user), plannedItems(user),
                goalRepository.findByOwnerOrderByNameAsc(user).stream()
                        .map(g -> new SavingGoalExport(g.getName(), g.getTargetAmount(), g.getTargetDate(),
                                name(g.getAccount()), g.isArchived(), adjustments.stream()
                                        .filter(a -> a.getSavingGoal() != null && a.getSavingGoal().getId().equals(g.getId()))
                                        .map(AccountExportService::adjustment).toList()))
                        .toList(),
                adjustments.stream().filter(a -> a.getSavingGoal() == null)
                        .map(a -> new ReserveAdjustmentExport(a.getItemKey(), adjustment(a))).toList(),
                closedMonthRepository.findByOwnerOrderByMonth(user).stream()
                        .map(m -> new MonthClosingExport(YearMonth.from(m.getMonth()), m.getAmount(), name(m.getSavingGoal())))
                        .toList(),
                importBatchRepository.findByOwnerOrderByCreatedAtDescIdDesc(user).stream()
                        .map(b -> new ImportExport(b.getProfile(), b.getCreatedAt(), b.getFirstDate(), b.getLastDate(),
                                b.getCount()))
                        .toList(),
                wealthExporter.exportOf(user),
                passkeyRepository.findByOwnerOrderByCreatedAtAscIdAsc(user).stream()
                        .map(p -> new SignInExport(p.getLabel(), p.getCreatedAt(), p.getLastUsedAt())).toList(),
                deviceTokenRepository.findByOwnerOrderByLastUsedAtDescIdDesc(user).stream()
                        .map(d -> new SignInExport(d.getLabel(), d.getCreatedAt(), d.getLastUsedAt())).toList(),
                invitationRepository.findByCreatedByOrderById(user).stream()
                        .map(i -> new InvitationExport(i.getExpiresAt(), i.getUsedAt())).toList(),
                dismissedNotificationRepository.findByOwner(user).stream()
                        .map(n -> new NotificationExport(n.getKey(), n.getValue())).toList());
    }

    private List<BankAccountExport> bankAccounts(User user) {
        Map<Long, List<BalanceExport>> balances = statementRepository.findByOwnerOrderByDateAsc(user).stream()
                .collect(Collectors.groupingBy(s -> s.getAccount().getId(),
                        Collectors.mapping(s -> new BalanceExport(s.getDate(), s.getAmount()), Collectors.toList())));
        Map<Long, List<String>> sources = sourceRepository.findByOwner(user).stream()
                .collect(Collectors.groupingBy(s -> s.getAccount().getId(),
                        Collectors.mapping(BankAccountSource::getSourceKey, Collectors.toList())));
        return bankAccountRepository.findAllOrdered(user).stream()
                .map(a -> new BankAccountExport(a.getName(), a.getIban(), a.getRole(), a.getBankName(), a.getIcon(),
                        a.isDefaultAccount(), a.isArchived(), a.getLowerLimitMode(), a.getLowerLimit(),
                        sources.getOrDefault(a.getId(), List.of()), balances.getOrDefault(a.getId(), List.of())))
                .toList();
    }

    private List<CategoryExport> categories(User user) {
        return categoryRepository.findAllByOwner(user).stream()
                .sorted(CategoryOrder.TREE)
                .map(c -> new CategoryExport(c.getName(), c.getParent() == null ? null : c.getParent().getName(),
                        c.getIcon(), c.isArchived()))
                .toList();
    }

    private List<TransactionExport> transactions(User user) {
        return transactionRepository.findByOwnerOrderByDateAscIdAsc(user).stream()
                .map(t -> new TransactionExport(t.getDate(), t.getAmount(), t.getDescription(), path(t.getCategory()),
                        t.getAccount().getName(), t.isTransfer(),
                        t.getTransferPeer() == null ? null : t.getTransferPeer().getAccount().getName(),
                        t.isSaving(), t.getSavingWithdrawal(), t.isAuto(), name(t.getSavingGoal()), t.getReserveItemKey(),
                        t.isNoReserve(), t.getPotPaid(), t.getCounterparty(), t.getCounterpartyIban(), t.getBankCategory(),
                        t.getAsset() == null ? null : t.getAsset().getName(), t.getUnits()))
                .toList();
    }

    private List<PlannedItemExport> plannedItems(User user) {
        Map<UUID, List<TermExport>> terms = termRepository.findByOwner(user).stream()
                .sorted(Comparator.comparing(ItemTerm::getTermDate))
                .collect(Collectors.groupingBy(ItemTerm::getItemKey, Collectors.mapping(
                        t -> new TermExport(t.getTermDate(), t.getTransaction() != null, t.isSkipped()),
                        Collectors.toList())));
        return itemRepository.findAllOf(user).stream()
                .map(i -> new PlannedItemExport(i.getItemKey(), i.getName(), i.getAmount(), i.isSaving(),
                        path(i.getCategory()), i.getAccount().getName(), name(i.getTargetAccount()),
                        name(i.getSavingGoal()), i.getReserveMode(), name(i.getReserveAccount()), i.getRhythmUnit(),
                        i.getRhythmCount(), i.getAnchorDate(), i.getEntryMode(), i.isWorkdaysOnly(), i.getValidFrom(),
                        i.getValidTo(), terms.getOrDefault(i.getItemKey(), List.of())))
                .toList();
    }

    private static AdjustmentExport adjustment(PotAdjustment a) {
        return new AdjustmentExport(a.getDate(), a.getKind(), a.getAmount(), a.getPendingStand());
    }

    private static String path(Category category) {
        return category == null ? null : category.getPath();
    }

    private static String name(BankAccount account) {
        return account == null ? null : account.getName();
    }

    private static String name(SavingGoal goal) {
        return goal == null ? null : goal.getName();
    }
}
