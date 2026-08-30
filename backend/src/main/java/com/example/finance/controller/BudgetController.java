package com.example.finance.controller;

import com.example.finance.dto.BudgetProgress;
import com.example.finance.model.Budget;
import com.example.finance.model.Category;
import com.example.finance.repository.CategoryRepository;
import com.example.finance.service.BudgetService;
import jakarta.validation.Valid;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/budgets")
public class BudgetController {
    private final BudgetService service;
    private final CategoryRepository categories;
    public BudgetController(BudgetService service, CategoryRepository categories) { this.service = service; this.categories = categories; }
    @GetMapping public List<Map<String, Object>> list() { return service.list().stream().map(this::response).toList(); }
    @GetMapping("/{id}") public Map<String, Object> get(@PathVariable Long id) { return response(service.get(id)); }
    @PostMapping public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody Budget budget) { return ResponseEntity.status(HttpStatus.CREATED).body(response(service.create(budget))); }
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody Budget budget) { return response(service.update(id, budget)); }
    @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id) { service.delete(id); return ResponseEntity.noContent().build(); }
    @GetMapping("/progress") public List<BudgetProgress> progress(@RequestParam String period) { return service.progress(period); }
    private Map<String, Object> response(Budget budget) {
        Map<String, Object> out = new LinkedHashMap<>(); Category c = categories.findById(budget.getCategoryId()).orElse(null);
        out.put("id", budget.getId()); out.put("name", c == null ? null : c.getName()); out.put("categoryId", budget.getCategoryId()); out.put("categoryName", c == null ? null : c.getName()); out.put("amount", budget.getAmount()); out.put("period", budget.getPeriod()); out.put("rollover", budget.isRollover()); out.put("archived", false); out.put("version", budget.getVersion()); return out;
    }
}
