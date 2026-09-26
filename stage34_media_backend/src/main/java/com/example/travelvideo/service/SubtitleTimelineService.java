package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 把分镜字幕拆成适合 16:9 成片的短字幕，并生成 FFmpeg/libass 可读取的 ASS 文件。
 *
 * 双语输入支持两种形式：
 * 1. 显式调用 writeAss(output, chinese, english, duration)；
 * 2. 单字段 subtitle 使用「中文||English」或“中文换行English”。
 *
 * 只有第二语言有内容时才写入第二条字幕事件，单语台词不会被复制成两行。
 */
@Service
public class SubtitleTimelineService {

    static final int MAX_CUE_CHARACTERS = 24;
    private static final int MAX_LINE_CHARACTERS = MAX_CUE_CHARACTERS;
    private static final int MAX_ENGLISH_LINE_CHARACTERS = 28;

    public Path writeAss(Path outputPath, String text, double spokenDurationSeconds) throws IOException {
        SubtitleLines lines = splitBilingual(text);
        return writeAss(outputPath, lines.primary(), lines.secondary(), spokenDurationSeconds);
    }

    public Path writeAss(
            Path outputPath,
            String primaryText,
            String secondaryText,
            double spokenDurationSeconds
    ) throws IOException {
        List<SubtitleCue> cues = planCues(primaryText, secondaryText, spokenDurationSeconds);
        if (cues.isEmpty()) {
            return null;
        }

        boolean bilingual = cues.stream().anyMatch(SubtitleCue::hasSecondaryText);
        StringBuilder ass = new StringBuilder();
        ass.append("[Script Info]\n")
                .append("ScriptType: v4.00+\n")
                .append("PlayResX: 1280\n")
                .append("PlayResY: 720\n")
                .append("WrapStyle: 2\n")
                .append("ScaledBorderAndShadow: yes\n")
                .append("YCbCr Matrix: TV.709\n\n")
                .append("[V4+ Styles]\n")
                .append("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, ")
                .append("BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, ")
                .append("BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n")
                .append("Style: Default,Microsoft YaHei,34,&H00FFFFFF,&H00FFFFFF,&H00000000,&H80000000,")
                .append("-1,0,0,0,100,100,0,0,1,2,0,2,80,80,48,1\n");
        if (bilingual) {
            // 中文在上、英文在下；两条事件共用同一时间段，彼此不叠加。
            ass.append("Style: BilingualZh,Microsoft YaHei,32,&H00FFFFFF,&H00FFFFFF,&H00000000,&H80000000,")
                    .append("-1,0,0,0,100,100,0,0,1,2,0,2,80,80,62,1\n")
                    .append("Style: BilingualEn,Arial,24,&H00FFFFFF,&H00FFFFFF,&H00000000,&H80000000,")
                    .append("0,0,0,0,100,100,0,0,1,2,0,2,80,80,24,1\n");
        }
        ass.append("\n[Events]\n")
                .append("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n");

        for (SubtitleCue cue : cues) {
            if (cue.hasSecondaryText()) {
                appendDialogue(ass, cue, "BilingualZh", cue.text());
                appendDialogue(ass, cue, "BilingualEn", cue.secondaryText());
            } else {
                appendDialogue(ass, cue, "Default", cue.text());
            }
        }

        Path absoluteOutput = outputPath.toAbsolutePath().normalize();
        Files.createDirectories(absoluteOutput.getParent());
        Files.writeString(absoluteOutput, ass.toString(), StandardCharsets.UTF_8);
        return absoluteOutput;
    }

    public List<SubtitleCue> planCues(String text, double spokenDurationSeconds) {
        SubtitleLines lines = splitBilingual(text);
        return planCues(lines.primary(), lines.secondary(), spokenDurationSeconds);
    }

    public List<SubtitleCue> planBilingualCues(
            String primaryText,
            String secondaryText,
            double spokenDurationSeconds
    ) {
        return planCues(primaryText, secondaryText, spokenDurationSeconds);
    }

    private List<SubtitleCue> planCues(
            String primaryText,
            String secondaryText,
            double spokenDurationSeconds
    ) {
        if ((primaryText == null || primaryText.isBlank())
                && (secondaryText == null || secondaryText.isBlank())
                || spokenDurationSeconds <= 0) {
            return List.of();
        }

        String primary = normalizeText(primaryText);
        String secondary = normalizeText(secondaryText);
        List<String> primaryChunks = primary.isBlank()
                ? List.of()
                : packClauses(splitClauses(primary));
        List<String> secondaryChunks = secondary.isBlank()
                ? List.of()
                : packClauses(splitClauses(secondary));
        int cueCount = Math.max(primaryChunks.size(), secondaryChunks.size());
        if (cueCount == 0) {
            return List.of();
        }

        List<String> alignedPrimary = alignChunks(primaryChunks, cueCount);
        List<String> alignedSecondary = alignChunks(secondaryChunks, cueCount);
        int totalWeight = 0;
        List<Integer> weights = new ArrayList<>(cueCount);
        for (int i = 0; i < cueCount; i++) {
            int weight = Math.max(
                    characterCount(alignedPrimary.get(i)),
                    characterCount(alignedSecondary.get(i)));
            weight = Math.max(1, weight);
            weights.add(weight);
            totalWeight += weight;
        }

        List<SubtitleCue> cues = new ArrayList<>();
        int consumedWeight = 0;
        for (int i = 0; i < cueCount; i++) {
            double start = spokenDurationSeconds * consumedWeight / totalWeight;
            consumedWeight += weights.get(i);
            double end = i == cueCount - 1
                    ? spokenDurationSeconds
                    : spokenDurationSeconds * consumedWeight / totalWeight;
            String primaryCue = wrapPrimary(alignedPrimary.get(i));
            String secondaryCue = wrapSecondary(alignedSecondary.get(i));
            cues.add(new SubtitleCue(start, end, primaryCue, secondaryCue));
        }
        return List.copyOf(cues);
    }

    private void appendDialogue(StringBuilder ass, SubtitleCue cue, String style, String text) {
        String displayText = singleLine(text);
        int fontSize = fontSizeFor(style, displayText);
        if (fontSize > 0) {
            displayText = "{\\fs" + fontSize + "}" + displayText;
        }
        ass.append("Dialogue: 0,")
                .append(formatAssTime(cue.startSeconds()))
                .append(',')
                .append(formatAssTime(cue.endSeconds()))
                .append(',')
                .append(style)
                .append(",,0,0,0,,")
                .append(displayText)
                .append('\n');
    }

    private SubtitleLines splitBilingual(String text) {
        if (text == null || text.isBlank()) {
            return new SubtitleLines("", "");
        }

        String raw = text.replace("\r\n", "\n").replace("\\N", "\n").trim();
        if (raw.contains("||")) {
            String[] parts = raw.split("\\|\\|", 2);
            return new SubtitleLines(stripLanguagePrefix(parts[0]), stripLanguagePrefix(parts[1]));
        }

        String[] lines = raw.split("\\n");
        if (lines.length >= 2) {
            String first = stripLanguagePrefix(lines[0]);
            String second = stripLanguagePrefix(lines[1]);
            if ((containsCjk(first) && containsLatin(second))
                    || (containsLatin(first) && containsCjk(second))
                    || hasLanguagePrefix(lines[0])
                    || hasLanguagePrefix(lines[1])) {
                return new SubtitleLines(first, second);
            }
        }
        return new SubtitleLines(text, "");
    }

    private boolean hasLanguagePrefix(String text) {
        return text.matches("(?i)^\\s*(中文|英文|英语|中|英|zh|en)\\s*[:：].*");
    }

    private String stripLanguagePrefix(String text) {
        return text.replaceFirst("(?i)^\\s*(中文|英文|英语|中|英|zh|en)\\s*[:：]\\s*", "").trim();
    }

    private boolean containsCjk(String text) {
        return text.codePoints().anyMatch(codePoint ->
                codePoint >= 0x3400 && codePoint <= 0x9FFF);
    }

    private boolean containsLatin(String text) {
        return text.codePoints().anyMatch(codePoint ->
                (codePoint >= 'a' && codePoint <= 'z') || (codePoint >= 'A' && codePoint <= 'Z'));
    }

    private List<String> alignChunks(List<String> chunks, int count) {
        if (chunks.isEmpty()) {
            return new ArrayList<>(java.util.Collections.nCopies(count, ""));
        }

        List<String> aligned = new ArrayList<>(count);
        for (int cueIndex = 0; cueIndex < count; cueIndex++) {
            // 中英文长度不同、切片数不同时，把较短语言均匀铺满整个时间轴。
            // 这样双语分镜的任一时刻都不会只剩中文或只剩英文。
            int chunkIndex = Math.min(
                    chunks.size() - 1,
                    (int) ((long) cueIndex * chunks.size() / count));
            aligned.add(chunks.get(chunkIndex));
        }
        return aligned;
    }

    private String normalizeText(String text) {
        return text == null ? "" : text
                .replace('\\', '＼')
                .replace('{', '｛')
                .replace('}', '｝')
                .replaceAll("[\\r\\n\\t]+", " ")
                .replaceAll(" +", " ")
                .trim();
    }

    private List<String> splitClauses(String text) {
        List<String> clauses = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        text.codePoints().forEach(codePoint -> {
            current.appendCodePoint(codePoint);
            if (isBreakPunctuation(codePoint)) {
                String clause = current.toString().trim();
                if (!clause.isEmpty()) {
                    clauses.add(clause);
                }
                current.setLength(0);
            }
        });
        String remainder = current.toString().trim();
        if (!remainder.isEmpty()) {
            clauses.add(remainder);
        }
        return clauses;
    }

    private boolean isBreakPunctuation(int codePoint) {
        return "，。！？；：,.!?;:".indexOf(codePoint) >= 0;
    }

    private List<String> packClauses(List<String> clauses) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String clause : clauses) {
            List<String> parts = splitByCharacterLimit(clause, MAX_CUE_CHARACTERS);
            for (String part : parts) {
                if (current.length() == 0) {
                    current.append(part);
                } else {
                    String candidate = current + part;
                    if (characterCount(candidate) <= MAX_CUE_CHARACTERS
                            && hasNaturalWrapPoint(candidate)) {
                        current.append(part);
                    } else {
                        chunks.add(current.toString());
                        current.setLength(0);
                        current.append(part);
                    }
                }
            }
        }
        if (current.length() > 0) {
            chunks.add(current.toString());
        }
        return chunks;
    }

    private List<String> splitByCharacterLimit(String text, int limit) {
        int[] codePoints = text.codePoints().toArray();
        List<String> parts = new ArrayList<>();
        for (int start = 0; start < codePoints.length; start += limit) {
            int end = Math.min(codePoints.length, start + limit);
            parts.add(new String(codePoints, start, end - start));
        }
        return parts;
    }

    private boolean hasNaturalWrapPoint(String text) {
        int[] codePoints = text.codePoints().toArray();
        if (codePoints.length <= MAX_LINE_CHARACTERS) {
            return true;
        }
        int lower = Math.max(1, codePoints.length - MAX_LINE_CHARACTERS);
        int upper = Math.min(MAX_LINE_CHARACTERS, codePoints.length - 1);
        for (int i = lower; i <= upper; i++) {
            if (isNaturalWrapPunctuation(codePoints[i - 1]) || Character.isWhitespace(codePoints[i - 1])) {
                return true;
            }
        }
        return false;
    }

    private String wrapPrimary(String text) {
        return singleLine(text);
    }

    private String wrapSecondary(String text) {
        return singleLine(text);
    }

    private String wrapText(String text, int maxLineCharacters) {
        return singleLine(text);
    }

    /**
     * 双语字幕严格保持两条物理行：中文一行、英文一行。
     * 不再插入 ASS 的 \\N 换行符，长文本通过单条事件的字号缩放适配安全区。
     */
    private String singleLine(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return text.replace("\\N", " ")
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replaceAll("\\s+", " ")
                .trim();
    }

    private int fontSizeFor(String style, String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int length = characterCount(text);
        if ("BilingualZh".equals(style)) {
            if (length <= 20) return 32;
            if (length <= 24) return 28;
            if (length <= 30) return 24;
            return 20;
        }
        if ("BilingualEn".equals(style)) {
            if (length <= 28) return 24;
            if (length <= 40) return 20;
            if (length <= 55) return 18;
            return 16;
        }
        if ("Default".equals(style)) {
            if (length <= 20) return 34;
            if (length <= 28) return 28;
            if (length <= 36) return 24;
            return 20;
        }
        return 0;
    }

    private boolean isNaturalWrapPunctuation(int codePoint) {
        return isBreakPunctuation(codePoint) || "、—）》】".indexOf(codePoint) >= 0;
    }

    private int characterCount(String text) {
        return text.codePointCount(0, text.length());
    }

    private String formatAssTime(double seconds) {
        long centiseconds = Math.max(0, Math.round(seconds * 100));
        long hours = centiseconds / 360_000;
        long minutes = (centiseconds / 6_000) % 60;
        long wholeSeconds = (centiseconds / 100) % 60;
        long fraction = centiseconds % 100;
        return String.format(Locale.ROOT, "%d:%02d:%02d.%02d", hours, minutes, wholeSeconds, fraction);
    }

    private record SubtitleLines(String primary, String secondary) {
    }

    public record SubtitleCue(
            double startSeconds,
            double endSeconds,
            String text,
            String secondaryText
    ) {
        public SubtitleCue(double startSeconds, double endSeconds, String text) {
            this(startSeconds, endSeconds, text, "");
        }

        public boolean hasSecondaryText() {
            return secondaryText != null && !secondaryText.isBlank();
        }
    }
}
