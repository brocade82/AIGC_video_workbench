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
        return writeAss(outputPath, primaryText, secondaryText, spokenDurationSeconds, VideoOutputSettings.from(null));
    }

    public Path writeAss(Path outputPath, String text, double seconds, VideoOutputSettings output) throws IOException {
        SubtitleLines lines = splitBilingual(text);
        return writeAss(outputPath, lines.primary(), lines.secondary(), seconds, output);
    }

    public Path writeAss(Path outputPath, String primaryText, String secondaryText,
                         double spokenDurationSeconds, VideoOutputSettings output) throws IOException {
        double fontScale = Math.min(output.width(), output.height()) / 720.0;
        int marginX = (int) Math.round(output.width() * 80.0 / 1280);
        int cueLimit = Math.max(8, Math.min(MAX_CUE_CHARACTERS,
                (int) ((output.width() - 2.0 * marginX) / (34 * fontScale))));
        List<SubtitleCue> cues = planCues(primaryText, secondaryText, spokenDurationSeconds, cueLimit);
        if (cues.isEmpty()) {
            return null;
        }

        boolean bilingual = cues.stream().anyMatch(SubtitleCue::hasSecondaryText);
        StringBuilder ass = new StringBuilder();
        ass.append("[Script Info]\n")
                .append("ScriptType: v4.00+\n")
                .append("PlayResX: ").append(output.width()).append("\n")
                .append("PlayResY: ").append(output.height()).append("\n")
                .append("WrapStyle: 2\n")
                .append("ScaledBorderAndShadow: yes\n")
                .append("YCbCr Matrix: TV.709\n\n")
                .append("[V4+ Styles]\n")
                .append("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, ")
                .append("BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, ")
                .append("BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n")
                .append(styleLine("Default", "Microsoft YaHei", 34, -1, output.aspectRatio().equals("9:16") ? 96 : 48, marginX, fontScale));
        if (bilingual) {
            // 中文在上、英文在下；两条事件共用同一时间段，彼此不叠加。
            ass.append(styleLine("BilingualZh", "Microsoft YaHei", 32, -1, output.aspectRatio().equals("9:16") ? 110 : 62, marginX, fontScale))
                    .append(styleLine("BilingualEn", "Arial", 24, 0, output.aspectRatio().equals("9:16") ? 72 : 24, marginX, fontScale));
        }
        ass.append("\n[Events]\n")
                .append("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n");

        for (SubtitleCue cue : cues) {
            if (cue.hasSecondaryText()) {
                appendDialogue(ass, cue, "BilingualZh", cue.text(), output.width() - marginX * 2, fontScale);
                appendDialogue(ass, cue, "BilingualEn", cue.secondaryText(), output.width() - marginX * 2, fontScale);
            } else {
                appendDialogue(ass, cue, "Default", cue.text(), output.width() - marginX * 2, fontScale);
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

    /** 片头片尾在成片上排版标题文字，避免依赖视频模型生成可读汉字。 */
    public Path writeSceneAss(Path path, String text, double spokenSeconds,
                             VideoOutputSettings output, String title, double sceneSeconds) throws IOException {
        Path subtitle = writeAss(path, text, spokenSeconds, output);
        if (title == null || title.isBlank()) return subtitle;
        int margin = (int) Math.round(output.width() * 0.08);
        double scale = Math.min(output.width(), output.height()) / 720.0;
        String clean = title.replace('\\', '／').replace('{', '（').replace('}', '）')
                .replace('\r', ' ').replace('\n', ' ').trim();
        double units = clean.codePoints().mapToDouble(cp -> cp >= 0x2e80 ? 1.0 : 0.6).sum();
        int size = (int) Math.max(8, Math.min(58 * scale, (output.width() - margin * 2) / Math.max(1, units)));
        String content = subtitle == null
                ? "[Script Info]\nScriptType: v4.00+\nPlayResX: " + output.width() + "\nPlayResY: " + output.height()
                  + "\nWrapStyle: 2\n\n[V4+ Styles]\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"
                : Files.readString(subtitle, StandardCharsets.UTF_8);
        String style = "Style: TitleCard,Microsoft YaHei," + size
                + ",&H00FFFFFF,&H00FFFFFF,&H00202020,&H80000000,-1,0,0,0,100,100,0,0,1,3,1,5,"
                + margin + "," + margin + ",0,1\n";
        content = content.replace("[Events]", style + "\n[Events]")
                + "Dialogue: 3,0:00:00.00," + formatAssTime(sceneSeconds)
                + ",TitleCard,,0,0,0,,{\\fad(350,350)}" + clean + "\n";
        Path target = path.toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
        return target;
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
        return planCues(primaryText, secondaryText, spokenDurationSeconds, MAX_CUE_CHARACTERS);
    }

    private List<SubtitleCue> planCues(String primaryText, String secondaryText, double spokenDurationSeconds, int cueLimit) {
        if ((primaryText == null || primaryText.isBlank())
                && (secondaryText == null || secondaryText.isBlank())
                || spokenDurationSeconds <= 0) {
            return List.of();
        }

        String primary = normalizeText(primaryText);
        String secondary = normalizeText(secondaryText);
        List<String> primaryChunks = primary.isBlank()
                ? List.of()
                : packClauses(splitClauses(primary), cueLimit);
        List<String> secondaryChunks = secondary.isBlank()
                ? List.of()
                : packClauses(splitClauses(secondary), cueLimit);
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

    private String styleLine(String name, String font, int size, int bold, int bottom, int margin, double scale) {
        return "Style: " + name + "," + font + "," + Math.round(size * scale)
                + ",&H00FFFFFF,&H00FFFFFF,&H00000000,&H80000000," + bold
                + ",0,0,0,100,100,0,0,1,2,0,2," + margin + "," + margin + "," + Math.round(bottom * scale) + ",1\n";
    }

    private void appendDialogue(StringBuilder ass, SubtitleCue cue, String style, String text, int availableWidth, double scale) {
        String displayText = singleLine(text);
        double units = displayText.codePoints().mapToDouble(cp -> cp >= 0x2e80 ? 1.0 : 0.6).sum();
        int fontSize = (int) Math.min(Math.round(fontSizeFor(style, displayText) * scale),
                Math.floor(availableWidth / Math.max(1, units)));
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

    private List<String> packClauses(List<String> clauses, int cueLimit) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String clause : clauses) {
            List<String> parts = splitByCharacterLimit(clause, cueLimit);
            for (String part : parts) {
                if (current.length() == 0) {
                    current.append(part);
                } else {
                    String candidate = current + part;
                    if (characterCount(candidate) <= cueLimit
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
