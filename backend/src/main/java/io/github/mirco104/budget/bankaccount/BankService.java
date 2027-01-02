package io.github.mirco104.budget.bankaccount;

import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.wealth.ExemptionOrderRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decision 130 (R67): the banks of the signed-in user. A name is unique per user, case ignored; a second one with the
 * same name is 409 with the existing bank. A bank an account or exemption order refers to cannot be deleted (409).
 */
@Service
public class BankService {

    private final BankRepository bankRepository;
    private final BankAccountRepository accountRepository;
    private final ExemptionOrderRepository orderRepository;
    private final CurrentUser currentUser;

    public BankService(BankRepository bankRepository, BankAccountRepository accountRepository,
            ExemptionOrderRepository orderRepository, CurrentUser currentUser) {
        this.bankRepository = bankRepository;
        this.accountRepository = accountRepository;
        this.orderRepository = orderRepository;
        this.currentUser = currentUser;
    }

    @Transactional(readOnly = true)
    public List<BankResponse> findAll() {
        return bankRepository.findAllOrdered(currentUser.get()).stream().map(this::response).toList();
    }

    @Transactional
    public BankResponse create(BankRequest request) {
        User owner = currentUser.get();
        String name = request.name().trim();
        checkName(owner, name, null);
        Bank bank = newBank(owner, name);
        mark(bank, request);
        return response(bankRepository.save(bank));
    }

    @Transactional
    public BankResponse update(long id, BankRequest request) {
        Bank bank = find(id);
        String name = request.name().trim();
        checkName(currentUser.get(), name, id);
        bank.setName(name);
        mark(bank, request);
        return response(bank);
    }

    @Transactional
    public void delete(long id) {
        Bank bank = find(id);
        if (used(bank)) {
            throw new ConflictException("Ein Konto oder Freistellungsauftrag gehört zu dieser Bank.");
        }
        bankRepository.delete(bank);
    }

    /** A bank of the user from a request body; another user's or an unknown one is 400 on the field. */
    @Transactional(readOnly = true)
    public Bank reference(Long id, String field) {
        if (id == null) {
            return null;
        }
        return bankRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new InvalidFieldException(field, "Die Bank existiert nicht."));
    }

    /** The user's bank with the name, case ignored; a new one when there is none. */
    @Transactional
    public Bank named(String rawName) {
        User owner = currentUser.get();
        String name = rawName.trim();
        return bankRepository.findFirstByOwnerAndNameIgnoreCase(owner, name)
                .orElseGet(() -> bankRepository.save(newBank(owner, name)));
    }

    // R112: every new bank gets a color of its own as long as there is one
    private Bank newBank(User owner, String name) {
        return new Bank(owner, name,
                BankMark.nextColor(bankRepository.findAllOrdered(owner).stream().map(Bank::getColor).toList()));
    }

    private static void mark(Bank bank, BankRequest request) {
        if (request.shortName() != null) {
            bank.setShortName(request.shortName().trim());
        }
        if (request.color() != null) {
            bank.setColor(request.color());
        }
    }

    private Bank find(long id) {
        return bankRepository.findByIdAndOwner(id, currentUser.get())
                .orElseThrow(() -> new NotFoundException("Bank " + id + " wurde nicht gefunden."));
    }

    private void checkName(User owner, String name, Long id) {
        bankRepository.findFirstByOwnerAndNameIgnoreCase(owner, name)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new ConflictException("Die Bank \"" + existing.getName() + "\" gibt es schon.", existing.getId());
                });
    }

    private boolean used(Bank bank) {
        return accountRepository.existsByBank(bank) || orderRepository.existsByBank(bank);
    }

    private BankResponse response(Bank bank) {
        return new BankResponse(bank.getId(), bank.getName(), bank.getShortName(), bank.getColor(), used(bank));
    }
}
