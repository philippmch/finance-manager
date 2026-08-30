package com.example.finance.repository;

import com.example.finance.model.SavingsGoal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface SavingsGoalRepository extends JpaRepository<SavingsGoal, Long> {
    List<SavingsGoal> findByArchivedFalseOrderByTargetDateAscNameAsc();
    List<SavingsGoal> findAllByOrderByTargetDateAscNameAsc();
}
