package com.example.finance;

import com.example.finance.model.Account;
import com.example.finance.model.Category;
import com.example.finance.model.Transaction;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.repository.TransactionRepository;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RestoreSnapshotTests {
    private static final Path BACKUP_DIRECTORY;

    static {
        try {
            BACKUP_DIRECTORY = Files.createTempDirectory("finance-manager-restore-backups-");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void backupProperties(DynamicPropertyRegistry registry) {
        registry.add("finance.backup.directory", () -> BACKUP_DIRECTORY.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired TransactionRepository transactions;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;

    @BeforeEach
    void reset() throws IOException {
        transactions.deleteAll();
        if (Files.isDirectory(BACKUP_DIRECTORY)) {
            try (Stream<Path> children = Files.list(BACKUP_DIRECTORY)) {
                children.forEach(path -> {
                    try { Files.deleteIfExists(path); }
                    catch (IOException ex) { throw new RuntimeException(ex); }
                });
            }
        } else {
            Files.deleteIfExists(BACKUP_DIRECTORY);
        }
        Files.createDirectories(BACKUP_DIRECTORY);

        Account account = accounts.findByArchivedFalseOrderByNameAsc().stream().findFirst().orElseThrow();
        Category category = categories.findByArchivedFalseOrderByNameAsc().stream()
                .filter(candidate -> candidate.getType() != Category.CategoryType.INCOME)
                .findFirst().orElseThrow();
        Transaction transaction = new Transaction("Snapshot source", java.math.BigDecimal.TEN,
                LocalDateTime.of(2025, 1, 2, 10, 0), category.getName(), Transaction.TransactionType.EXPENSE);
        transaction.setAccountId(account.getId());
        transaction.setCategoryId(category.getId());
        transactions.saveAndFlush(transaction);
    }

    @Test
    void restorePublishesDurablePreRestoreSnapshotBeforeReplacement() throws Exception {
        String backup = mvc.perform(get("/api/data/export"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        mvc.perform(post("/api/data/restore")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(backup))
                .andExpect(status().isNoContent())
                .andExpect(header().string("X-Finance-Backup-Snapshot-Saved", "true"))
                .andExpect(header().exists("X-Finance-Backup-Snapshot"));

        String snapshotFile = mvc.perform(post("/api/data/restore")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(backup))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getHeader("X-Finance-Backup-Snapshot");
        assertThat(snapshotFile).isNotBlank();
        Path snapshot = BACKUP_DIRECTORY.resolve(snapshotFile);
        assertThat(Files.exists(snapshot)).isTrue();
        assertThat(Files.size(snapshot)).isPositive();
        assertThat(mapper.readTree(Files.readString(snapshot)).get("format").stringValue())
                .isEqualTo("finance-manager-backup");
        assertThat(transactions.findAll()).hasSize(1);
    }

    @Test
    void snapshotFailureAbortsRestoreWithoutChangingRows() throws Exception {
        String backup = mvc.perform(get("/api/data/export"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String originalDescription = transactions.findAll().get(0).getDescription();

        Files.deleteIfExists(BACKUP_DIRECTORY);
        Files.writeString(BACKUP_DIRECTORY, "not a directory");
        mvc.perform(post("/api/data/restore")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(backup))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("backup_failure"));

        assertThat(transactions.findAll()).hasSize(1);
        assertThat(transactions.findAll().get(0).getDescription()).isEqualTo(originalDescription);
    }
}
