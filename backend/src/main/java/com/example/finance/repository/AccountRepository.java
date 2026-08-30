package com.example.finance.repository;

import com.example.finance.model.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface AccountRepository extends JpaRepository<Account, Long> {
    List<Account> findByArchivedFalseOrderByNameAsc();
    List<Account> findAllByOrderByNameAsc();
    Optional<Account> findByNameIgnoreCaseAndArchivedFalse(String name);
    boolean existsByNameIgnoreCaseAndArchivedFalse(String name);
    long countByArchivedFalse();
}
