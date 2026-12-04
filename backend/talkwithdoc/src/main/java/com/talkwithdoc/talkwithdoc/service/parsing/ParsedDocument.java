package com.talkwithdoc.talkwithdoc.service.parsing;

import java.util.List;

/**
 * @param pages         pages that contain text (pageNumber keeps the original page for PDFs)
 * @param parserVersion identifies the parser logic, so documents can be re-ingested when it changes
 * @param warnings      non-fatal problems the user should know about (e.g. skipped scanned pages)
 */
public record ParsedDocument(List<ParsedPage> pages, String parserVersion, List<String> warnings) {
    public ParsedDocument {
        pages = List.copyOf(pages);
        warnings = List.copyOf(warnings);
    }

    public ParsedDocument(List<ParsedPage> pages, String parserVersion) {
        this(pages, parserVersion, List.of());
    }

    public int pageCount() {
        return pages.size();
    }
}