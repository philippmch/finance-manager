package com.example.finance.dto;

import java.math.BigDecimal;

public record BudgetProgress(Long budgetId, Long categoryId, String categoryName, String period,
                             BigDecimal amount, BigDecimal actual, BigDecimal spent,
                             BigDecimal remaining, BigDecimal percentage, BigDecimal percent,
                             String status, boolean rollover, boolean overBudget) { }
