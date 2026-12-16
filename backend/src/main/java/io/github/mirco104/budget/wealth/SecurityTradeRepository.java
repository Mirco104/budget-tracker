package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SecurityTradeRepository extends JpaRepository<SecurityTrade, Long> {

    @Query("select t from SecurityTrade t where t.owner = :owner order by t.date asc, t.id asc")
    List<SecurityTrade> findAllOf(User owner);

    List<SecurityTrade> findByAssetOrderByDateAscIdAsc(Asset asset);

    @Modifying
    @Query("delete from SecurityTrade t where t.owner = :owner")
    void deleteByOwner(User owner);
}
