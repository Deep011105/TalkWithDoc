package com.talkwithdoc.talkwithdoc.service.parsing;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** Markdown keeps its line structure (headings, lists, code), so only light cleanup is applied. */
@Component
public class MarkdownDocumentParser implements DocumentParser {

    private static final String VERSION = "markdown-v1";

    @Override
    public Set<String> supportedTypes() {
        return Set.of("md");
    }

    @Override
    public ParsedDocument parse(Path file) {
        try {
            String text = TextCleaner.light(TextFileReader.read(file));
            if (text.isBlank()) {
                throw new ParsingException("File contains no text");
            }
            return new ParsedDocument(List.of(new ParsedPage(null, text)), VERSION);
        } catch (IOException e) {
            throw new ParsingException("Could not read file: " + e.getMessage(), e);
        }
    }
}