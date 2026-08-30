package com.example.finance.service;

import com.example.finance.exception.ApiException;
import com.example.finance.model.Account;
import com.example.finance.model.Category;
import com.example.finance.model.RecurringRule;
import com.example.finance.model.Transaction;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.RecurringRuleRepository;
import com.example.finance.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

@Service
public class RecurringService {
    private final RecurringRuleRepository rules;
    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final TransactionService transactionService;
    public RecurringService(RecurringRuleRepository rules, TransactionRepository transactions, AccountRepository accounts,
                            CategoryRepository categories, CategoryService categoryService, TransactionService transactionService) {
        this.rules = rules; this.transactions = transactions; this.accounts = accounts; this.categories = categories; this.categoryService = categoryService; this.transactionService = transactionService;
    }
    @Transactional(readOnly = true) public List<RecurringRule> list() { return rules.findAllByOrderByNextDueDateAsc(); }
    @Transactional(readOnly = true) public RecurringRule get(long id) { return rules.findById(id).orElseThrow(() -> ApiException.notFound("Recurring rule " + id + " was not found")); }
    @Transactional public RecurringRule create(RecurringRule rule) { rule.setId(null); normalize(rule); link(rule); return rules.save(rule); }
    @Transactional public RecurringRule update(long id, RecurringRule incoming) {
        RecurringRule existing = get(id); normalize(incoming); link(incoming);
        existing.setFrequency(incoming.getFrequency()); existing.setIntervalValue(incoming.getIntervalValue()); existing.setNextDueDate(incoming.getNextDueDate()); existing.setEndDate(incoming.getEndDate());
        existing.setDescription(incoming.getDescription()); existing.setAmount(incoming.getAmount()); existing.setType(incoming.getType()); existing.setCategoryId(incoming.getCategoryId()); existing.setCategory(incoming.getCategory()); existing.setAccountId(incoming.getAccountId());
        existing.setPayee(incoming.getPayee()); existing.setNotes(incoming.getNotes()); existing.setTags(incoming.getTags()); existing.setActive(incoming.isActive()); existing.setAutoPost(incoming.isAutoPost()); return rules.save(existing);
    }
    @Transactional
    public void delete(long id) {
        if (!rules.existsById(id)) throw ApiException.notFound("Recurring rule " + id + " was not found");
        // Posted instances are historical ledger rows. Remove only their
        // provenance link before deleting the rule so JSON/CSV exports remain
        // self-consistent and the transaction amounts/dates are preserved.
        List<Transaction> posted = transactions.findByRecurrenceId(id);
        if (!posted.isEmpty()) {
            for (Transaction transaction : posted) {
                transaction.setRecurrenceId(null);
                transaction.setRecurrenceDate(null);
            }
            transactions.saveAll(posted);
            transactions.flush();
        }
        rules.deleteById(id);
    }

    @Transactional
    public List<Transaction> process(LocalDate through) {
        if (through == null) throw ApiException.badRequest("through date is required");
        List<Transaction> created = new java.util.ArrayList<>();
        for (RecurringRule rule : rules.findByActiveTrueAndNextDueDateLessThanEqualOrderByNextDueDateAsc(through)) {
            int guard = 0;
            while (rule.isActive() && !rule.getNextDueDate().isAfter(through) && guard++ < 1000) {
                LocalDate due = rule.getNextDueDate();
                if (rule.getEndDate() != null && due.isAfter(rule.getEndDate())) { rule.setActive(false); break; }
                if (!transactions.existsByRecurrenceIdAndRecurrenceDate(rule.getId(), due)) {
                    Transaction transaction = new Transaction();
                    transaction.setDescription(rule.getDescription()); transaction.setAmount(rule.getAmount()); transaction.setDate(due.atStartOfDay()); transaction.setType(rule.getType()); transaction.setAccountId(rule.getAccountId()); transaction.setCategoryId(rule.getCategoryId()); transaction.setCategory(rule.getCategory());
                    transaction.setPayee(rule.getPayee()); transaction.setNotes(rule.getNotes()); transaction.setTags(rule.getTags()); transaction.setStatus(rule.isAutoPost() ? Transaction.TransactionStatus.CLEARED : Transaction.TransactionStatus.PENDING); transaction.setRecurrenceId(rule.getId()); transaction.setRecurrenceDate(due);
                    created.add(transactionService.createTransaction(transaction));
                }
                LocalDate next = advance(due, rule.getFrequency(), rule.getIntervalValue());
                if (rule.getEndDate() != null && next.isAfter(rule.getEndDate())) { rule.setNextDueDate(next); rule.setActive(false); }
                else rule.setNextDueDate(next);
            }
            rules.save(rule);
        }
        return created;
    }

    static LocalDate advance(LocalDate date, RecurringRule.Frequency frequency, int interval) {
        return switch (frequency) {
            case DAILY -> date.plusDays(interval);
            case WEEKLY -> date.plusWeeks(interval);
            case MONTHLY -> plusMonthsKeepingMonthEnd(date, interval);
            case YEARLY -> plusYearsKeepingMonthEnd(date, interval);
        };
    }
    private static LocalDate plusMonthsKeepingMonthEnd(LocalDate date, int interval) {
        boolean end = date.getDayOfMonth() == date.lengthOfMonth();
        LocalDate next = date.plusMonths(interval);
        return end ? next.withDayOfMonth(next.lengthOfMonth()) : next.withDayOfMonth(Math.min(date.getDayOfMonth(), next.lengthOfMonth()));
    }
    private static LocalDate plusYearsKeepingMonthEnd(LocalDate date, int interval) {
        boolean end = date.getDayOfMonth() == date.lengthOfMonth();
        LocalDate next = date.plusYears(interval);
        return end ? next.withDayOfMonth(next.lengthOfMonth()) : next.withDayOfMonth(Math.min(date.getDayOfMonth(), next.lengthOfMonth()));
    }
    private void normalize(RecurringRule r) { if (r.getDescription() != null) r.setDescription(r.getDescription().trim()); if (r.getCategory() != null) r.setCategory(r.getCategory().trim()); if (r.getIntervalValue() == null || r.getIntervalValue() < 1) throw ApiException.badRequest("Interval must be at least 1"); if (r.getNextDueDate() == null) throw ApiException.badRequest("nextDueDate is required"); if (r.getEndDate() != null && r.getEndDate().isBefore(r.getNextDueDate())) throw ApiException.badRequest("endDate cannot be before nextDueDate"); }
    private void link(RecurringRule r) {
        if (r.getAmount() == null || r.getAmount().signum() <= 0) throw ApiException.badRequest("Amount must be greater than zero");
        if (r.getType() == null) throw ApiException.badRequest("Type is required");
        if (r.getAccountId() != null) accounts.findById(r.getAccountId()).filter(a -> !a.isArchived()).orElseThrow(() -> ApiException.badRequest("Account is missing or archived"));
        if (r.getCategoryId() != null) {
            Category c = categories.findById(r.getCategoryId()).filter(x -> !x.isArchived()).orElseThrow(() -> ApiException.badRequest("Category is missing or archived"));
            ensureCategorySupports(c, r.getType());
            r.setCategory(c.getName());
        } else if (r.getCategory() != null && !r.getCategory().isBlank()) {
            String normalized = Category.normalize(r.getCategory());
            categories.findByNormalizedNameAndArchivedFalse(normalized).ifPresent(c -> ensureCategorySupports(c, r.getType()));
            Category c = categoryService.findOrCreate(r.getCategory(), r.getType());
            r.setCategory(c.getName());
            r.setCategoryId(c.getId());
        } else {
            Category existing = categories.findByNormalizedNameAndArchivedFalse(Category.normalize("Other")).orElse(null);
            if (existing != null) ensureCategorySupports(existing, r.getType());
            Category c = categoryService.findOrCreate("Other", r.getType());
            r.setCategory(c.getName());
            r.setCategoryId(c.getId());
        }
    }

    private void ensureCategorySupports(Category category, Transaction.TransactionType type) {
        if (category.getType() == Category.CategoryType.BOTH) return;
        if ((type == Transaction.TransactionType.INCOME && category.getType() != Category.CategoryType.INCOME)
                || (type == Transaction.TransactionType.EXPENSE && category.getType() != Category.CategoryType.EXPENSE)) {
            throw ApiException.badRequest("Category type does not support this transaction");
        }
    }
}
