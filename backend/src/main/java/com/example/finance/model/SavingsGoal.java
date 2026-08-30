package com.example.finance.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

@Entity
@Table(name = "savings_goals")
public class SavingsGoal {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @NotBlank @Size(max = 160) @Column(nullable = false, length = 160) private String name;
    @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) @Column(name = "target_amount", nullable = false, precision = 14, scale = 2) private BigDecimal targetAmount;
    @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) @Column(name = "current_amount", nullable = false, precision = 14, scale = 2) private BigDecimal currentAmount = BigDecimal.ZERO;
    @Column(name = "target_date") private LocalDate targetDate;
    @Column(name = "account_id") private Long accountId;
    @Size(max = 30) private String color;
    @Size(max = 4000) private String notes;
    @Column(nullable = false) private boolean archived;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt;
    @Version private Long version;
    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(); if (updatedAt == null) updatedAt = createdAt; if (currentAmount == null) currentAmount = BigDecimal.ZERO; }
    @PreUpdate void onUpdate() { updatedAt = LocalDateTime.now(); }
    public Long getId() { return id; } public void setId(Long id) { this.id = id; }
    public String getName() { return name; } public void setName(String name) { this.name = name; }
    public BigDecimal getTargetAmount() { return targetAmount; } public void setTargetAmount(BigDecimal targetAmount) { this.targetAmount = targetAmount; }
    public BigDecimal getCurrentAmount() { return currentAmount; } public void setCurrentAmount(BigDecimal currentAmount) { this.currentAmount = currentAmount; }
    public LocalDate getTargetDate() { return targetDate; } public void setTargetDate(LocalDate targetDate) { this.targetDate = targetDate; }
    public Long getAccountId() { return accountId; } public void setAccountId(Long accountId) { this.accountId = accountId; }
    public String getColor() { return color; } public void setColor(String color) { this.color = color; }
    public String getNotes() { return notes; } public void setNotes(String notes) { this.notes = notes; }
    public boolean isArchived() { return archived; } public void setArchived(boolean archived) { this.archived = archived; }
    public LocalDateTime getCreatedAt() { return createdAt; } public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; } public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getVersion() { return version; } public void setVersion(Long version) { this.version = version; }
}
