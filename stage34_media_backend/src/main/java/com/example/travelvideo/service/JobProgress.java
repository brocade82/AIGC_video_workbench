package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;

/** 使用实际分镜循环记录进度，不根据百分比估算当前分镜。调用方立即保存后再执行耗时操作。 */
final class JobProgress {
    private JobProgress() {}

    static void scene(Job job, Integer current, int total, String phase) {
        job.setCurrentScene(current);
        job.setTotalScenes(total);
        job.setScenePhase(phase);
    }

    static int mediaPercent(int done, int total, double fraction) {
        return 5 + (int) (75.0 * (done + fraction) / Math.max(1, total));
    }
}
