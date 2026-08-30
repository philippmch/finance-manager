package com.example.finance;

import com.example.finance.model.Transaction;
import com.example.finance.repository.TransactionRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FinanceManagerApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clearTransactions() {
        transactionRepository.deleteAll();
    }

    @Test
    void createsValidTransactionAndIgnoresClientSuppliedId() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transactionJson("Salary", "1250.50", "2025-04-01T10:15:00", "Income", "INCOME", 99999L)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.description").value("Salary"))
                .andExpect(jsonPath("$.type").value("INCOME"))
                .andReturn();

        Transaction created = objectMapper.readValue(
                result.getResponse().getContentAsString(), Transaction.class);

        assertThat(created.getId()).isNotNull().isNotEqualTo(99999L);
        assertThat(transactionRepository.count()).isEqualTo(1);
        assertThat(transactionRepository.findAll().get(0).getId()).isEqualTo(created.getId());
    }

    @Test
    void rejectsNegativeAmountsAndLeavesDatabaseUnchanged() throws Exception {
        mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transactionJson("Invalid", "-1.00", "2025-04-01T10:15:00", "Test", "EXPENSE", null)))
                .andExpect(status().isBadRequest());

        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    void rejectsCrossOriginBrowserRequests() throws Exception {
        mockMvc.perform(options("/api/transactions")
                        .header("Origin", "http://127.0.0.1:9999")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void allowsConfiguredLoopbackOriginForBrowserMutations() throws Exception {
        mockMvc.perform(post("/api/transactions")
                        .header("Origin", "http://localhost:4200")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transactionJson(
                                "Local browser", "12.00", "2025-04-01T10:15:00",
                                "Test", "EXPENSE", null)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"));
    }

    @Test
    void rejectsMissingRequiredFields() throws Exception {
        mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 10.00}"))
                .andExpect(status().isBadRequest());

        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    void rejectsAmountsWithMoreThanTwoDecimals() throws Exception {
        mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transactionJson(
                                "Over-precise", "10.001", "2025-04-01T10:15:00",
                                "Test", "EXPENSE", null)))
                .andExpect(status().isBadRequest());

        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    void preservesOrdinalTransactionTypeStorageForExistingDatabases() throws Exception {
        Transaction income = createTransaction(
                "Salary", "100.00", "2025-04-01T10:15:00", "Income", "INCOME");
        Transaction expense = createTransaction(
                "Groceries", "30.00", "2025-04-02T12:00:00", "Food", "EXPENSE");

        Number storedIncomeType = jdbcTemplate.queryForObject(
                "SELECT type FROM transactions WHERE id = ?", Number.class, income.getId());
        Number storedExpenseType = jdbcTemplate.queryForObject(
                "SELECT type FROM transactions WHERE id = ?", Number.class, expense.getId());

        assertThat(storedIncomeType).isNotNull();
        assertThat(storedExpenseType).isNotNull();
        assertThat(storedIncomeType.intValue()).isZero();
        assertThat(storedExpenseType.intValue()).isEqualTo(1);
    }

    @Test
    void supportsCrudAndCalculatesFinancialSummary() throws Exception {
        Transaction income = createTransaction(
                "Salary", "100.00", "2025-04-01T10:15:00", "Income", "INCOME");
        Transaction expense = createTransaction(
                "Groceries", "30.00", "2025-04-02T12:00:00", "Food", "EXPENSE");

        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/transactions/{id}", income.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Salary"));

        assertSummary("100.00", "30.00", "70.00");

        mockMvc.perform(put("/api/transactions/{id}", expense.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transactionJson("Groceries", "40.00", "2025-04-02T12:00:00", "Food", "EXPENSE", 1234L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(expense.getId().intValue()))
                .andExpect(jsonPath("$.amount").value(40.0));

        assertSummary("100.00", "40.00", "60.00");

        mockMvc.perform(delete("/api/transactions/{id}", income.getId()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/transactions/{id}", income.getId()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    private Transaction createTransaction(String description, String amount, String date,
                                          String category, String type) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transactionJson(description, amount, date, category, type, null)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), Transaction.class);
    }

    private void assertSummary(String income, String expenses, String balance) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/transactions/summary"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode summary = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(summary.get("totalIncome").decimalValue()).isEqualByComparingTo(income);
        assertThat(summary.get("totalExpenses").decimalValue()).isEqualByComparingTo(expenses);
        assertThat(summary.get("balance").decimalValue()).isEqualByComparingTo(balance);
    }

    private String transactionJson(String description, String amount, String date,
                                   String category, String type, Long id) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (id != null) {
            body.put("id", id);
        }
        if (description != null) {
            body.put("description", description);
        }
        if (amount != null) {
            body.put("amount", new BigDecimal(amount));
        }
        if (date != null) {
            body.put("date", date);
        }
        if (category != null) {
            body.put("category", category);
        }
        if (type != null) {
            body.put("type", type);
        }
        return objectMapper.writeValueAsString(body);
    }
}
