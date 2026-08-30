package com.example.finance;

import com.example.finance.config.LocalDataInitializer;
import com.example.finance.model.Account;
import com.example.finance.model.Account.AccountType;
import com.example.finance.model.Category;
import com.example.finance.model.Transaction;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.BudgetRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.RecurringRuleRepository;
import com.example.finance.repository.SavingsGoalRepository;
import com.example.finance.repository.TransactionRepository;
import com.example.finance.repository.UserSettingsRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FinanceFeatureTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired TransactionRepository transactions;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired BudgetRepository budgets;
    @Autowired RecurringRuleRepository recurring;
    @Autowired SavingsGoalRepository goals;
    @Autowired UserSettingsRepository settings;
    @Autowired LocalDataInitializer initializer;

    private Account checking;
    private Account savings;
    private Category food;

    @BeforeEach
    void reset() {
        transactions.deleteAll(); budgets.deleteAll(); recurring.deleteAll(); goals.deleteAll(); accounts.deleteAll(); categories.deleteAll();
        settings.findById(1).ifPresent(value -> { value.setCurrency("EUR"); settings.saveAndFlush(value); });
        checking = account("Checking", AccountType.CHECKING, "100.00");
        savings = account("Savings", AccountType.SAVINGS, "0.00");
        food = category("Food", Category.CategoryType.EXPENSE);
    }

    @Test
    void transferIsBalancedAndExcludedFromCashFlow() throws Exception {
        String body = mapper.writeValueAsString(Map.of("fromAccountId", checking.getId(), "toAccountId", savings.getId(), "amount", 25, "date", "2025-01-02T10:00:00"));
        mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(2)));
        assertThat(transactions.findByTransferGroupId(transactions.findAll().get(0).getTransferGroupId())).hasSize(2);
        mvc.perform(get("/api/reports/overview?from=2025-01-01&to=2025-01-31")).andExpect(status().isOk()).andExpect(jsonPath("$.income").value(0.0)).andExpect(jsonPath("$.expenses").value(0.0));
        assertThat(balance(checking)).isEqualByComparingTo("75.00");
        assertThat(balance(savings)).isEqualByComparingTo("25.00");
    }

    @Test
    void softDeleteRestoreAndFilteredPaginationWork() throws Exception {
        Transaction tx = transaction("Lunch", "12.50", "2025-01-03T10:00:00", food);
        mvc.perform(delete("/api/transactions/{id}", tx.getId())).andExpect(status().isNoContent());
        mvc.perform(get("/api/transactions/query?includeDeleted=false&size=10")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/transactions/query?includeDeleted=true&size=10")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(post("/api/transactions/{id}/restore", tx.getId()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(get("/api/transactions/query?q=lunch&size=10")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].description").value("Lunch"));
    }

    @Test
    void budgetProgressUsesExpensesForItsMonth() throws Exception {
        transaction("Lunch", "30.00", "2025-01-03T10:00:00", food);
        String body = mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-01", "amount", 25, "rollover", false));
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        mvc.perform(get("/api/budgets/progress?period=2025-01")).andExpect(status().isOk()).andExpect(jsonPath("$[0].actual").value(30.0)).andExpect(jsonPath("$[0].overBudget").value(true));
    }

    @Test
    void recurringProcessingIsIdempotentAndKeepsMonthEnds() throws Exception {
        String body = mapper.writeValueAsString(Map.of("frequency", "MONTHLY", "intervalValue", 1, "nextDueDate", "2025-01-31", "description", "Rent", "amount", 500, "type", "EXPENSE", "categoryId", food.getId(), "accountId", checking.getId(), "autoPost", true, "active", true));
        JsonNode rule = mapper.readTree(mvc.perform(post("/api/recurring").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/recurring/process?through=2025-03-31").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(3)));
        mvc.perform(post("/api/recurring/process?through=2025-03-31").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(0)));
        assertThat(transactions.findByRecurrenceIdAndRecurrenceDate(rule.get("id").asLong(), LocalDate.of(2025, 2, 28))).hasSize(1);
    }

    @Test
    void csvDryRunDetectsDuplicateWithoutWriting() throws Exception {
        transaction("Existing", "9.00", "2025-01-01T10:00:00", food);
        String csv = "description,amount,date,category,type,accountId\nExisting,9.00,2025-01-01T10:00:00,Food,EXPENSE," + checking.getId() + "\nNew,4.00,2025-01-02T10:00:00,Food,EXPENSE," + checking.getId() + "\n";
        mvc.perform(post("/api/data/transactions/import?dryRun=true").contentType("text/csv").content(csv)).andExpect(status().isOk()).andExpect(jsonPath("$.duplicates").value(1)).andExpect(jsonPath("$.valid").value(1));
        assertThat(transactions.count()).isEqualTo(1);
    }

    @Test
    void jsonBackupRoundTripRestoresLedger() throws Exception {
        transaction("Round trip", "7.25", "2025-01-05T10:00:00", food);
        String backup = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        transactions.deleteAll();
        assertThat(transactions.count()).isZero();
        JsonNode textOnlyBackup = mapper.readTree(backup);
        ((ObjectNode) textOnlyBackup.get("transactions").get(0)).remove("categoryId");
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(textOnlyBackup))).andExpect(status().isNoContent());
        assertThat(transactions.findAll()).hasSize(1);
        assertThat(transactions.findAll().get(0).getDescription()).isEqualTo("Round trip");
        assertThat(transactions.findAll().get(0).getCategoryId()).isNotNull();
    }

    @Test
    void transactionTagsAcceptFrontendArrayShape() throws Exception {
        String body = mapper.writeValueAsString(Map.of("description", "Tagged", "amount", 2.5, "date", "2025-01-06T10:00:00", "categoryId", food.getId(), "accountId", checking.getId(), "type", "EXPENSE", "tags", java.util.List.of("work", "reimbursable")));
        mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.tags").value("work,reimbursable"));
    }

    @Test
    void forgedTransferLegAndSingleLegOperationsAreRejected() throws Exception {
        String forged = mapper.writeValueAsString(Map.of("description", "Forged", "amount", 5, "date", "2025-01-07T10:00:00", "categoryId", food.getId(), "accountId", checking.getId(), "type", "EXPENSE", "transferGroupId", "attacker-group"));
        mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(forged)).andExpect(status().isConflict());

        String transfer = mapper.writeValueAsString(Map.of("fromAccountId", checking.getId(), "toAccountId", savings.getId(), "amount", 5, "date", "2025-01-07T10:00:00"));
        JsonNode legs = mapper.readTree(mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON).content(transfer)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long legId = legs.get(0).get("id").asLong(); String groupId = legs.get(0).get("transferGroupId").stringValue();
        mvc.perform(delete("/api/transactions/{id}", legId)).andExpect(status().isConflict());
        mvc.perform(post("/api/transactions/{id}/restore", legId).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isConflict());
        mvc.perform(delete("/api/transfers/{groupId}", groupId)).andExpect(status().isNoContent());
        mvc.perform(post("/api/transactions/{id}/restore", legId).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isConflict());
        mvc.perform(post("/api/transfers/{groupId}/restore", groupId)).andExpect(status().isOk()).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(2)));
        assertThat(transactions.findByTransferGroupId(groupId)).allMatch(t -> !t.isDeleted());
    }

    @Test
    void partialTransferRestoreDoesNotChangeEitherLeg() throws Exception {
        String body = mapper.writeValueAsString(Map.of("fromAccountId", checking.getId(), "toAccountId", savings.getId(), "amount", 7, "date", "2025-01-08T10:00:00"));
        JsonNode legs = mapper.readTree(mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String groupId = legs.get(0).get("transferGroupId").stringValue();
        Transaction first = transactions.findByTransferGroupId(groupId).get(0); first.setDeleted(true); transactions.saveAndFlush(first);
        mvc.perform(post("/api/transfers/{groupId}/restore", groupId)).andExpect(status().isConflict());
        assertThat(transactions.findByTransferGroupId(groupId)).anyMatch(Transaction::isDeleted).anyMatch(t -> !t.isDeleted());
    }

    @Test
    void recurringCategoryTypeMismatchIsRejectedBeforeProcessing() throws Exception {
        String body = mapper.writeValueAsString(Map.of("frequency", "MONTHLY", "intervalValue", 1, "nextDueDate", "2025-01-31", "description", "Bad recurring", "amount", 5, "type", "INCOME", "categoryId", food.getId(), "accountId", checking.getId(), "autoPost", true, "active", true));
        mvc.perform(post("/api/recurring").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        assertThat(recurring.count()).isZero();
    }

    @Test
    void rolloverChainIsEvaluatedChronologically() throws Exception {
        transaction("February overspend", "150.00", "2025-02-10T10:00:00", food);
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-01", "amount", 100, "rollover", true)))).andExpect(status().isCreated());
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-02", "amount", 100, "rollover", true)))).andExpect(status().isCreated());
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-03", "amount", 100, "rollover", true)))).andExpect(status().isCreated());
        mvc.perform(get("/api/budgets/progress?period=2025-03")).andExpect(status().isOk()).andExpect(jsonPath("$[0].amount").value(150.0)).andExpect(jsonPath("$[0].remaining").value(150.0));
    }

    @Test
    void rolloverCarryUsesPreviousFlagRegardlessOfCurrentFlag() throws Exception {
        transaction("February spend", "20.00", "2025-02-10T10:00:00", food);
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-01", "amount", 100, "rollover", true))))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-02", "amount", 100, "rollover", false))))
                .andExpect(status().isCreated());
        JsonNode firstProgress = mapper.readTree(mvc.perform(get("/api/budgets/progress?period=2025-02"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(firstProgress.get(0).get("amount").decimalValue()).isEqualByComparingTo("200.00");
        assertThat(firstProgress.get(0).get("remaining").decimalValue()).isEqualByComparingTo("180.00");

        Category noCarry = category("No carry", Category.CategoryType.EXPENSE);
        Transaction secondSpend = transaction("Second February spend", "20.00", "2025-02-11T10:00:00", noCarry);
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", noCarry.getId(), "period", "2025-01", "amount", 100, "rollover", false))))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", noCarry.getId(), "period", "2025-02", "amount", 100, "rollover", true))))
                .andExpect(status().isCreated());
        JsonNode inverseProgress = mapper.readTree(mvc.perform(get("/api/budgets/progress?period=2025-02"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode inverse = null;
        for (JsonNode item : inverseProgress) if (item.get("categoryId").asLong() == noCarry.getId()) inverse = item;
        assertThat(inverse).isNotNull();
        assertThat(inverse.get("amount").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(inverse.get("remaining").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(secondSpend.getId()).isNotNull();
    }

    @Test
    void repeatedCsvExternalIdIsDuplicateAndBlankAccountDefaults() throws Exception {
        String csv = "description,amount,date,category,type,accountId,externalId\nFirst,4.00,2025-01-09T10:00:00,Food,EXPENSE,,same-id\nSecond,6.00,2025-01-10T10:00:00,Food,EXPENSE,,same-id\n";
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv)).andExpect(status().isOk()).andExpect(jsonPath("$.duplicates").value(1)).andExpect(jsonPath("$.valid").value(1)).andExpect(jsonPath("$.rows[0].accountId").value(checking.getId().intValue()));
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
        assertThat(transactions.findFirstByExternalId("same-id")).isPresent();
    }

    @Test
    void csvCommitRejectsAnyInvalidRowWithoutPartialWrites() throws Exception {
        String csv = "description,amount,date,category,type,accountId\n"
                + "Valid,4.00,2025-01-09T10:00:00,Food,EXPENSE," + checking.getId() + "\n"
                + "Invalid,not-money,2025-01-10T10:00:00,Food,EXPENSE," + checking.getId() + "\n";
        mvc.perform(post("/api/data/transactions/import?dryRun=true").contentType("text/csv").content(csv))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(1)).andExpect(jsonPath("$.invalid").value(1));
        assertThat(transactions.findByDeletedFalse()).isEmpty();
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv))
                .andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).isEmpty();
    }

    @Test
    void csvDryRunUsesCommitValidationForAmountTypeAndLength() throws Exception {
        Category income = category("Only income", Category.CategoryType.INCOME);
        String overlong = "x".repeat(201);
        String csv = "description,amount,date,category,type,accountId\n"
                + "Negative,-1.00,2025-01-09T10:00:00,Food,EXPENSE," + checking.getId() + "\n"
                + "Zero,0.00,2025-01-10T10:00:00,Food,EXPENSE," + checking.getId() + "\n"
                + "Wrong type,3.00,2025-01-11T10:00:00,Only income,EXPENSE," + checking.getId() + "\n"
                + overlong + ",4.00,2025-01-12T10:00:00,Food,EXPENSE," + checking.getId() + "\n";
        mvc.perform(post("/api/data/transactions/import?dryRun=true").contentType("text/csv").content(csv))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(0)).andExpect(jsonPath("$.invalid").value(4));
        assertThat(transactions.findByDeletedFalse()).isEmpty();
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv))
                .andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).isEmpty();
        assertThat(income.getId()).isNotNull();
    }

    @Test
    void csvDryRunReportsInvalidTransferCategoryAndDoesNotCommit() throws Exception {
        String group = "invalid-group";
        String csv = "description,amount,date,category,categoryId,type,accountId,transferGroupId\n"
                + "Bad income,5.00,2025-01-09T10:00:00,Food," + food.getId() + ",INCOME," + checking.getId() + "," + group + "\n"
                + "Bad expense,5.00,2025-01-09T10:00:00,Food," + food.getId() + ",EXPENSE," + savings.getId() + "," + group + "\n";
        JsonNode dryRun = mapper.readTree(mvc.perform(post("/api/data/transactions/import?dryRun=true")
                        .contentType("text/csv").content(csv)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(dryRun.get("valid").intValue()).isZero();
        assertThat(dryRun.get("invalid").intValue()).isGreaterThanOrEqualTo(2);
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv))
                .andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).isEmpty();
    }

    @Test
    void csvCanonicalizesAccountlessWhitespaceBeforeFingerprinting() throws Exception {
        String csv = "description,amount,date,category,type,accountId\n"
                + "  Interior   spaced  ,4.00,2025-01-09T10:00:00,  Food  ,expense,\n";
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(1));
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
        assertThat(transactions.findByDeletedFalse().get(0).getDescription()).isEqualTo("Interior spaced");
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(0)).andExpect(jsonPath("$.duplicates").value(1));
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
    }

    @Test
    void csvFormulaPrefixesAreEscapedAndRoundTripUserText() throws Exception {
        Category dangerous = category("=Category", Category.CategoryType.EXPENSE);
        String body = mapper.writeValueAsString(Map.of(
                "description", "=Description", "amount", 4.25, "date", "2025-01-16T10:00:00",
                "categoryId", dangerous.getId(), "accountId", checking.getId(), "type", "EXPENSE",
                "payee", "+Payee", "notes", "~Literal", "tags", "-Tags", "externalId", "@external"));
        mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        String csv = mvc.perform(get("/api/data/transactions.csv")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("~=Description").contains("~=Category").contains("~+Payee")
                .contains("~~Literal").contains("~-Tags").contains("~@external");
        transactions.deleteAll();
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(1));
        Transaction restored = transactions.findByDeletedFalse().get(0);
        assertThat(restored.getDescription()).isEqualTo("=Description");
        assertThat(restored.getCategory()).isEqualTo("=Category");
        assertThat(restored.getPayee()).isEqualTo("+Payee");
        assertThat(restored.getNotes()).isEqualTo("~Literal");
        assertThat(restored.getTags()).isEqualTo("-Tags");
        assertThat(restored.getExternalId()).isEqualTo("@external");
    }

    @Test
    void csvTransferRoundTripIsBalancedAndDeletedRowsAreExcluded() throws Exception {
        String body = mapper.writeValueAsString(Map.of("fromAccountId", checking.getId(), "toAccountId", savings.getId(), "amount", 11, "date", "2025-01-13T10:00:00"));
        mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        Transaction deleted = transaction("Do not export", "2.00", "2025-01-13T11:00:00", food);
        mvc.perform(delete("/api/transactions/{id}", deleted.getId())).andExpect(status().isNoContent());
        String csv = mvc.perform(get("/api/data/transactions.csv")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(csv).doesNotContain("Do not export");
        assertThat(csv.lines().filter(line -> !line.startsWith("id,") && !line.isBlank()).count()).isEqualTo(2);
        transactions.deleteAll();
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(csv)).andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(2));
        assertThat(transactions.findAll()).hasSize(2);
        assertThat(transactions.findAll().get(0).getTransferGroupId()).isNotBlank();
        assertThat(transactions.findByTransferGroupId(transactions.findAll().get(0).getTransferGroupId())).hasSize(2);
    }

    @Test
    void malformedCsvTransferGroupIsRejectedWithoutWriting() throws Exception {
        String body = mapper.writeValueAsString(Map.of("fromAccountId", checking.getId(), "toAccountId", savings.getId(), "amount", 12, "date", "2025-01-14T10:00:00"));
        mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        String csv = mvc.perform(get("/api/data/transactions.csv")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String oneLeg = csv.lines().limit(2).reduce((left, right) -> left + "\n" + right).orElseThrow();
        transactions.deleteAll();
        mvc.perform(post("/api/data/transactions/import?dryRun=false").contentType("text/csv").content(oneLeg)).andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).isEmpty();
    }

    @Test
    void categoryIdWinsOverMismatchedTextAndRenameUpdatesReports() throws Exception {
        String body = mapper.writeValueAsString(Map.of("description", "Canonical", "amount", 3, "date", "2025-01-11T10:00:00", "categoryId", food.getId(), "category", "Wrong label", "accountId", checking.getId(), "type", "EXPENSE"));
        long transactionId = mapper.readTree(mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        assertThat(transactions.findById(transactionId).orElseThrow().getCategory()).isEqualTo("Food");
        String rename = mapper.writeValueAsString(Map.of("name", "Groceries", "type", "EXPENSE", "defaultCategory", false, "archived", false));
        mvc.perform(put("/api/categories/{id}", food.getId()).contentType(MediaType.APPLICATION_JSON).content(rename)).andExpect(status().isOk());
        mvc.perform(get("/api/transactions/{id}", transactionId)).andExpect(status().isOk()).andExpect(jsonPath("$.category").value("Groceries"));
        mvc.perform(get("/api/reports/overview?from=2025-01-01&to=2025-01-31")).andExpect(status().isOk()).andExpect(jsonPath("$.spendingByCategory[0].name").value("Groceries"));
    }

    @Test
    void invalidRestorePreservesExistingRows() throws Exception {
        transaction("Keep me", "8.00", "2025-01-12T10:00:00", food);
        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
        JsonNode backup = mapper.readTree(exported);
        ((ObjectNode) backup).remove("categories");
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(backup))).andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
        JsonNode wrongVersion = mapper.readTree(exported); ((ObjectNode) wrongVersion).put("version", 2);
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(wrongVersion))).andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
        JsonNode malformedReference = mapper.readTree(exported); ((ObjectNode) malformedReference.get("transactions").get(0)).put("categoryId", 999999);
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(malformedReference))).andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
    }

    @Test
    void restoreRejectsInvalidLocaleAndIncomeOnlyBudgetBeforeDeletion() throws Exception {
        transaction("Keep before restore validation", "8.00", "2025-01-12T10:00:00", food);
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-01", "amount", 25))))
                .andExpect(status().isCreated());
        Category income = category("Restore income", Category.CategoryType.INCOME);
        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        ObjectNode invalidLocale = (ObjectNode) mapper.readTree(exported);
        ((ObjectNode) invalidLocale.get("settings")).put("locale", "not a locale");
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(invalidLocale)))
                .andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).hasSize(1);

        ObjectNode incomeBudget = (ObjectNode) mapper.readTree(exported);
        ((ObjectNode) incomeBudget.get("budgets").get(0)).put("categoryId", income.getId());
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(incomeBudget)))
                .andExpect(status().isBadRequest());
        assertThat(transactions.findByDeletedFalse()).hasSize(1);
        assertThat(budgets.count()).isEqualTo(1);
    }

    @Test
    void restoreRejectsDuplicateRecurringPairWithoutChangingRows() throws Exception {
        String body = mapper.writeValueAsString(Map.of(
                "frequency", "MONTHLY", "intervalValue", 1, "nextDueDate", "2025-01-15",
                "description", "Recurring duplicate", "amount", 5, "type", "EXPENSE",
                "categoryId", food.getId(), "accountId", checking.getId(), "active", true));
        JsonNode rule = mapper.readTree(mvc.perform(post("/api/recurring").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/recurring/process?through=2025-01-15").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(1)));
        assertThat(transactions.findAll()).hasSize(1);
        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        ObjectNode backup = (ObjectNode) mapper.readTree(exported);
        ObjectNode duplicate = ((ObjectNode) backup.get("transactions").get(0)).deepCopy();
        duplicate.put("id", 999999);
        ((tools.jackson.databind.node.ArrayNode) backup.get("transactions")).add(duplicate);
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(backup)))
                .andExpect(status().isBadRequest());
        assertThat(transactions.findAll()).hasSize(1);
        assertThat(recurring.findById(rule.get("id").asLong())).isPresent();
    }

    @Test
    void restoreRejectsArchivedReferencesForActiveRecurringRulesAndBudgets() throws Exception {
        Account archivedAccount = account("Archived rule account", AccountType.CASH, "0.00");
        Category archivedCategory = category("Archived rule category", Category.CategoryType.EXPENSE);
        String ruleBody = mapper.writeValueAsString(Map.of(
                "frequency", "MONTHLY", "intervalValue", 1, "nextDueDate", "2025-01-15",
                "description", "Archived reference", "amount", 5, "type", "EXPENSE",
                "categoryId", archivedCategory.getId(), "accountId", archivedAccount.getId(), "active", true));
        mvc.perform(post("/api/recurring").contentType(MediaType.APPLICATION_JSON).content(ruleBody))
                .andExpect(status().isCreated());
        archivedAccount.setArchived(true);
        accounts.saveAndFlush(archivedAccount);
        archivedCategory.setArchived(true);
        categories.saveAndFlush(archivedCategory);
        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(exported))
                .andExpect(status().isBadRequest());
        Category archivedBudgetCategory = category("Archived budget category", Category.CategoryType.EXPENSE);
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", archivedBudgetCategory.getId(), "period", "2025-02", "amount", 20))))
                .andExpect(status().isCreated());
        archivedBudgetCategory.setArchived(true);
        categories.saveAndFlush(archivedBudgetCategory);
        ObjectNode budgetBackup = (ObjectNode) mapper.readTree(mvc.perform(get("/api/data/export"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        // Disable the unrelated malformed recurring reference so this request
        // specifically exercises the archived-category budget guard.
        for (JsonNode node : budgetBackup.get("recurringRules")) ((ObjectNode) node).put("active", false);
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(budgetBackup)))
                .andExpect(status().isBadRequest());
        assertThat(recurring.count()).isEqualTo(1);
        assertThat(accounts.findById(archivedAccount.getId())).isPresent();
        assertThat(accounts.findById(archivedAccount.getId()).orElseThrow().isArchived()).isTrue();
    }

    @Test
    void rejectsHalfDeletedTransferBackupBeforeReplacement() throws Exception {
        String transfer = mapper.writeValueAsString(Map.of("fromAccountId", checking.getId(), "toAccountId", savings.getId(), "amount", 13, "date", "2025-01-12T09:00:00"));
        JsonNode legs = mapper.readTree(mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON).content(transfer))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String groupId = legs.get(0).get("transferGroupId").stringValue();
        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        ObjectNode backup = (ObjectNode) mapper.readTree(exported);
        for (JsonNode node : backup.get("transactions")) {
            if (groupId.equals(node.get("transferGroupId").stringValue())) {
                ((ObjectNode) node).put("deleted", node.get("id").asLong() == legs.get(0).get("id").asLong());
            }
        }
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(backup)))
                .andExpect(status().isBadRequest());
        assertThat(transactions.findByTransferGroupId(groupId)).allMatch(leg -> !leg.isDeleted());
    }

    @Test
    void archivedEntityCannotBeResurrectedByGenericUpdate() throws Exception {
        mvc.perform(delete("/api/accounts/{id}", savings.getId())).andExpect(status().isNoContent());
        String accountUpdate = mapper.writeValueAsString(Map.of("name", "Savings renamed", "type", "SAVINGS", "openingBalance", 0, "currency", "EUR"));
        mvc.perform(put("/api/accounts/{id}", savings.getId()).contentType(MediaType.APPLICATION_JSON).content(accountUpdate)).andExpect(status().isOk());
        assertThat(accounts.findById(savings.getId()).orElseThrow().isArchived()).isTrue();
    }

    @Test
    void nonZeroAccountCannotBeArchived() throws Exception {
        mvc.perform(delete("/api/accounts/{id}", checking.getId())).andExpect(status().isConflict());
        assertThat(accounts.findById(checking.getId()).orElseThrow().isArchived()).isFalse();
    }

    @Test
    void archivedAccountRequiresZeroBalanceAndBlocksHistoryChanges() throws Exception {
        Account archived = account("Offset history", AccountType.CASH, "0.00");
        Category both = category("Offset", Category.CategoryType.BOTH);
        Transaction income = ledgerTransaction("Offset income", "10.00", "2025-01-20T09:00:00", archived, both, Transaction.TransactionType.INCOME);
        Transaction expense = ledgerTransaction("Offset expense", "10.00", "2025-01-20T10:00:00", archived, both, Transaction.TransactionType.EXPENSE);
        Transaction deleted = ledgerTransaction("Deleted history", "5.00", "2025-01-20T11:00:00", archived, both, Transaction.TransactionType.EXPENSE);
        deleted.setDeleted(true);
        deleted.setDeletedAt(LocalDateTime.now());
        transactions.saveAndFlush(deleted);
        assertThat(balance(archived)).isZero();
        mvc.perform(delete("/api/accounts/{id}", archived.getId())).andExpect(status().isNoContent());
        assertThat(accounts.findById(archived.getId()).orElseThrow().isArchived()).isTrue();

        String changedOpening = mapper.writeValueAsString(Map.of(
                "name", archived.getName(), "type", "CASH", "openingBalance", 1,
                "currency", "EUR"));
        mvc.perform(put("/api/accounts/{id}", archived.getId()).contentType(MediaType.APPLICATION_JSON).content(changedOpening))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/transactions/{id}", income.getId())).andExpect(status().isConflict());
        mvc.perform(post("/api/transactions/{id}/restore", deleted.getId()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());

        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        ObjectNode malformed = (ObjectNode) mapper.readTree(exported);
        for (JsonNode node : malformed.get("accounts")) {
            if (node.get("id").asLong() == archived.getId()) ((ObjectNode) node).put("openingBalance", 1);
        }
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(malformed)))
                .andExpect(status().isBadRequest());
        assertThat(accounts.findById(archived.getId()).orElseThrow().isArchived()).isTrue();
        assertThat(transactions.findAll()).hasSize(3);
    }

    @Test
    void transferDeleteAndRestoreCannotChangeArchivedAccountBalance() throws Exception {
        Category both = category("Transfer offset", Category.CategoryType.BOTH);
        Account from = account("Archived transfer source", AccountType.CASH, "0.00");
        Account to = account("Archived transfer target", AccountType.CASH, "0.00");
        JsonNode firstLegs = mapper.readTree(mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("fromAccountId", from.getId(), "toAccountId", to.getId(), "amount", 5, "date", "2025-01-21T09:00:00"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String firstGroup = firstLegs.get(0).get("transferGroupId").stringValue();
        ledgerTransaction("Offset source", "5.00", "2025-01-21T10:00:00", from, both, Transaction.TransactionType.INCOME);
        ledgerTransaction("Offset target", "5.00", "2025-01-21T10:00:00", to, both, Transaction.TransactionType.EXPENSE);
        mvc.perform(delete("/api/accounts/{id}", from.getId())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/transfers/{groupId}", firstGroup)).andExpect(status().isConflict());

        Account secondFrom = account("Archived restore source", AccountType.CASH, "0.00");
        Account secondTo = account("Archived restore target", AccountType.CASH, "0.00");
        JsonNode secondLegs = mapper.readTree(mvc.perform(post("/api/transfers").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("fromAccountId", secondFrom.getId(), "toAccountId", secondTo.getId(), "amount", 6, "date", "2025-01-22T09:00:00"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String secondGroup = secondLegs.get(0).get("transferGroupId").stringValue();
        ledgerTransaction("Deleted group source offset", "6.00", "2025-01-22T10:00:00", secondFrom, both, Transaction.TransactionType.INCOME);
        ledgerTransaction("Deleted group target offset", "6.00", "2025-01-22T10:00:00", secondTo, both, Transaction.TransactionType.EXPENSE);
        mvc.perform(delete("/api/transfers/{groupId}", secondGroup)).andExpect(status().isNoContent());
        ledgerTransaction("Restore source balance", "6.00", "2025-01-22T11:00:00", secondFrom, both, Transaction.TransactionType.EXPENSE);
        ledgerTransaction("Restore target balance", "6.00", "2025-01-22T11:00:00", secondTo, both, Transaction.TransactionType.INCOME);
        mvc.perform(delete("/api/accounts/{id}", secondFrom.getId())).andExpect(status().isNoContent());
        mvc.perform(post("/api/transfers/{groupId}/restore", secondGroup)).andExpect(status().isConflict());
    }

    @Test
    void enforcesSingleLedgerCurrencyAndRefusesMixedCurrencyReports() throws Exception {
        String accountBody = mapper.writeValueAsString(Map.of(
                "name", "Foreign", "type", "CHECKING", "openingBalance", 0, "currency", "USD"));
        mvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON).content(accountBody))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currency", "USD"))))
                .andExpect(status().isConflict());

        // Simulate a pre-existing/externally-written mixed legacy state. The
        // report must fail closed instead of adding unlike currencies.
        Account foreign = account("Foreign", AccountType.CHECKING, "0.00");
        foreign.setCurrency("USD");
        foreign.setArchived(true);
        accounts.saveAndFlush(foreign);
        mvc.perform(get("/api/reports/overview?from=2025-01-01&to=2025-01-31"))
                .andExpect(status().isConflict());
    }

    @Test
    void currencyChangeIsBlockedByBudgetPlanningData() throws Exception {
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", food.getId(), "period", "2025-04", "amount", 100))))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currency", "USD"))))
                .andExpect(status().isConflict());
        assertThat(settings.findById(1).orElseThrow().getCurrency()).isEqualTo("EUR");
    }

    @Test
    void currencyChangeIsBlockedByRecurringPlanningData() throws Exception {
        String ruleBody = mapper.writeValueAsString(Map.of(
                "frequency", "MONTHLY", "intervalValue", 1, "nextDueDate", "2025-04-15",
                "description", "Planned rent", "amount", 100, "type", "EXPENSE",
                "categoryId", food.getId(), "accountId", checking.getId(), "active", true));
        mvc.perform(post("/api/recurring").contentType(MediaType.APPLICATION_JSON).content(ruleBody))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currency", "USD"))))
                .andExpect(status().isConflict());
        assertThat(settings.findById(1).orElseThrow().getCurrency()).isEqualTo("EUR");
    }

    @Test
    void currencyChangeIsBlockedBySavingsGoalPlanningData() throws Exception {
        mvc.perform(post("/api/goals").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("name", "Emergency fund", "targetAmount", 1000, "currentAmount", 50))))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currency", "USD"))))
                .andExpect(status().isConflict());
        assertThat(settings.findById(1).orElseThrow().getCurrency()).isEqualTo("EUR");
    }

    @Test
    void settingsAndRestorePersistBrowserSafeLocaleTags() throws Exception {
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("locale", "en_IE"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.locale").value("en-IE"));
        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        ObjectNode underscoreBackup = (ObjectNode) mapper.readTree(exported);
        ((ObjectNode) underscoreBackup.get("settings")).put("locale", "de_DE");
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(underscoreBackup)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/settings")).andExpect(status().isOk()).andExpect(jsonPath("$.locale").value("de-DE"));

        ObjectNode invalidBackup = (ObjectNode) mapper.readTree(exported);
        ((ObjectNode) invalidBackup.get("settings")).put("locale", "not a locale");
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(invalidBackup)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/settings")).andExpect(status().isOk()).andExpect(jsonPath("$.locale").value("de-DE"));
    }

    @Test
    void safeInitialCurrencySwitchUpdatesZeroedAccountsAtomically() throws Exception {
        checking.setOpeningBalance(BigDecimal.ZERO);
        accounts.saveAndFlush(checking);
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currency", "USD"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"));
        assertThat(accounts.findAll()).allMatch(account -> "USD".equals(account.getCurrency()));
    }

    @Test
    void initializerUsesConfiguredCurrencyWhenLedgerIsEmpty() {
        transactions.deleteAll();
        accounts.deleteAll();
        settings.findById(1).ifPresent(value -> { value.setCurrency("USD"); settings.saveAndFlush(value); });
        initializer.initialize();
        assertThat(accounts.findByArchivedFalseOrderByNameAsc()).isNotEmpty()
                .allMatch(account -> "USD".equals(account.getCurrency()));
    }

    @Test
    void rejectsIncomeCategoryBudgetsAndProtectsRecurringDependencies() throws Exception {
        Category income = category("Salary", Category.CategoryType.INCOME);
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", income.getId(), "period", "2025-01", "amount", 10))))
                .andExpect(status().isBadRequest());

        String recurringBody = mapper.writeValueAsString(Map.of(
                "frequency", "MONTHLY", "intervalValue", 1, "nextDueDate", "2025-01-15",
                "description", "Savings sweep", "amount", 5, "type", "EXPENSE",
                "categoryId", food.getId(), "accountId", savings.getId(), "active", true));
        mvc.perform(post("/api/recurring").contentType(MediaType.APPLICATION_JSON).content(recurringBody))
                .andExpect(status().isCreated());
        mvc.perform(delete("/api/accounts/{id}", savings.getId())).andExpect(status().isConflict());
        mvc.perform(delete("/api/categories/{id}", food.getId())).andExpect(status().isConflict());

        Category budgetCategory = category("Budget category", Category.CategoryType.EXPENSE);
        mvc.perform(post("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("categoryId", budgetCategory.getId(), "period", "2025-03", "amount", 20))))
                .andExpect(status().isCreated());
        mvc.perform(delete("/api/categories/{id}", budgetCategory.getId())).andExpect(status().isConflict());
    }

    @Test
    void deletingRecurringRuleClearsPostedProvenanceBeforeBackupRestore() throws Exception {
        String body = mapper.writeValueAsString(Map.of(
                "frequency", "MONTHLY", "intervalValue", 1, "nextDueDate", "2025-01-15",
                "description", "Historical recurring", "amount", 5, "type", "EXPENSE",
                "categoryId", food.getId(), "accountId", checking.getId(), "active", true));
        JsonNode rule = mapper.readTree(mvc.perform(post("/api/recurring").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/recurring/process?through=2025-01-15").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(1)));
        Transaction posted = transactions.findAll().get(0);
        assertThat(posted.getRecurrenceId()).isEqualTo(rule.get("id").asLong());
        mvc.perform(delete("/api/recurring/{id}", rule.get("id").asLong())).andExpect(status().isNoContent());
        posted = transactions.findAll().get(0);
        assertThat(posted.getRecurrenceId()).isNull();
        assertThat(posted.getRecurrenceDate()).isNull();
        String exported = mvc.perform(get("/api/data/export")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        transactions.deleteAll();
        mvc.perform(post("/api/data/restore").contentType(MediaType.APPLICATION_JSON).content(exported))
                .andExpect(status().isNoContent());
        assertThat(transactions.findAll()).hasSize(1);
        assertThat(transactions.findAll().get(0).getRecurrenceId()).isNull();
        assertThat(recurring.findById(rule.get("id").asLong())).isEmpty();
    }

    @Test
    void categoryTypeChangeCannotInvalidateExistingTransactions() throws Exception {
        Category income = category("Pay", Category.CategoryType.INCOME);
        String txBody = mapper.writeValueAsString(Map.of(
                "description", "Pay", "amount", 10, "date", "2025-01-15T10:00:00",
                "categoryId", income.getId(), "accountId", checking.getId(), "type", "INCOME"));
        mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(txBody))
                .andExpect(status().isCreated());
        String updateBody = mapper.writeValueAsString(Map.of("name", "Pay", "type", "EXPENSE"));
        mvc.perform(put("/api/categories/{id}", income.getId()).contentType(MediaType.APPLICATION_JSON).content(updateBody))
                .andExpect(status().isConflict());
        assertThat(categories.findById(income.getId()).orElseThrow().getType()).isEqualTo(Category.CategoryType.INCOME);
    }

    @Test
    void createEndpointsCannotSetArchivedState() throws Exception {
        String accountBody = mapper.writeValueAsString(Map.of(
                "name", "Created account", "type", "CASH", "openingBalance", 0,
                "currency", "EUR", "archived", true));
        mvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON).content(accountBody))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.archived").value(false));
        String categoryBody = mapper.writeValueAsString(Map.of(
                "name", "Created category", "type", "EXPENSE", "archived", true));
        mvc.perform(post("/api/categories").contentType(MediaType.APPLICATION_JSON).content(categoryBody))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.archived").value(false));
        String goalBody = mapper.writeValueAsString(Map.of(
                "name", "Created goal", "targetAmount", 100, "currentAmount", 0, "archived", true));
        mvc.perform(post("/api/goals").contentType(MediaType.APPLICATION_JSON).content(goalBody))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.archived").value(false));
    }

    private Account account(String name, AccountType type, String opening) { Account a = new Account(); a.setName(name); a.setType(type); a.setCurrency("EUR"); a.setOpeningBalance(new BigDecimal(opening)); return accounts.save(a); }
    private Category category(String name, Category.CategoryType type) { Category c = new Category(); c.setName(name); c.setNormalizedName(Category.normalize(name)); c.setType(type); return categories.save(c); }
    private Transaction transaction(String description, String amount, String date, Category category) { Transaction t = new Transaction(description, new BigDecimal(amount), LocalDateTime.parse(date), category.getName(), Transaction.TransactionType.EXPENSE); t.setCategoryId(category.getId()); t.setAccountId(checking.getId()); return transactions.save(t); }
    private Transaction ledgerTransaction(String description, String amount, String date, Account account, Category category, Transaction.TransactionType type) {
        Transaction t = new Transaction(description, new BigDecimal(amount), LocalDateTime.parse(date), category.getName(), type);
        t.setCategoryId(category.getId());
        t.setAccountId(account.getId());
        return transactions.saveAndFlush(t);
    }
    private BigDecimal balance(Account account) { BigDecimal result = account.getOpeningBalance(); for (Transaction t : transactions.findByDeletedFalse()) if (account.getId().equals(t.getAccountId())) result = result.add(t.getType() == Transaction.TransactionType.INCOME ? t.getAmount() : t.getAmount().negate()); return result; }
}
