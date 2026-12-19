package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AssetRepository extends JpaRepository<Asset, Long> {

    List<Asset> findByOwnerOrderByNameAsc(User owner);

    Optional<Asset> findByIdAndOwner(Long id, User owner);

    /** Section 28.5: the keys of all automatic assets of all users, without users or units. */
    @Query("select distinct a.sourceKey from Asset a where a.priceMode = io.github.mirco104.budget.wealth.PriceMode.AUTO and a.sourceKey is not null")
    java.util.Set<String> findAutomaticSourceKeys();

    @Modifying
    @Query("delete from Asset a where a.owner = :owner")
    void deleteByOwner(User owner);
}
