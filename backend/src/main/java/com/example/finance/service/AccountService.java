package com.example.finance.service;

import com.example.finance.exception.ApiException;
import com.example.finance.model.Account;
import com.example.finance.model.Transaction;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.RecurringRuleRepository;
import com.example.finance.repository.TransactionRepository;
import com.example.finance.repository.UserSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class AccountService {
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final UserSettingsRepository settings;
    private final RecurringRuleRepository recurringRules;

    public AccountService(AccountRepository accounts, TransactionRepository transactions,
                          UserSettingsRepository settings, RecurringRuleRepository recurringRules) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.settings = settings;
        this.recurringRules = recurringRules;
    }

    @Transactional(readOnly = true)
    public List<Account> list(boolean includeArchived) {
        return includeArchived ? accounts.findAllByOrderByNameAsc() : accounts.findByArchivedFalseOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public Account get(long id) { return accounts.findById(id).orElseThrow(() -> ApiException.notFound("Account " + id + " was not found")); }

    @Transactional
    public Account create(Account account) {
        account.setId(null);
        // Creation is never an archive operation; the dedicated endpoint is
        // the only way to archive an existing account.
        account.setArchived(false);
        normalize(account);
        ensureUniqueActiveName(account.getName(), null);
        ensureLedgerCurrency(account.getCurrency(), null);
        return accounts.save(account);
    }

    @Transactional
    public Account update(long id, Account incoming) {
        Account existing = get(id);
        normalize(incoming);
        ensureUniqueActiveName(incoming.getName(), id);
        ensureLedgerCurrency(incoming.getCurrency(), id);
        if (existing.isArchived() && existing.getOpeningBalance() != null && incoming.getOpeningBalance() != null
                && existing.getOpeningBalance().compareTo(incoming.getOpeningBalance()) != 0) {
            throw ApiException.conflict("An archived account's opening balance cannot be changed; restore it first");
        }
        existing.setName(incoming.getName());
        existing.setType(incoming.getType());
        existing.setOpeningBalance(incoming.getOpeningBalance());
        existing.setCurrency(incoming.getCurrency());
        existing.setColor(incoming.getColor());
        // Archive state is controlled exclusively by archive/restore endpoints;
        // an omitted archived field must not implicitly resurrect an account.
        return accounts.save(existing);
    }

    @Transactional
    public void archive(long id) {
        Account account = get(id);
        if (!account.isArchived() && recurringRules.existsByAccountIdAndActiveTrue(id)) {
            throw ApiException.conflict("Account is used by an active recurring rule; deactivate or move that rule first");
        }
        if (currentBalance(account).signum() != 0) {
            throw ApiException.conflict("Account balance must be zero before archiving; transfer or adjust the balance first");
        }
        if (!account.isArchived() && accounts.countByArchivedFalse() <= 1) {
            throw ApiException.conflict("At least one account must remain active");
        }
        account.setArchived(true);
        accounts.save(account);
    }

    @Transactional
    public Account restore(long id) {
        Account account = get(id);
        if (!account.isArchived()) return account;
        ensureUniqueActiveName(account.getName(), id);
        ensureLedgerCurrency(account.getCurrency(), id);
        account.setArchived(false);
        return accounts.save(account);
    }

    @Transactional(readOnly = true)
    public BigDecimal currentBalance(Account account) {
        BigDecimal balance = account.getOpeningBalance() == null ? BigDecimal.ZERO : account.getOpeningBalance();
        for (Transaction transaction : transactions.findByDeletedFalse()) {
            if (account.getId().equals(transaction.getAccountId())) {
                if (transaction.getAmount() == null || transaction.getType() == null) continue;
                balance = balance.add(transaction.getType() == Transaction.TransactionType.INCOME
                        ? transaction.getAmount() : transaction.getAmount().negate());
            }
        }
        return balance;
    }

    @Transactional(readOnly = true)
    public BigDecimal currentBalance(long id) { return currentBalance(get(id)); }

    /**
     * Every manually-created ledger row needs an account. Legacy databases and
     * an empty restore can legitimately have none, so create a safe local
     * default on demand instead of silently leaving an unlinked transaction.
     */
    @Transactional
    public Account ensureDefaultAccount() {
        return accounts.findByArchivedFalseOrderByNameAsc().stream().findFirst().orElseGet(() -> {
            Account account = new Account();
            account.setName("Cash");
            account.setType(Account.AccountType.CASH);
            account.setOpeningBalance(BigDecimal.ZERO);
            String currency = defaultLedgerCurrency();
            account.setCurrency(currency);
            return accounts.save(account);
        });
    }

    private void ensureUniqueActiveName(String name, Long currentId) {
        if (name == null) return;
        accounts.findByNameIgnoreCaseAndArchivedFalse(name).ifPresent(found -> {
            if (currentId == null || !found.getId().equals(currentId)) {
                throw ApiException.conflict("An active account with that name already exists");
            }
        });
    }

    /**
     * Amounts in this local ledger have no FX metadata. Keep every ledger
     * account on one currency so balances, budgets, and reports cannot add
     * unlike amounts. Archived accounts are included because their historical
     * transactions still contribute to cash-flow reports.
     */
    private void ensureLedgerCurrency(String currency, Long currentId) {
        if (currency == null) return;
        String normalized = currency.toUpperCase(java.util.Locale.ROOT);
        accounts.findAll().stream()
                .filter(existing -> currentId == null || !existing.getId().equals(currentId))
                .map(Account::getCurrency)
                .filter(existing -> existing != null)
                .filter(existing -> !normalized.equalsIgnoreCase(existing))
                .findFirst()
                .ifPresent(existing -> {
                    throw ApiException.conflict("All ledger accounts must use one currency (" + existing.toUpperCase(java.util.Locale.ROOT) + ")");
                });
        settings.findById(1).map(setting -> setting.getCurrency())
                .filter(base -> base != null && !normalized.equalsIgnoreCase(base))
                .ifPresent(base -> {
                    throw ApiException.conflict("Account currency must match the ledger currency configured in settings (" + base.toUpperCase(java.util.Locale.ROOT) + ")");
                });
    }

    private String defaultLedgerCurrency() {
        String configured = settings.findById(1).map(setting -> setting.getCurrency())
                .filter(value -> value != null && value.matches("[A-Za-z]{3}"))
                .map(value -> value.toUpperCase(java.util.Locale.ROOT))
                .orElse("EUR");
        Set<String> existingCurrencies = new LinkedHashSet<>();
        for (Account account : accounts.findAll()) {
            if (account.getCurrency() != null && !account.getCurrency().isBlank()) {
                existingCurrencies.add(account.getCurrency().trim().toUpperCase(java.util.Locale.ROOT));
            }
        }
        if (existingCurrencies.size() > 1) {
            throw ApiException.conflict("A default account cannot be created while ledger accounts use different currencies");
        }
        if (existingCurrencies.size() == 1 && !existingCurrencies.contains(configured)) {
            throw ApiException.conflict("Default account currency must match the ledger currency configured in settings");
        }
        return configured;
    }

    private void normalize(Account account) {
        if (account.getName() != null) account.setName(account.getName().trim().replaceAll("\\s+", " "));
        if (account.getCurrency() != null) account.setCurrency(account.getCurrency().trim().toUpperCase(java.util.Locale.ROOT));
        if (account.getOpeningBalance() == null) account.setOpeningBalance(BigDecimal.ZERO);
    }
}
