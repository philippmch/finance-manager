package com.example.finance.service;

import com.example.finance.exception.ApiException;
import com.example.finance.model.Account;
import com.example.finance.model.UserSettings;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.BudgetRepository;
import com.example.finance.repository.RecurringRuleRepository;
import com.example.finance.repository.SavingsGoalRepository;
import com.example.finance.repository.TransactionRepository;
import com.example.finance.repository.UserSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Service
public class SettingsService {
    private final UserSettingsRepository repository;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final BudgetRepository budgets;
    private final RecurringRuleRepository recurringRules;
    private final SavingsGoalRepository goals;
    public SettingsService(UserSettingsRepository repository, AccountRepository accounts,
                           TransactionRepository transactions, BudgetRepository budgets,
                           RecurringRuleRepository recurringRules, SavingsGoalRepository goals) {
        this.repository = repository;
        this.accounts = accounts;
        this.transactions = transactions;
        this.budgets = budgets;
        this.recurringRules = recurringRules;
        this.goals = goals;
    }
    @Transactional
    public UserSettings get() {
        UserSettings settings = repository.findById(1).orElseGet(() -> {
            UserSettings defaults = new UserSettings();
            defaults.setId(1);
            return repository.save(defaults);
        });
        String canonical = normalizeLocale(settings.getLocale());
        if (canonical == null) canonical = "en-GB";
        if (!canonical.equals(settings.getLocale())) {
            settings.setLocale(canonical);
            settings = repository.save(settings);
        }
        return settings;
    }
    @Transactional
    public UserSettings update(Map<String, Object> payload) {
        UserSettings settings = get();
        if (payload.containsKey("currency")) {
            String value = string(payload.get("currency"));
            if (value == null || !value.matches("[A-Za-z]{3}")) throw ApiException.badRequest("Currency must be a three-letter ISO code");
            ensureLedgerCurrency(value);
            settings.setCurrency(value.toUpperCase(Locale.ROOT));
        }
        if (payload.containsKey("locale")) {
            String value = normalizeLocale(string(payload.get("locale")));
            if (value == null) throw ApiException.badRequest("Locale is invalid");
            settings.setLocale(value);
        }
        if (payload.containsKey("firstDayOfWeek")) {
            Integer value = integer(payload.get("firstDayOfWeek"));
            if (value == null || value < 1 || value > 7) throw ApiException.badRequest("First day of week must be between 1 and 7");
            settings.setFirstDayOfWeek(value);
        } else if (payload.containsKey("weekStart")) {
            String value = string(payload.get("weekStart"));
            if ("MONDAY".equalsIgnoreCase(value)) settings.setFirstDayOfWeek(1);
            else if ("SUNDAY".equalsIgnoreCase(value)) settings.setFirstDayOfWeek(7);
            else throw ApiException.badRequest("weekStart must be MONDAY or SUNDAY");
        }
        if (payload.containsKey("theme")) {
            String value = string(payload.get("theme"));
            if (value == null || !(value.equalsIgnoreCase("LIGHT") || value.equalsIgnoreCase("DARK") || value.equalsIgnoreCase("SYSTEM"))) throw ApiException.badRequest("Theme must be LIGHT, DARK, or SYSTEM");
            settings.setTheme(value.toUpperCase(Locale.ROOT));
        }
        return repository.save(settings);
    }
    public Map<String, Object> view(UserSettings settings) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", settings.getId()); out.put("currency", settings.getCurrency()); out.put("locale", settings.getLocale()); out.put("firstDayOfWeek", settings.getFirstDayOfWeek());
        out.put("weekStart", settings.getFirstDayOfWeek() == 7 ? "SUNDAY" : "MONDAY"); out.put("theme", settings.getTheme().toLowerCase(Locale.ROOT)); out.put("themeValue", settings.getTheme()); out.put("version", settings.getVersion());
        return out;
    }
    private String string(Object value) { return value == null ? null : String.valueOf(value).trim(); }
    private Integer integer(Object value) { if (value instanceof Number n) return n.intValue(); try { return value == null ? null : Integer.valueOf(String.valueOf(value)); } catch (NumberFormatException ex) { return null; } }

    /** Shared with replacement-backup validation so restore cannot bypass the
     * same locale contract used by the settings endpoint. */
    public static boolean isValidLocale(String value) {
        return value != null && !value.isBlank() && value.length() <= 30
                && value.matches("[A-Za-z]{2,3}(-([A-Za-z]{2}|[0-9]{3}))?");
    }

    /**
     * Return the browser-Intl-safe spelling for a locale.  The API accepts
     * common underscore input (for example en_IE) but persists and returns
     * canonical BCP-47 hyphenated language/region tags (en-IE).
     */
    public static String normalizeLocale(String value) {
        if (value == null) return null;
        String candidate = value.trim().replace('_', '-');
        if (!isValidLocale(candidate)) return null;
        String[] parts = candidate.split("-");
        String language = parts[0].toLowerCase(Locale.ROOT);
        if (parts.length == 1) return language;
        return language + "-" + parts[1].toUpperCase(Locale.ROOT);
    }

    /**
     * This manager stores monetary values without exchange rates. Settings
     * therefore cannot switch the base currency after monetary data exists.
     * A brand-new, zeroed ledger is safe to switch atomically: all account
     * currency labels are changed in the same transaction as the setting.
     */
    private void ensureLedgerCurrency(String requested) {
        String normalized = requested.toUpperCase(Locale.ROOT);
        java.util.List<Account> allAccounts = accounts.findAll();
        String current = repository.findById(1).map(UserSettings::getCurrency).orElse(null);
        if (current != null && normalized.equalsIgnoreCase(current)) return;
        boolean emptyLedger = transactions.count() == 0
                && budgets.count() == 0
                && recurringRules.count() == 0
                && goals.count() == 0
                && allAccounts.stream().allMatch(account -> account.getOpeningBalance() == null
                || account.getOpeningBalance().signum() == 0);
        if (!emptyLedger) {
            String existing = allAccounts.stream().map(Account::getCurrency)
                    .filter(currency -> currency != null && !currency.isBlank())
                    .findFirst().orElse("unknown");
            throw ApiException.conflict("Settings currency must match the ledger currency (" + existing.toUpperCase(Locale.ROOT)
                    + "); currency changes are only allowed before monetary data exists");
        }
        allAccounts.forEach(account -> account.setCurrency(normalized));
        accounts.saveAll(allAccounts);
    }
}
