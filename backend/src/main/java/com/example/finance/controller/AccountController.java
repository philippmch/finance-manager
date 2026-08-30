package com.example.finance.controller;

import com.example.finance.model.Account;
import com.example.finance.service.AccountService;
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

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {
    private final AccountService service;
    public AccountController(AccountService service) { this.service = service; }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return service.list(includeArchived).stream().map(this::response).toList();
    }
    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable Long id) { return response(service.get(id)); }
    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody Account account) {
        Account saved = service.create(account);
        return ResponseEntity.status(HttpStatus.CREATED).body(response(saved));
    }
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody Account account) { return response(service.update(id, account)); }
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> archive(@PathVariable Long id) { service.archive(id); return ResponseEntity.noContent().build(); }
    @PostMapping("/{id}/restore")
    public Map<String, Object> restore(@PathVariable Long id) { return response(service.restore(id)); }

    private Map<String, Object> response(Account account) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", account.getId()); map.put("name", account.getName()); map.put("type", account.getType());
        map.put("openingBalance", account.getOpeningBalance()); map.put("currency", account.getCurrency());
        map.put("color", account.getColor()); map.put("archived", account.isArchived());
        map.put("currentBalance", service.currentBalance(account));
        map.put("createdAt", account.getCreatedAt()); map.put("updatedAt", account.getUpdatedAt()); map.put("version", account.getVersion());
        return map;
    }
}
