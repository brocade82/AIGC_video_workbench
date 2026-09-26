package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阶段二能力不可用时的本地演示分镜生成器，用于保证完整链路可演示。
 */
@Service
public class DemoStoryboardService {

    private static final Map<String, String[]> SCENARIO_PHRASES = new LinkedHashMap<>();

    static {
        SCENARIO_PHRASES.put("自然风光", new String[]{
                "清晨薄雾在水面与山脊之间缓缓散开，第一束光唤醒诗画江南。",
                "镜头越过层叠山峦，河流、村落与田野在同一帧里铺展。",
                "近景里的柳枝、莲叶与倒影，让时间放慢了脚步。",
                "航拍从高处掠过，湖山相接，像一幅徐徐展开的长卷。",
                "黄昏的余晖落在檐角和波光上，浙江山水留下温柔的尾声。"
        });
        SCENARIO_PHRASES.put("人文历史", new String[]{
                "青石板路从晨光里醒来，老城把千年故事写进墙与桥之间。",
                "镜头穿过街巷与廊桥，市声、桨声与钟声次第响起。",
                "近景抚过木雕、砖瓦与书卷，时间在指尖留下包浆。",
                "航拍俯瞰古建群与水系脉络，历史街区保持着生长的秩序。",
                "灯火沿河亮起，古城在夜色中仍然讲述未完的往事。"
        });
        SCENARIO_PHRASES.put("非遗文化", new String[]{
                "匠人打开工作间的门，炉火、墨香与木屑构成清晨的气味。",
                "特写镜头跟随一双手，重复千次的工序此刻有了仪式感。",
                "窑火、织机与刻刀在不同场景切换，每一种技艺都在发光。",
                "成品从工作台来到展陈空间，非遗与当代生活安静相逢。",
                "片尾回到匠人侧影，守艺人的坚持成为最动人的落款。"
        });
        SCENARIO_PHRASES.put("美食", new String[]{
                "清晨集市升起热气，本地食材在摊位上保持着最新鲜的颜色。",
                "镜头穿过灶台与案板，油香、酱香与烟火气扑面而来。",
                "特写慢火、浇汁与起锅，食物被烹饪成看得见的乡愁。",
                "食客围坐分享，筷尖与笑声让味道有了温度。",
                "桌边一盏灯，一盘菜，是旅途中最踏实的抵达。"
        });
        SCENARIO_PHRASES.put("综合", new String[]{
                "城市与山水在晨光中同框，现代楼群后是绵延的江南轮廓。",
                "镜头从高空落到街巷，人文、非遗与日常场景次第出现。",
                "近景捕捉笑容、手艺与食物，浙江的丰富藏在细节里。",
                "航拍把乡村、城镇与自然编织在一起，呈现共同富裕的图景。",
                "夜幕下灯火如河，诗画浙江以开放姿态等待每一位来客。"
        });
    }

    public List<Storyboard> generate(String city, String scenicSpot, String theme, String audience,
                                     String videoStyle, String duration, String customMaterials) {
        String safeTheme = theme == null || theme.isBlank() ? "综合" : theme;
        String[] phrases = SCENARIO_PHRASES.getOrDefault(safeTheme, SCENARIO_PHRASES.get("综合"));
        String place = scenicSpot == null || scenicSpot.isBlank() ? city : scenicSpot;
        int count = shotCount(duration);
        int baseSeconds = durationSeconds(duration) / count;

        List<Storyboard> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Storyboard sb = new Storyboard();
            sb.setSceneNo(i + 1);
            String phase = phraseFor(phrases, i, count);
            String narration = i == 0 && customMaterials != null && !customMaterials.isBlank()
                    ? customMaterials : phase;
            sb.setCopywriting(narration);
            sb.setNarration(narration);
            sb.setSubtitle(narration);
            sb.setVisualPrompt(buildVisualPrompt(place, safeTheme, videoStyle, i, count));
            sb.setSceneType(sceneTypeFor(i, count));
            sb.setTransition(transitionFor(i, count));
            sb.setEmotion(emotionFor(videoStyle, i));
            sb.setDuration(Math.max(3, baseSeconds));
            result.add(sb);
        }
        return result;
    }

    private String buildVisualPrompt(String place, String theme, String style, int index, int count) {
        String sceneType = sceneTypeFor(index, count);
        String light = index == 0 ? "清晨薄雾，柔和侧光"
                : index == count - 1 ? "黄昏暖光，灯火渐次亮起"
                : "白天通透光线";
        String styleText = style == null || style.isBlank() ? "唯美抒情" : style;
        return place + "，" + theme + "主题，" + sceneType + "构图，"
                + light + "，" + styleText + "，统一画风，高清16:9画面";
    }

    private String phraseFor(String[] phrases, int index, int count) {
        if (index == 0 || index == count - 1) {
            return phrases[index == 0 ? 0 : phrases.length - 1];
        }
        int start = (phrases.length - 2 >= 1) ? 1 : 0;
        int span = Math.max(1, phrases.length - 2);
        return phrases[start + ((index - 1) % span)];
    }

    private String sceneTypeFor(int index, int count) {
        if (index == 0) {
            return "远景";
        }
        if (index == count - 1) {
            return "全景";
        }
        return switch (index % 4) {
            case 0 -> "全景";
            case 1 -> "中景";
            case 2 -> "近景";
            default -> "特写";
        };
    }

    private String transitionFor(int index, int count) {
        if (index == 0) {
            return "淡入";
        }
        if (index == count - 1) {
            return "淡出";
        }
        return index % 3 == 0 ? "叠化" : "切";
    }

    private String emotionFor(String style, int index) {
        if (style == null) {
            return index % 2 == 0 ? "温暖" : "宁静";
        }
        if (style.contains("活泼") || style.contains("快剪")) {
            return index % 2 == 0 ? "欢快" : "温暖";
        }
        if (style.contains("大气") || style.contains("磅礴") || style.contains("科技")) {
            return index % 2 == 0 ? "激昂" : "庄重";
        }
        return index % 2 == 0 ? "温暖" : "宁静";
    }

    private int shotCount(String duration) {
        if (duration == null) {
            return 6;
        }
        return switch (duration) {
            case "15s" -> 5;
            case "30s" -> 6;
            case "60s" -> 8;
            case "90s" -> 10;
            case "3min" -> 12;
            default -> 6;
        };
    }

    private int durationSeconds(String duration) {
        if (duration == null) {
            return 30;
        }
        return switch (duration) {
            case "15s" -> 15;
            case "30s" -> 30;
            case "60s" -> 60;
            case "90s" -> 90;
            case "3min" -> 180;
            default -> 30;
        };
    }
}
