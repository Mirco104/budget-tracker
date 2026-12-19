package io.github.mirco104.budget.wealth.quote;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface QuoteRepository extends JpaRepository<Quote, Quote.Key> {

    @Query("select q from Quote q where q.sourceKey in :keys order by q.date asc")
    List<Quote> findByKeys(Collection<String> keys);

    /** Decision 128: the prices of the source of the key itself (not of a history), newest first. */
    @Query("select q from Quote q where q.sourceKey = :key and q.origin is null order by q.date desc")
    List<Quote> findOwnByKeyNewestFirst(String key);

    /** Decision 128: the first day with a price of the source of the key, the seam of the history. */
    @Query("select min(q.date) from Quote q where q.sourceKey = :key and q.origin is null")
    java.time.LocalDate findFirstOwnDate(String key);
}
