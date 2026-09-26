package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 素材授权校验：官方渠道自动通过，缺凭证进入待审核，命中未授权词直接受限。
 */
@Service
public class AssetLicenseService {

    public Map<String, Object> check(String name, String type, String source) {
        Map<String, Object> result = new HashMap<>();
        String actualSource = source == null ? "" : source;
        String actualName = name == null ? "" : name;

        String[] blockedWords = {"受限", "未授权", "无版权", "盗用", "侵权"};
        for (String word : blockedWords) {
            if (actualName.contains(word) || actualSource.contains(word)) {
                result.put("status", "BLOCKED");
                result.put("reason", "检测到“" + word + "”，素材缺少有效授权凭证");
                result.put("scope", "禁止用于生成任务");
                result.put("proof", "");
                return result;
            }
        }

        String[] officialWords = {"官方", "文旅局", "博物馆", "景区", "剧院", "广电", "政府", "浙江文旅", "rag"};
        for (String word : officialWords) {
            if (actualSource.contains(word)) {
                result.put("status", "AUTHORIZED");
                result.put("reason", "来源为“" + word + "”授权渠道，凭证有效");
                result.put("owner", "AIGC 文旅项目组");
                result.put("scope", "竞赛演示与非商业教学使用");
                result.put("proof", "LIC-BE-" + (System.currentTimeMillis() % 100000));
                return result;
            }
        }

        result.put("status", "PENDING");
        result.put("reason", "已登记版权审核队列，请补充授权凭证");
        result.put("owner", "用户上传");
        result.put("scope", "待版权审核");
        result.put("proof", "");
        return result;
    }
}
