package com.talkwithdoc.talkwithdoc.service.storage;

public record StoredFile(
        String storagePath,      // relative to base-dir, always forward slashes
        String contentHash,      // SHA-256 hex
        long sizeBytes,
        String originalFilename,
        String extension         // lowercase, no dot
) {}