package com.talkwithdoc.talkwithdoc.service.storage;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
public class FileStorageService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "docx", "txt", "md");
    private static final int MAX_FILENAME_LENGTH = 255;
    private static final int HEADER_BYTES = 8192;

    private final Path baseDir;

    public FileStorageService(@Value("${app.storage.base-dir:./uploads}") String baseDir) {
        this.baseDir = Paths.get(baseDir).toAbsolutePath().normalize();
    }

    @PostConstruct
    void init() {
        try {
            Files.createDirectories(baseDir);
        } catch (IOException e) {
            throw new FileStorageException("Could not create storage directory: " + baseDir, e);
        }
    }

    /**
     * Streams the upload to disk, computes its SHA-256 in the same pass, and checks
     * that the content matches the claimed type. The caller decides what to do next
     * (e.g. delete it if it's a duplicate).
     */
    public StoredFile store(MultipartFile file, UUID userId) {
        if (userId == null) {
            throw new FileStorageException("User id is required");
        }
        if (file == null || file.isEmpty()) {
            throw new FileStorageException("File is empty");
        }

        String originalName = extractFilename(file.getOriginalFilename());
        String extension = extractExtension(originalName);

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new FileStorageException(
                    "Unsupported file type '" + extension + "'. Allowed: " + ALLOWED_EXTENSIONS);
        }

        Path userDir = baseDir.resolve(userId.toString());
        Path target = userDir.resolve(UUID.randomUUID() + "." + extension).normalize();

        if (!target.startsWith(baseDir)) {
            throw new FileStorageException("Invalid storage path");
        }

        try {
            Files.createDirectories(userDir);

            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(file.getInputStream(), digest)) {
                Files.copy(in, target);
            }

            verifyContent(target, extension);

            return new StoredFile(
                    toStoragePath(target),
                    HexFormat.of().formatHex(digest.digest()),
                    Files.size(target),
                    originalName,
                    extension
            );
        } catch (IOException | NoSuchAlgorithmException e) {
            deleteQuietly(target);
            throw new FileStorageException("Failed to store file", e);
        } catch (RuntimeException e) {
            // e.g. content check failed: never leave the file behind
            deleteQuietly(target);
            throw e;
        }
    }

    /** Resolves a stored relative path back to an absolute, verified path. */
    public Path resolve(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            throw new FileStorageException("Invalid storage path");
        }
        Path path = baseDir.resolve(storagePath).normalize();
        if (!path.startsWith(baseDir) || path.equals(baseDir)) {
            throw new FileStorageException("Invalid storage path");
        }
        return path;
    }

    public void delete(String storagePath) {
        deleteQuietly(resolve(storagePath));
    }

    // ---- content check ----------------------------------------------------

    private void verifyContent(Path file, String extension) throws IOException {
        byte[] head = new byte[HEADER_BYTES];
        int n;
        try (InputStream in = Files.newInputStream(file)) {
            n = in.readNBytes(head, 0, head.length);
        }

        boolean valid = switch (extension) {
            // PDF readers accept the header anywhere in the first 1024 bytes
            case "pdf" -> new String(head, 0, Math.min(n, 1024), StandardCharsets.ISO_8859_1)
                    .contains("%PDF-");
            // DOCX is a ZIP container: "PK\x03\x04"
            case "docx" -> n >= 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4;
            // txt / md: reject anything that looks binary (NUL bytes)
            default -> !containsNul(head, n);
        };

        if (!valid) {
            throw new FileStorageException(
                    "File content does not match its '." + extension + "' extension");
        }
    }

    private boolean containsNul(byte[] bytes, int length) {
        for (int i = 0; i < length; i++) {
            if (bytes[i] == 0) return true;
        }
        return false;
    }

    // ---- helpers ----------------------------------------------------------

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("Could not delete file {}", path, e);
        }
    }

    private String toStoragePath(Path absolute) {
        return baseDir.relativize(absolute).toString().replace('\\', '/');
    }

    /**
     * The original name is only metadata (files are stored under a random name),
     * so it is cleaned with plain string handling and never parsed as a Path.
     */
    private String extractFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new FileStorageException("File name is missing");
        }
        // Drop any directory part some browsers send
        String name = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1).strip();
        if (name.isEmpty()) {
            throw new FileStorageException("Invalid file name");
        }
        if (name.length() > MAX_FILENAME_LENGTH) {
            throw new FileStorageException("File name is too long");
        }
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i))) { // includes NUL
                throw new FileStorageException("File name contains invalid characters");
            }
        }
        return name;
    }

    private String extractExtension(String filename) {
        String ext = StringUtils.getFilenameExtension(filename);
        return ext == null ? "" : ext.toLowerCase(Locale.ROOT);
    }
}