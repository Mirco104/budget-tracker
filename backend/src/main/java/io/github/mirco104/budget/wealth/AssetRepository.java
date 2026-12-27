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

    /** Decision 128: the keys of all automatic crypto assets of all users, for their history. */
    @Query("select distinct a.sourceKey from Asset a where a.priceMode = io.github.mirco104.budget.wealth.PriceMode.AUTO"
            + " and a.sourceKey is not null and a.assetClass = io.github.mirco104.budget.wealth.AssetClass.CRYPTO")
    java.util.Set<String> findAutomaticCryptoSourceKeys();

    /** Decision 128: the symbols the assets with this key carry, to find the coin in the history source. */
    @Query("select distinct a.symbol from Asset a where a.sourceKey = :key and a.symbol is not null")
    List<String> findSymbolsOfSourceKey(String key);

    @Modifying
    @Query("delete from Asset a where a.owner = :owner")
    void deleteByOwner(User owner);
}
