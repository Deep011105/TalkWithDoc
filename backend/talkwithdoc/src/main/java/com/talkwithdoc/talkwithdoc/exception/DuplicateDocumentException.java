package com.talkwithdoc.talkwithdoc.exception;

import java.util.UUID;

public class DuplicateDocumentException extends RuntimeException {
    private final UUID existingDocumentId;

    public DuplicateDocumentException(UUID existingDocumentId) {
        super("You have already uploaded this file");
        this.existingDocumentId = existingDocumentId;
    }

    public UUID getExistingDocumentId() {
        return existingDocumentId;
    }
}