package com.talkwithdoc.talkwithdoc.service.parsing;

import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class DocumentParsingService {

    private final Map<String, DocumentParser> parsersByType = new HashMap<>();

    public DocumentParsingService(List<DocumentParser> parsers) {
        for (DocumentParser parser : parsers) {
            for (String type : parser.supportedTypes()) {
                DocumentParser previous = parsersByType.put(normalize(type), parser);
                if (previous != null) {
                    // fail at startup instead of silently letting one parser shadow another
                    throw new IllegalStateException("Two parsers claim file type '" + type + "': "
                            + previous.getClass().getSimpleName() + " and " + parser.getClass().getSimpleName());
                }
            }
        }
    }

    public ParsedDocument parse(String fileType, Path file) {
        if (fileType == null || fileType.isBlank()) {
            throw new ParsingException("Unknown file type");
        }
        DocumentParser parser = parsersByType.get(normalize(fileType));
        if (parser == null) {
            throw new ParsingException("No parser for file type: " + fileType);
        }
        return parser.parse(file);
    }

    /** "PDF", ".pdf" and "pdf" all mean the same thing. */
    private static String normalize(String type) {
        String t = type.strip().toLowerCase(Locale.ROOT);
        return t.startsWith(".") ? t.substring(1) : t;
    }
}