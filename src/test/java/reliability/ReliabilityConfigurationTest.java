package reliability;

import config.ApplicationConfig;
import config.ConfigurationException;
import config.TestConfigFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверка реакции приложения на некорректную конфигурацию (ЛР №9).
 * Файлы создаются во временном каталоге, рабочие config/dev.properties и
 * config/test.properties не изменяются.
 */
public class ReliabilityConfigurationTest {

    private Path writeProperties(Path tempDir, String name,
                                 Properties properties) throws IOException {
        Path file = tempDir.resolve(name);
        try (OutputStream out = Files.newOutputStream(file)) {
            properties.store(out, "temporary reliability test config");
        }
        return file;
    }

    @Test
    void testMissingRequiredParameterIsReported(@TempDir Path tempDir)
            throws IOException {
        Properties properties = TestConfigFactory.base();
        properties.remove("max.tickets.per.order");
        Path file = writeProperties(tempDir, "missing-limit.properties", properties);

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.load(file.toString(),
                        TestConfigFactory.TEST_TOKEN));

        assertTrue(error.getMessage().contains("max.tickets.per.order"),
                "Сообщение должно указывать отсутствующий параметр: "
                        + error.getMessage());
    }

    @Test
    void testInvalidLimitValueIsReported(@TempDir Path tempDir)
            throws IOException {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("tickets.per.event", "-3");
        Path file = writeProperties(tempDir, "invalid-limit.properties", properties);

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.load(file.toString(),
                        TestConfigFactory.TEST_TOKEN));

        assertTrue(error.getMessage().contains("tickets.per.event"),
                "Сообщение должно указывать некорректный параметр: "
                        + error.getMessage());
    }

    @Test
    void testNonNumericLimitValueIsReported(@TempDir Path tempDir)
            throws IOException {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("max.tickets.per.order", "many");
        Path file = writeProperties(tempDir, "non-numeric-limit.properties", properties);

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.load(file.toString(),
                        TestConfigFactory.TEST_TOKEN));

        assertTrue(error.getMessage().contains("max.tickets.per.order"),
                "Сообщение должно указывать некорректный параметр: "
                        + error.getMessage());
    }
}
