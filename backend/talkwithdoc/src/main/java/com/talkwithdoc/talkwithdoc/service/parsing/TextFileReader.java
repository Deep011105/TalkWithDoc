package com.talkwithdoc.talkwithdoc.service.parsing;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads a text file into a String, detecting UTF-16 (BOM), UTF-8 and Windows-1252. */
final class TextFileReader {

    private static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private TextFileReader() {}

    static String read(Path file) throws IOException {
        if (Files.size(file) > MAX_BYTES) {
            throw new ParsingException("Text file is too large (limit " + (MAX_BYTES / (1024 * 1024)) + " MB)");
        }
        byte[] bytes = Files.readAllBytes(file);

        // UTF-16 files written by Windows Notepad start with a byte order mark
        if (bytes.length >= 2) {
            int b0 = bytes[0] & 0xFF, b1 = bytes[1] & 0xFF;
            if (b0 == 0xFF && b1 == 0xFE) return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
            if (b0 == 0xFE && b1 == 0xFF) return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }

        for (byte b : bytes) {
            if (b == 0) throw new ParsingException("File looks binary, not text");
        }

        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            // Not UTF-8: old Windows text files are almost always Windows-1252, which never fails to decode
            return new String(bytes, WINDOWS_1252);
        }
    }
}