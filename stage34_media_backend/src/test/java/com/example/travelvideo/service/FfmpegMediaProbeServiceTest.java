package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FfmpegMediaProbeServiceTest {

    @Test
    void detectsDecodedFrameFromProgressOutput() {
        assertTrue(FfmpegMediaProbeService.parseProgressHasFrame("frame=1\nprogress=end\n"));
        assertFalse(FfmpegMediaProbeService.parseProgressHasFrame("frame=0\nprogress=end\n"));
        assertFalse(FfmpegMediaProbeService.parseProgressHasFrame(""));
    }

    @Test
    void parsesDurationAndStreamTypes() throws Exception {
        String output = """
                Duration: 00:01:05.62, start: 0.000000, bitrate: 128 kb/s
                  Stream #0:0: Video: h264, yuv420p, 1280x720
                  Stream #0:1: Audio: aac, 48000 Hz, stereo
                """;

        FfmpegMediaProbeService.MediaInfo info = FfmpegMediaProbeService.parseProbeOutput(
                output, Path.of("sample.mp4"));

        assertEquals(65.62, info.durationSeconds(), 0.001);
        assertTrue(info.hasVideo());
        assertTrue(info.hasAudio());
    }

    @Test
    void supportsAudioOnlyMedia() throws Exception {
        String output = """
                Duration: 00:00:03.43, start: 0.000000, bitrate: 48 kb/s
                  Stream #0:0: Audio: mp3, 24000 Hz, mono
                """;

        FfmpegMediaProbeService.MediaInfo info = FfmpegMediaProbeService.parseProbeOutput(
                output, Path.of("voice.wav"));

        assertEquals(3.43, info.durationSeconds(), 0.001);
        assertFalse(info.hasVideo());
        assertTrue(info.hasAudio());
    }

    @Test
    void rejectsOutputWithoutDuration() {
        assertThrows(IOException.class, () -> FfmpegMediaProbeService.parseProbeOutput(
                "Invalid data found when processing input", Path.of("broken.mp4")));
    }
}
