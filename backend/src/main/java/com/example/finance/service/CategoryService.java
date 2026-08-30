package com.example.finance.service;

import com.example.finance.exception.ApiException;
import com.example.finance.model.Category;
import com.example.finance.model.RecurringRule;
import com.example.finance.model.Transaction;
import com.example.finance.repository.BudgetRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.RecurringRuleRepository;
import com.example.finance.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CategoryService {
    private final CategoryRepository categories;
    private final TransactionRepository transactions;
    private final BudgetRepository budgets;
    private final RecurringRuleRepository recurringRules;

    public CategoryService(CategoryRepository categories, TransactionRepository transactions,
                           BudgetRepository budgets, RecurringRuleRepository recurringRules) {
        this.categories = categories;
        this.transactions = transactions;
        this.budgets = budgets;
        this.recurringRules = recurringRules;
    }

    @Transactional(readOnly = true)
    public List<Category> list(boolean includeArchived) {
        return includeArchived ? categories.findAllByOrderByNameAsc() : categories.findByArchivedFalseOrderByNameAsc();
    }
    @Transactional(readOnly = true)
    public Category get(long id) { return categories.findById(id).orElseThrow(() -> ApiException.notFound("Category " + id + " was not found")); }

    @Transactional
    public Category create(Category category) {
        category.setId(null);
        category.setArchived(false);
        normalize(category);
        ensureUnique(category.getNormalizedName(), null);
        return categories.save(category);
    }
    @Transactional
    public Category update(long id, Category incoming) {
        Category existing = get(id);
        normalize(incoming);
        ensureUnique(incoming.getNormalizedName(), id);
        ensureTypeChangeIsSafe(existing, incoming.getType());
        existing.setName(incoming.getName());
        existing.setNormalizedName(incoming.getNormalizedName());
        existing.setType(incoming.getType());
        existing.setColor(incoming.getColor());
        existing.setIcon(incoming.getIcon());
        existing.setDefaultCategory(incoming.isDefaultCategory());
        // Archive state is controlled exclusively by archive/restore endpoints.
        Category saved = categories.save(existing);
        // The legacy free-text column remains part of the public transaction
        // contract.  Keep every linked row canonical after a category rename,
        // including soft-deleted rows that may later be restored/exported.
        List<Transaction> linked = new java.util.ArrayList<>();
        for (Transaction transaction : transactions.findAll()) {
            if (Long.valueOf(id).equals(transaction.getCategoryId())) {
                transaction.setCategory(saved.getName());
                linked.add(transaction);
            }
        }
        if (!linked.isEmpty()) transactions.saveAll(linked);
        return saved;
    }
    @Transactional
    public void archive(long id) {
        Category category = get(id);
        if (!category.isArchived() && recurringRules.existsByCategoryIdAndActiveTrue(id)) {
            throw ApiException.conflict("Category is used by an active recurring rule; deactivate or move that rule first");
        }
        if (!category.isArchived() && budgets.existsByCategoryId(id)) {
            throw ApiException.conflict("Category is used by a budget; move or delete the budget before archiving it");
        }
        category.setArchived(true);
        categories.save(category);
    }
    @Transactional
    public Category restore(long id) { Category category = get(id); ensureUnique(category.getNormalizedName(), id); category.setArchived(false); return categories.save(category); }

    /** Finds or creates a canonical category for legacy free-text values. */
    @Transactional
    public Category findOrCreate(String value, Transaction.TransactionType transactionType) {
        String clean = clean(value);
        if (clean == null || clean.isBlank()) return null;
        String normalized = Category.normalize(clean);
        Category category = categories.findByNormalizedNameAndArchivedFalse(normalized).orElseGet(() -> {
            Category created = new Category();
            created.setName(clean);
            created.setNormalizedName(normalized);
            created.setType(transactionType == Transaction.TransactionType.INCOME ? Category.CategoryType.INCOME : Category.CategoryType.EXPENSE);
            return categories.save(created);
        });
        if (category.getType() != Category.CategoryType.BOTH &&
                ((transactionType == Transaction.TransactionType.INCOME && category.getType() != Category.CategoryType.INCOME) ||
                 (transactionType == Transaction.TransactionType.EXPENSE && category.getType() != Category.CategoryType.EXPENSE))) {
            // A category may be used by either legacy transaction type. Make it
            // BOTH instead of making old data unreadable.
            category.setType(Category.CategoryType.BOTH);
            categories.save(category);
        }
        return category;
    }

    @Transactional
    public void backfillLegacyTransactions() {
        for (Transaction transaction : transactions.findByDeletedFalse()) {
            if (transaction.getCategoryId() == null && transaction.getCategory() != null && transaction.getType() != null) {
                Category category = findOrCreate(transaction.getCategory(), transaction.getType());
                if (category != null) transaction.setCategoryId(category.getId());
                transactions.save(transaction);
            }
        }
    }

    private void normalize(Category category) {
        if (category.getName() != null) category.setName(clean(category.getName()));
        category.setNormalizedName(Category.normalize(category.getName()));
        if (category.getType() == null) category.setType(Category.CategoryType.BOTH);
    }
    private String clean(String value) { return value == null ? null : value.trim().replaceAll("\\s+", " "); }
    private void ensureUnique(String normalized, Long currentId) {
        if (normalized == null) return;
        categories.findByNormalizedNameAndArchivedFalse(normalized).ifPresent(found -> {
            if (currentId == null || !found.getId().equals(currentId)) throw ApiException.conflict("An active category with that name already exists");
        });
    }

    private void ensureTypeChangeIsSafe(Category existing, Category.CategoryType requested) {
        if (requested == null || requested == existing.getType()) return;
        if (requested == Category.CategoryType.INCOME && budgets.existsByCategoryId(existing.getId())) {
            throw ApiException.conflict("A budget uses this category; expense or BOTH type is required");
        }
        for (RecurringRule rule : recurringRules.findByCategoryIdAndActiveTrue(existing.getId())) {
            if (!supports(requested, rule.getType())) {
                throw ApiException.conflict("An active recurring rule uses this category; its type is incompatible with the requested category type");
            }
        }
        for (Transaction transaction : transactions.findAll()) {
            if (existing.getId().equals(transaction.getCategoryId()) && !supports(requested, transaction.getType())) {
                throw ApiException.conflict("Existing transactions use this category; its type is incompatible with the requested category type");
            }
        }
    }

    private boolean supports(Category.CategoryType categoryType, Transaction.TransactionType transactionType) {
        return categoryType == Category.CategoryType.BOTH
                || categoryType == Category.CategoryType.INCOME && transactionType == Transaction.TransactionType.INCOME
                || categoryType == Category.CategoryType.EXPENSE && transactionType == Transaction.TransactionType.EXPENSE;
    }
}
