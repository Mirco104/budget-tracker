package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SavingsPlanSplitRepository extends JpaRepository<SavingsPlanSplit, Long> {

    @Query("select s from SavingsPlanSplit s join fetch s.asset where s.owner = :owner order by s.validFrom asc, s.id asc")
    List<SavingsPlanSplit> findAllOf(User owner);

    @Query("select s from SavingsPlanSplit s where s.owner = :owner and s.itemKey = :itemKey order by s.validFrom asc, s.id asc")
    List<SavingsPlanSplit> findOf(User owner, UUID itemKey);

    @Modifying
    @Query("delete from SavingsPlanSplit s where s.owner = :owner")
    void deleteByOwner(User owner);
}
