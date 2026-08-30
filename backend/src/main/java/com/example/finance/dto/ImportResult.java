package com.example.finance.dto;

import com.example.finance.model.Transaction;
import java.util.List;

public record ImportResult(List<Transaction> rows, List<Transaction> preview, int valid, int invalid,
                           int duplicates, int total, int accepted, List<String> errors,
                           List<RowError> rowErrors, boolean dryRun) {
    public record RowError(int row, String message) { }
}
