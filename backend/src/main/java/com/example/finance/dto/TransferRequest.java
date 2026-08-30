package com.example.finance.dto;

import com.example.finance.model.Transaction;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TransferRequest(
        @NotNull Long fromAccountId,
        @NotNull Long toAccountId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull LocalDateTime date,
        @Size(max = 200) String description,
        @Size(max = 4000) String notes,
        @Size(max = 30) String status) {
    public String descriptionOrDefault() { return description == null || description.isBlank() ? "Transfer" : description.trim(); }
    public Transaction.TransactionStatus statusValue() {
        return status == null || status.isBlank() ? Transaction.TransactionStatus.CLEARED : Transaction.TransactionStatus.valueOf(status.trim().toUpperCase());
    }
}
