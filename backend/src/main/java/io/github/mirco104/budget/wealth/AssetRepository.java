package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AssetRepository extends JpaRepository<Asset, Long> {

    List<Asset> findByOwnerOrderByNameAsc(User owner);

    Optional<Asset> findByIdAndOwner(Long id, User owner);

    boolean existsByDepot(BankAccount depot);

    @Modifying
    @Query("update Asset a set a.depot = :target where a.depot = :source")
    void moveDepot(BankAccount source, BankAccount target);

    @Modifying
    @Query("delete from Asset a where a.owner = :owner")
    void deleteByOwner(User owner);
}
