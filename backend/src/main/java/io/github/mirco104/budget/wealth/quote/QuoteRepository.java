package io.github.mirco104.budget.wealth.quote;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface QuoteRepository extends JpaRepository<Quote, Quote.Key> {

    @Query("select q from Quote q where q.sourceKey in :keys order by q.date asc")
    List<Quote> findByKeys(Collection<String> keys);
}
