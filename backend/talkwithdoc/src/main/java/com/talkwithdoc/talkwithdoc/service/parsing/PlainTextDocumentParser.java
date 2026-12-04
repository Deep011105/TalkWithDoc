package com.talkwithdoc.talkwithdoc.service.parsing;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** Plain .txt files are often hard-wrapped, so lines are re-joined into paragraphs. */
@Component
public class PlainTextDocumentParser implements DocumentParser {

    private static final String VERSION = "text-v3";

    @Override
    public Set<String> supportedTypes() {
        return Set.of("txt");
    }

    @Override
    public ParsedDocument parse(Path file) {
        try {
            String text = TextCleaner.clean(TextFileReader.read(file));
            if (text.isBlank()) {
                throw new ParsingException("File contains no text");
            }
            return new ParsedDocument(List.of(new ParsedPage(null, text)), VERSION);
        } catch (IOException e) {
            throw new ParsingException("Could not read file: " + e.getMessage(), e);
        }
    }
}