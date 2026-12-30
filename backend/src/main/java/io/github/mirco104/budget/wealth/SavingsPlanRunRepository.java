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

    @Query("""
            select r from SavingsPlanRun r where r.owner = :owner and r.itemKey = :itemKey
            and (r.termDate = :term or (r.termDate is null and r.month = :month)) order by r.termDate nulls last
            """)
    List<SavingsPlanRun> findFor(User owner, UUID itemKey, LocalDate term, LocalDate month);

    /** R79: the run of a term, else the one saved for its month before AP 40. */
    default Optional<SavingsPlanRun> find(User owner, UUID itemKey, LocalDate term) {
        return findFor(owner, itemKey, term, term.withDayOfMonth(1)).stream().findFirst();
    }

    @Modifying
    @Query("delete from SavingsPlanRun r where r.owner = :owner")
    void deleteByOwner(User owner);
}
