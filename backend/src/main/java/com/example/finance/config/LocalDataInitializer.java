package com.example.finance.config;

import com.example.finance.model.Account;
import com.example.finance.model.Category;
import com.example.finance.model.UserSettings;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.UserSettingsRepository;
import com.example.finance.repository.TransactionRepository;
import com.example.finance.model.Transaction;
import com.example.finance.service.CategoryService;
import com.example.finance.service.SettingsService;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/** Seeds only safe defaults and repairs legacy free-text category links. */
@Component
public class LocalDataInitializer {
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final UserSettingsRepository settings;
    private final TransactionRepository transactions;
    private final CategoryService categoryService;

    public LocalDataInitializer(AccountRepository accounts, CategoryRepository categories,
                                UserSettingsRepository settings, TransactionRepository transactions,
                                CategoryService categoryService) {
        this.accounts = accounts;
        this.categories = categories;
        this.settings = settings;
        this.transactions = transactions;
        this.categoryService = categoryService;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void initialize() {
        // Resolve settings before seeding the first account so an empty
        // restored USD/GBP ledger never gets a contradictory EUR default.
        UserSettings userSettings = settings.findById(1).orElseGet(() -> {
            UserSettings defaults = new UserSettings();
            defaults.setId(1);
            return settings.save(defaults);
        });
        String canonicalLocale = SettingsService.normalizeLocale(userSettings.getLocale());
        if (canonicalLocale == null) canonicalLocale = "en-GB";
        if (!canonicalLocale.equals(userSettings.getLocale())) {
            userSettings.setLocale(canonicalLocale);
            settings.save(userSettings);
        }
        String ledgerCurrency = userSettings.getCurrency() != null
                && userSettings.getCurrency().matches("[A-Za-z]{3}")
                ? userSettings.getCurrency().toUpperCase(Locale.ROOT) : "EUR";
        if (accounts.count() == 0) {
            Account cash = new Account();
            cash.setName("Cash");
            cash.setType(Account.AccountType.CASH);
            cash.setOpeningBalance(BigDecimal.ZERO);
            cash.setCurrency(ledgerCurrency);
            accounts.save(cash);
        }
        if (categories.count() == 0) {
            List<String> expenseDefaults = List.of("Food & Dining", "Housing", "Transportation", "Shopping", "Utilities", "Healthcare", "Entertainment");
            for (String name : expenseDefaults) {
                Category category = new Category();
                category.setName(name);
                category.setNormalizedName(Category.normalize(name));
                category.setType(Category.CategoryType.EXPENSE);
                category.setDefaultCategory(true);
                categories.save(category);
            }
            for (String name : List.of("Salary", "Other Income")) {
                Category category = new Category();
                category.setName(name);
                category.setNormalizedName(Category.normalize(name));
                category.setType(Category.CategoryType.INCOME);
                category.setDefaultCategory(true);
                categories.save(category);
            }
        }
        categoryService.backfillLegacyTransactions();
        // Legacy rows had no account concept. Put them in the seeded default
        // account so balances and net worth do not silently omit history.
        Account defaultAccount = accounts.findByArchivedFalseOrderByNameAsc().stream().findFirst().orElse(null);
        if (defaultAccount != null) {
            for (Transaction transaction : transactions.findByDeletedFalse()) {
                if (transaction.getAccountId() == null) {
                    transaction.setAccountId(defaultAccount.getId());
                    transactions.save(transaction);
                }
            }
        }
    }
}
