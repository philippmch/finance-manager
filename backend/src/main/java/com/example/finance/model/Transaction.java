package com.example.finance.model;

import com.fasterxml.jackson.annotation.JsonSetter;
import tools.jackson.databind.JsonNode;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A signed ledger event. Amounts are always positive; type controls whether
 * the event contributes to income or expense totals. The ordinal type mapping
 * is deliberate: the original H2 database stores INCOME as 0 and EXPENSE as 1.
 */
@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Description is required")
    @Size(max = 200, message = "Description must be at most 200 characters")
    @Column(nullable = false, length = 255)
    private String description;

    @NotNull(message = "Amount is required")
    @DecimalMin(value = "0.01", message = "Amount must be at least 0.01")
    @Digits(integer = 12, fraction = 2, message = "Amount must use up to 12 whole digits and 2 decimal places")
    @Column(nullable = false, precision = 38, scale = 2)
    private BigDecimal amount;

    @NotNull(message = "Date is required")
    @Column(name = "date", nullable = false)
    private LocalDateTime date;

    /** Legacy free-text category, retained for backwards compatibility. */
    @Size(max = 100, message = "Category must be at most 100 characters")
    @Column(length = 255)
    private String category;

    @NotNull(message = "Type is required")
    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private TransactionType type;

    @Column(name = "account_id")
    private Long accountId;

    @Column(name = "category_id")
    private Long categoryId;

    @Size(max = 200, message = "Payee must be at most 200 characters")
    private String payee;

    @Size(max = 4000, message = "Notes must be at most 4000 characters")
    private String notes;

    @Size(max = 2000, message = "Tags must be at most 2000 characters")
    private String tags;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TransactionStatus status = TransactionStatus.CLEARED;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Version
    private Long version;

    @Column(name = "recurrence_id")
    private Long recurrenceId;

    @Column(name = "recurrence_date")
    private LocalDate recurrenceDate;

    @Column(name = "transfer_group_id", length = 80)
    private String transferGroupId;

    @Column(nullable = false)
    private boolean deleted;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Column(name = "external_id", length = 200)
    private String externalId;

    public Transaction() {
    }

    public Transaction(String description, BigDecimal amount, LocalDateTime date,
                       String category, TransactionType type) {
        this.description = description;
        this.amount = amount;
        this.date = date;
        this.category = category;
        this.type = type;
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (status == null) status = TransactionStatus.CLEARED;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public LocalDateTime getDate() { return date; }
    public void setDate(LocalDateTime date) { this.date = date; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public TransactionType getType() { return type; }
    public void setType(TransactionType type) { this.type = type; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long accountId) { this.accountId = accountId; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public String getPayee() { return payee; }
    public void setPayee(String payee) { this.payee = payee; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getTags() { return tags; }
    public void setTags(String tags) { this.tags = tags; }
    @JsonSetter("tags")
    public void setTags(JsonNode tags) {
        if (tags == null || tags.isNull()) { this.tags = null; return; }
        if (tags.isArray()) {
            java.util.List<String> values = new java.util.ArrayList<>();
            tags.forEach(value -> values.add(value.asString().trim()));
            this.tags = String.join(",", values);
        } else this.tags = tags.asString();
    }
    public TransactionStatus getStatus() { return status; }
    public void setStatus(TransactionStatus status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    @JsonProperty("recurringRuleId")
    public Long getRecurrenceId() { return recurrenceId; }
    @JsonProperty("recurringRuleId")
    @JsonAlias({"recurrenceId"})
    public void setRecurrenceId(Long recurrenceId) { this.recurrenceId = recurrenceId; }
    public LocalDate getRecurrenceDate() { return recurrenceDate; }
    public void setRecurrenceDate(LocalDate recurrenceDate) { this.recurrenceDate = recurrenceDate; }
    public String getTransferGroupId() { return transferGroupId; }
    public void setTransferGroupId(String transferGroupId) { this.transferGroupId = transferGroupId; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
    public LocalDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(LocalDateTime deletedAt) { this.deletedAt = deletedAt; }
    public String getExternalId() { return externalId; }
    public void setExternalId(String externalId) { this.externalId = externalId; }

    public enum TransactionType { INCOME, EXPENSE }
    public enum TransactionStatus { PENDING, CLEARED, RECONCILED }
}
