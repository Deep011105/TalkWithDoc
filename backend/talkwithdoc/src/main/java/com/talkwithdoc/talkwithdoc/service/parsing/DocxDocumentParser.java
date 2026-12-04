package com.talkwithdoc.talkwithdoc.service.parsing;

import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class DocxDocumentParser implements DocumentParser {

    private static final String VERSION = "poi-docx-v3";

    @Override
    public Set<String> supportedTypes() {
        return Set.of("docx");
    }

    @Override
    public ParsedDocument parse(Path file) {
        StringBuilder md = new StringBuilder();

        try (InputStream in = Files.newInputStream(file); XWPFDocument doc = new XWPFDocument(in)) {
            boolean inList = false;

            for (IBodyElement el : doc.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    String text = p.getText().strip();
                    if (text.isEmpty()) continue;

                    int level = headingLevel(doc, p);
                    boolean listItem = level == 0 && p.getNumID() != null;

                    if (inList && !listItem) md.append('\n');
                    inList = listItem;

                    if (level > 0) {
                        md.append("#".repeat(level)).append(' ').append(text).append("\n\n");
                    } else if (listItem) {
                        int depth = p.getNumIlvl() == null ? 0 : p.getNumIlvl().intValue();
                        md.append("  ".repeat(depth)).append("- ").append(text).append('\n');
                    } else {
                        md.append(text).append("\n\n");
                    }
                } else if (el instanceof XWPFTable t) {
                    if (inList) {
                        md.append('\n');
                        inList = false;
                    }
                    md.append(tableToMarkdown(t)).append('\n');
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new ParsingException("Could not read DOCX: " + e.getMessage(), e);
        }

        String text = TextCleaner.light(md.toString());
        if (text.isBlank()) {
            throw new ParsingException("DOCX contains no text");
        }
        return new ParsedDocument(List.of(new ParsedPage(null, text)), VERSION);
    }

    // ---- headings -----------------------------------------------------------

    /** Style name first (works for custom/localised style ids), then Word's outline level. */
    private int headingLevel(XWPFDocument doc, XWPFParagraph p) {
        String styleId = p.getStyle();
        if (styleId != null) {
            XWPFStyle style = doc.getStyles() == null ? null : doc.getStyles().getStyle(styleId);
            String name = style != null && style.getName() != null ? style.getName() : styleId;
            int level = levelFromStyleName(name);
            if (level == 0 && style != null) level = levelFromStyleName(styleId);
            if (level > 0) return level;
        }
        return outlineLevel(p);
    }

    private int levelFromStyleName(String name) {
        String s = name.toLowerCase(Locale.ROOT).replace(" ", "");
        if (s.equals("title")) return 1;
        if (s.startsWith("heading")) {
            String digits = s.replaceAll("\\D", "");
            if (!digits.isEmpty()) return Math.min(Integer.parseInt(digits), 6);
        }
        return 0;
    }

    /** Word stores outline level 0..8 for headings, 9 for body text. */
    private int outlineLevel(XWPFParagraph p) {
        if (p.getCTP() == null) return 0;
        CTPPr ppr = p.getCTP().getPPr();
        if (ppr == null || !ppr.isSetOutlineLvl() || ppr.getOutlineLvl().getVal() == null) return 0;
        int val = ppr.getOutlineLvl().getVal().intValue();
        return val >= 0 && val <= 8 ? Math.min(val + 1, 6) : 0;
    }

    // ---- tables -------------------------------------------------------------

    private String tableToMarkdown(XWPFTable table) {
        List<XWPFTableRow> rows = table.getRows();
        List<List<String>> grid = new ArrayList<>();
        int columns = 0;

        for (XWPFTableRow row : rows) {
            List<String> cells = new ArrayList<>();
            for (XWPFTableCell c : row.getTableCells()) {
                cells.add(escape(cellText(c)));
                // a horizontally merged cell covers several columns: pad so columns stay aligned
                for (int i = 1; i < gridSpan(c); i++) cells.add("");
            }
            columns = Math.max(columns, cells.size());
            grid.add(cells);
        }
        if (columns == 0) return "";

        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < grid.size(); r++) {
            List<String> cells = grid.get(r);
            sb.append('|');
            for (int c = 0; c < columns; c++) {
                sb.append(' ').append(c < cells.size() ? cells.get(c) : "").append(" |");
            }
            sb.append('\n');
            if (r == 0) {
                sb.append('|').append(" --- |".repeat(columns)).append('\n');
            }
        }
        return sb.toString();
    }

    private int gridSpan(XWPFTableCell cell) {
        CTTcPr pr = cell.getCTTc().getTcPr();
        if (pr == null || !pr.isSetGridSpan() || pr.getGridSpan().getVal() == null) return 1;
        return Math.max(1, pr.getGridSpan().getVal().intValue());
    }

    /** Cell paragraphs, plus any nested table flattened to "a | b; c | d" instead of being lost. */
    private String cellText(XWPFTableCell cell) {
        StringBuilder sb = new StringBuilder(cell.getText());
        for (XWPFTable nested : cell.getTables()) {
            String flat = nested.getRows().stream()
                    .map(r -> r.getTableCells().stream()
                            .map(c -> c.getText().replace('\n', ' ').strip())
                            .collect(Collectors.joining(" | ")))
                    .collect(Collectors.joining("; "));
            if (!flat.isBlank()) sb.append(' ').append(flat);
        }
        return sb.toString();
    }

    private String escape(String cell) {
        return cell.replace("|", "\\|").replace("\n", " ").strip();
    }
}