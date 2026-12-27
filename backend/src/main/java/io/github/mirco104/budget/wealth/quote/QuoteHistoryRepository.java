package io.github.mirco104.budget.wealth.quote;

import org.springframework.data.jpa.repository.JpaRepository;

public interface QuoteHistoryRepository extends JpaRepository<QuoteHistory, String> {
}
