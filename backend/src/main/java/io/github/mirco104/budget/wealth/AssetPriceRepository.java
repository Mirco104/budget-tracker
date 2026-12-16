package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AssetPriceRepository extends JpaRepository<AssetPrice, Long> {

    @Query("select p from AssetPrice p where p.owner = :owner order by p.date asc")
    List<AssetPrice> findAllOf(User owner);

    List<AssetPrice> findByAssetOrderByDateAsc(Asset asset);

    Optional<AssetPrice> findByAssetAndDate(Asset asset, LocalDate date);

    Optional<AssetPrice> findByIdAndAsset(Long id, Asset asset);

    @Modifying
    @Query("delete from AssetPrice p where p.owner = :owner")
    void deleteByOwner(User owner);
}
