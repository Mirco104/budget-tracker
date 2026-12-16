package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface WealthItemRepository extends JpaRepository<WealthItem, Long> {

    List<WealthItem> findByOwnerOrderByNameAsc(User owner);

    Optional<WealthItem> findByIdAndOwner(Long id, User owner);

    @Modifying
    @Query("update WealthItem i set i.linkedItem = null where i.linkedItem = :item")
    void unlink(WealthItem item);

    @Modifying
    @Query("update WealthItem i set i.linkedItem = null where i.owner = :owner")
    void unlinkAll(User owner);

    @Modifying
    @Query("delete from WealthItem i where i.owner = :owner")
    void deleteByOwner(User owner);
}
