package com.atoms.project.controller;

import com.atoms.common.auth.AuthHeaders;
import com.atoms.project.service.ExportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/projects/{id}/export")
public class ExportController {

    private final ExportService exportService;

    public ExportController(ExportService exportService) {
        this.exportService = exportService;
    }

    @GetMapping
    public ResponseEntity<byte[]> export(
            @PathVariable String id,
            @RequestParam(value = "versionId", required = false) String versionId,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        ExportService.ExportResult result = exportService.export(id, versionId, owner);
        String encoded = URLEncoder.encode(result.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        String asciiFallback = result.fileName().replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + asciiFallback + "\"; filename*=UTF-8''" + encoded);
        headers.set("X-Export-Filename", encoded);
        headers.setContentLength(result.content().length);
        return ResponseEntity.ok().headers(headers).body(result.content());
    }
}
