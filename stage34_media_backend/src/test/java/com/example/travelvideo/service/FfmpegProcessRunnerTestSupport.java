package com.example.travelvideo.service;

public final class FfmpegProcessRunnerTestSupport {

    private FfmpegProcessRunnerTestSupport() {
    }

    public static void main(String[] args) throws Exception {
        long sleepMillis = args.length == 0 ? 5_000L : Long.parseLong(args[0]);
        if (args.length > 1) append(args[1], "BEGIN " + args[2]);
        Thread.sleep(sleepMillis);
        if (args.length > 1) append(args[1], "END " + args[2]);
        System.out.println("completed");
    }

    private static void append(String path, String event) throws Exception {
        java.nio.file.Files.writeString(java.nio.file.Path.of(path), event + "\n",
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }
}
