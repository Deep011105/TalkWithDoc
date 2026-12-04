package com.talkwithdoc.talkwithdoc.controller;

import com.talkwithdoc.talkwithdoc.entity.Document;
import com.talkwithdoc.talkwithdoc.exception.DocumentNotFoundException;
import com.talkwithdoc.talkwithdoc.repo.DocumentRepository;
import com.talkwithdoc.talkwithdoc.service.parsing.DocumentParsingService;
import com.talkwithdoc.talkwithdoc.service.parsing.ParsedDocument;
import com.talkwithdoc.talkwithdoc.service.storage.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/dev")
@RequiredArgsConstructor
public class DevParseController {

    private final DocumentRepository documentRepository;
    private final FileStorageService fileStorageService;
    private final DocumentParsingService parsingService;

    @GetMapping("/documents/{id}/parsed")
    public ParsedDocument parsed(@RequestHeader("X-User-Id") UUID userId, @PathVariable UUID id) {
        Document doc = documentRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new DocumentNotFoundException(id));
        return parsingService.parse(doc.getFileType(), fileStorageService.resolve(doc.getStoragePath()));
    }
}