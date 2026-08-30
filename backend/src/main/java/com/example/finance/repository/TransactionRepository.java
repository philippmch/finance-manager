package com.example.finance.repository;

import com.example.finance.model.Transaction;
import com.example.finance.model.Transaction.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface TransactionRepository extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {
    List<Transaction> findByTypeAndDeletedFalse(TransactionType type);
    List<Transaction> findByCategoryAndDeletedFalse(String category);
    List<Transaction> findByDateBetweenAndDeletedFalse(LocalDateTime startDate, LocalDateTime endDate);
    List<Transaction> findByAmountGreaterThanAndDeletedFalse(BigDecimal amount);
    List<Transaction> findByAmountLessThanAndDeletedFalse(BigDecimal amount);
    List<Transaction> findByDescriptionContainingIgnoreCaseAndDeletedFalse(String description);
    List<Transaction> findByDeletedFalse();
    List<Transaction> findByDeletedFalseOrderByDateDescIdDesc();
    List<Transaction> findByDeletedTrue();
    List<Transaction> findByTransferGroupId(String groupId);
    boolean existsByRecurrenceIdAndRecurrenceDateAndDeletedFalse(Long recurrenceId, LocalDate recurrenceDate);
    boolean existsByRecurrenceIdAndRecurrenceDate(Long recurrenceId, LocalDate recurrenceDate);
    List<Transaction> findByRecurrenceIdAndRecurrenceDate(Long recurrenceId, LocalDate recurrenceDate);
    List<Transaction> findByRecurrenceId(Long recurrenceId);
    Optional<Transaction> findFirstByExternalId(String externalId);
    Optional<Transaction> findFirstByExternalIdAndDeletedFalse(String externalId);

    @Query("SELECT SUM(t.amount) FROM Transaction t WHERE t.type = com.example.finance.model.Transaction$TransactionType.INCOME AND t.deleted = false AND t.transferGroupId IS NULL")
    BigDecimal calculateTotalIncome();
    @Query("SELECT SUM(t.amount) FROM Transaction t WHERE t.type = com.example.finance.model.Transaction$TransactionType.EXPENSE AND t.deleted = false AND t.transferGroupId IS NULL")
    BigDecimal calculateTotalExpenses();
    @Query("SELECT SUM(CASE WHEN t.type = com.example.finance.model.Transaction$TransactionType.INCOME THEN t.amount ELSE -t.amount END) FROM Transaction t WHERE t.deleted = false AND t.transferGroupId IS NULL")
    BigDecimal calculateBalance();
}
