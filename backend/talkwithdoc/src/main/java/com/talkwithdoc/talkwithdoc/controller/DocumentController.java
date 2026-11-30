package com.talkwithdoc.talkwithdoc.controller;

import com.talkwithdoc.talkwithdoc.dto.DocumentResponse;
import com.talkwithdoc.talkwithdoc.service.DocumentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

    private static final String USER_HEADER = "X-User-Id"; // temporary, replaced by auth later

    private final DocumentService documentService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> upload(
            @RequestHeader(USER_HEADER) UUID userId,
            @RequestParam("file") MultipartFile file) {
        // 202: accepted, processing continues in the background
        return ResponseEntity.accepted().body(documentService.upload(userId, file));
    }

    @GetMapping
    public List<DocumentResponse> list(@RequestHeader(USER_HEADER) UUID userId) {
        return documentService.list(userId);
    }

    @GetMapping("/{id}")
    public DocumentResponse get(@RequestHeader(USER_HEADER) UUID userId, @PathVariable UUID id) {
        return documentService.get(userId, id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@RequestHeader(USER_HEADER) UUID userId, @PathVariable UUID id) {
        documentService.delete(userId, id);
        return ResponseEntity.noContent().build();
    }
}