package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ExemptionOrderRepository extends JpaRepository<ExemptionOrder, Long> {

    @Query("select o from ExemptionOrder o where o.owner = :owner and o.year = :year")
    List<ExemptionOrder> findOfYear(User owner, int year);

    boolean existsByBank(io.github.mirco104.budget.bankaccount.Bank bank);

    @Query("select o from ExemptionOrder o join fetch o.bank where o.owner = :owner order by o.year, o.id")
    List<ExemptionOrder> findAllOf(User owner);

    @Modifying
    @Query("delete from ExemptionOrder o where o.owner = :owner")
    void deleteByOwner(User owner);
}
