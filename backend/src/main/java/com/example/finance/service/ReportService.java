package com.example.finance.service;

import com.example.finance.model.Account;
import com.example.finance.model.Category;
import com.example.finance.model.Transaction;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ReportService {
    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final AccountService accountService;
    public ReportService(TransactionRepository transactions, AccountRepository accounts, CategoryRepository categories, AccountService accountService) {
        this.transactions = transactions; this.accounts = accounts; this.categories = categories; this.accountService = accountService;
    }
    @Transactional(readOnly = true)
    public Map<String, Object> overview(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) throw com.example.finance.exception.ApiException.badRequest("Report date range is invalid");
        String ledgerCurrency = ensureSingleLedgerCurrency();
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        LocalDate previousTo = from.minusDays(1), previousFrom = previousTo.minusDays(days - 1);
        Totals current = totals(from, to), previous = totals(previousFrom, previousTo);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", from); out.put("to", to); out.put("period", Map.of("from", from, "to", to));
        out.put("currency", ledgerCurrency);
        out.put("currencyPolicy", "SINGLE_LEDGER");
        out.put("income", current.income); out.put("expenses", current.expenses); out.put("netCashFlow", current.net());
        out.put("previousIncome", previous.income); out.put("previousExpenses", previous.expenses); out.put("previousNetCashFlow", previous.net());
        out.put("priorPeriod", Map.of("from", previousFrom, "to", previousTo, "income", previous.income, "expenses", previous.expenses, "netCashFlow", previous.net()));
        Map<String, BigDecimal> netWorthByCurrency = netWorthByCurrency();
        out.put("netWorth", netWorthByCurrency.size() <= 1 ? netWorthByCurrency.values().stream().findFirst().orElse(BigDecimal.ZERO) : null);
        out.put("netWorthCurrency", netWorthByCurrency.size() == 1 ? netWorthByCurrency.keySet().iterator().next() : null);
        out.put("netWorthByCurrency", netWorthByCurrency);
        out.put("savingsRate", current.income.signum() == 0 ? BigDecimal.ZERO : current.net().multiply(BigDecimal.valueOf(100)).divide(current.income, 2, RoundingMode.HALF_UP));
        out.put("accountBalances", accountBalances());
        out.put("accounts", accountBalancesForFrontend());
        out.put("spendingByCategory", spendingByCategory(from, to));
        out.put("categories", spendingByCategory(from, to));
        out.put("monthlyTrend", monthlyTrend(from, to));
        out.put("trend", monthlyTrend(from, to));
        return out;
    }

    /**
     * Monetary transactions do not carry FX rates.  Account mutations enforce
     * this invariant, and this final guard protects reports when a legacy or
     * externally-written database contains mixed account currencies (including
     * archived accounts with historical rows). Refusing the aggregate is safer
     * than presenting an apparently precise total.
     */
    private String ensureSingleLedgerCurrency() {
        Set<String> currencies = new LinkedHashSet<>();
        for (Account account : accounts.findAll()) {
            if (account.getCurrency() != null && !account.getCurrency().isBlank()) {
                currencies.add(account.getCurrency().trim().toUpperCase(java.util.Locale.ROOT));
            }
        }
        if (currencies.size() > 1) {
            throw com.example.finance.exception.ApiException.conflict(
                    "Reports require one ledger currency; configure a single currency before requesting aggregates");
        }
        return currencies.stream().findFirst().orElse(null);
    }

    private Totals totals(LocalDate from, LocalDate to) {
        BigDecimal income = BigDecimal.ZERO, expenses = BigDecimal.ZERO;
        for (Transaction t : transactions.findByDeletedFalse()) {
            if (!cashFlow(t) || t.getDate() == null) continue;
            LocalDate date = t.getDate().toLocalDate(); if (date.isBefore(from) || date.isAfter(to)) continue;
            if (t.getAmount() == null || t.getType() == null) continue;
            if (t.getType() == Transaction.TransactionType.INCOME) income = income.add(t.getAmount()); else expenses = expenses.add(t.getAmount());
        }
        return new Totals(income.setScale(2, RoundingMode.HALF_UP), expenses.setScale(2, RoundingMode.HALF_UP));
    }
    private boolean cashFlow(Transaction t) { return t.getTransferGroupId() == null; }
    private Map<String, BigDecimal> netWorthByCurrency() {
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        for (Account account : accounts.findByArchivedFalseOrderByNameAsc()) {
            String currency = account.getCurrency() == null ? "" : account.getCurrency().toUpperCase(java.util.Locale.ROOT);
            totals.merge(currency, accountService.currentBalance(account), BigDecimal::add);
        }
        totals.replaceAll((currency, amount) -> amount.setScale(2, RoundingMode.HALF_UP));
        return totals;
    }

    private List<Map<String, Object>> accountBalances() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Account a : accounts.findByArchivedFalseOrderByNameAsc()) {
            BigDecimal balance = accountService.currentBalance(a);
            Map<String, Object> item = new LinkedHashMap<>(); item.put("id", a.getId()); item.put("accountId", a.getId()); item.put("name", a.getName()); item.put("label", a.getName()); item.put("type", a.getType()); item.put("currency", a.getCurrency()); item.put("balance", balance); item.put("amount", balance); item.put("color", a.getColor()); result.add(item);
        }
        return result;
    }
    private List<Map<String, Object>> accountBalancesForFrontend() { return accountBalances(); }

    private List<Map<String, Object>> spendingByCategory(LocalDate from, LocalDate to) {
        Map<Long, BigDecimal> totals = new LinkedHashMap<>(); Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, String> canonicalNames = new LinkedHashMap<>();
        for (Category category : categories.findAll()) canonicalNames.put(category.getId(), category.getName());
        for (Transaction t : transactions.findByDeletedFalse()) {
            if (t.getType() != Transaction.TransactionType.EXPENSE || !cashFlow(t) || t.getDate() == null) continue;
            LocalDate date = t.getDate().toLocalDate(); if (date.isBefore(from) || date.isAfter(to) || t.getAmount() == null) continue;
            long key = t.getCategoryId() == null ? -1L : t.getCategoryId();
            totals.merge(key, t.getAmount(), BigDecimal::add);
            String canonical = t.getCategoryId() == null ? null : canonicalNames.get(t.getCategoryId());
            names.putIfAbsent(key, canonical == null ? (t.getCategory() == null ? "Uncategorized" : t.getCategory()) : canonical);
        }
        BigDecimal grand = totals.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Map<String, Object>> result = new ArrayList<>();
        totals.forEach((id, amount) -> { Map<String, Object> item = new LinkedHashMap<>(); item.put("categoryId", id < 0 ? null : id); item.put("name", names.get(id)); item.put("label", names.get(id)); item.put("amount", amount.setScale(2, RoundingMode.HALF_UP)); item.put("percentage", grand.signum() == 0 ? BigDecimal.ZERO : amount.multiply(BigDecimal.valueOf(100)).divide(grand, 2, RoundingMode.HALF_UP)); result.add(item); });
        result.sort(Comparator.comparing((Map<String, Object> m) -> (BigDecimal) m.get("amount")).reversed()); return result;
    }
    private List<Map<String, Object>> monthlyTrend(LocalDate from, LocalDate to) {
        List<Map<String, Object>> result = new ArrayList<>(); YearMonth month = YearMonth.from(from), last = YearMonth.from(to);
        while (!month.isAfter(last)) {
            Totals totals = totals(month.atDay(1).isBefore(from) ? from : month.atDay(1), month.atEndOfMonth().isAfter(to) ? to : month.atEndOfMonth());
            Map<String, Object> point = new LinkedHashMap<>(); point.put("label", month.toString()); point.put("month", month.toString()); point.put("income", totals.income); point.put("expenses", totals.expenses); point.put("net", totals.net()); result.add(point); month = month.plusMonths(1);
        }
        return result;
    }
    private record Totals(BigDecimal income, BigDecimal expenses) { BigDecimal net() { return income.subtract(expenses).setScale(2, RoundingMode.HALF_UP); } }
}
