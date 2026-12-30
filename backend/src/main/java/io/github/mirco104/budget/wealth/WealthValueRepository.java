package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface WealthValueRepository extends JpaRepository<WealthValue, Long> {

    @Query("select v from WealthValue v where v.owner = :owner order by v.date asc")
    List<WealthValue> findAllOf(User owner);

    List<WealthValue> findByItemOrderByDateAsc(WealthItem item);

    Optional<WealthValue> findByItemAndDate(WealthItem item, LocalDate date);

    Optional<WealthValue> findByIdAndItem(Long id, WealthItem item);

    @Modifying
    @Query("delete from WealthValue v where v.item = :item")
    void deleteByItem(WealthItem item);

    @Modifying
    @Query("delete from WealthValue v where v.owner = :owner")
    void deleteByOwner(User owner);
}
