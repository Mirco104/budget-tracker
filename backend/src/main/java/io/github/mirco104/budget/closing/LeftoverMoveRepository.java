package io.github.mirco104.budget.closing;

import io.github.mirco104.budget.user.User;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface LeftoverMoveRepository extends JpaRepository<LeftoverMove, Long> {

    List<LeftoverMove> findByOwnerOrderById(User owner);

    void deleteByTransferId(long transferId);

    void deleteByOwner(User owner);

    /** Ticket #139: what lies on the merged account lies on the other one now. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update LeftoverMove m set m.accountId = :target where m.accountId = :source")
    void moveAccount(long source, long target);
}
