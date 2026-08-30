package com.example.finance.service;

import com.example.finance.dto.ImportResult;
import com.example.finance.exception.ApiException;
import com.example.finance.model.Account;
import com.example.finance.model.Budget;
import com.example.finance.model.Category;
import com.example.finance.model.RecurringRule;
import com.example.finance.model.SavingsGoal;
import com.example.finance.model.Transaction;
import com.example.finance.model.UserSettings;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.BudgetRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.RecurringRuleRepository;
import com.example.finance.repository.SavingsGoalRepository;
import com.example.finance.repository.TransactionRepository;
import com.example.finance.repository.UserSettingsRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;

@Service
public class DataService {
    private static final int MAX_CSV_BYTES = 20 * 1024 * 1024;
    private static final DateTimeFormatter SNAPSHOT_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private final ObjectMapper mapper;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final TransactionRepository transactions;
    private final BudgetRepository budgets;
    private final RecurringRuleRepository recurringRules;
    private final SavingsGoalRepository goals;
    private final UserSettingsRepository settings;
    private final TransactionService transactionService;
    private final TransferService transferService;
    private final CategoryService categoryService;
    private final String configuredBackupDirectory;
    private final EntityManager entityManager;

    public DataService(ObjectMapper mapper, AccountRepository accounts, CategoryRepository categories, TransactionRepository transactions,
                       BudgetRepository budgets, RecurringRuleRepository recurringRules, SavingsGoalRepository goals,
                       UserSettingsRepository settings, TransactionService transactionService, TransferService transferService,
                       CategoryService categoryService,
                       EntityManager entityManager,
                       @Value("${finance.backup.directory:}") String configuredBackupDirectory) {
        this.mapper = mapper; this.accounts = accounts; this.categories = categories; this.transactions = transactions; this.budgets = budgets; this.recurringRules = recurringRules; this.goals = goals; this.settings = settings; this.transactionService = transactionService; this.transferService = transferService; this.categoryService = categoryService; this.entityManager = entityManager; this.configuredBackupDirectory = configuredBackupDirectory;
    }

    @Transactional
    public Map<String, Object> exportData() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("format", "finance-manager-backup"); result.put("version", 1);
        result.put("exportedAt", LocalDateTime.now()); result.put("accounts", accounts.findAll()); result.put("categories", categories.findAll()); result.put("transactions", transactions.findAll());
        result.put("budgets", budgets.findAll()); result.put("recurringRules", recurringRules.findAll()); result.put("savingsGoals", goals.findAll());
        UserSettings userSettings = settings.findById(1).orElse(null);
        if (userSettings != null) {
            String canonicalLocale = SettingsService.normalizeLocale(userSettings.getLocale());
            if (canonicalLocale == null) canonicalLocale = "en-GB";
            if (!canonicalLocale.equals(userSettings.getLocale())) {
                userSettings.setLocale(canonicalLocale);
                userSettings = settings.save(userSettings);
            }
        }
        result.put("settings", userSettings);
        return result;
    }

    @Transactional
    public String restore(JsonNode root) {
        validateBackup(root);
        String snapshotFile = createPreRestoreSnapshot();
        try {
            // Explicit restore is a replacement operation. Generated IDs are
            // remapped rather than forced into identity columns, preserving
            // every relationship while working with both H2 and future DBs.
            // The snapshot export may have loaded rows into this persistence
            // context; clear it before bulk deletion so replacement entities
            // (notably the singleton settings row) cannot collide by id.
            entityManager.clear();
            transactions.deleteAllInBatch(); budgets.deleteAllInBatch(); recurringRules.deleteAllInBatch(); goals.deleteAllInBatch(); accounts.deleteAllInBatch(); categories.deleteAllInBatch(); settings.deleteAllInBatch();
            entityManager.clear();

            Map<Long, Long> categoryIds = new LinkedHashMap<>();
            if (root.has("categories") && root.get("categories").isArray()) {
                List<Category> imported = new ArrayList<>(); List<Long> oldIds = new ArrayList<>();
                for (JsonNode node : root.get("categories")) { oldIds.add(oldId(node)); Category value = mapper.treeToValue(node, Category.class); value.setId(null); value.setVersion(null); value.setNormalizedName(Category.normalize(value.getName())); imported.add(value); }
                List<Category> saved = categories.saveAll(imported); for (int i = 0; i < saved.size(); i++) if (oldIds.get(i) != null) categoryIds.put(oldIds.get(i), saved.get(i).getId());
            }
            Map<Long, Long> accountIds = new LinkedHashMap<>();
            if (root.has("accounts") && root.get("accounts").isArray()) {
                List<Account> imported = new ArrayList<>(); List<Long> oldIds = new ArrayList<>();
                for (JsonNode node : root.get("accounts")) { oldIds.add(oldId(node)); Account value = mapper.treeToValue(node, Account.class); value.setId(null); value.setVersion(null); imported.add(value); }
                List<Account> saved = accounts.saveAll(imported); for (int i = 0; i < saved.size(); i++) if (oldIds.get(i) != null) accountIds.put(oldIds.get(i), saved.get(i).getId());
            }
            // A manually-created/imported row without an account must still be
            // usable.  Create the fallback before transaction rows are saved.
            String backupCurrency = root.get("settings").get("currency").stringValue().trim().toUpperCase(java.util.Locale.ROOT);
            Account fallback = accounts.findByArchivedFalseOrderByNameAsc().stream().findFirst().orElseGet(() -> {
                Account account = new Account(); account.setName("Cash"); account.setType(Account.AccountType.CASH); account.setCurrency(backupCurrency); account.setOpeningBalance(BigDecimal.ZERO); return accounts.save(account);
            });
            if (root.has("budgets") && root.get("budgets").isArray()) {
                List<Budget> imported = new ArrayList<>(); for (JsonNode node : root.get("budgets")) { Budget value = mapper.treeToValue(node, Budget.class); value.setId(null); value.setVersion(null); value.setCategoryId(remap(value.getCategoryId(), categoryIds)); imported.add(value); } budgets.saveAll(imported);
            }
            Map<Long, Long> recurringIds = new LinkedHashMap<>();
            if (root.has("recurringRules") && root.get("recurringRules").isArray()) {
                List<RecurringRule> imported = new ArrayList<>(); List<Long> oldIds = new ArrayList<>();
                for (JsonNode node : root.get("recurringRules")) {
                    oldIds.add(oldId(node));
                    RecurringRule value = mapper.treeToValue(node, RecurringRule.class);
                    value.setId(null); value.setVersion(null);
                    value.setCategoryId(remap(value.getCategoryId(), categoryIds));
                    value.setAccountId(remap(value.getAccountId(), accountIds));
                    if (value.getCategoryId() != null) {
                        categories.findById(value.getCategoryId()).ifPresent(c -> value.setCategory(c.getName()));
                    } else if (value.getCategory() != null && !value.getCategory().isBlank()) {
                        Category canonical = categoryService.findOrCreate(value.getCategory(), value.getType());
                        if (canonical != null) {
                            value.setCategoryId(canonical.getId());
                            value.setCategory(canonical.getName());
                        }
                    }
                    imported.add(value);
                }
                List<RecurringRule> saved = recurringRules.saveAll(imported); for (int i = 0; i < saved.size(); i++) if (oldIds.get(i) != null) recurringIds.put(oldIds.get(i), saved.get(i).getId());
            }
            if (root.has("savingsGoals") && root.get("savingsGoals").isArray()) {
                List<SavingsGoal> imported = new ArrayList<>(); for (JsonNode node : root.get("savingsGoals")) { SavingsGoal value = mapper.treeToValue(node, SavingsGoal.class); value.setId(null); value.setVersion(null); value.setAccountId(remap(value.getAccountId(), accountIds)); imported.add(value); } goals.saveAll(imported);
            }
            if (root.has("transactions") && root.get("transactions").isArray()) {
                List<Transaction> imported = new ArrayList<>();
                for (JsonNode node : root.get("transactions")) {
                    Transaction value = mapper.treeToValue(node, Transaction.class); value.setId(null); value.setVersion(null);
                    value.setAccountId(value.getAccountId() == null ? fallback.getId() : remap(value.getAccountId(), accountIds));
                    value.setCategoryId(remap(value.getCategoryId(), categoryIds));
                    value.setRecurrenceId(remap(value.getRecurrenceId(), recurringIds));
                    if (value.getCategoryId() != null) {
                        categories.findById(value.getCategoryId()).ifPresent(c -> value.setCategory(c.getName()));
                    } else if (value.getCategory() != null && !value.getCategory().isBlank()) {
                        Category canonical = categoryService.findOrCreate(value.getCategory(), value.getType());
                        if (canonical != null) {
                            value.setCategoryId(canonical.getId());
                            value.setCategory(canonical.getName());
                        }
                    }
                    if (value.getStatus() == null) value.setStatus(Transaction.TransactionStatus.CLEARED);
                    imported.add(value);
                }
                transactions.saveAll(imported);
            }
            if (root.has("settings") && !root.get("settings").isNull()) {
                UserSettings restoredSettings = mapper.treeToValue(root.get("settings"), UserSettings.class);
                restoredSettings.setId(1); restoredSettings.setVersion(null);
                restoredSettings.setLocale(SettingsService.normalizeLocale(restoredSettings.getLocale()));
                settings.save(restoredSettings);
            }
            if (accounts.count() == 0) {
                Account account = new Account(); account.setName("Cash"); account.setType(Account.AccountType.CASH); account.setCurrency(backupCurrency); account.setOpeningBalance(BigDecimal.ZERO); accounts.save(account);
            }
            if (settings.findById(1).isEmpty()) { UserSettings defaults = new UserSettings(); defaults.setId(1); settings.save(defaults); }
            return snapshotFile;
        } catch (RuntimeException ex) {
            if (ex instanceof ApiException api) throw api;
            throw ApiException.badRequest("Backup could not be restored: " + ex.getMessage());
        }
    }

    /**
     * Capture the complete pre-restore state before the replacement deletes
     * anything.  The temp file is written and forced to stable storage, then
     * atomically renamed in the same directory.  A successful return is the
     * contract that the snapshot was saved; callers expose its stable file
     * name to the UI without leaking an absolute filesystem path.
     */
    private String createPreRestoreSnapshot() {
        Path directory = resolveBackupDirectory();
        String fileName = "pre-restore-" + LocalDateTime.now().format(SNAPSHOT_TIMESTAMP)
                + "-" + UUID.randomUUID() + ".json";
        Path temporary = null;
        try {
            Files.createDirectories(directory);
            byte[] snapshot = mapper.writeValueAsBytes(exportData());
            temporary = Files.createTempFile(directory, ".pre-restore-", ".tmp");
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(snapshot);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            Path destination = directory.resolve(fileName);
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                throw new IOException("Atomic snapshot publication is not supported", ex);
            }
            temporary = null;
            forceDirectory(directory);
            return fileName;
        } catch (IOException | RuntimeException ex) {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            }
            throw ApiException.backupFailure("Restore aborted: pre-restore snapshot could not be saved");
        }
    }

    private Path resolveBackupDirectory() {
        if (configuredBackupDirectory != null && !configuredBackupDirectory.isBlank()) {
            return Paths.get(configuredBackupDirectory).toAbsolutePath().normalize();
        }
        Path workingDirectory = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        Path repositoryRoot = workingDirectory.getFileName() != null
                && "backend".equalsIgnoreCase(workingDirectory.getFileName().toString())
                && workingDirectory.getParent() != null
                ? workingDirectory.getParent() : workingDirectory;
        return repositoryRoot.resolve("backups").normalize();
    }

    private void forceDirectory(Path directory) throws IOException {
        // Windows does not permit opening a directory as a FileChannel. The
        // snapshot file itself is always force(true)'d; POSIX filesystems also
        // receive a directory fsync so the atomic rename is durable.
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win")) return;
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (UnsupportedOperationException | AccessDeniedException ex) {
            // A filesystem may not expose directory fsync even on POSIX. The
            // file force and atomic move have still completed successfully.
        }
    }

    /**
     * Validate the complete replacement document before issuing the first
     * delete.  This is intentionally stricter than Jackson's bean binding:
     * malformed references, duplicate identifiers, invalid enum values and
     * broken transfer groups must never turn a restore into a partial wipe.
     */
    private void validateBackup(JsonNode root) {
        if (root == null || !root.isObject()) throw ApiException.badRequest("Backup must be a JSON object");
        if (!root.has("format") || !root.get("format").isString() || !"finance-manager-backup".equals(root.get("format").stringValue())) {
            throw ApiException.badRequest("Backup format is unsupported");
        }
        if (!root.has("version") || !root.get("version").isIntegralNumber() || root.get("version").asInt() != 1) {
            throw ApiException.badRequest("Backup version is unsupported");
        }
        JsonNode accountsNode = requiredArray(root, "accounts");
        JsonNode categoriesNode = requiredArray(root, "categories");
        JsonNode transactionsNode = requiredArray(root, "transactions");
        JsonNode budgetsNode = requiredArray(root, "budgets");
        JsonNode recurringNode = requiredArray(root, "recurringRules");
        JsonNode goalsNode = requiredArray(root, "savingsGoals");
        JsonNode settingsNode = root.get("settings");
        if (settingsNode == null || !settingsNode.isObject()) throw ApiException.badRequest("Backup settings must be an object");

        Set<Long> accountIds = new LinkedHashSet<>();
        Map<Long, String> accountCurrencies = new LinkedHashMap<>();
        Map<Long, Boolean> accountArchived = new LinkedHashMap<>();
        Set<Long> categoryIds = new LinkedHashSet<>();
        Map<Long, Category.CategoryType> categoryTypes = new LinkedHashMap<>();
        Map<String, Category.CategoryType> categoryTypesByName = new LinkedHashMap<>();
        Map<Long, Boolean> categoryArchived = new LinkedHashMap<>();
        Map<String, Boolean> categoryArchivedByName = new LinkedHashMap<>();
        Set<Long> recurringIds = new LinkedHashSet<>();
        Set<Long> transactionIds = new LinkedHashSet<>();
        Set<Long> budgetIds = new LinkedHashSet<>();
        Set<Long> goalIds = new LinkedHashSet<>();
        Set<String> externalIds = new LinkedHashSet<>();
        Set<String> recurrencePairs = new LinkedHashSet<>();
        Set<String> activeAccountNames = new LinkedHashSet<>();
        Set<String> ledgerCurrencies = new LinkedHashSet<>();
        Set<String> activeCategoryNames = new LinkedHashSet<>();
        Map<Long, BigDecimal> restoredBalances = new LinkedHashMap<>();

        for (JsonNode node : accountsNode) {
            requireObject(node, "account");
            long id = requiredId(node, "account"); if (!accountIds.add(id)) duplicate("account id");
            String name = requiredText(node, "name", "account");
            requiredEnum(node, "type", Account.AccountType.class, "account");
            requiredSignedDecimal(node, "openingBalance", "account");
            String currency = requiredText(node, "currency", "account");
            if (!currency.matches("[A-Za-z]{3}")) throw ApiException.badRequest("Account currency must be a three-letter ISO code");
            accountCurrencies.put(id, currency.toUpperCase(java.util.Locale.ROOT));
            accountArchived.put(id, optionalBoolean(node, "archived", false));
            String normalizedName = name.trim().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
            if (!optionalBoolean(node, "archived", false) && !activeAccountNames.add(normalizedName)) duplicate("active account name");
            ledgerCurrencies.add(currency.toUpperCase(java.util.Locale.ROOT));
            restoredBalances.put(id, requiredSignedDecimal(node, "openingBalance", "account"));
            convert(node, Account.class, "account");
        }
        for (JsonNode node : categoriesNode) {
            requireObject(node, "category");
            long id = requiredId(node, "category"); if (!categoryIds.add(id)) duplicate("category id");
            String name = requiredText(node, "name", "category");
            categoryTypes.put(id, Category.CategoryType.valueOf(requiredEnum(node, "type", Category.CategoryType.class, "category")));
            categoryTypesByName.put(Category.normalize(name), categoryTypes.get(id));
            boolean archived = optionalBoolean(node, "archived", false);
            categoryArchived.put(id, archived);
            categoryArchivedByName.put(Category.normalize(name), archived);
            if (!archived && !activeCategoryNames.add(Category.normalize(name))) duplicate("active category name");
            convert(node, Category.class, "category");
        }
        Set<String> budgetKeys = new LinkedHashSet<>();
        for (JsonNode node : budgetsNode) {
            requireObject(node, "budget"); long budgetId = requiredId(node, "budget"); if (!budgetIds.add(budgetId)) duplicate("budget id");
            long categoryId = requiredLong(node, "categoryId", "budget"); requireReference(categoryIds, categoryId, "budget categoryId");
            if (Boolean.TRUE.equals(categoryArchived.get(categoryId))) {
                throw ApiException.badRequest("Backup budget cannot reference an archived category");
            }
            if (categoryTypes.get(categoryId) == Category.CategoryType.INCOME) {
                throw ApiException.badRequest("Backup budgets require an expense or BOTH category");
            }
            String period = requiredText(node, "period", "budget"); parsePeriod(period);
            requiredDecimal(node, "amount", "budget", true); optionalBoolean(node, "rollover", false);
            if (!budgetKeys.add(categoryId + "|" + period)) duplicate("budget category and period");
            convert(node, Budget.class, "budget");
        }
        for (JsonNode node : recurringNode) {
            requireObject(node, "recurring rule"); long id = requiredId(node, "recurring rule"); if (!recurringIds.add(id)) duplicate("recurring rule id");
            requiredEnum(node, "frequency", RecurringRule.Frequency.class, "recurring rule");
            if (requiredLong(node, "intervalValue", "recurring rule") < 1) throw ApiException.badRequest("Recurring interval must be at least 1");
            LocalDate due = requiredDate(node, "nextDueDate", "recurring rule");
            if (node.has("endDate") && !node.get("endDate").isNull() && requiredDate(node, "endDate", "recurring rule").isBefore(due)) throw ApiException.badRequest("Recurring endDate cannot be before nextDueDate");
            requiredText(node, "description", "recurring rule"); requiredDecimal(node, "amount", "recurring rule", false);
            Transaction.TransactionType recurringType = Transaction.TransactionType.valueOf(requiredEnum(node, "type", Transaction.TransactionType.class, "recurring rule"));
            boolean activeRecurring = optionalBoolean(node, "active", true);
            optionalReference(node, "categoryId", categoryIds, "recurring categoryId");
            if (node.has("categoryId") && !node.get("categoryId").isNull()) {
                long categoryId = node.get("categoryId").asLong();
                if (activeRecurring && Boolean.TRUE.equals(categoryArchived.get(categoryId))) {
                    throw ApiException.badRequest("Active recurring rule cannot reference an archived category");
                }
                ensureCategorySupports(categoryTypes.get(categoryId), recurringType, "recurring rule categoryId");
            }
            if (!node.has("categoryId") || node.get("categoryId").isNull()) {
                String categoryName = node.has("categoryName") ? optionalText(node, "categoryName") : optionalText(node, "category");
                if (categoryName != null && !categoryName.isBlank()) {
                    if (activeRecurring && Boolean.TRUE.equals(categoryArchivedByName.get(Category.normalize(categoryName)))) {
                        throw ApiException.badRequest("Active recurring rule cannot reference an archived category");
                    }
                    ensureCategorySupports(categoryTypesByName.get(Category.normalize(categoryName)), recurringType, "recurring rule category");
                }
            }
            optionalReference(node, "accountId", accountIds, "recurring accountId");
            if (activeRecurring && node.has("accountId") && !node.get("accountId").isNull()
                    && Boolean.TRUE.equals(accountArchived.get(node.get("accountId").asLong()))) {
                throw ApiException.badRequest("Active recurring rule cannot reference an archived account");
            }
            optionalBoolean(node, "autoPost", true); convert(node, RecurringRule.class, "recurring rule");
        }
        for (JsonNode node : goalsNode) {
            requireObject(node, "savings goal"); long goalId = requiredId(node, "savings goal"); if (!goalIds.add(goalId)) duplicate("savings goal id"); requiredText(node, "name", "savings goal");
            requiredDecimal(node, "targetAmount", "savings goal", false); requiredDecimal(node, "currentAmount", "savings goal", true);
            optionalReference(node, "accountId", accountIds, "savings goal accountId"); optionalDate(node, "targetDate", "savings goal");
            convert(node, SavingsGoal.class, "savings goal");
        }
        Map<String, List<JsonNode>> transferGroups = new LinkedHashMap<>();
        for (JsonNode node : transactionsNode) {
            requireObject(node, "transaction"); long id = requiredId(node, "transaction"); if (!transactionIds.add(id)) duplicate("transaction id");
            requiredText(node, "description", "transaction"); requiredDecimal(node, "amount", "transaction", false); requiredDateTime(node, "date", "transaction");
            String type = requiredEnum(node, "type", Transaction.TransactionType.class, "transaction");
            boolean hasCategoryId = node.has("categoryId") && !node.get("categoryId").isNull();
            String category = optionalText(node, "category"); if (!hasCategoryId && (category == null || category.isBlank())) throw ApiException.badRequest("Transaction category or categoryId is required");
            optionalReference(node, "categoryId", categoryIds, "transaction categoryId");
            if (hasCategoryId) ensureCategorySupports(categoryTypes.get(node.get("categoryId").asLong()), Transaction.TransactionType.valueOf(type), "transaction categoryId");
            if (!node.has("accountId") || node.get("accountId").isNull()) throw ApiException.badRequest("Transaction accountId is required");
            optionalReference(node, "accountId", accountIds, "transaction accountId");
            Long recurringRuleId = optionalLong(node, "recurringRuleId", "transaction recurringRuleId");
            Long recurrenceId = optionalLong(node, "recurrenceId", "transaction recurrenceId");
            if (recurringRuleId != null && recurrenceId != null && !recurringRuleId.equals(recurrenceId)) {
                throw ApiException.badRequest("Transaction recurringRuleId and recurrenceId disagree");
            }
            Long effectiveRecurrenceId = recurringRuleId != null ? recurringRuleId : recurrenceId;
            if (effectiveRecurrenceId != null) requireReference(recurringIds, effectiveRecurrenceId, "transaction recurringRuleId");
            boolean hasRecurrenceDate = node.has("recurrenceDate") && !node.get("recurrenceDate").isNull();
            if (effectiveRecurrenceId != null && !hasRecurrenceDate) throw ApiException.badRequest("Transaction recurrenceDate is required with recurringRuleId");
            if (effectiveRecurrenceId == null && hasRecurrenceDate) throw ApiException.badRequest("Transaction recurrenceDate requires recurringRuleId");
            if (hasRecurrenceDate) {
                LocalDate recurrenceDate = requiredDate(node, "recurrenceDate", "transaction");
                if (!recurrencePairs.add(effectiveRecurrenceId + "|" + recurrenceDate)) duplicate("transaction recurrence pair");
            }
            if (node.has("status") && !node.get("status").isNull()) requiredEnum(node, "status", Transaction.TransactionStatus.class, "transaction");
            String externalId = optionalText(node, "externalId"); if (externalId != null && !externalIds.add(externalId.trim())) duplicate("transaction externalId");
            String transferGroupId = optionalText(node, "transferGroupId");
            if (transferGroupId != null) transferGroups.computeIfAbsent(transferGroupId, ignored -> new ArrayList<>()).add(node);
            if (transferGroupId != null && (!hasCategoryId || !node.has("accountId") || node.get("accountId").isNull())) throw ApiException.badRequest("Transfer legs require accountId and categoryId");
            if (!optionalBoolean(node, "deleted", false)) {
                long accountId = node.get("accountId").asLong();
                BigDecimal signedAmount = "INCOME".equals(type)
                        ? node.get("amount").decimalValue() : node.get("amount").decimalValue().negate();
                restoredBalances.merge(accountId, signedAmount, BigDecimal::add);
            }
            // Force enum/date/number conversion before the replacement starts.
            convert(node, Transaction.class, "transaction");
            if ("INCOME".equals(type) && node.has("amount") && node.get("amount").decimalValue().signum() <= 0) throw ApiException.badRequest("Transaction amount must be greater than zero");
        }
        for (Map.Entry<String, List<JsonNode>> entry : transferGroups.entrySet()) validateTransferGroup(entry.getKey(), entry.getValue(), accountCurrencies);
        for (JsonNode node : accountsNode) {
            if (optionalBoolean(node, "archived", false)
                    && restoredBalances.getOrDefault(requiredId(node, "account"), BigDecimal.ZERO).signum() != 0) {
                throw ApiException.badRequest("Archived account balance must be zero in backup");
            }
        }
        validateSettings(settingsNode);
        if (ledgerCurrencies.size() > 1) {
            throw ApiException.badRequest("Backup accounts must use one ledger currency");
        }
        if (ledgerCurrencies.size() == 1) {
            String settingsCurrency = requiredText(settingsNode, "currency", "settings").toUpperCase(java.util.Locale.ROOT);
            if (!ledgerCurrencies.contains(settingsCurrency)) {
                throw ApiException.badRequest("Backup settings currency must match the account ledger currency");
            }
        }
    }

    private JsonNode requiredArray(JsonNode root, String name) { JsonNode value = root.get(name); if (value == null || !value.isArray()) throw ApiException.badRequest("Backup field '" + name + "' must be an array"); return value; }
    private void requireObject(JsonNode node, String label) { if (node == null || !node.isObject()) throw ApiException.badRequest("Each " + label + " must be an object"); }
    private long requiredId(JsonNode node, String label) { if (!node.has("id") || !node.get("id").isIntegralNumber() || node.get("id").asLong() <= 0) throw ApiException.badRequest("Each " + label + " must have a positive id"); return node.get("id").asLong(); }
    private long requiredLong(JsonNode node, String name, String label) { if (!node.has(name) || !node.get(name).isIntegralNumber()) throw ApiException.badRequest(label + " " + name + " is required"); return node.get(name).asLong(); }
    private String requiredText(JsonNode node, String name, String label) { String value = optionalText(node, name); if (value == null || value.isBlank()) throw ApiException.badRequest(label + " " + name + " is required"); return value; }
    private String optionalText(JsonNode node, String name) {
        JsonNode value = node.get(name);
        if (value == null || value.isNull()) return null;
        if (!value.isString()) throw ApiException.badRequest(name + " must be text");
        return value.stringValue();
    }
    private String requiredEnum(JsonNode node, String name, Class<? extends Enum<?>> type, String label) { String value = requiredText(node, name, label).toUpperCase(java.util.Locale.ROOT); for (Enum<?> constant : type.getEnumConstants()) if (constant.name().equals(value)) return value; throw ApiException.badRequest(label + " " + name + " is invalid"); }
    private BigDecimal requiredDecimal(JsonNode node, String name, String label, boolean allowZero) { JsonNode value = node.get(name); if (value == null || !value.isNumber()) throw ApiException.badRequest(label + " " + name + " is required"); BigDecimal amount = value.decimalValue(); if ((!allowZero && amount.signum() <= 0) || (allowZero && amount.signum() < 0) || amount.scale() > 2) throw ApiException.badRequest(label + " " + name + " is invalid"); return amount; }
    private BigDecimal requiredSignedDecimal(JsonNode node, String name, String label) { JsonNode value = node.get(name); if (value == null || !value.isNumber() || value.decimalValue().scale() > 2) throw ApiException.badRequest(label + " " + name + " is invalid"); return value.decimalValue(); }
    private LocalDate requiredDate(JsonNode node, String name, String label) { String value = requiredText(node, name, label); try { return LocalDate.parse(value); } catch (Exception ex) { throw ApiException.badRequest(label + " " + name + " is invalid"); } }
    private void optionalDate(JsonNode node, String name, String label) { if (node.has(name) && !node.get(name).isNull()) requiredDate(node, name, label); }
    private void requiredDateTime(JsonNode node, String name, String label) { String value = requiredText(node, name, label); try { LocalDateTime.parse(value); } catch (Exception ex) { throw ApiException.badRequest(label + " " + name + " is invalid"); } }
    private boolean optionalBoolean(JsonNode node, String name, boolean defaultValue) { if (!node.has(name) || node.get(name).isNull()) return defaultValue; if (!node.get(name).isBoolean()) throw ApiException.badRequest(name + " must be boolean"); return node.get(name).asBoolean(); }
    private void requireReference(Set<Long> ids, long id, String label) { if (!ids.contains(id)) throw ApiException.badRequest(label + " references a missing row"); }
    private void optionalReference(JsonNode node, String name, Set<Long> ids, String label) { if (node.has(name) && !node.get(name).isNull()) requireReference(ids, requiredLong(node, name, label), label); }
    private Long optionalLong(JsonNode node, String name, String label) { return node.has(name) && !node.get(name).isNull() ? requiredLong(node, name, label) : null; }
    private void ensureCategorySupports(Category.CategoryType categoryType, Transaction.TransactionType transactionType, String label) {
        if (categoryType == null || categoryType == Category.CategoryType.BOTH) return;
        if ((transactionType == Transaction.TransactionType.INCOME && categoryType != Category.CategoryType.INCOME)
                || (transactionType == Transaction.TransactionType.EXPENSE && categoryType != Category.CategoryType.EXPENSE)) throw ApiException.badRequest(label + " does not support this transaction type");
    }
    private void duplicate(String what) { throw ApiException.badRequest("Duplicate " + what + " in backup"); }
    private void convert(JsonNode node, Class<?> type, String label) { try { mapper.treeToValue(node, type); } catch (Exception ex) { throw ApiException.badRequest("Invalid " + label + ": " + ex.getMessage()); } }
    private void parsePeriod(String value) { try { if (!value.matches("\\d{4}-\\d{2}")) throw new IllegalArgumentException(); java.time.YearMonth.parse(value); } catch (Exception ex) { throw ApiException.badRequest("Budget period must be YYYY-MM"); } }
    private void validateSettings(JsonNode node) {
        String currency = requiredText(node, "currency", "settings"); if (!currency.matches("[A-Za-z]{3}")) throw ApiException.badRequest("Settings currency must be a three-letter ISO code");
        String locale = requiredText(node, "locale", "settings"); if (SettingsService.normalizeLocale(locale) == null) throw ApiException.badRequest("Settings locale is invalid");
        long firstDay = requiredLong(node, "firstDayOfWeek", "settings"); if (firstDay < 1 || firstDay > 7) throw ApiException.badRequest("Settings firstDayOfWeek must be between 1 and 7");
        String theme = requiredText(node, "theme", "settings"); if (!Set.of("LIGHT", "DARK", "SYSTEM").contains(theme.toUpperCase(java.util.Locale.ROOT))) throw ApiException.badRequest("Settings theme is invalid"); convert(node, UserSettings.class, "settings");
    }
    private void validateTransferGroup(String groupId, List<JsonNode> legs, Map<Long, String> accountCurrencies) {
        if (legs.size() != 2) throw ApiException.badRequest("Transfer group " + groupId + " must contain exactly two legs");
        JsonNode first = legs.get(0), second = legs.get(1); String firstType = requiredText(first, "type", "transfer leg").toUpperCase(java.util.Locale.ROOT); String secondType = requiredText(second, "type", "transfer leg").toUpperCase(java.util.Locale.ROOT);
        if (firstType.equals(secondType) || !((firstType.equals("INCOME") && secondType.equals("EXPENSE")) || (firstType.equals("EXPENSE") && secondType.equals("INCOME")))) throw ApiException.badRequest("Transfer group " + groupId + " must have one income and one expense leg");
        if (first.get("amount").decimalValue().compareTo(second.get("amount").decimalValue()) != 0) throw ApiException.badRequest("Transfer group " + groupId + " is unbalanced");
        if (first.get("accountId").asLong() == second.get("accountId").asLong()) throw ApiException.badRequest("Transfer group " + groupId + " must use distinct accounts");
        String firstCurrency = accountCurrencies.get(first.get("accountId").asLong()), secondCurrency = accountCurrencies.get(second.get("accountId").asLong());
        if (firstCurrency == null || secondCurrency == null || !firstCurrency.equalsIgnoreCase(secondCurrency)) throw ApiException.badRequest("Transfer group " + groupId + " uses different currencies");
        if (optionalBoolean(first, "deleted", false) != optionalBoolean(second, "deleted", false)) {
            throw ApiException.badRequest("Transfer group " + groupId + " must have a consistent deleted state");
        }
    }

    private Long oldId(JsonNode node) { return node.has("id") && !node.get("id").isNull() ? node.get("id").asLong() : null; }
    private Long remap(Long id, Map<Long, Long> mappings) { return id == null ? null : mappings.get(id); }

    @Transactional(readOnly = true)
    public String exportCsv(LocalDate from, LocalDate to) {
        StringWriter writer = new StringWriter();
        try (CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setHeader("id", "description", "amount", "date", "category", "categoryId", "type", "accountId", "payee", "notes", "tags", "status", "recurringRuleId", "recurrenceDate", "transferGroupId", "externalId", "deleted").get())) {
            for (Transaction t : transactions.findAll()) {
                // CSV is a ledger interchange format, not a recycle bin.  A
                // soft-deleted row is intentionally omitted and can still be
                // retained/restored through JSON backup.
                if (t.isDeleted()) continue;
                if (from != null && (t.getDate() == null || t.getDate().toLocalDate().isBefore(from))) continue;
                if (to != null && (t.getDate() == null || t.getDate().toLocalDate().isAfter(to))) continue;
                printer.printRecord(t.getId(), encodeCsvText(t.getDescription()), t.getAmount(), t.getDate(),
                        encodeCsvText(t.getCategory()), t.getCategoryId(), t.getType(), t.getAccountId(),
                        encodeCsvText(t.getPayee()), encodeCsvText(t.getNotes()), encodeCsvText(t.getTags()),
                        t.getStatus(), t.getRecurrenceId(), t.getRecurrenceDate(),
                        encodeCsvText(t.getTransferGroupId()), encodeCsvText(t.getExternalId()), t.isDeleted());
            }
            return writer.toString();
        } catch (IOException ex) { throw ApiException.badRequest("Transactions could not be exported"); }
    }

    @Transactional
    public ImportResult importCsv(String csv, boolean dryRun) {
        if (csv == null || csv.isBlank()) throw ApiException.badRequest("CSV file is empty");
        if (csv.getBytes(StandardCharsets.UTF_8).length > MAX_CSV_BYTES) {
            throw ApiException.payloadTooLarge("CSV data exceeds the 20 MB local import limit");
        }
        ensureSingleLedgerCurrencyForImport();
        List<Transaction> parsed = new ArrayList<>(); List<Transaction> preview = new ArrayList<>(); List<String> errors = new ArrayList<>(); List<ImportResult.RowError> rowErrors = new ArrayList<>(); Set<String> seen = new LinkedHashSet<>(); Set<String> seenExternalIds = new LinkedHashSet<>(); Set<String> seenRecurrences = new LinkedHashSet<>(); Map<String, List<Transaction>> transferGroups = new LinkedHashMap<>(); Map<String, List<Integer>> transferGroupRows = new LinkedHashMap<>(); int duplicates = 0;
        try (CSVParser parser = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).setTrim(true).get().parse(new StringReader(csv))) {
            for (CSVRecord row : parser) {
                int rowNumber = (int) row.getRecordNumber() + 1;
                try {
                    Transaction transaction = parseRow(row);
                    transactionService.validateImportedTransaction(transaction, transaction.getTransferGroupId() != null);
                    String fingerprint = fingerprint(transaction);
                    String externalId = transaction.getExternalId();
                    boolean repeatedExternalId = externalId != null && (!seenExternalIds.add(externalId) || transactions.findFirstByExternalId(externalId).isPresent());
                    String recurrenceKey = transaction.getRecurrenceId() == null ? null
                            : transaction.getRecurrenceId() + "|" + transaction.getRecurrenceDate();
                    boolean repeatedRecurrence = recurrenceKey != null
                            && (!seenRecurrences.add(recurrenceKey)
                            || transactions.existsByRecurrenceIdAndRecurrenceDate(transaction.getRecurrenceId(), transaction.getRecurrenceDate()));
                    boolean duplicate = repeatedExternalId || repeatedRecurrence || !seen.add(fingerprint) || existingFingerprint(fingerprint);
                    if (duplicate) { duplicates++; continue; }
                    parsed.add(transaction); preview.add(transaction);
                    if (transaction.getTransferGroupId() != null) {
                        transferGroups.computeIfAbsent(transaction.getTransferGroupId(), ignored -> new ArrayList<>()).add(transaction);
                        transferGroupRows.computeIfAbsent(transaction.getTransferGroupId(), ignored -> new ArrayList<>()).add(rowNumber);
                    }
                } catch (Exception ex) {
                    String message = ex.getMessage() == null ? "Invalid row" : ex.getMessage(); errors.add("Row " + rowNumber + ": " + message); rowErrors.add(new ImportResult.RowError(rowNumber, message));
                }
            }
        } catch (IOException | IllegalArgumentException ex) { throw ApiException.badRequest("CSV could not be parsed: " + ex.getMessage()); }
        for (Map.Entry<String, List<Transaction>> group : transferGroups.entrySet()) {
            try {
                validateCsvTransferGroup(group.getKey(), group.getValue());
            } catch (ApiException ex) {
                String message = ex.getMessage() == null ? "Invalid transfer group" : ex.getMessage();
                List<Transaction> invalidRows = group.getValue();
                parsed.removeAll(invalidRows);
                preview.removeAll(invalidRows);
                List<Integer> rowNumbers = transferGroupRows.getOrDefault(group.getKey(), List.of());
                if (rowNumbers.isEmpty()) {
                    errors.add(message);
                    rowErrors.add(new ImportResult.RowError(0, message));
                } else {
                    for (Integer rowNumber : rowNumbers) {
                        errors.add("Row " + rowNumber + ": " + message);
                        rowErrors.add(new ImportResult.RowError(rowNumber, message));
                    }
                }
            }
        }
        // Parsing is deliberately separated from persistence. A non-dry
        // import is a single commit: even one malformed row must leave the
        // ledger untouched rather than partially importing earlier rows.
        if (!dryRun && !errors.isEmpty()) {
            throw ApiException.badRequest("CSV import contains invalid rows; run a dry run to inspect errors");
        }
        if (!dryRun) {
            Set<String> importedGroups = new LinkedHashSet<>();
            for (Transaction transaction : parsed) {
                if (transaction.getTransferGroupId() != null) {
                    if (importedGroups.add(transaction.getTransferGroupId())) transferService.importGroup(transaction.getTransferGroupId(), transferGroups.get(transaction.getTransferGroupId()));
                } else {
                    transaction.setId(null); transaction.setDeleted(false); transactionService.createTransaction(transaction);
                }
            }
        }
        return new ImportResult(preview, preview, parsed.size(), errors.size(), duplicates, parsed.size() + errors.size() + duplicates, parsed.size(), errors, rowErrors, dryRun);
    }

    private Transaction parseRow(CSVRecord row) {
        Transaction t = new Transaction();
        String description = requiredText(row, "description"), amount = required(row, "amount"), date = required(row, "date"), category = optionalText(row, "category"), type = required(row, "type");
        t.setDescription(description); t.setAmount(new BigDecimal(amount).setScale(2, RoundingMode.UNNECESSARY)); t.setDate(LocalDateTime.parse(date)); t.setCategory(category); t.setType(Transaction.TransactionType.valueOf(type.toUpperCase()));
        String value = optional(row, "categoryId"); if (value != null) t.setCategoryId(Long.valueOf(value));
        value = optional(row, "accountId"); if (value != null) t.setAccountId(Long.valueOf(value));
        t.setPayee(optionalText(row, "payee")); t.setNotes(optionalText(row, "notes")); t.setTags(optionalText(row, "tags")); value = optional(row, "status"); if (value != null) t.setStatus(Transaction.TransactionStatus.valueOf(value.toUpperCase()));
        t.setRecurrenceId(parseLong(optional(row, "recurringRuleId"))); t.setRecurrenceDate(parseDate(optional(row, "recurrenceDate")));
        if (t.getRecurrenceId() != null) {
            if (t.getRecurrenceDate() == null) throw new IllegalArgumentException("recurrenceDate is required with recurringRuleId");
        }
        t.setTransferGroupId(optionalText(row, "transferGroupId")); t.setExternalId(optionalText(row, "externalId")); return t;
    }
    private String requiredText(CSVRecord row, String key) { String value = optionalText(row, key); if (value == null || value.isBlank()) throw new IllegalArgumentException(key + " is required"); return value; }
    private String required(CSVRecord row, String key) { String value = optional(row, key); if (value == null || value.isBlank()) throw new IllegalArgumentException(key + " is required"); return value; }
    private String optional(CSVRecord row, String key) { return row.isMapped(key) && !row.get(key).isBlank() ? row.get(key).trim() : null; }
    private String optionalText(CSVRecord row, String key) {
        String value = optional(row, key);
        if (value == null) return null;
        // Text exported by this service uses a leading '~' as a reversible
        // escape. It prevents spreadsheet formula execution while preserving
        // the original user text on import (including a literal leading '~').
        return value.startsWith("~") ? value.substring(1) : value;
    }
    private String encodeCsvText(String value) {
        if (value == null || value.isEmpty()) return value;
        char first = value.charAt(0);
        if (first == '~' || first == '=' || first == '+' || first == '-' || first == '@'
                || first == '\t' || first == '\r' || first == '\n') return "~" + value;
        return value;
    }
    private Long parseLong(String value) { return value == null ? null : Long.valueOf(value); }
    private LocalDate parseDate(String value) { return value == null ? null : LocalDate.parse(value); }
    private String fingerprint(Transaction t) {
        String accountKey = t.getAccountId() == null ? defaultAccountFingerprintKey() : String.valueOf(t.getAccountId());
        return String.join("|", String.valueOf(t.getDate()), String.valueOf(t.getAmount()),
                String.valueOf(t.getType()), String.valueOf(t.getDescription()).toLowerCase(java.util.Locale.ROOT),
                String.valueOf(t.getCategory()).toLowerCase(java.util.Locale.ROOT), accountKey);
    }
    private String defaultAccountFingerprintKey() {
        return accounts.findByArchivedFalseOrderByNameAsc().stream().findFirst()
                .map(account -> String.valueOf(account.getId())).orElse("DEFAULT_ACCOUNT");
    }
    private boolean existingFingerprint(String fingerprint) { for (Transaction t : transactions.findByDeletedFalse()) if (fingerprint(t).equals(fingerprint)) return true; return false; }
    private void validateCsvTransferGroup(String groupId, List<Transaction> legs) {
        if (legs == null || legs.size() != 2) throw ApiException.badRequest("Transfer group " + groupId + " must contain exactly two rows");
        Transaction first = legs.get(0), second = legs.get(1);
        if (first.getType() == null || second.getType() == null || first.getType() == second.getType()
                || first.getAmount() == null || second.getAmount() == null || first.getAmount().compareTo(second.getAmount()) != 0
                || first.getAccountId() == null || second.getAccountId() == null || first.getAccountId().equals(second.getAccountId())
                || first.getCategoryId() == null || second.getCategoryId() == null) {
            throw ApiException.badRequest("Transfer group " + groupId + " is not balanced");
        }
        Account firstAccount = accounts.findById(first.getAccountId()).orElseThrow(() -> ApiException.badRequest("Transfer source account is missing"));
        Account secondAccount = accounts.findById(second.getAccountId()).orElseThrow(() -> ApiException.badRequest("Transfer destination account is missing"));
        if (firstAccount.isArchived() || secondAccount.isArchived() || !firstAccount.getCurrency().equalsIgnoreCase(secondAccount.getCurrency())) throw ApiException.badRequest("Transfer accounts are invalid");
    }

    private void ensureSingleLedgerCurrencyForImport() {
        Set<String> currencies = new LinkedHashSet<>();
        for (Account account : accounts.findAll()) {
            if (account.getCurrency() != null && !account.getCurrency().isBlank()) {
                currencies.add(account.getCurrency().trim().toUpperCase(java.util.Locale.ROOT));
            }
        }
        if (currencies.size() > 1) {
            throw ApiException.conflict("CSV import requires one ledger currency; configure a single currency first");
        }
    }
}
