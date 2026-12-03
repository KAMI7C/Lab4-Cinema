package Lab1_Cinema;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ApplicationConfigTest {
    @TempDir
    Path directory;

    @Test
    void readsBothProfiles() {
        assertEquals(new ApplicationConfig("dev", 5, 2), ApplicationConfig.load(Path.of("config/dev.properties")));
        assertEquals(new ApplicationConfig("test", 12, 10), ApplicationConfig.load(Path.of("config/test.properties")));
        assertFalse(Boolean.getBoolean("cinema.simulateTestFailure"), "Controlled Jenkins test-stage failure");
    }

    @Test
    void rejectsInvalidSettings() throws IOException {
        rejects("dev", "abc", "2", "cinema.capacity must be an integer");
        rejects("dev", "0", "2", "cinema.capacity must be in range");
        rejects("dev", "-1", "2", "cinema.capacity must be in range");
        rejects("dev", "5", "0", "cinema.hold.minutes must be in range");
        rejects("dev", "5", "", "Missing required setting: cinema.hold.minutes");
        rejects("prod", "5", "2", "app.environment must be dev or test");
        assertThrows(IllegalArgumentException.class, () -> ApplicationConfig.load(directory.resolve("missing")));
    }

    private void rejects(String profile, String capacity, String minutes, String expected) throws IOException {
        Path file = directory.resolve("profile.properties");
        Files.writeString(file, "app.environment=" + profile + "\ncinema.capacity=" + capacity +
                (minutes.isEmpty() ? "" : "\ncinema.hold.minutes=" + minutes));
        var error = assertThrows(IllegalArgumentException.class, () -> ApplicationConfig.load(file));
        assertTrue(error.getMessage().contains(expected), error.getMessage());
    }
}
