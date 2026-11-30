package com.talkwithdoc.talkwithdoc.service;

import com.talkwithdoc.talkwithdoc.dto.DocumentResponse;
import com.talkwithdoc.talkwithdoc.entity.Document;
import com.talkwithdoc.talkwithdoc.entity.User;
import com.talkwithdoc.talkwithdoc.event.DocumentUploadedEvent;
import com.talkwithdoc.talkwithdoc.exception.DocumentNotFoundException;
import com.talkwithdoc.talkwithdoc.exception.DuplicateDocumentException;
import com.talkwithdoc.talkwithdoc.repo.DocumentRepository;
import com.talkwithdoc.talkwithdoc.repo.UserRepository;
import com.talkwithdoc.talkwithdoc.service.storage.FileStorageService;
import com.talkwithdoc.talkwithdoc.service.storage.StoredFile;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final FileStorageService fileStorageService;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public DocumentResponse upload(UUID userId, MultipartFile file) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown user: " + userId));

        StoredFile stored = fileStorageService.store(file, userId);

        Optional<Document> existing =
                documentRepository.findByUserIdAndContentHash(userId, stored.contentHash());
        if (existing.isPresent()) {
            fileStorageService.delete(stored.storagePath());
            throw new DuplicateDocumentException(existing.get().getId());
        }

        Document document = Document.builder()
                .user(user)
                .filename(stored.originalFilename())
                .fileType(stored.extension())
                .fileSizeBytes(stored.sizeBytes())
                .storagePath(stored.storagePath())
                .contentHash(stored.contentHash())
                .build();

        try {
            // flush now so a constraint violation (two uploads racing) surfaces here
            document = documentRepository.saveAndFlush(document);
        } catch (RuntimeException e) {
            fileStorageService.delete(stored.storagePath());
            throw e;
        }

        eventPublisher.publishEvent(new DocumentUploadedEvent(document.getId()));
        return DocumentResponse.from(document);
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> list(UUID userId) {
        return documentRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(DocumentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public DocumentResponse get(UUID userId, UUID documentId) {
        return DocumentResponse.from(find(userId, documentId));
    }

    @Transactional
    public void delete(UUID userId, UUID documentId) {
        Document document = find(userId, documentId);
        String storagePath = document.getStoragePath();

        // Chunks are removed by ON DELETE CASCADE in the database
        documentRepository.delete(document);

        // Delete the file only if the transaction actually commits
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                fileStorageService.delete(storagePath);
            }
        });
    }

    private Document find(UUID userId, UUID documentId) {
        return documentRepository.findByIdAndUserId(documentId, userId)
                .orElseThrow(() -> new DocumentNotFoundException(documentId));
    }
}