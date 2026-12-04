package com.talkwithdoc.talkwithdoc.service.parsing;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentParsingServiceTest {

    @TempDir
    Path tempDir;

    private DocumentParsingService parsingService;

    @BeforeEach
    void setUp() {
        parsingService = new DocumentParsingService(List.of(
                new PdfDocumentParser(),
                new DocxDocumentParser(),
                new PlainTextDocumentParser(),
                new MarkdownDocumentParser()
        ));
    }

    @Test
    void normalMultiPagePdf_preservesPageNumbersAndJoinsWrappedParagraphs() throws IOException {
        Path pdf = tempDir.resolve("normal-multipage.pdf");
        createNormalMultiPagePdf(pdf);

        ParsedDocument doc = parsingService.parse("pdf", pdf);

        assertThat(doc.pageCount()).isEqualTo(3);
        assertThat(doc.warnings()).isEmpty();
        assertThat(doc.pages())
                .extracting(ParsedPage::pageNumber)
                .containsExactly(1, 2, 3);

        assertThat(doc.pages().get(0).text())
                .contains("TalkWithDoc indexes uploaded documents into searchable chunks for fast retrieval.")
                .doesNotContain("chunks\nfor fast");
        assertThat(doc.pages().get(1).text())
                .contains("Second page covers embedding generation and vector similarity search across multiple document formats.");
        assertThat(doc.pages().get(2).text())
                .contains("Third page summarizes evaluation metrics for retrieval precision and answer faithfulness.");
    }

    @Test
    void pdfWithRepeatingHeaderAndFooter_stripsHeadersAndFooters() throws IOException {
        Path pdf = tempDir.resolve("header-footer.pdf");
        createHeaderFooterPdf(pdf, 4);

        ParsedDocument doc = parsingService.parse("PDF", pdf);

        assertThat(doc.pageCount()).isEqualTo(4);
        List<String> topics = List.of(
                "Authentication tokens are validated on every request.",
                "Storage services persist uploaded documents under UUID paths.",
                "Document parsers extract clean text before chunking begins.",
                "Vector indexes store embeddings for semantic similarity search."
        );
        for (int i = 0; i < 4; i++) {
            ParsedPage page = doc.pages().get(i);
            assertThat(page.pageNumber()).isEqualTo(i + 1);
            assertThat(page.text())
                    .contains(topics.get(i))
                    .doesNotContain("ACME Quarterly Engineering Report")
                    .doesNotContain("Confidential - Page");
        }
    }

    @Test
    void twoColumnPdf_comparesSortByPositionBehavior() throws IOException {
        Path pdf = tempDir.resolve("two-column.pdf");
        createTwoColumnPdf(pdf);

        ParsedDocument parsed = parsingService.parse(".pdf", pdf);
        assertThat(parsed.pageCount()).isEqualTo(1);

        String defaultText = parsed.pages().get(0).text();
        // Default SORT_BY_POSITION = false keeps left column together before right column
        int leftEnd = defaultText.indexOf("left column concludes here.");
        int rightStart = defaultText.indexOf("Right column begins with");
        assertThat(leftEnd).isGreaterThan(-1);
        assertThat(rightStart).isGreaterThan(leftEnd);

        // Compare directly with PDFTextStripper sortByPosition = true vs false
        try (PDDocument pdDoc = Loader.loadPDF(pdf.toFile())) {
            PDFTextStripper unsorted = new PDFTextStripper();
            unsorted.setLineSeparator("\n");
            unsorted.setSortByPosition(false);
            String unsortedText = unsorted.getText(pdDoc);

            PDFTextStripper sorted = new PDFTextStripper();
            sorted.setLineSeparator("\n");
            sorted.setSortByPosition(true);
            String sortedText = sorted.getText(pdDoc);

            // With sortByPosition=true, lines at the same Y across columns get interleaved
            assertThat(unsortedText).contains("Left column introduces the problem");
            assertThat(sortedText).isNotEqualTo(unsortedText);
            assertThat(sortedText.indexOf("Right column begins with"))
                    .isLessThan(sortedText.indexOf("left column concludes here."));
        }
    }

    @Test
    void scannedImageOnlyPdf_isRejected() throws IOException {
        Path pdf = tempDir.resolve("scanned.pdf");
        createScannedPdf(pdf, 2);

        assertThatThrownBy(() -> parsingService.parse("pdf", pdf))
                .isInstanceOf(ParsingException.class)
                .hasMessageContaining("scanned PDF");
    }

    @Test
    void partiallyScannedPdf_keepsOriginalPageNumbersAndAddsWarning() throws IOException {
        Path pdf = tempDir.resolve("partial-scan.pdf");
        createPartiallyScannedPdf(pdf);

        ParsedDocument doc = parsingService.parse("pdf", pdf);

        assertThat(doc.pageCount()).isEqualTo(2);
        assertThat(doc.pages())
                .extracting(ParsedPage::pageNumber)
                .containsExactly(1, 3);
        assertThat(doc.warnings()).hasSize(1);
        assertThat(doc.warnings().get(0)).contains("1 of 3 pages").contains("pages 2");
    }

    @Test
    void docxWithHeadingsListAndMergedTable_parsesToCleanMarkdown() throws IOException {
        Path docx = tempDir.resolve("sample.docx");
        createSampleDocx(docx);

        ParsedDocument doc = parsingService.parse("docx", docx);

        assertThat(doc.pageCount()).isEqualTo(1);
        ParsedPage page = doc.pages().get(0);
        assertThat(page.pageNumber()).isNull();

        String md = page.text();
        assertThat(md).contains("# Architecture Overview");
        assertThat(md).contains("## Ingestion Steps");
        assertThat(md).contains("- Validate uploaded file");
        assertThat(md).contains("  - Extract text layer");
        assertThat(md).contains("| Format | Parser | Notes |");
        assertThat(md).contains("| --- | --- | --- |");
        assertThat(md).contains("| PDF \\| Text | PdfDocumentParser | Page-aware |");
        // Horizontally merged cell (gridSpan = 2) should be padded so all rows have 3 columns
        assertThat(md).contains("| Summary across two columns |  | Done |");
    }

    @Test
    void plainTextSample_joinsWrappedLinesAndPreservesCompoundsAndLists() throws URISyntaxException {
        Path txt = resourcePath("parsing/sample.txt");

        ParsedDocument doc = parsingService.parse("txt", txt);

        assertThat(doc.pageCount()).isEqualTo(1);
        assertThat(doc.pages().get(0).pageNumber()).isNull();

        String text = doc.pages().get(0).text();
        assertThat(text)
                .contains("TalkWithDoc is a multi-tenant document assistant that ingests uploaded files, extracts clean text, and splits each document into searchable chunks for question answering.")
                .contains("Every multi-tenant workspace keeps its own isolated index.")
                .contains("important domain terms.")
                .doesNotContain("impor-tant")
                .contains("- Support PDF documents with running headers and footers.")
                .contains("- Support DOCX files containing headings, lists, and tables.");
    }

    @Test
    void markdownSample_keepsHeadingsListsCodeAndTablesIntact() throws URISyntaxException {
        Path mdFile = resourcePath("parsing/sample.md");

        ParsedDocument doc = parsingService.parse(".md", mdFile);

        assertThat(doc.pageCount()).isEqualTo(1);
        assertThat(doc.pages().get(0).pageNumber()).isNull();

        String md = doc.pages().get(0).text();
        assertThat(md)
                .contains("# Architecture Notes")
                .contains("## Supported Formats")
                .contains("- PDF via Apache PDFBox")
                .contains("```java\nParsedDocument doc = parsingService.parse(\"pdf\", file);\nSystem.out.println(doc.pageCount());\n```")
                .contains("| pdf | Yes | PdfDocumentParser |");
    }

    @Test
    void unsupportedOrBlankFileType_throwsParsingException() {
        Path dummy = tempDir.resolve("file.xyz");
        assertThatThrownBy(() -> parsingService.parse("xyz", dummy))
                .isInstanceOf(ParsingException.class)
                .hasMessageContaining("No parser for file type");
        assertThatThrownBy(() -> parsingService.parse(" ", dummy))
                .isInstanceOf(ParsingException.class)
                .hasMessageContaining("Unknown file type");
    }

    // ---- fixture builders ---------------------------------------------------

    private Path resourcePath(String name) throws URISyntaxException {
        var url = getClass().getClassLoader().getResource(name);
        assertThat(url).as("Missing test resource: %s", name).isNotNull();
        return Path.of(url.toURI());
    }

    private void createNormalMultiPagePdf(Path path) throws IOException {
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        try (PDDocument doc = new PDDocument()) {
            addLinesPage(doc, font, List.of(
                    "Overview",
                    "TalkWithDoc indexes uploaded documents into searchable chunks",
                    "for fast retrieval. Each chunk keeps its original page number",
                    "so answers remain verifiable."
            ));
            addLinesPage(doc, font, List.of(
                    "Embeddings",
                    "Second page covers embedding generation and vector similarity",
                    "search across multiple document formats."
            ));
            addLinesPage(doc, font, List.of(
                    "Evaluation",
                    "Third page summarizes evaluation metrics for retrieval",
                    "precision and answer faithfulness."
            ));
            doc.save(path.toFile());
        }
    }

    private void createHeaderFooterPdf(Path path, int pages) throws IOException {
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        List<String> topics = List.of(
                "Authentication tokens are validated on every request.",
                "Storage services persist uploaded documents under UUID paths.",
                "Document parsers extract clean text before chunking begins.",
                "Vector indexes store embeddings for semantic similarity search."
        );
        try (PDDocument doc = new PDDocument()) {
            for (int p = 1; p <= pages; p++) {
                PDPage page = new PDPage(PDRectangle.LETTER);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    writeLine(cs, font, 10, 50, 750, "ACME Quarterly Engineering Report");
                    writeLine(cs, font, 12, 50, 680, topics.get(p - 1));
                    writeLine(cs, font, 12, 50, 660, "The parser extracts text page by page and strips running");
                    writeLine(cs, font, 12, 50, 642, "headers and footers so chunk embeddings stay focused on");
                    writeLine(cs, font, 12, 50, 624, "actual document prose rather than boilerplate metadata.");
                    writeLine(cs, font, 10, 50, 40, "Confidential - Page " + p);
                }
            }
            doc.save(path.toFile());
        }
    }

    private void createTwoColumnPdf(Path path) throws IOException {
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                // Left column (written first in content stream)
                writeLine(cs, font, 11, 50, 700, "Left column introduces the problem");
                writeLine(cs, font, 11, 50, 682, "statement and motivation for");
                writeLine(cs, font, 11, 50, 664, "splitting text carefully before");
                writeLine(cs, font, 11, 50, 646, "embedding. Detailed analysis of");
                writeLine(cs, font, 11, 50, 628, "left column concludes here.");

                // Right column (at same Y coordinates, x = 320)
                writeLine(cs, font, 11, 320, 700, "Right column begins with");
                writeLine(cs, font, 11, 320, 682, "experimental results across");
                writeLine(cs, font, 11, 320, 664, "three benchmarks and compares");
                writeLine(cs, font, 11, 320, 646, "chunking strategies.");
            }
            doc.save(path.toFile());
        }
    }

    private void createScannedPdf(Path path, int pages) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDImageXObject image = createDummyImage(doc);
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage(PDRectangle.LETTER);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.drawImage(image, 50, 400, 200, 200);
                }
            }
            doc.save(path.toFile());
        }
    }

    private void createPartiallyScannedPdf(Path path) throws IOException {
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        try (PDDocument doc = new PDDocument()) {
            addLinesPage(doc, font, List.of("Page one contains valid extractable text for indexing."));

            PDPage scannedPage = new PDPage(PDRectangle.LETTER);
            doc.addPage(scannedPage);
            PDImageXObject image = createDummyImage(doc);
            try (PDPageContentStream cs = new PDPageContentStream(doc, scannedPage)) {
                cs.drawImage(image, 50, 400, 200, 200);
            }

            addLinesPage(doc, font, List.of("Page three resumes normal digital text content."));
            doc.save(path.toFile());
        }
    }

    private PDImageXObject createDummyImage(PDDocument doc) throws IOException {
        BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 100, 100);
        g.setColor(Color.BLACK);
        g.drawRect(10, 10, 80, 80);
        g.dispose();
        return LosslessFactory.createFromImage(doc, img);
    }

    private void addLinesPage(PDDocument doc, PDFont font, List<String> lines) throws IOException {
        PDPage page = new PDPage(PDRectangle.LETTER);
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            float y = 720;
            for (String line : lines) {
                writeLine(cs, font, 12, 50, y, line);
                y -= 18;
            }
        }
    }

    private void writeLine(PDPageContentStream cs, PDFont font, float size, float x, float y, String text)
            throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
    }

    private void createSampleDocx(Path path) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(path)) {
            // Heading 1 via outline level (outlineLvl 0 -> level 1)
            XWPFParagraph h1 = doc.createParagraph();
            setOutlineLevel(h1, 0);
            h1.createRun().setText("Architecture Overview");

            XWPFParagraph intro = doc.createParagraph();
            intro.createRun().setText("TalkWithDoc processes uploaded files cleanly.");

            // Heading 2 via style id + outline level
            XWPFParagraph h2 = doc.createParagraph();
            h2.setStyle("Heading2");
            setOutlineLevel(h2, 1);
            h2.createRun().setText("Ingestion Steps");

            // Bullet list (top level + nested item)
            XWPFNumbering numbering = doc.createNumbering();
            var ctAbstract = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum.Factory.newInstance();
            ctAbstract.setAbstractNumId(BigInteger.ZERO);
            var lvl = ctAbstract.addNewLvl();
            lvl.setIlvl(BigInteger.ZERO);
            lvl.addNewNumFmt().setVal(STNumberFormat.BULLET);
            BigInteger numId = numbering.addNum(numbering.addAbstractNum(new XWPFAbstractNum(ctAbstract)));

            XWPFParagraph item1 = doc.createParagraph();
            item1.setNumID(numId);
            item1.setNumILvl(BigInteger.ZERO);
            item1.createRun().setText("Validate uploaded file");

            XWPFParagraph item2 = doc.createParagraph();
            item2.setNumID(numId);
            item2.setNumILvl(BigInteger.ONE);
            item2.createRun().setText("Extract text layer");

            // Table with 3 columns, pipe escaping, and horizontally merged cell (gridSpan = 2)
            XWPFTable table = doc.createTable(3, 3);
            table.getRow(0).getCell(0).setText("Format");
            table.getRow(0).getCell(1).setText("Parser");
            table.getRow(0).getCell(2).setText("Notes");

            table.getRow(1).getCell(0).setText("PDF | Text");
            table.getRow(1).getCell(1).setText("PdfDocumentParser");
            table.getRow(1).getCell(2).setText("Page-aware");

            XWPFTableRow mergedRow = table.getRow(2);
            mergedRow.getCell(0).setText("Summary across two columns");
            CTTcPr tcPr = mergedRow.getCell(0).getCTTc().addNewTcPr();
            CTDecimalNumber span = tcPr.addNewGridSpan();
            span.setVal(BigInteger.valueOf(2));
            // Remove the 3rd XML cell so the row physically has 2 cells (spanning 2 + 1 = 3 columns)
            mergedRow.removeCell(2);
            mergedRow.getCell(1).setText("Done");

            doc.write(out);
        }
    }

    private void setOutlineLevel(XWPFParagraph p, int level) {
        CTPPr ppr = p.getCTP().isSetPPr() ? p.getCTP().getPPr() : p.getCTP().addNewPPr();
        ppr.addNewOutlineLvl().setVal(BigInteger.valueOf(level));
    }
}
