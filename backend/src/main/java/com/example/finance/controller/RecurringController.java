package com.example.finance.controller;

import com.example.finance.model.RecurringRule;
import com.example.finance.model.Transaction;
import com.example.finance.service.RecurringService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/recurring")
public class RecurringController {
    private final RecurringService service;
    public RecurringController(RecurringService service) { this.service = service; }
    @GetMapping public List<RecurringRule> list() { return service.list(); }
    @GetMapping("/{id}") public RecurringRule get(@PathVariable Long id) { return service.get(id); }
    @PostMapping public ResponseEntity<RecurringRule> create(@Valid @RequestBody RecurringRule rule) { return ResponseEntity.status(HttpStatus.CREATED).body(service.create(rule)); }
    @PutMapping("/{id}") public RecurringRule update(@PathVariable Long id, @Valid @RequestBody RecurringRule rule) { return service.update(id, rule); }
    @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id) { service.delete(id); return ResponseEntity.noContent().build(); }
    @PostMapping("/process") public List<Transaction> process(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate through) { return service.process(through); }
}
