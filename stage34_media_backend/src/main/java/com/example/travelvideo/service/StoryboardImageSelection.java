package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;

import java.util.Locale;

/** 兼容旧的手动选图文件名；新分镜使用持久化标记，避免转换图片后丢失来源。 */
public final class StoryboardImageSelection {
    private StoryboardImageSelection() {
    }

    public static boolean isUserSelected(Storyboard shot) {
        if (shot.isImageUserSelected()) return true;
        String path = shot.getImagePath();
        if (path == null || path.isBlank()) return false;
        String normalized = path.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return name.contains("_custom_image_")
                || name.matches(".*_library\\.[a-z0-9]+")
                || name.matches("scene_\\d+_asset_\\d+\\.[a-z0-9]+")
                || name.matches("selected_asset_\\d+_scene_\\d+\\.[a-z0-9]+");
    }
}
