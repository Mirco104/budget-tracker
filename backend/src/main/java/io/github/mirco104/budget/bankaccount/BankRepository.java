package io.github.mirco104.budget.bankaccount;

import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Every query is scoped to the owner (R15). */
public interface BankRepository extends JpaRepository<Bank, Long> {

    @Query("select b from Bank b where b.owner = :owner order by lower(b.name), b.id")
    List<Bank> findAllOrdered(User owner);

    Optional<Bank> findByIdAndOwner(Long id, User owner);

    Optional<Bank> findFirstByOwnerAndNameIgnoreCase(User owner, String name);

    /** US16: deleting a user; accounts and exemption orders must be gone first. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Bank b where b.owner = :owner")
    void deleteByOwner(User owner);
}
