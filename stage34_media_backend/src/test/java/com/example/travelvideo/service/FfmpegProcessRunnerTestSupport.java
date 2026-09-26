package com.example.travelvideo.service;

public final class FfmpegProcessRunnerTestSupport {

    private FfmpegProcessRunnerTestSupport() {
    }

    public static void main(String[] args) throws Exception {
        long sleepMillis = args.length == 0 ? 5_000L : Long.parseLong(args[0]);
        Thread.sleep(sleepMillis);
        System.out.println("completed");
    }
}
