package com.talkwithdoc.talkwithdoc.service.parsing;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Slf4j
public class PdfDocumentParser implements DocumentParser {

    private static final String VERSION = "pdfbox-3-v3";
    private static final int MIN_CHARS_PER_PAGE = 25;   // fewer than this = blank or scanned page
    private static final int MAX_LISTED_PAGES = 10;

    // false = content-stream order, usually right. true sorts text by position, which can fix
    // two-column pages but scramble other layouts. Test on your own PDFs before changing it.
    private static final boolean SORT_BY_POSITION = false;

    @Override
    public Set<String> supportedTypes() {
        return Set.of("pdf");
    }

    @Override
    public ParsedDocument parse(Path file) {
        List<String> rawPages = new ArrayList<>();

        try (PDDocument doc = Loader.loadPDF(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setLineSeparator("\n");
            stripper.setSortByPosition(SORT_BY_POSITION);
            int total = doc.getNumberOfPages();
            for (int p = 1; p <= total; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                rawPages.add(stripper.getText(doc));
            }
        } catch (InvalidPasswordException e) {
            throw new ParsingException("PDF is password protected", e);
        } catch (IOException e) {
            throw new ParsingException("Could not read PDF: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new ParsingException("PDF is damaged or uses an unsupported feature", e);
        }

        if (rawPages.isEmpty()) {
            throw new ParsingException("PDF has no pages");
        }

        List<String> noHeaders = TextCleaner.removeRepeatedHeadersFooters(rawPages);
        // hyphenated words seen anywhere in the document, so "multi-\ntenant" keeps its hyphen
        Set<String> compounds = TextCleaner.compoundVocabulary(noHeaders);

        List<ParsedPage> pages = new ArrayList<>();
        List<Integer> sparsePages = new ArrayList<>();
        for (int i = 0; i < noHeaders.size(); i++) {
            String text = TextCleaner.clean(noHeaders.get(i), compounds);
            if (text.length() < MIN_CHARS_PER_PAGE) {
                sparsePages.add(i + 1);
            }
            if (!text.isBlank()) {
                pages.add(new ParsedPage(i + 1, text));    // keeps the ORIGINAL page number
            }
        }

        // Judge by how many pages are empty, not by average length: a few text-heavy pages
        // can hide a mostly scanned document in an average.
        if (pages.isEmpty() || sparsePages.size() * 2 > rawPages.size()) {
            throw new ParsingException(
                    "Most pages have no extractable text. This looks like a scanned PDF (OCR is not supported yet)");
        }

        List<String> warnings = new ArrayList<>();
        if (!sparsePages.isEmpty()) {
            String listed = sparsePages.stream().limit(MAX_LISTED_PAGES)
                    .map(String::valueOf).collect(Collectors.joining(", "));
            if (sparsePages.size() > MAX_LISTED_PAGES) listed += ", ...";
            String warning = sparsePages.size() + " of " + rawPages.size()
                    + " pages have little or no text (blank or scanned) and may be missing: pages " + listed;
            warnings.add(warning);
            log.warn(warning);
        }
        return new ParsedDocument(pages, VERSION, warnings);
    }
}