package com.example.finance.repository;

import com.example.finance.model.RecurringRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface RecurringRuleRepository extends JpaRepository<RecurringRule, Long> {
    List<RecurringRule> findByActiveTrueAndNextDueDateLessThanEqualOrderByNextDueDateAsc(LocalDate date);
    List<RecurringRule> findAllByOrderByNextDueDateAsc();
    boolean existsByCategoryIdAndActiveTrue(Long categoryId);
    boolean existsByAccountIdAndActiveTrue(Long accountId);
    List<RecurringRule> findByCategoryIdAndActiveTrue(Long categoryId);
}
