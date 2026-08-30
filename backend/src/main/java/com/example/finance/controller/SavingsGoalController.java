package com.example.finance.controller;

import com.example.finance.model.SavingsGoal;
import com.example.finance.service.SavingsGoalService;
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
@RequestMapping({"/api/goals", "/api/savings-goals"})
public class SavingsGoalController {
    private final SavingsGoalService service;
    public SavingsGoalController(SavingsGoalService service) { this.service = service; }
    @GetMapping public List<Map<String, Object>> list(@RequestParam(defaultValue = "false") boolean includeArchived) { return service.list(includeArchived).stream().map(this::response).toList(); }
    @GetMapping("/{id}") public Map<String, Object> get(@PathVariable Long id) { return response(service.get(id)); }
    @PostMapping public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody SavingsGoal goal) { return ResponseEntity.status(HttpStatus.CREATED).body(response(service.create(goal))); }
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody SavingsGoal goal) { return response(service.update(id, goal)); }
    @DeleteMapping("/{id}") public ResponseEntity<Void> archive(@PathVariable Long id) { service.archive(id); return ResponseEntity.noContent().build(); }
    @PostMapping("/{id}/restore") public Map<String, Object> restore(@PathVariable Long id) { return response(service.restore(id)); }
    private Map<String, Object> response(SavingsGoal g) { Map<String, Object> out = new LinkedHashMap<>(); out.put("id", g.getId()); out.put("name", g.getName()); out.put("targetAmount", g.getTargetAmount()); out.put("currentAmount", g.getCurrentAmount()); out.put("accountId", g.getAccountId()); out.put("targetDate", g.getTargetDate()); out.put("color", g.getColor()); out.put("notes", g.getNotes()); out.put("archived", g.isArchived()); out.put("progress", service.progress(g)); out.put("percentage", service.progress(g)); out.put("remaining", g.getTargetAmount().subtract(g.getCurrentAmount()).max(java.math.BigDecimal.ZERO)); out.put("status", g.getCurrentAmount().compareTo(g.getTargetAmount()) >= 0 ? "COMPLETED" : "IN_PROGRESS"); return out; }
}
