package io.github.mirco104.budget.account;

import io.github.mirco104.budget.pot.PotAdjustment;
import io.github.mirco104.budget.pot.PotAdjustmentRepository;
import io.github.mirco104.budget.account.AccountExport.Account;
import io.github.mirco104.budget.account.AccountExport.AdjustmentExport;
import io.github.mirco104.budget.account.AccountExport.BankAccountExport;
import io.github.mirco104.budget.account.AccountExport.SavingGoalExport;
import io.github.mirco104.budget.account.AccountExport.CategoryExport;
import io.github.mirco104.budget.account.AccountExport.TransactionExport;
import io.github.mirco104.budget.bankaccount.BankAccountRepository;
import io.github.mirco104.budget.bankaccount.BankAccountSourceRepository;
import io.github.mirco104.budget.importer.ImportBatchRepository;
import io.github.mirco104.budget.category.CategoryOrder;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.account.AccountExport.PlannedItemExport;
import io.github.mirco104.budget.account.AccountExport.TermExport;
import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.plan.ItemTerm;
import io.github.mirco104.budget.plan.ItemTermRepository;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.invitation.InvitationRepository;
import io.github.mirco104.budget.passwordreset.PasswordResetRepository;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.Role;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserRepository;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** US16: change display name, e-mail and password, export all own data, delete the account with all data. */
@Service
public class AccountService {

    private final CurrentUser currentUser;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;
    private final PlannedItemRepository itemRepository;
    private final ItemTermRepository termRepository;
    private final io.github.mirco104.budget.goal.SavingGoalRepository goalRepository;
    private final io.github.mirco104.budget.bankaccount.BankStatementRepository statementRepository;
    private final InvitationRepository invitationRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final BankAccountRepository bankAccountRepository;
    private final io.github.mirco104.budget.bankaccount.BankRepository bankRepository;
    private final BankAccountSourceRepository sourceRepository;
    private final ImportBatchRepository importBatchRepository;
    private final Clock clock;
    private final io.github.mirco104.budget.passkey.PasskeyRepository passkeyRepository;
    private final io.github.mirco104.budget.device.DeviceTokenRepository deviceTokenRepository;
    private final io.github.mirco104.budget.device.DeviceTokenService deviceTokenService;
    private final io.github.mirco104.budget.wealth.WealthCleanup wealthCleanup;
    private final PotAdjustmentRepository adjustmentRepository;

    // 27h: the month closings and the dismissed notifications of the bell
    private final io.github.mirco104.budget.closing.ClosedMonthRepository closedMonthRepository;
    private final io.github.mirco104.budget.closing.LeftoverMoveRepository leftoverMoveRepository;
    private final io.github.mirco104.budget.notification.DismissedNotificationRepository dismissedNotificationRepository;

    public AccountService(
            CurrentUser currentUser, UserRepository userRepository, PasswordEncoder passwordEncoder,
            CategoryRepository categoryRepository,
            TransactionRepository transactionRepository, PlannedItemRepository itemRepository,
            ItemTermRepository termRepository, io.github.mirco104.budget.goal.SavingGoalRepository goalRepository,
            io.github.mirco104.budget.bankaccount.BankStatementRepository statementRepository,
            InvitationRepository invitationRepository,
            BankAccountRepository bankAccountRepository, BankAccountSourceRepository sourceRepository,
            ImportBatchRepository importBatchRepository, PasswordResetRepository passwordResetRepository,
            Clock clock, io.github.mirco104.budget.closing.ClosedMonthRepository closedMonthRepository,
            io.github.mirco104.budget.closing.LeftoverMoveRepository leftoverMoveRepository,
            io.github.mirco104.budget.notification.DismissedNotificationRepository dismissedNotificationRepository,
            io.github.mirco104.budget.passkey.PasskeyRepository passkeyRepository,
            io.github.mirco104.budget.device.DeviceTokenRepository deviceTokenRepository,
            io.github.mirco104.budget.device.DeviceTokenService deviceTokenService,
            io.github.mirco104.budget.wealth.WealthCleanup wealthCleanup,
            io.github.mirco104.budget.bankaccount.BankRepository bankRepository,
            PotAdjustmentRepository adjustmentRepository) {
        this.adjustmentRepository = adjustmentRepository;
        this.wealthCleanup = wealthCleanup;
        this.bankRepository = bankRepository;
        this.passkeyRepository = passkeyRepository;
        this.deviceTokenRepository = deviceTokenRepository;
        this.deviceTokenService = deviceTokenService;
        this.closedMonthRepository = closedMonthRepository;
        this.leftoverMoveRepository = leftoverMoveRepository;
        this.dismissedNotificationRepository = dismissedNotificationRepository;
        this.passwordResetRepository = passwordResetRepository;
        this.bankAccountRepository = bankAccountRepository;
        this.sourceRepository = sourceRepository;
        this.importBatchRepository = importBatchRepository;
        this.currentUser = currentUser;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
        this.itemRepository = itemRepository;
        this.termRepository = termRepository;
        this.goalRepository = goalRepository;
        this.statementRepository = statementRepository;
        this.invitationRepository = invitationRepository;
        this.clock = clock;
    }

    /**
     * 400 on currentPassword if it is wrong, on newPassword if it is shorter than 12 characters. Signs out every other
     * device and session (US45); this one stays.
     */
    @Transactional
    public void changePassword(ChangePasswordRequest request, jakarta.servlet.http.HttpSession session) {
        User user = signedInUser();
        checkPassword(user, request.currentPassword(), "currentPassword");
        if (request.newPassword().length() < UserService.MIN_PASSWORD_LENGTH) {
            throw new InvalidFieldException("newPassword",
                    "Das Passwort muss mindestens " + UserService.MIN_PASSWORD_LENGTH + " Zeichen haben.");
        }
        user.changePasswordHash(passwordEncoder.encode(request.newPassword()));
        deviceTokenService.signOutOthers(user, session);
    }

    /** R35: a new stage only changes what the app shows, never data. */
    @Transactional
    public User changeStage(ChangeStageRequest request) {
        User user = signedInUser();
        int from = user.getIstStage();
        int to = request.stage();
        // Decision 90: leaving stage 1 enters income and fixed costs automatically when asked, from the chosen day on
        if (from == 1 && to > 1 && Boolean.TRUE.equals(request.autoEntries())) {
            for (io.github.mirco104.budget.plan.PlannedItem item : itemRepository.findAllOf(user)) {
                if (item.isSaving()) {
                    item.changeEntryMode(io.github.mirco104.budget.plan.EntryMode.TICK);
                } else if (item.schedule() != null) {
                    item.changeEntryMode(io.github.mirco104.budget.plan.EntryMode.AUTO);
                }
            }
            user.changeAutoEntriesFrom(request.entriesFrom() != null ? request.entriesFrom() : LocalDate.now(clock));
        }
        // Decision 89, 90: in stage 1 the app enters nothing, so every item is entered by hand
        if (to == 1 && from != 1) {
            itemRepository.findAllOf(user)
                    .forEach(item -> item.changeEntryMode(io.github.mirco104.budget.plan.EntryMode.MANUAL));
        }
        user.changeIstStage(to);
        return user;
    }

    @Transactional
    public User changeSetup(ChangeSetupRequest request) {
        User user = signedInUser();
        user.changeSetupDone(request.done());
        return user;
    }

    /** R71: the precision only changes what the app asks for, shows and counts from (R76), never data. */
    @Transactional
    public User changeWealthLevel(ChangeWealthLevelRequest request) {
        User user = signedInUser();
        user.changeWealthLevel(request.level());
        return user;
    }

    /** R85: the setup of the wealth part is done or starts again. */
    @Transactional
    public User changeWealthSetup(ChangeSetupRequest request) {
        User user = signedInUser();
        user.changeWealthSetupDone(request.done());
        return user;
    }

    @Transactional
    public User changeDisplayName(ChangeDisplayNameRequest request) {
        User user = signedInUser();
        user.changeDisplayName(request.displayName().trim());
        return user;
    }

    /**
     * 400 on password if it is wrong, 409 if another account has the e-mail (ignoring case) and for the system admin,
     * whose e-mail only ADMIN_EMAIL sets (US25).
     */
    @Transactional
    public User changeEmail(ChangeEmailRequest request) {
        User user = signedInUser();
        if (user.getRole() == Role.SYSTEM_ADMIN) {
            throw new ConflictException("Die E-Mail des Systemadmins wird über ADMIN_EMAIL festgelegt.");
        }
        checkPassword(user, request.password(), "password");
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        userRepository.findByEmail(email)
                .filter(other -> !other.getId().equals(user.getId()))
                .ifPresent(other -> {
                    throw new ConflictException("Diese E-Mail-Adresse ist schon registriert.");
                });
        user.changeEmail(email);
        return user;
    }

    @Transactional(readOnly = true)
    public AccountExport export() {
        // US45: all data of the account, so a session from a device token confirms first
        currentUser.requireFullLogin();
        User user = signedInUser();
        List<BankAccountExport> bankAccounts = bankAccountRepository.findAllOrdered(user).stream()
                .map(a -> new BankAccountExport(a.getName(), a.getIban(), a.isDefaultAccount(), a.isArchived()))
                .toList();
        List<CategoryExport> categories = categoryRepository.findAllByOwner(user).stream()
                .sorted(CategoryOrder.TREE)
                .map(category -> new CategoryExport(category.getName(),
                        category.getParent() == null ? null : category.getParent().getName(), category.isArchived()))
                .toList();
        List<TransactionExport> transactions = transactionRepository.findByOwnerOrderByDateAscIdAsc(user).stream()
                .map(t -> new TransactionExport(t.getDate(), t.getAmount(), t.getDescription(),
                        t.getCategory() == null ? null : t.getCategory().getPath(), t.getAccount().getName(),
                        t.isTransfer(), t.isAuto(), t.getCounterparty(), t.getBankCategory()))
                .toList();
        Map<java.util.UUID, List<TermExport>> terms = termRepository.findByOwner(user).stream()
                .sorted(java.util.Comparator.comparing(ItemTerm::getTermDate))
                .collect(Collectors.groupingBy(ItemTerm::getItemKey, Collectors.mapping(
                        t -> new TermExport(t.getTermDate(), t.getTransaction() != null, t.isSkipped()),
                        Collectors.toList())));
        List<PlannedItemExport> items = itemRepository.findAllOf(user).stream()
                .map(i -> new PlannedItemExport(i.getItemKey(), i.getName(), i.getAmount(), i.isSaving(),
                        i.getCategory() == null ? null : i.getCategory().getPath(), i.getAccount().getName(),
                        i.getRhythmUnit(), i.getRhythmCount(), i.getAnchorDate(), i.getEntryMode(), i.isWorkdaysOnly(),
                        i.getValidFrom(), i.getValidTo(), terms.getOrDefault(i.getItemKey(), List.of())))
                .toList();
        List<PotAdjustment> adjustments = adjustmentRepository.findByOwnerOrderById(user);
        List<SavingGoalExport> goals = goalRepository.findByOwnerOrderByNameAsc(user).stream()
                .map(g -> new SavingGoalExport(g.getName(), g.getTargetAmount(), g.getTargetDate(),
                        g.getAccount() == null ? null : g.getAccount().getName(), g.isArchived(),
                        adjustments.stream().filter(a -> a.getSavingGoal() != null
                                        && a.getSavingGoal().getId().equals(g.getId()) && a.getAmount() != null)
                                .map(a -> new AdjustmentExport(a.getDate(), a.getKind(), a.getAmount())).toList()))
                .toList();
        return new AccountExport(
                Instant.now(clock),
                new Account(user.getEmail(), user.getDisplayName(), user.getRole(), user.getCreatedAt()),
                bankAccounts,
                categories, transactions, items, goals);
    }

    /** Afterwards no data of the user exists any more (US16). The caller ends the session. */
    @Transactional
    public void delete(DeleteAccountRequest request) {
        User user = signedInUser();
        checkPassword(user, request.password(), "password");
        // There is always one system admin (US25)
        if (user.getRole() == Role.SYSTEM_ADMIN) {
            throw new ConflictException("Der Systemadmin kann sein Konto nicht löschen.");
        }
        // Section 28: the wealth part before the accounts and bookings it refers to
        wealthCleanup.deleteAllOf(user);
        dismissedNotificationRepository.deleteByOwner(user);
        closedMonthRepository.deleteByOwner(user);
        leftoverMoveRepository.deleteByOwner(user);
        termRepository.deleteByOwner(user);
        itemRepository.deleteByOwner(user);
        transactionRepository.deleteByOwner(user);
        adjustmentRepository.deleteByOwner(user);
        goalRepository.deleteByOwner(user);
        statementRepository.deleteByOwner(user);
        transactionRepository.deleteByOwner(user);
        importBatchRepository.deleteByOwner(user);
        categoryRepository.deleteByOwner(user);
        sourceRepository.deleteByOwner(user);
        bankAccountRepository.deleteByOwner(user);
        bankRepository.deleteByOwner(user);
        invitationRepository.deleteByCreatedBy(user);
        passwordResetRepository.deleteByUserOrCreatedBy(user);
        passkeyRepository.deleteByOwner(user);
        deviceTokenRepository.deleteByOwner(user);
        // The bulk deletes cleared the persistence context, so the user is removed by id
        userRepository.deleteById(user.getId());
    }

    private User signedInUser() {
        return userRepository.findById(currentUser.details().id()).orElseThrow();
    }

    private void checkPassword(User user, String password, String field) {
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new InvalidFieldException(field, "Das Passwort ist falsch.");
        }
    }
}
