package io.github.mirco104.budget.reserve;

import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** R52: the handled months of the automatic rates, scoped to the owner (R15). */
public interface ReserveRateRepository extends JpaRepository<ReserveRate, Long> {

    @EntityGraph(attributePaths = "transaction")
    List<ReserveRate> findByOwnerAndItemKey(User owner, UUID itemKey);

    @EntityGraph(attributePaths = "transaction")
    List<ReserveRate> findByOwner(User owner);
}
