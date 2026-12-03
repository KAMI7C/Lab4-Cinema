package Lab1_Cinema;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public record ApplicationConfig(String environment, int capacity, int holdMinutes) {
    public static ApplicationConfig load(Path path) {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read configuration: " + path, e);
        }
        String environment = required(properties, "app.environment");
        if (!environment.equals("dev") && !environment.equals("test")) {
            throw new IllegalArgumentException("app.environment must be dev or test");
        }
        return new ApplicationConfig(environment, number(properties, "cinema.capacity", 1_000),
                number(properties, "cinema.hold.minutes", 1_440));
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key, "").strip();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Missing required setting: " + key);
        }
        return value;
    }

    private static int number(Properties properties, String key, int maximum) {
        String value = required(properties, key);
        int result;
        try {
            result = Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        if (result < 1 || result > maximum) {
            throw new IllegalArgumentException(key + " must be in range 1.." + maximum);
        }
        return result;
    }
}
