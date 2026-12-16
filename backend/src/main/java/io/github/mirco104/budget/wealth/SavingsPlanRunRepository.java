package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SavingsPlanRunRepository extends JpaRepository<SavingsPlanRun, Long> {

    @Query("select r from SavingsPlanRun r where r.owner = :owner")
    List<SavingsPlanRun> findAllOf(User owner);

    @Query("select r from SavingsPlanRun r where r.owner = :owner and r.itemKey = :itemKey and r.month = :month")
    Optional<SavingsPlanRun> find(User owner, UUID itemKey, LocalDate month);

    @Modifying
    @Query("delete from SavingsPlanRun r where r.owner = :owner")
    void deleteByOwner(User owner);
}
