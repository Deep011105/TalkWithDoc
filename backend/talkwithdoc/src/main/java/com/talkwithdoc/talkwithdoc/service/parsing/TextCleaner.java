package com.talkwithdoc.talkwithdoc.service.parsing;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

public final class TextCleaner {

    private static final int EDGE_LINES = 2;
    private static final int MAX_EDGE_LINE_LENGTH = 120;

    // Line-joining heuristics. A page counts as "prose" when its typical line is at least
    // PROSE_MIN_WIDTH chars (so tables of contents and short lists are left alone), and a line
    // counts as a full, wrapped line when it reaches FULL_LINE_RATIO of that typical width.
    private static final int PROSE_MIN_WIDTH = 60;
    private static final double FULL_LINE_RATIO = 0.78;

    private static final Pattern SPECIAL_SPACES = Pattern.compile("[\\u00A0\\u2007\\u2009\\u202F]");
    // soft hyphen, zero-width space, word joiner, BOM. ZWJ/ZWNJ are kept (Indic/Persian scripts).
    private static final Pattern INVISIBLE = Pattern.compile("[\\u00AD\\u200B\\u2060\\uFEFF]");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}&&[^\\n\\t]]");
    private static final Pattern LEADER_DOTS = Pattern.compile("[.…]{4,}");      // "Chapter 1 ........ 5"
    private static final Pattern UNDERSCORE_RUNS = Pattern.compile("_{4,}");     // form blanks "________"
    private static final Pattern TRAILING_SPACE = Pattern.compile("[ \\t]+\\n");
    // "informa-\nTion" style break: group 1 = word start, group 2 = continuation (lowercase)
    private static final Pattern HYPHEN_BREAK = Pattern.compile("(\\p{L}+)-\\n(\\p{Ll}\\p{L}*)");
    // an ordinary hyphenated word inside one line, used to learn which hyphens are real
    private static final Pattern INLINE_COMPOUND = Pattern.compile("\\p{L}+(?:-\\p{L}+)+");
    // a number that stands alone (page number), not part of FR-5, 1.2, 3rd, B12
    private static final Pattern STANDALONE_NUMBER = Pattern.compile(
            "(?<![\\p{L}\\p{N}.])(?<!\\p{L}-)(?<!\\p{N}-)\\d+(?![\\p{L}\\p{N}.])(?!-\\p{L})(?!-\\p{N})");
    private static final Pattern GLUED_LIST_NUMBER = Pattern.compile("(?m)^(\\d{1,2}\\.)(?=\\p{Lu})");
    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]{2,}");
    private static final Pattern MANY_NEWLINES = Pattern.compile("\\n{3,}");

    /** A line starting like this begins a new block, so the previous line is not joined to it. */
    private static final Pattern STRUCTURAL_START = Pattern.compile(
            "^(\\d+(\\.\\d+)+\\s"                 // 1.2.3 Heading
                    + "|\\d+[.)]\\s?\\p{Lu}"               // 1. Item  /  1.Item
                    + "|[•●▪◦\\-–—*]\\s"                   // bullets
                    + "|\\(\\p{L}\\)\\s|\\p{Ll}[.)]\\s"    // (a) item  /  a) item
                    + "|\\p{Lu}{1,5}-?\\d+\\b"             // FR-5, NFR-6 (table row ids)
                    + "|\\[\\d+]\\s+\\p{Lu}"               // [3] Reference entry
                    + "|(?i:chapter|figure|table|appendix|section)\\b)");

    /** "a) item" / "b. item": a lowercase list marker, not a wrapped continuation. */
    private static final Pattern LOWER_LIST_MARKER = Pattern.compile("^\\p{Ll}[.)]\\s");

    private TextCleaner() {}

    /** Full cleanup for PDF text and plain .txt (hard-wrapped lines). */
    public static String clean(String text) {
        return clean(text, Set.of());
    }

    /**
     * Full cleanup. {@code compounds} holds lowercase hyphenated words seen elsewhere in the
     * document (see {@link #compoundVocabulary}); a line-break hyphen inside one of them is kept
     * ("multi-\ntenant" stays "multi-tenant"), every other line-break hyphen is removed.
     */
    public static String clean(String text, Set<String> compounds) {
        String t = light(text);
        t = joinHyphenBreaks(t, compounds);                 // "informa-\ntion" -> "information"
        t = joinWrappedLines(t);                            // rebuild paragraphs from visual lines
        t = GLUED_LIST_NUMBER.matcher(t).replaceAll("$1 "); // "1.Build" -> "1. Build"
        t = MULTI_SPACE.matcher(t).replaceAll(" ");
        t = MANY_NEWLINES.matcher(t).replaceAll("\n\n");
        return t.strip();
    }

    /** Safe cleanup that keeps line structure (Markdown, DOCX output). */
    public static String light(String text) {
        String t = Normalizer.normalize(text, Normalizer.Form.NFC);
        t = t.replace("\uFB00", "ff").replace("\uFB01", "fi").replace("\uFB02", "fl")
                .replace("\uFB03", "ffi").replace("\uFB04", "ffl");
        t = SPECIAL_SPACES.matcher(t).replaceAll(" ");
        t = INVISIBLE.matcher(t).replaceAll("");
        t = t.replace("\r\n", "\n").replace('\r', '\n');
        t = CONTROL_CHARS.matcher(t).replaceAll("");
        t = LEADER_DOTS.matcher(t).replaceAll(" ");
        t = UNDERSCORE_RUNS.matcher(t).replaceAll("___");
        t = TRAILING_SPACE.matcher(t).replaceAll("\n");
        t = MANY_NEWLINES.matcher(t).replaceAll("\n\n");
        return t.strip();
    }

    // ---- hyphenation --------------------------------------------------------

    /** Collects hyphenated words that appear unbroken somewhere in the given texts. */
    public static Set<String> compoundVocabulary(Collection<String> texts) {
        Set<String> vocab = new HashSet<>();
        for (String text : texts) {
            var m = INLINE_COMPOUND.matcher(text);
            while (m.find()) {
                // "multi-tenant-based" teaches both "multi-tenant" and "tenant-based"
                String[] parts = m.group().toLowerCase(Locale.ROOT).split("-");
                for (int i = 0; i + 1 < parts.length; i++) vocab.add(parts[i] + "-" + parts[i + 1]);
            }
        }
        return vocab;
    }

    private static String joinHyphenBreaks(String text, Set<String> compounds) {
        Set<String> known = new HashSet<>(compounds);
        known.addAll(compoundVocabulary(List.of(text)));

        var m = HYPHEN_BREAK.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String compound = m.group(1) + "-" + m.group(2);
            boolean realHyphen = known.contains(compound.toLowerCase(Locale.ROOT));
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(
                    realHyphen ? compound : m.group(1) + m.group(2)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ---- line joining -----------------------------------------------------

    private static String joinWrappedLines(String text) {
        String[] lines = text.split("\n", -1);
        int ref = referenceWidth(lines);
        boolean proseLike = ref >= PROSE_MIN_WIDTH;

        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            sb.append(lines[i]);
            if (i < lines.length - 1) {
                sb.append(shouldJoin(lines[i], lines[i + 1], ref, proseLike) ? ' ' : '\n');
            }
        }
        return sb.toString();
    }

    /** Typical (85th percentile) line length on the page. */
    private static int referenceWidth(String[] lines) {
        int[] lengths = Arrays.stream(lines)
                .filter(l -> !l.isBlank())
                .mapToInt(String::length)
                .sorted()
                .toArray();
        if (lengths.length == 0) return 0;
        return lengths[Math.min(lengths.length - 1, (int) Math.floor(lengths.length * 0.85))];
    }

    private static boolean shouldJoin(String prevRaw, String nextRaw, int ref, boolean proseLike) {
        String prev = prevRaw.stripTrailing();
        String next = nextRaw.stripLeading();
        if (prev.isEmpty() || next.isEmpty()) return false;

        char last = prev.charAt(prev.length() - 1);
        boolean terminal = last == '.' || last == '!' || last == '?'
                || last == '\u0964' || last == '\u0965'      // Devanagari danda
                || last == '\u3002' || last == '\uFF01' || last == '\uFF1F' || last == '\u061F';

        if (LOWER_LIST_MARKER.matcher(next).find()) return false;

        // Next line continues in lowercase and the sentence has not ended
        if (Character.isLowerCase(next.codePointAt(0)) && !terminal) return true;

        if (!proseLike || terminal) return false;
        if (prev.length() < FULL_LINE_RATIO * ref) return false;   // short line = heading or paragraph end
        return !STRUCTURAL_START.matcher(next).find();
    }

    // ---- headers / footers ------------------------------------------------

    /**
     * Removes lines that repeat at the top or bottom of at least half the pages
     * (running headers, footers, page numbers). Digits are normalised before comparing (standalone numbers only).
     */
    public static List<String> removeRepeatedHeadersFooters(List<String> pages) {
        int n = pages.size();
        if (n < 4) {
            return pages;
        }

        List<List<String>> allLines = new ArrayList<>();
        Map<String, Integer> pagesPerKey = new HashMap<>();

        for (String page : pages) {
            List<String> lines = new ArrayList<>(Arrays.asList(page.split("\n", -1)));
            allLines.add(lines);
            Set<String> keysOnThisPage = new HashSet<>();
            for (int idx : edgeIndexes(lines)) {
                String key = key(lines.get(idx));
                if (!key.isEmpty()) keysOnThisPage.add(key);
            }
            keysOnThisPage.forEach(k -> pagesPerKey.merge(k, 1, Integer::sum));
        }

        int threshold = Math.max(3, (int) Math.ceil(n * 0.5));
        List<String> result = new ArrayList<>();

        for (List<String> lines : allLines) {
            Set<Integer> drop = new HashSet<>();
            for (int idx : edgeIndexes(lines)) {
                String key = key(lines.get(idx));
                if (!key.isEmpty() && pagesPerKey.getOrDefault(key, 0) >= threshold) {
                    drop.add(idx);
                }
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                if (!drop.contains(i)) sb.append(lines.get(i)).append('\n');
            }
            result.add(sb.toString());
        }
        return result;
    }

    private static List<Integer> edgeIndexes(List<String> lines) {
        List<Integer> nonBlank = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).isBlank()) nonBlank.add(i);
        }
        Set<Integer> edges = new LinkedHashSet<>();
        for (int i = 0; i < Math.min(EDGE_LINES, nonBlank.size()); i++) edges.add(nonBlank.get(i));
        for (int i = Math.max(0, nonBlank.size() - EDGE_LINES); i < nonBlank.size(); i++) edges.add(nonBlank.get(i));
        return new ArrayList<>(edges);
    }

    private static String key(String line) {
        String s = line.strip();
        if (s.isEmpty() || s.length() > MAX_EDGE_LINE_LENGTH) return "";
        // Only standalone numbers (page numbers) are normalised. Numbers inside identifiers such as
        // FR-5 or 1.2 stay, so different table rows or list items are never mistaken for one footer.
        return STANDALONE_NUMBER.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("#");
    }
}