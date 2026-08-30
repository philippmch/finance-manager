package com.example.finance.service;

import com.example.finance.dto.BudgetProgress;
import com.example.finance.exception.ApiException;
import com.example.finance.model.Budget;
import com.example.finance.model.Category;
import com.example.finance.model.Transaction;
import com.example.finance.repository.BudgetRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class BudgetService {
    private final BudgetRepository budgets;
    private final CategoryRepository categories;
    private final TransactionRepository transactions;
    public BudgetService(BudgetRepository budgets, CategoryRepository categories, TransactionRepository transactions) {
        this.budgets = budgets; this.categories = categories; this.transactions = transactions;
    }
    @Transactional(readOnly = true) public List<Budget> list() { return budgets.findAll(); }
    @Transactional(readOnly = true) public Budget get(long id) { return budgets.findById(id).orElseThrow(() -> ApiException.notFound("Budget " + id + " was not found")); }
    @Transactional public Budget create(Budget budget) { budget.setId(null); normalize(budget); validateCategory(budget.getCategoryId()); ensureUnique(budget.getCategoryId(), budget.getPeriod(), null); return budgets.save(budget); }
    @Transactional public Budget update(long id, Budget incoming) {
        Budget existing = get(id); normalize(incoming); validateCategory(incoming.getCategoryId()); ensureUnique(incoming.getCategoryId(), incoming.getPeriod(), id);
        existing.setCategoryId(incoming.getCategoryId()); existing.setPeriod(incoming.getPeriod()); existing.setAmount(incoming.getAmount()); existing.setRollover(incoming.isRollover());
        return budgets.save(existing);
    }
    @Transactional public void delete(long id) { if (!budgets.existsById(id)) throw ApiException.notFound("Budget " + id + " was not found"); budgets.deleteById(id); }
    @Transactional(readOnly = true)
    public List<BudgetProgress> progress(String period) {
        YearMonth ym = parsePeriod(period);
        return budgets.findByPeriodOrderByCategoryIdAsc(ym.toString()).stream().map(this::progressFor).toList();
    }
    @Transactional(readOnly = true)
    public BudgetProgress progressFor(Budget budget) {
        YearMonth ym = parsePeriod(budget.getPeriod());
        Category category = categories.findById(budget.getCategoryId()).orElse(null);
        BigDecimal actual = actual(budget.getCategoryId(), ym);
        // Carry-in is governed by the preceding budgets' rollover flags.  The
        // current month's flag controls whether this month's unused amount is
        // eligible to continue, not whether an already-earned carry is usable.
        BigDecimal effective = budget.getAmount().add(carryIn(budget.getCategoryId(), ym));
        BigDecimal remaining = effective.subtract(actual);
        BigDecimal percentage = effective.signum() == 0 ? (actual.signum() == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(100)) : actual.multiply(BigDecimal.valueOf(100)).divide(effective, 2, RoundingMode.HALF_UP);
        String status = actual.signum() == 0 ? "NO_SPEND" : remaining.signum() < 0 ? "OVER_BUDGET" : "ON_TRACK";
        return new BudgetProgress(budget.getId(), budget.getCategoryId(), category == null ? null : category.getName(), budget.getPeriod(), effective.setScale(2, RoundingMode.HALF_UP), actual.setScale(2, RoundingMode.HALF_UP), actual.setScale(2, RoundingMode.HALF_UP), remaining.setScale(2, RoundingMode.HALF_UP), percentage, percentage, status, budget.isRollover(), remaining.signum() < 0);
    }
    private BigDecimal carryIn(Long categoryId, YearMonth period) {
        // Build the uninterrupted rollover chain first, then evaluate it from
        // oldest to newest.  Evaluating newest-first can resurrect an older
        // surplus after a later month overspends (e.g. Jan +100, Feb spends
        // 150); the later spend must consume that earlier carry.
        List<Budget> chain = new ArrayList<>();
        for (int i = 1; i <= 120; i++) {
            YearMonth prior = period.minusMonths(i);
            Budget previous = budgets.findByCategoryIdAndPeriod(categoryId, prior.toString()).orElse(null);
            if (previous == null || !previous.isRollover()) break;
            chain.add(previous);
        }
        Collections.reverse(chain);
        BigDecimal carry = BigDecimal.ZERO;
        for (Budget previous : chain) {
            BigDecimal budget = previous.getAmount() == null ? BigDecimal.ZERO : previous.getAmount();
            BigDecimal spend = actual(categoryId, YearMonth.parse(previous.getPeriod()));
            carry = budget.add(carry).subtract(spend);
            if (carry.signum() < 0) carry = BigDecimal.ZERO;
        }
        return carry;
    }
    private BigDecimal actual(Long categoryId, YearMonth period) {
        LocalDate start = period.atDay(1), end = period.atEndOfMonth();
        BigDecimal total = BigDecimal.ZERO;
        for (Transaction transaction : transactions.findByDeletedFalse()) {
            if (transaction.getType() == Transaction.TransactionType.EXPENSE && transaction.getAmount() != null && transaction.getDate() != null && transaction.getTransferGroupId() == null && categoryId.equals(transaction.getCategoryId()) && !transaction.getDate().toLocalDate().isBefore(start) && !transaction.getDate().toLocalDate().isAfter(end)) total = total.add(transaction.getAmount());
        }
        return total;
    }
    private void normalize(Budget b) { if (b.getPeriod() != null) b.setPeriod(b.getPeriod().trim()); if (b.getAmount() == null || b.getAmount().signum() < 0) throw ApiException.badRequest("Budget amount must be zero or greater"); parsePeriod(b.getPeriod()); }
    private YearMonth parsePeriod(String value) { try { return YearMonth.parse(value); } catch (Exception ex) { throw ApiException.badRequest("Period must be YYYY-MM"); } }
    private void validateCategory(Long id) {
        Category category = id == null ? null : categories.findById(id).filter(c -> !c.isArchived()).orElse(null);
        if (category == null) throw ApiException.badRequest("Budget category is missing or archived");
        if (category.getType() == Category.CategoryType.INCOME) {
            throw ApiException.badRequest("Budgets require an expense or BOTH category");
        }
    }
    private void ensureUnique(Long categoryId, String period, Long currentId) { budgets.findByCategoryIdAndPeriod(categoryId, period).ifPresent(found -> { if (currentId == null || !found.getId().equals(currentId)) throw ApiException.conflict("A budget already exists for this category and period"); }); }
}
