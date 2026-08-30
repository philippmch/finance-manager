package com.example.finance.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import tools.jackson.databind.JsonNode;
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
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "recurring_rules")
public class RecurringRule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @NotNull @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private Frequency frequency;
    @NotNull @Min(1) @Column(name = "interval_value", nullable = false)
    private Integer intervalValue = 1;
    @NotNull @Column(name = "next_due_date", nullable = false)
    private LocalDate nextDueDate;
    private LocalDate endDate;
    @NotBlank @Size(max = 200) @Column(nullable = false, length = 200)
    private String description;
    @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2)
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;
    @NotNull @Enumerated(EnumType.ORDINAL) @Column(nullable = false)
    private Transaction.TransactionType type;
    @Column(name = "category_id") private Long categoryId;
    @Size(max = 100) private String category;
    @Column(name = "account_id") private Long accountId;
    @Size(max = 200) private String payee;
    @Size(max = 4000) private String notes;
    @Size(max = 2000) private String tags;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "auto_post", nullable = false) private boolean autoPost = true;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt;
    @Version private Long version;
    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(); if (updatedAt == null) updatedAt = createdAt; }
    @PreUpdate void onUpdate() { updatedAt = LocalDateTime.now(); }
    public Long getId() { return id; } public void setId(Long id) { this.id = id; }
    public Frequency getFrequency() { return frequency; } public void setFrequency(Frequency frequency) { this.frequency = frequency; }
    public Integer getIntervalValue() { return intervalValue; } public void setIntervalValue(Integer intervalValue) { this.intervalValue = intervalValue; }
    @JsonProperty("nextDueDate") public LocalDate getNextDueDate() { return nextDueDate; }
    @JsonProperty("nextDueDate") @JsonAlias({"nextDate"}) public void setNextDueDate(LocalDate nextDueDate) { this.nextDueDate = nextDueDate; }
    public LocalDate getEndDate() { return endDate; } public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public String getDescription() { return description; } public void setDescription(String description) { this.description = description; }
    public BigDecimal getAmount() { return amount; } public void setAmount(BigDecimal amount) { this.amount = amount; }
    public Transaction.TransactionType getType() { return type; } public void setType(Transaction.TransactionType type) { this.type = type; }
    public Long getCategoryId() { return categoryId; } public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    @JsonProperty("categoryName") public String getCategory() { return category; }
    @JsonProperty("categoryName") @JsonAlias({"category"}) public void setCategory(String category) { this.category = category; }
    public Long getAccountId() { return accountId; } public void setAccountId(Long accountId) { this.accountId = accountId; }
    public String getPayee() { return payee; } public void setPayee(String payee) { this.payee = payee; }
    public String getNotes() { return notes; } public void setNotes(String notes) { this.notes = notes; }
    public String getTags() { return tags; } public void setTags(String tags) { this.tags = tags; }
    @JsonSetter("tags") public void setTags(JsonNode tags) { if (tags == null || tags.isNull()) { this.tags = null; } else if (tags.isArray()) { java.util.List<String> values = new java.util.ArrayList<>(); tags.forEach(value -> values.add(value.asString().trim())); this.tags = String.join(",", values); } else this.tags = tags.asString(); }
    public boolean isActive() { return active; } public void setActive(boolean active) { this.active = active; }
    public boolean isAutoPost() { return autoPost; } public void setAutoPost(boolean autoPost) { this.autoPost = autoPost; }
    public LocalDateTime getCreatedAt() { return createdAt; } public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; } public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getVersion() { return version; } public void setVersion(Long version) { this.version = version; }
    public enum Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }
}
