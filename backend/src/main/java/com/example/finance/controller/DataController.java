package com.example.finance.controller;

import com.example.finance.dto.ImportResult;
import com.example.finance.service.DataService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/data")
public class DataController {
    private final DataService service;
    private final ObjectMapper mapper;
    public DataController(DataService service, ObjectMapper mapper) { this.service = service; this.mapper = mapper; }
    @GetMapping("/export") public ResponseEntity<Map<String, Object>> export() { return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(service.exportData()); }
    @PostMapping("/restore")
    public ResponseEntity<Void> restore(@RequestBody JsonNode payload) {
        String snapshotFile = service.restore(payload);
        return ResponseEntity.noContent()
                .header("X-Finance-Backup-Snapshot", snapshotFile)
                .header("X-Finance-Backup-Snapshot-Saved", "true")
                .build();
    }
    @GetMapping(value = "/transactions.csv", produces = "text/csv")
    public ResponseEntity<byte[]> exportCsv(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.parseMediaType("text/csv")); headers.setContentDisposition(ContentDisposition.attachment().filename("transactions.csv").build()); return ResponseEntity.ok().headers(headers).body(service.exportCsv(from, to).getBytes(StandardCharsets.UTF_8));
    }
    @PostMapping(value = "/transactions/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResult importCsv(@RequestPart("file") MultipartFile file, @RequestParam(defaultValue = "true") boolean dryRun) throws Exception { return service.importCsv(new String(file.getBytes(), StandardCharsets.UTF_8), dryRun); }
    @PostMapping(value = "/transactions/import", consumes = {"text/csv", "text/plain"})
    public ImportResult importRaw(@RequestBody String csv, @RequestParam(defaultValue = "true") boolean dryRun) { return service.importCsv(csv, dryRun); }
}
