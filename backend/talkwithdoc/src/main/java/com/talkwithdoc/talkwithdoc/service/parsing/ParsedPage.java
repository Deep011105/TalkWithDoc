package com.talkwithdoc.talkwithdoc.service.parsing;

/** pageNumber is null for formats without pages (docx, txt, md). */
public record ParsedPage(Integer pageNumber, String text) {}