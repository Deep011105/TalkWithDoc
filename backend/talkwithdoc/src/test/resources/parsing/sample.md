# Architecture Notes

This document describes the ingestion pipeline.

## Supported Formats

- PDF via Apache PDFBox
- DOCX via Apache POI
- Plain text and Markdown

## Example Pipeline

```java
ParsedDocument doc = parsingService.parse("pdf", file);
System.out.println(doc.pageCount());
```

| Format | Paged | Parser |
| --- | --- | --- |
| pdf | Yes | PdfDocumentParser |
| docx | No | DocxDocumentParser |
