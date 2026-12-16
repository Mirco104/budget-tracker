package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SavingsPlanSplitRepository extends JpaRepository<SavingsPlanSplit, Long> {

    @Query("select s from SavingsPlanSplit s join fetch s.asset where s.owner = :owner order by s.validFrom asc, s.id asc")
    List<SavingsPlanSplit> findAllOf(User owner);

    @Modifying
    @Query("delete from SavingsPlanSplit s where s.owner = :owner and s.itemKey = :itemKey and s.validFrom = :validFrom")
    void deleteVersion(User owner, UUID itemKey, LocalDate validFrom);

    @Modifying
    @Query("delete from SavingsPlanSplit s where s.owner = :owner")
    void deleteByOwner(User owner);
}
