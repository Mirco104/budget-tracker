package io.github.mirco104.budget.bankaccount;

import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.closing.LeftoverMoveRepository;
import io.github.mirco104.budget.goal.SavingGoalRepository;
import io.github.mirco104.budget.notification.DismissedNotificationRepository;
import io.github.mirco104.budget.notification.NotificationService;
import io.github.mirco104.budget.plan.ItemTermRepository;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Bank accounts of the signed-in user (R15, R26, US30). */
@Service
public class BankAccountService {

    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;
    private final PlannedItemRepository itemRepository;
    private final BankStatementRepository statementRepository;
    private final BankAccountSourceRepository sourceRepository;
    private final CurrentUser currentUser;
    private final DismissedNotificationRepository dismissedRepository;
    private final ItemTermRepository termRepository;
    private final SavingGoalRepository goalRepository;
    private final LeftoverMoveRepository leftoverMoveRepository;
    private final io.github.mirco104.budget.wealth.SecurityTradeRepository tradeRepository;
    private final BankService bankService;
    private final io.github.mirco104.budget.wealth.DepotValueRepository depotValueRepository;
    private final io.github.mirco104.budget.wealth.DepotMerge depotMerge;

    public BankAccountService(
            BankAccountRepository bankAccountRepository, TransactionRepository transactionRepository,
            PlannedItemRepository itemRepository, BankStatementRepository statementRepository, BankAccountSourceRepository sourceRepository,
            CurrentUser currentUser, DismissedNotificationRepository dismissedRepository,
            ItemTermRepository termRepository, SavingGoalRepository goalRepository,
            LeftoverMoveRepository leftoverMoveRepository,
            io.github.mirco104.budget.wealth.SecurityTradeRepository tradeRepository, BankService bankService,
            io.github.mirco104.budget.wealth.DepotValueRepository depotValueRepository,
            io.github.mirco104.budget.wealth.DepotMerge depotMerge) {
        this.depotMerge = depotMerge;
        this.depotValueRepository = depotValueRepository;
        this.tradeRepository = tradeRepository;
        this.bankService = bankService;
        this.goalRepository = goalRepository;
        this.leftoverMoveRepository = leftoverMoveRepository;
        this.termRepository = termRepository;
        this.dismissedRepository = dismissedRepository;
        this.sourceRepository = sourceRepository;
        this.bankAccountRepository = bankAccountRepository;
        this.transactionRepository = transactionRepository;
        this.itemRepository = itemRepository;
        this.statementRepository = statementRepository;
        this.currentUser = currentUser;
    }

    /** The default account first, then by name. */
    @Transactional(readOnly = true)
    public List<BankAccountResponse> findAll() {
        return findAllOrdered().stream()
                .map(account -> BankAccountResponse.from(account, isUsed(account)))
                .toList();
    }

    /** The user's accounts as entities, default first. */
    @Transactional(readOnly = true)
    public List<BankAccount> findAllOrdered() {
        return bankAccountRepository.findAllOrdered(currentUser.get());
    }

    @Transactional
    public BankAccountResponse create(CreateBankAccountRequest request) {
        BankAccount account = create(request.name(), request.iban());
        if (request.role() != null) {
            account.setRole(request.role());
            // P12: a savings or depot account starts without a lower limit, an everyday one with 0 €
            if (request.role() != AccountRole.EVERYDAY) {
                account.setLowerLimit(LowerLimitMode.OFF, null);
            }
        }
        account.setBank(bankOf(request.bankId(), request.newBank()));
        return BankAccountResponse.from(account, false);
    }

    /** A new account that is not the default one; 409 for a name or IBAN the user already has (R26). */
    @Transactional
    public BankAccount create(String rawName, String rawIban) {
        String name = rawName.trim();
        String iban = checkedIban(rawIban, null);
        checkName(name, null);
        return bankAccountRepository.save(new BankAccount(currentUser.get(), name, iban, false));
    }

    /**
     * Renames, changes the IBAN, archives and makes an account the default one (R26). The default account cannot be
     * archived, and it stops being the default only when another account becomes it (409).
     */
    @Transactional
    public BankAccountResponse update(long id, UpdateBankAccountRequest request) {
        BankAccount account = find(id);
        String name = request.name().trim();
        String iban = checkedIban(request.iban(), id);
        checkName(name, id);
        boolean makeDefault = request.defaultAccount();
        if (account.isDefaultAccount() && !makeDefault) {
            throw new ConflictException("Lege ein anderes Konto als Standardkonto fest.");
        }
        if (makeDefault && request.archived()) {
            throw new ConflictException("Das Standardkonto kann nicht archiviert werden.");
        }
        if (makeDefault && !account.isDefaultAccount()) {
            bankAccountRepository.findByOwnerAndDefaultAccountTrue(currentUser.get())
                    .ifPresent(previous -> previous.setDefaultAccount(false));
            account.setDefaultAccount(true);
        }
        account.update(name, iban, request.archived());
        if (request.role() != null) {
            account.setRole(request.role());
        }
        account.setBank(bankOf(request.bankId(), request.newBank()));
        return BankAccountResponse.from(account, isUsed(account));
    }

    /** R26: only an account without transactions and planned items can be deleted, never the default account. */
    @Transactional
    public void delete(long id) {
        BankAccount account = find(id);
        if (account.isDefaultAccount()) {
            throw new ConflictException("Das Standardkonto kann nicht gelöscht werden.");
        }
        if (isUsed(account)) {
            throw new ConflictException(
                    "Auf diesem Konto gibt es Buchungen. Das Konto kann nur archiviert werden.");
        }
        transactionRepository.settlePotAccount(account);
        sourceRepository.deleteByAccount(account);
        // Ticket #145: a goal on the account stays, without account; so does a reserve linked to it (P8)
        goalRepository.clearAccount(account);
        itemRepository.clearReserveAccount(account);
        itemRepository.clearTargetAccount(account);
        // 27h: the dismissed lower limit notification of the account goes with it
        dismissedRepository.deleteByOwnerAndKey(currentUser.get(), NotificationService.LIMIT_PREFIX + id);
        bankAccountRepository.deleteById(id);
    }

    /**
     * Ticket #139 (R26): merges the account into the target account, e.g. the default "Girokonto" into the imported
     * bank account. Transfers between the two (both sides) are deleted, since they would be transfers on one account;
     * a term they fulfilled keeps its row without a booking. All other bookings, the planned items, the reserve pots
     * linked to the account and the import sources (R30) move to the target. The balances of the merged account go,
     * the target keeps its own (P11). A default account hands that over to the target. Then the account is deleted.
     * 404 for an unknown or another user's account, 400 on field targetId for the same, an unknown, another user's
     * or an archived target.
     */
    @Transactional
    public MergeBankAccountResponse merge(long id, long targetId) {
        BankAccount source = find(id);
        if (targetId == id) {
            throw new InvalidFieldException("targetId", "Bitte ein anderes Konto wählen.");
        }
        BankAccount target = bankAccountRepository.findByIdAndOwner(targetId, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException("targetId", "Das Zielkonto existiert nicht."));
        if (target.isArchived()) {
            throw new InvalidFieldException("targetId", "Ein archiviertes Konto kann nichts übernehmen.");
        }
        boolean wasDefault = source.isDefaultAccount();

        java.util.Set<Long> transfers = new java.util.HashSet<>(transactionRepository.findTransferIdsBetween(source, target));
        transfers.addAll(transactionRepository.findTransferIdsBetween(target, source));
        if (!transfers.isEmpty()) {
            termRepository.unlinkTransactions(transfers);
            transactionRepository.unpair(transfers);
            transactionRepository.deleteByIds(transfers);
        }
        int moved = transactionRepository.moveAccount(source, target);
        transactionRepository.movePotAccount(source, target);
        leftoverMoveRepository.moveAccount(id, targetId);
        itemRepository.moveAccount(source, target);
        itemRepository.moveReserveAccount(source, target);
        itemRepository.moveTargetAccount(source, target);
        itemRepository.clearTargetOnItself(target);
        goalRepository.moveAccount(source, target);
        // Section 28: the assets of a merged depot move to the target
        depotMerge.merge(source, target);
        sourceRepository.moveAccount(source, target);
        statementRepository.deleteByAccount(source);
        dismissedRepository.deleteByOwnerAndKey(currentUser.get(), NotificationService.LIMIT_PREFIX + id);
        bankAccountRepository.deleteNow(id);

        // The bulk statements cleared the persistence context, so the target is loaded again
        BankAccount merged = find(targetId);
        if (wasDefault) {
            merged.setDefaultAccount(true);
        }
        return new MergeBankAccountResponse(BankAccountResponse.from(merged, isUsed(merged)), moved,
                transfers.size() / 2);
    }

    /**
     * The account for a booking: the default account without an id, else the user's account with it; 400 on field
     * accountId if it is unknown or another user's (R15). Archived accounts stay bookable, so existing entries can be
     * edited (like categories, US10).
     */
    @Transactional(readOnly = true)
    public BankAccount findBookable(Long accountId) {
        User owner = currentUser.get();
        if (accountId == null) {
            return bankAccountRepository.findByOwnerAndDefaultAccountTrue(owner).orElseThrow();
        }
        return bankAccountRepository.findByIdAndOwner(accountId, owner)
                .orElseThrow(() -> new InvalidFieldException("accountId", "Das Konto existiert nicht."));
    }

    // Another user's account is 404 like an unknown one (R15)
    private BankAccount find(long id) {
        return bankAccountRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Konto " + id + " wurde nicht gefunden."));
    }

    // Decision 130: in the transaction of the account, so a new bank never stays without it
    private Bank bankOf(Long bankId, String newBank) {
        return newBank == null || newBank.isBlank() ? bankService.reference(bankId, "bankId") : bankService.named(newBank);
    }

    private boolean isUsed(BankAccount account) {
        return transactionRepository.existsByAccountId(account.getId())
                || itemRepository.existsByAccountId(account.getId())
                || statementRepository.existsByAccountId(account.getId())
                // Section 28 (R56): a depot with assets is in use
                || tradeRepository.existsByDepot(account) || depotValueRepository.existsByAccount(account);
    }

    private void checkName(String name, Long id) {
        if (bankAccountRepository.existsByOwnerAndNameIgnoreCaseAndIdNot(currentUser.get(), name, id == null ? -1 : id)) {
            throw new ConflictException("Ein Konto mit dem Namen \"" + name + "\" gibt es schon.");
        }
    }

    // R26: 400 on field iban if it is invalid, 409 if another account of the user has it
    private String checkedIban(String value, Long id) {
        String iban = Iban.normalize(value);
        if (iban == null) {
            return null;
        }
        if (!Iban.isValid(iban)) {
            throw new InvalidFieldException("iban", "Die IBAN ist ungültig.");
        }
        if (bankAccountRepository.existsByOwnerAndIbanAndIdNot(currentUser.get(), iban, id == null ? -1 : id)) {
            throw new ConflictException("Ein Konto mit dieser IBAN gibt es schon.");
        }
        return iban;
    }
}
