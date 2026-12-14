package io.github.mirco104.budget.reserve;

import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PotOpeningRepository extends JpaRepository<PotOpening, Long> {

    List<PotOpening> findByOwner(User owner);

    Optional<PotOpening> findByOwnerAndPot(User owner, String pot);

    List<PotOpening> findByTransaction(Transaction transaction);
}
