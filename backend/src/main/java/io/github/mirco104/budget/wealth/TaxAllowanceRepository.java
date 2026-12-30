package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface TaxAllowanceRepository extends JpaRepository<TaxAllowance, TaxAllowance.Key> {

    @Query("select a from TaxAllowance a where a.owner = :owner and a.year = :year")
    Optional<TaxAllowance> find(User owner, int year);

    @Query("select a from TaxAllowance a where a.owner = :owner order by a.year")
    List<TaxAllowance> findAllOf(User owner);

    @Modifying
    @Query("delete from TaxAllowance a where a.owner = :owner")
    void deleteByOwner(User owner);
}
