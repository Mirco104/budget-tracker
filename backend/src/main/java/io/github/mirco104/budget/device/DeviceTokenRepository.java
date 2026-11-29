package io.github.mirco104.budget.device;

import io.github.mirco104.budget.user.User;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, Long> {

    Optional<DeviceToken> findBySelector(String selector);

    /** R15: only the signed-in user's own device; another user's id is not found (404). */
    Optional<DeviceToken> findByIdAndOwner(Long id, User owner);

    List<DeviceToken> findByOwnerOrderByLastUsedAtDescIdDesc(User owner);

    /** Every device of the user except the one kept (sign out everywhere else, password change). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from DeviceToken d where d.owner = :owner and d.id <> :keep")
    void deleteByOwnerExcept(User owner, Long keep);

    /** US16, US36: every device of the user. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from DeviceToken d where d.owner = :owner")
    void deleteByOwner(User owner);

    /** Decision 102 (5): 14 days after the last use, at most 30 days after the sign-in. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from DeviceToken d where d.lastUsedAt <= :idleBefore or d.createdAt <= :createdBefore")
    void deleteExpired(Instant idleBefore, Instant createdBefore);
}
