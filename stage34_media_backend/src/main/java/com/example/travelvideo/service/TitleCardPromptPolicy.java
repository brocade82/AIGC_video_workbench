package com.example.travelvideo.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 用景点大幅书法标题设计片头片尾，去除装饰性页脚、品牌和防伪标识的指令。 */
final class TitleCardPromptPolicy {
    static final String CACHE_VERSION = "scenic-brush-title-clean-footer-v3";
    private static final String LEGACY_BACKGROUND_RULES =
            "Clean scenic background based on the reference image, uncluttered space near the center. "
            + "Only animate the scenery. No added text, titles, subtitles, letters, numbers, logos, "
            + "brand marks, seals, QR codes, watermarks, credits or footer fine print.";
    private static final String LEGACY_CARD_RULES =
            "Use a designed cinematic title card with one prominent main title at the center. "
            + "Keep the lower edge clean. No footer fine print, decorative subtitles, extra English lines, "
            + "logos, brand marks, seals, QR codes, anti-counterfeit codes, copyright credits or watermarks.";
    static final String CARD_RULES =
            "Use a scenic cinematic title card with one large expressive Chinese brush-calligraphy title block. "
            + "Make the title the visual focus, spanning roughly 65-85% of the available frame width with bold "
            + "hand-painted strokes, readable spacing and safe margins. Adapt the lettering, composition and ink "
            + "color to this destination and the scene lighting; use white, ivory or dark ink for strong contrast. "
            + "Keep long titles large by arranging them into two balanced lines in the same title block. "
            + "Render the main title only once, integrated with the scenery. No small regular-font central title "
            + "or duplicate text layer. Keep the lower edge clean. No footer fine print, decorative subtitles, "
            + "extra English lines, logos, brand marks, seals, QR codes, anti-counterfeit codes, copyright credits "
            + "or watermarks.";
    private static final String CARD_VISUAL_RULES =
            "大幅毛笔书法主标题作为画面视觉主体，粗壮笔触和舒展字形，"
            + "约占可用画面宽度的65%-85%，按景点气质和背景明暗搭配字色与构图，"
            + "长标题在同一标题区分成两行并保持大字号，主标题只呈现一组，底边干净";
    private static final Pattern QUOTED = Pattern.compile(
            "\"[^\"\\r\\n]*\"|“[^”\\r\\n]*”|‘[^’\\r\\n]*’|「[^」\\r\\n]*」|『[^』\\r\\n]*』|(?<![\\p{L}\\p{N}_])'[^'\\r\\n]*'");
    private static final Pattern MAIN_TITLE = Pattern.compile("\\btitle\\b|\\btext[\\s_-]+overlay\\b|主标题|片名|落款", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOOTER = Pattern.compile(
            "\\b(?:subtitles?|captions?|logos?|branding|brand|watermarks?|credits?|emblems?|seals?|"
            + "signature|copyright|qr\\s*codes?|fine\\s*print|small\\s*print|footer|anti[- ]?counterfeit)\\b"
            + "|底部|下方|小字|页脚|字幕|英文装饰|品牌|标识|徽标|商标|防伪|二维码|水印|印章|署名|版权|logo|[©®™]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BACKGROUND_ONLY = Pattern.compile(
            "clean scenic background|only animate the scenery|no (?:added )?(?:text|titles|letters|numbers)\\b"
            + "|无文字|无字|纯背景|仅生成背景", Pattern.CASE_INSENSITIVE);

    private TitleCardPromptPolicy() { }

    static boolean isTitleCard(String shotType) {
        return "片头".equals(shotType) || "片尾".equals(shotType);
    }

    static String cleanCardDescription(String value) {
        if (value == null) return "";
        String text = value.replace(LEGACY_BACKGROUND_RULES, "").replace(LEGACY_CARD_RULES, "").replace(CARD_RULES, "")
                .replace(CARD_VISUAL_RULES, "")
                .replaceAll("(?i)\\bbrand[\\s_-]+card\\b", "title card");
        String masked = QUOTED.matcher(text).replaceAll(match -> " ".repeat(match.group().length()));
        var cuts = new ArrayList<Integer>();
        var matcher = Pattern.compile("\\band\\s+(?=(?:subtitles?|brand|logos?|footer)\\b)", Pattern.CASE_INSENSITIVE).matcher(masked);
        while (matcher.find()) cuts.add(matcher.start());
        for (int i = cuts.size() - 1; i >= 0; i--) text = text.substring(0, cuts.get(i)) + ";" + text.substring(cuts.get(i));
        List<String> kept = new ArrayList<>();
        for (String part : clauses(text)) {
            String instructions = QUOTED.matcher(part).replaceAll("");
            if (!part.isBlank() && !FOOTER.matcher(instructions).find() && !BACKGROUND_ONLY.matcher(instructions).find()) kept.add(part);
        }
        return String.join(", ", kept);
    }

    static String generationPrompt(String value, String shotType, String title) {
        String clean = cleanCardDescription(value);
        String prefix = "片头".equals(shotType) ? "cinematic opening title card" : "cinematic ending title card";
        if (!Pattern.compile("\\b(?:title[\\s_-]+card|(?:opening|closing|ending|end) card)\\b", Pattern.CASE_INSENSITIVE).matcher(clean).find()) {
            clean = prefix + (clean.isBlank() ? ", destination scenery, expressive brush calligraphy, soft light" : ", " + clean);
        }
        if (title != null && !title.isBlank()) {
            String normalizedTitle = title.replace('\\', '／').replace('"', '＂').replaceAll("[\\r\\n]+", " ").trim();
            List<String> aligned = new ArrayList<>();
            for (String part : clauses(clean)) {
                aligned.add(MAIN_TITLE.matcher(QUOTED.matcher(part).replaceAll("")).find()
                        ? QUOTED.matcher(part).replaceAll(Matcher.quoteReplacement("\"" + normalizedTitle + "\"")) : part);
            }
            clean = String.join(", ", aligned);
            if (!clean.contains(normalizedTitle)) clean += ", centered main Chinese title \"" + normalizedTitle + "\"";
        }
        return clean + ". " + CARD_RULES;
    }

    private static List<String> clauses(String text) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        char closing = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (closing != 0) {
                if (c == closing && (i == 0 || text.charAt(i - 1) != '\\')) closing = 0;
            } else if ("\"'“‘「『".indexOf(c) >= 0 && !(c == '\'' && i > 0 && Character.isLetterOrDigit(text.charAt(i - 1)))) {
                closing = switch (c) { case '“' -> '”'; case '‘' -> '’'; case '「' -> '」'; case '『' -> '』'; default -> c; };
            } else if (",，;；。\n".indexOf(c) >= 0 || c == '.' && (i + 1 == text.length() || Character.isWhitespace(text.charAt(i + 1)))) {
                parts.add(text.substring(start, i).replaceAll("^[ .:：]+|[ .:：]+$", "")); start = i + 1;
            }
        }
        parts.add(text.substring(start).replaceAll("^[ .:：]+|[ .:：]+$", ""));
        return parts;
    }
}
