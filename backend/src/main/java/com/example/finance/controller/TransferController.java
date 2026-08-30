package com.example.finance.controller;

import com.example.finance.dto.TransferRequest;
import com.example.finance.model.Transaction;
import com.example.finance.service.TransferService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {
    private final TransferService service;
    public TransferController(TransferService service) { this.service = service; }
    @PostMapping public ResponseEntity<List<Transaction>> create(@Valid @RequestBody TransferRequest request) { return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request)); }
    @DeleteMapping("/{groupId}") public ResponseEntity<Void> delete(@PathVariable String groupId) { service.delete(groupId); return ResponseEntity.noContent().build(); }
    @PostMapping("/{groupId}/restore") public List<Transaction> restore(@PathVariable String groupId) { return service.restore(groupId); }
}
