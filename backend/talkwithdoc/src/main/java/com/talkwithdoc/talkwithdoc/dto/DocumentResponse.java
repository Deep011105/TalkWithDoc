package com.talkwithdoc.talkwithdoc.dto;

import com.talkwithdoc.talkwithdoc.entity.Document;
import com.talkwithdoc.talkwithdoc.entity.DocumentStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record DocumentResponse(
        UUID id,
        String filename,
        String fileType,
        Long fileSizeBytes,
        Integer pageCount,
        Integer totalChunks,
        DocumentStatus status,
        String errorMessage,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static DocumentResponse from(Document d) {
        return new DocumentResponse(
                d.getId(), d.getFilename(), d.getFileType(), d.getFileSizeBytes(),
                d.getPageCount(), d.getTotalChunks(), d.getStatus(), d.getErrorMessage(),
                d.getCreatedAt(), d.getUpdatedAt());
    }
}