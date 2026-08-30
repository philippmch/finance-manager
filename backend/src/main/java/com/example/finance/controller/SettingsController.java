package com.example.finance.controller;

import com.example.finance.service.SettingsService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {
    private final SettingsService service;
    public SettingsController(SettingsService service) { this.service = service; }
    @GetMapping public Map<String, Object> get() { return service.view(service.get()); }
    @PutMapping public Map<String, Object> update(@RequestBody Map<String, Object> payload) { return service.view(service.update(payload)); }
}
