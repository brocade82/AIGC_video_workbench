package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/** 上传来源仅供审核参考，不能作为有效授权凭证。 */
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

        result.put("status", "PENDING");
        result.put("reason", "来源已登记，需审核真实授权凭证");
        result.put("owner", "用户上传");
        result.put("scope", "待版权审核");
        result.put("proof", "");
        return result;
    }
}
