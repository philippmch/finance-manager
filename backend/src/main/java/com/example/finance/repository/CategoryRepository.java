package com.example.finance.repository;

import com.example.finance.model.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface CategoryRepository extends JpaRepository<Category, Long> {
    List<Category> findByArchivedFalseOrderByNameAsc();
    List<Category> findAllByOrderByNameAsc();
    Optional<Category> findByNormalizedNameAndArchivedFalse(String normalizedName);
    boolean existsByNormalizedNameAndArchivedFalse(String normalizedName);
}
