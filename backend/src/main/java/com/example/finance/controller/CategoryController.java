package com.example.finance.controller;

import com.example.finance.model.Category;
import com.example.finance.service.CategoryService;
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
import java.util.List;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {
    private final CategoryService service;
    public CategoryController(CategoryService service) { this.service = service; }
    @GetMapping public List<Category> list(@RequestParam(defaultValue = "false") boolean includeArchived) { return service.list(includeArchived); }
    @GetMapping("/{id}") public Category get(@PathVariable Long id) { return service.get(id); }
    @PostMapping public ResponseEntity<Category> create(@Valid @RequestBody Category category) { return ResponseEntity.status(HttpStatus.CREATED).body(service.create(category)); }
    @PutMapping("/{id}") public Category update(@PathVariable Long id, @Valid @RequestBody Category category) { return service.update(id, category); }
    @DeleteMapping("/{id}") public ResponseEntity<Void> archive(@PathVariable Long id) { service.archive(id); return ResponseEntity.noContent().build(); }
    @PostMapping("/{id}/restore") public Category restore(@PathVariable Long id) { return service.restore(id); }
}
