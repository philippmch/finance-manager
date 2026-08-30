package com.example.finance.repository;

import com.example.finance.model.Budget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface BudgetRepository extends JpaRepository<Budget, Long> {
    List<Budget> findByPeriodOrderByCategoryIdAsc(String period);
    boolean existsByCategoryIdAndPeriod(Long categoryId, String period);
    boolean existsByCategoryId(Long categoryId);
    Optional<Budget> findByCategoryIdAndPeriod(Long categoryId, String period);
}
