package com.example.finance.service;

import com.example.finance.exception.ApiException;
import com.example.finance.model.Account;
import com.example.finance.model.Category;
import com.example.finance.model.RecurringRule;
import com.example.finance.model.Transaction;
import com.example.finance.model.Transaction.TransactionStatus;
import com.example.finance.model.Transaction.TransactionType;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.RecurringRuleRepository;
import com.example.finance.repository.TransactionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Service
public class TransactionService {
    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final AccountService accountService;
    private final RecurringRuleRepository recurringRules;

    public TransactionService(TransactionRepository transactions, AccountRepository accounts,
                              CategoryRepository categories, CategoryService categoryService,
                              AccountService accountService, RecurringRuleRepository recurringRules) {
        this.transactions = transactions;
        this.accounts = accounts;
        this.categories = categories;
        this.categoryService = categoryService;
        this.accountService = accountService;
        this.recurringRules = recurringRules;
    }

    @Transactional
    public Transaction createTransaction(Transaction transaction) {
        normalizeAndValidate(transaction, false, true);
        return transactions.save(transaction);
    }

    /**
     * Internal importer hook for a pre-validated transfer group.  It is
     * package-private on purpose: controller callers must not be able to forge
     * transfer metadata through the generic transaction API.
     */
    @Transactional
    Transaction createImportedTransferLeg(Transaction transaction) {
        if (transaction == null || transaction.getTransferGroupId() == null || transaction.getTransferGroupId().isBlank()) {
            throw ApiException.badRequest("Imported transfer leg must have a transfer group id");
        }
        normalizeAndValidate(transaction, true, true);
        return transactions.save(transaction);
    }

    /**
     * Normalize and validate an import row without writing anything.  The
     * data importer uses this same path as normal transaction creation with
     * reference creation disabled, so dry-run previews cannot accept rows the
     * commit path would later reject.  Existing references are only read; an
     * omitted account/category is resolved to an existing default/canonical
     * row when possible and is created only during the real commit.
     */
    void validateImportedTransaction(Transaction transaction, boolean transferRow) {
        normalizeAndValidate(transaction, transferRow, false, null, false);
    }

    @Transactional(readOnly = true)
    public List<Transaction> getAllTransactions() {
        return transactions.findByDeletedFalseOrderByDateDescIdDesc();
    }

    @Transactional(readOnly = true)
    public Optional<Transaction> getTransactionById(Long id) {
        return transactions.findById(id).filter(t -> !t.isDeleted());
    }

    @Transactional(readOnly = true)
    public Optional<Transaction> getAnyTransactionById(Long id) { return transactions.findById(id); }

    @Transactional
    public Transaction updateTransaction(Long id, Transaction incoming) {
        Transaction existing = transactions.findById(id).orElseThrow(() -> ApiException.notFound("Transaction " + id + " was not found"));
        if (existing.isDeleted()) throw ApiException.notFound("Transaction " + id + " was not found");
        rejectTransferLeg(existing);
        rejectArchivedAccountTransaction(existing);
        normalizeAndValidate(incoming, false, true, id);
        existing.setDescription(incoming.getDescription());
        existing.setAmount(incoming.getAmount());
        existing.setDate(incoming.getDate());
        existing.setCategory(incoming.getCategory());
        existing.setType(incoming.getType());
        existing.setAccountId(incoming.getAccountId());
        existing.setCategoryId(incoming.getCategoryId());
        existing.setPayee(incoming.getPayee());
        existing.setNotes(incoming.getNotes());
        existing.setTags(incoming.getTags());
        if (incoming.getStatus() != null) existing.setStatus(incoming.getStatus());
        existing.setRecurrenceId(incoming.getRecurrenceId());
        existing.setRecurrenceDate(incoming.getRecurrenceDate());
        existing.setExternalId(incoming.getExternalId());
        return transactions.save(existing);
    }

    /** Compatibility overload retained for service-level callers of the old API. */
    @Transactional
    public Transaction updateTransaction(Transaction transaction) {
        if (transaction.getId() == null) throw ApiException.badRequest("Transaction id is required for update");
        return updateTransaction(transaction.getId(), transaction);
    }

    @Transactional
    public void deleteTransaction(Long id) {
        Transaction transaction = transactions.findById(id).orElseThrow(() -> ApiException.notFound("Transaction " + id + " was not found"));
        rejectTransferLeg(transaction);
        rejectArchivedAccountTransaction(transaction);
        if (!transaction.isDeleted()) {
            transaction.setDeleted(true);
            transaction.setDeletedAt(LocalDateTime.now());
            transactions.save(transaction);
        }
    }

    @Transactional
    public Transaction restoreTransaction(Long id) {
        Transaction transaction = transactions.findById(id).orElseThrow(() -> ApiException.notFound("Transaction " + id + " was not found"));
        rejectTransferLeg(transaction);
        rejectArchivedAccountTransaction(transaction);
        transaction.setDeleted(false);
        transaction.setDeletedAt(null);
        return transactions.save(transaction);
    }

    @Transactional(readOnly = true)
    public List<Transaction> getTransactionsByType(TransactionType type) { return transactions.findByTypeAndDeletedFalse(type); }
    @Transactional(readOnly = true)
    public List<Transaction> getTransactionsByCategory(String category) { return transactions.findByCategoryAndDeletedFalse(category); }
    @Transactional(readOnly = true)
    public List<Transaction> getTransactionsBetweenDates(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null || end.isBefore(start)) throw ApiException.badRequest("Date range is invalid");
        return transactions.findByDateBetweenAndDeletedFalse(start, end);
    }
    @Transactional(readOnly = true)
    public List<Transaction> getTransactionsByDescription(String description) { return transactions.findByDescriptionContainingIgnoreCaseAndDeletedFalse(description == null ? "" : description); }

    @Transactional(readOnly = true)
    public BigDecimal calculateTotalIncome() { ensureSingleLedgerCurrency(); return zeroIfNull(transactions.calculateTotalIncome()); }
    @Transactional(readOnly = true)
    public BigDecimal calculateTotalExpenses() { ensureSingleLedgerCurrency(); return zeroIfNull(transactions.calculateTotalExpenses()); }
    @Transactional(readOnly = true)
    public BigDecimal calculateBalance() { ensureSingleLedgerCurrency(); return zeroIfNull(transactions.calculateBalance()); }

    @Transactional(readOnly = true)
    public Page<Transaction> query(String q, TransactionType type, Long accountId, Long categoryId,
                                   TransactionStatus status, LocalDate from, LocalDate to,
                                   boolean includeDeleted, int page, int size, String sort, String direction) {
        if (page < 0) throw ApiException.badRequest("Page must be zero or greater");
        if (size < 1 || size > 100) throw ApiException.badRequest("Size must be between 1 and 100");
        if (from != null && to != null && to.isBefore(from)) throw ApiException.badRequest("Date range is invalid");
        String sortField = sort == null || sort.isBlank() ? "date" : sort.trim();
        String mapped = switch (sortField) {
            case "date", "amount", "description", "type", "category", "createdAt", "updatedAt", "status" -> sortField;
            default -> throw ApiException.badRequest("Unsupported sort field: " + sortField);
        };
        if (direction != null && !direction.isBlank() && !"asc".equalsIgnoreCase(direction) && !"desc".equalsIgnoreCase(direction)) {
            throw ApiException.badRequest("Direction must be asc or desc");
        }
        Sort.Direction sortDirection = "asc".equalsIgnoreCase(direction) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Sort ordering = Sort.by(sortDirection, mapped).and(Sort.by(Sort.Direction.DESC, "id"));
        return transactions.findAll(specification(q, type, accountId, categoryId, status, from, to, includeDeleted), PageRequest.of(page, size, ordering));
    }

    private Specification<Transaction> specification(String q, TransactionType type, Long accountId, Long categoryId,
                                                      TransactionStatus status, LocalDate from, LocalDate to, boolean includeDeleted) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!includeDeleted) predicates.add(cb.isFalse(root.get("deleted")));
            if (type != null) predicates.add(cb.equal(root.get("type"), type));
            if (accountId != null) predicates.add(cb.equal(root.get("accountId"), accountId));
            if (categoryId != null) predicates.add(cb.equal(root.get("categoryId"), categoryId));
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("date"), from.atStartOfDay()));
            if (to != null) predicates.add(cb.lessThan(root.get("date"), to.plusDays(1).atStartOfDay()));
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("description")), like),
                        cb.like(cb.lower(root.get("category")), like),
                        cb.like(cb.lower(root.get("payee")), like),
                        cb.like(cb.lower(root.get("notes")), like),
                        cb.like(cb.lower(root.get("tags")), like)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private Sort activeNewestFirst() { return Sort.by(Sort.Direction.DESC, "date").and(Sort.by(Sort.Direction.DESC, "id")); }

    private void normalizeAndValidate(Transaction transaction, boolean transferRow, boolean createMissingReferences) {
        normalizeAndValidate(transaction, transferRow, createMissingReferences, null, true);
    }

    private void normalizeAndValidate(Transaction transaction, boolean transferRow, boolean createMissingReferences, Long currentId) {
        normalizeAndValidate(transaction, transferRow, createMissingReferences, currentId, true);
    }

    private void normalizeAndValidate(Transaction transaction, boolean transferRow, boolean createMissingReferences,
                                      Long currentId, boolean checkUniqueness) {
        if (transaction == null) throw ApiException.badRequest("Transaction is required");
        if (!transferRow) rejectForgedTransfer(transaction);
        transaction.setId(null); // POST/import is always a create.
        transaction.setDeleted(false);
        transaction.setDeletedAt(null);
        normalize(transaction);
        if (transaction.getAmount() == null || transaction.getAmount().signum() <= 0) throw ApiException.badRequest("Amount must be greater than zero");
        if (transaction.getType() == null) throw ApiException.badRequest("Type is required");
        if (transaction.getDate() == null) throw ApiException.badRequest("Date is required");
        ensureSingleLedgerCurrency();
        if (transaction.getAccountId() != null) {
            accounts.findById(transaction.getAccountId()).filter(a -> !a.isArchived()).orElseThrow(() -> ApiException.badRequest("Account is missing or archived"));
        } else {
            if (createMissingReferences) transaction.setAccountId(accountService.ensureDefaultAccount().getId());
            else accounts.findByArchivedFalseOrderByNameAsc().stream().findFirst().ifPresent(account -> transaction.setAccountId(account.getId()));
        }
        Category category = null;
        if (transaction.getCategoryId() != null) {
            category = categories.findById(transaction.getCategoryId()).filter(c -> !c.isArchived()).orElseThrow(() -> ApiException.badRequest("Category is missing or archived"));
            ensureCategorySupports(category, transaction.getType());
            // categoryId is authoritative.  Keeping the free-text field in
            // sync prevents stale labels in exports and reports after a rename.
            transaction.setCategory(category.getName());
        } else if (transaction.getCategory() != null && !transaction.getCategory().isBlank()) {
            category = categories.findByNormalizedNameAndArchivedFalse(Category.normalize(transaction.getCategory())).orElse(null);
            if (category != null) {
                ensureCategorySupports(category, transaction.getType());
                transaction.setCategoryId(category.getId());
                transaction.setCategory(category.getName());
            } else if (createMissingReferences) {
                category = categoryService.findOrCreate(transaction.getCategory(), transaction.getType());
                transaction.setCategoryId(category == null ? null : category.getId());
                if (category != null) transaction.setCategory(category.getName());
            }
        } else {
            throw ApiException.badRequest("Category or categoryId is required");
        }
        if (transaction.getStatus() == null) transaction.setStatus(TransactionStatus.CLEARED);
        validateRecurrence(transaction, currentId, checkUniqueness);
        if (checkUniqueness) ensureExternalIdAvailable(transaction, currentId);
    }

    private void ensureCategorySupports(Category category, TransactionType type) {
        if (category.getType() == Category.CategoryType.BOTH) return;
        if (type == TransactionType.INCOME && category.getType() != Category.CategoryType.INCOME ||
            type == TransactionType.EXPENSE && category.getType() != Category.CategoryType.EXPENSE) {
            throw ApiException.badRequest("Category type does not support this transaction");
        }
    }
    private void normalize(Transaction t) {
        t.setDescription(clean(t.getDescription()));
        t.setCategory(clean(t.getCategory()));
        t.setPayee(clean(t.getPayee()));
        t.setNotes(clean(t.getNotes()));
        t.setTags(clean(t.getTags()));
        t.setTransferGroupId(clean(t.getTransferGroupId()));
        t.setExternalId(clean(t.getExternalId()));
        validateLength(t.getDescription(), 200, "Description");
        validateLength(t.getCategory(), 100, "Category");
        validateLength(t.getPayee(), 200, "Payee");
        validateLength(t.getNotes(), 4000, "Notes");
        validateLength(t.getTags(), 2000, "Tags");
        validateLength(t.getTransferGroupId(), 80, "Transfer group id");
        validateLength(t.getExternalId(), 200, "External id");
        if (t.getDescription() == null || t.getDescription().isBlank()) throw ApiException.badRequest("Description is required");
        if (t.getAmount() != null) {
            try { t.setAmount(t.getAmount().setScale(2, java.math.RoundingMode.UNNECESSARY)); }
            catch (ArithmeticException ex) { throw ApiException.badRequest("Amount must use no more than two decimal places"); }
            if (t.getAmount().precision() - t.getAmount().scale() > 12) {
                throw ApiException.badRequest("Amount must use up to 12 whole digits and 2 decimal places");
            }
        }
    }
    private String clean(String value) { return value == null ? null : value.trim().replaceAll("\\s+", " "); }
    private void validateLength(String value, int max, String label) {
        if (value != null && value.length() > max) throw ApiException.badRequest(label + " must be at most " + max + " characters");
    }
    private BigDecimal zeroIfNull(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private void ensureSingleLedgerCurrency() {
        Set<String> currencies = new LinkedHashSet<>();
        for (var account : accounts.findAll()) {
            if (account.getCurrency() != null && !account.getCurrency().isBlank()) {
                currencies.add(account.getCurrency().trim().toUpperCase(Locale.ROOT));
            }
        }
        if (currencies.size() > 1) {
            throw ApiException.conflict(
                    "Transaction totals require one ledger currency; configure a single currency first");
        }
    }

    private void rejectForgedTransfer(Transaction transaction) {
        if (transaction != null && transaction.getTransferGroupId() != null) {
            throw ApiException.conflict("Transfer legs must be created or changed through /api/transfers");
        }
    }

    private void rejectTransferLeg(Transaction transaction) {
        if (transaction != null && transaction.getTransferGroupId() != null) {
            throw ApiException.conflict("Transfer legs must be changed through /api/transfers");
        }
    }

    private void rejectArchivedAccountTransaction(Transaction transaction) {
        if (transaction == null || transaction.getAccountId() == null) return;
        accounts.findById(transaction.getAccountId())
                .filter(Account::isArchived)
                .ifPresent(account -> {
                    throw ApiException.conflict(
                            "Transactions belonging to an archived account cannot be changed; restore the account first");
                });
    }

    private void ensureExternalIdAvailable(Transaction transaction, Long currentId) {
        if (transaction.getExternalId() == null || transaction.getExternalId().isBlank()) return;
        transactions.findFirstByExternalId(transaction.getExternalId()).ifPresent(found -> {
            if (currentId == null || !found.getId().equals(currentId)) {
                throw ApiException.conflict("A transaction with that externalId already exists");
            }
        });
    }

    private void validateRecurrence(Transaction transaction, Long currentId, boolean checkUniqueness) {
        Long recurrenceId = transaction.getRecurrenceId();
        if (recurrenceId == null) {
            if (transaction.getRecurrenceDate() != null) {
                throw ApiException.badRequest("recurrenceDate requires recurringRuleId");
            }
            return;
        }
        if (transaction.getRecurrenceDate() == null) {
            throw ApiException.badRequest("recurrenceDate is required with recurringRuleId");
        }
        RecurringRule rule = recurringRules.findById(recurrenceId)
                .orElseThrow(() -> ApiException.badRequest("Recurring rule is missing"));
        if (rule.getType() != transaction.getType()) {
            throw ApiException.badRequest("Transaction type does not match its recurring rule");
        }
        if (rule.getCategoryId() != null && transaction.getCategoryId() != null
                && !rule.getCategoryId().equals(transaction.getCategoryId())) {
            throw ApiException.badRequest("Transaction category does not match its recurring rule");
        }
        if (rule.getAccountId() != null && transaction.getAccountId() != null
                && !rule.getAccountId().equals(transaction.getAccountId())) {
            throw ApiException.badRequest("Transaction account does not match its recurring rule");
        }
        if (checkUniqueness) {
            transactions.findByRecurrenceIdAndRecurrenceDate(recurrenceId, transaction.getRecurrenceDate())
                    .stream()
                    .filter(existing -> currentId == null || !existing.getId().equals(currentId))
                    .findFirst()
                    .ifPresent(existing -> {
                        throw ApiException.conflict("A transaction already exists for this recurring rule and date");
                    });
        }
    }
}
