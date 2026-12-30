package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.user.User;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PotAdjustmentRepository extends JpaRepository<PotAdjustment, Long> {

    List<PotAdjustment> findByOwnerOrderById(User owner);

    /** R97: whether a remembered stand still waits for its difference. */
    boolean existsByOwnerAndAmountIsNull(User owner);

    @Modifying
    @Query("delete from PotAdjustment a where a.owner = :owner")
    void deleteByOwner(User owner);
}
