package com.talkwithdoc.talkwithdoc.service.parsing;

import java.nio.file.Path;
import java.util.Set;

public interface DocumentParser {
    Set<String> supportedTypes();            // lowercase extensions
    ParsedDocument parse(Path file);
}