package com.example.finance.controller;

import com.example.finance.dto.PagedResult;
import com.example.finance.model.Transaction;
import com.example.finance.model.Transaction.TransactionStatus;
import com.example.finance.model.Transaction.TransactionType;
import com.example.finance.service.TransactionService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {
    private final TransactionService service;
    public TransactionController(TransactionService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<Transaction> create(@Valid @RequestBody Transaction transaction) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createTransaction(transaction));
    }

    /** Legacy array response remains intentionally unpaged. */
    @GetMapping
    public List<Transaction> all() { return service.getAllTransactions(); }

    @GetMapping("/{id}")
    public ResponseEntity<Transaction> get(@PathVariable Long id) {
        return service.getTransactionById(id).map(ResponseEntity::ok)
                .orElseThrow(() -> com.example.finance.exception.ApiException.notFound(
                        "Transaction " + id + " was not found"));
    }

    @PutMapping("/{id}")
    public Transaction update(@PathVariable Long id, @Valid @RequestBody Transaction transaction) {
        return service.updateTransaction(id, transaction);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) { service.deleteTransaction(id); return ResponseEntity.noContent().build(); }

    @PostMapping("/{id}/restore")
    public Transaction restore(@PathVariable Long id) { return service.restoreTransaction(id); }

    @GetMapping("/query")
    public PagedResult<Transaction> query(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "false") boolean includeDeleted,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "date") String sort,
            @RequestParam(defaultValue = "desc") String direction) {
        TransactionType parsedType = parseType(type);
        TransactionStatus parsedStatus = parseStatus(status);
        var result = service.query(q, parsedType, accountId, categoryId, parsedStatus, from, to, includeDeleted, page, size, sort, direction);
        return new PagedResult<>(result.getContent(), result.getTotalElements(), result.getNumber(), result.getSize(), result.getTotalPages());
    }

    @GetMapping("/type/{type}")
    public List<Transaction> byType(@PathVariable String type) { return service.getTransactionsByType(parseType(type)); }
    @GetMapping("/category/{category}")
    public List<Transaction> byCategory(@PathVariable String category) { return service.getTransactionsByCategory(category); }
    @GetMapping("/date-range")
    public List<Transaction> between(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        return service.getTransactionsBetweenDates(startDate, endDate);
    }
    @GetMapping("/search")
    public List<Transaction> search(@RequestParam String description) { return service.getTransactionsByDescription(description); }
    @GetMapping("/summary")
    public Map<String, BigDecimal> summary() {
        return Map.of("totalIncome", service.calculateTotalIncome(), "totalExpenses", service.calculateTotalExpenses(), "balance", service.calculateBalance());
    }

    private TransactionType parseType(String value) {
        if (value == null || value.isBlank()) return null;
        try { return TransactionType.valueOf(value.trim().toUpperCase()); }
        catch (IllegalArgumentException ex) { throw com.example.finance.exception.ApiException.badRequest("Unsupported transaction type"); }
    }
    private TransactionStatus parseStatus(String value) {
        if (value == null || value.isBlank()) return null;
        try { return TransactionStatus.valueOf(value.trim().toUpperCase()); }
        catch (IllegalArgumentException ex) { throw com.example.finance.exception.ApiException.badRequest("Unsupported transaction status"); }
    }
}
