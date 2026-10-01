package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class SafetyService {

    public void requireSafe(String field, String text, boolean visual) {
        List<Map<String, String>> findings = visual ? checkVisualPrompt(text) : checkTextDetailed(text);
        if (findings.stream().anyMatch(item -> "high".equals(item.get("severity")))) {
            throw new IllegalArgumentException(field + "包含禁止生成的内容，请修改后重试");
        }
    }

    private final String[] blockedWords = {
            "赌博", "诈骗", "毒品", "暴恐", "色情", "爆炸物"
    };

    public List<String> checkText(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        for (String word : blockedWords) {
            if (text.contains(word)) {
                result.add("检测到敏感词：" + word);
            }
        }
        return result;
    }

    public boolean isSafe(String text) {
        return checkText(text).isEmpty();
    }

    public List<Map<String, String>> checkTextDetailed(String text) {
        List<Map<String, String>> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        String[][] rules = {
                {"违法违规内容", "high", "赌博", "删除违规词后重新生成文案"},
                {"违法违规内容", "high", "诈骗", "删除违规词后重新生成文案"},
                {"违法违规内容", "high", "毒品", "删除违规词后重新生成文案"},
                {"暴恐敏感内容", "high", "暴恐", "替换为安全表述并重试"},
                {"暴恐敏感内容", "high", "爆炸物", "替换为安全表述并重试"},
                {"色情低俗内容", "high", "色情", "替换为健康文旅主题文案"},
                {"色情低俗内容", "high", "裸体", "替换为健康文旅主题文案"},
                {"广告夸大用语", "low", "绝对有效", "改为事实性描述"},
                {"隐私与个人信息", "medium", "身份证号", "移除个人敏感信息"}
        };
        for (String[] rule : rules) {
            if (text.contains(rule[2])) {
                Map<String, String> item = new HashMap<>();
                item.put("rule", rule[0]);
                item.put("severity", rule[1]);
                item.put("matched", rule[2]);
                item.put("suggestion", rule[3]);
                result.add(item);
            }
        }
        return result;
    }

    public List<Map<String, String>> checkVisualPrompt(String prompt) {
        List<Map<String, String>> result = new ArrayList<>();
        if (prompt == null) {
            return result;
        }
        String[][] rules = {
                {"血腥暴力画面", "high", "血腥", "更换为山水人文构图"},
                {"血腥暴力画面", "high", "暴力", "更换为山水人文构图"},
                {"色情低俗画面", "high", "裸露", "更换为风景或人文场景"},
                {"政治敏感标识", "medium", "敏感标志", "移除相关画面元素"}
        };
        for (String[] rule : rules) {
            if (prompt.contains(rule[2])) {
                Map<String, String> item = new HashMap<>();
                item.put("rule", rule[0]);
                item.put("severity", rule[1]);
                item.put("matched", rule[2]);
                item.put("suggestion", rule[3]);
                result.add(item);
            }
        }
        return result;
    }
}
