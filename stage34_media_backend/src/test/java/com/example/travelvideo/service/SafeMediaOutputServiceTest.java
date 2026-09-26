package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SafeMediaOutputServiceTest {

    private final SafeMediaOutputService service = new SafeMediaOutputService();

    @Test
    void promotesValidatedStagingFileAndReplacesOldOutput() throws Exception {
        Path directory = testDirectory("promote");
        Path finalPath = directory.resolve("final.mp4");
        Path stagingPath = service.stagingPath(finalPath, 42L);
        Files.writeString(finalPath, "old-video");
        Files.writeString(stagingPath, "new-video");

        service.promote(stagingPath, finalPath);

        assertEquals("new-video", Files.readString(finalPath));
        assertFalse(Files.exists(stagingPath));
    }

    @Test
    void missingStagingFileLeavesOldOutputUntouched() throws Exception {
        Path directory = testDirectory("missing");
        Path finalPath = directory.resolve("final.mp4");
        Path stagingPath = service.stagingPath(finalPath, 43L);
        Files.writeString(finalPath, "old-video");

        assertThrows(IOException.class, () -> service.promote(stagingPath, finalPath));
        assertEquals("old-video", Files.readString(finalPath));
    }

    @Test
    void cleanupOnlyAcceptsRenderingStagingName() throws Exception {
        Path directory = testDirectory("cleanup");
        Path finalPath = directory.resolve("final.mp4");
        Path stagingPath = service.stagingPath(finalPath, 44L);
        Files.writeString(finalPath, "old-video");
        Files.writeString(stagingPath, "partial-video");

        service.discardStaging(stagingPath);

        assertFalse(Files.exists(stagingPath));
        assertTrue(Files.exists(finalPath));
        assertThrows(IOException.class, () -> service.discardStaging(finalPath));
    }

    private Path testDirectory(String name) throws IOException {
        Path directory = Path.of("target", "safe-output-test", name + "-" + System.nanoTime());
        Files.createDirectories(directory);
        return directory;
    }
}
