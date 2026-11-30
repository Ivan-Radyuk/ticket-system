package application;

import config.ApplicationConfig;
import config.ConfigurationException;
import config.TestConfigFactory;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверка загрузки конфигурации и обработки ошибочных значений.
 */
public class ApplicationConfigTest {

    private static final String DEV_CONFIG = "config/dev.properties";
    private static final String TEST_CONFIG = "config/test.properties";

    @Test
    void testLoadsDevConfiguration() {
        ApplicationConfig config = ApplicationConfig.load(DEV_CONFIG, TestConfigFactory.TEST_TOKEN);

        assertEquals("dev", config.getEnvironment());
        assertEquals("ticket-system", config.getAppName());
        assertEquals(3, config.getTicketsPerEvent());
        assertEquals(2, config.getMaxTicketsPerOrder());
        assertTrue(config.isTicketSaleEnabled());
        assertEquals("INFO", config.getLoggingLevel());
        assertNotNull(config.getApiToken(), "Секрет должен быть найден в локальном файле");
    }

    @Test
    void testLoadsTestConfiguration() {
        ApplicationConfig config = ApplicationConfig.load(TEST_CONFIG, TestConfigFactory.TEST_TOKEN);

        assertEquals("test", config.getEnvironment());
        assertEquals(2, config.getTicketsPerEvent());
        assertEquals(1, config.getMaxTicketsPerOrder());
        assertEquals("WARN", config.getLoggingLevel());
    }

    @Test
    void testEnvironmentsDifferByAtLeastTwoParameters() {
        ApplicationConfig dev = ApplicationConfig.load(DEV_CONFIG, TestConfigFactory.TEST_TOKEN);
        ApplicationConfig test = ApplicationConfig.load(TEST_CONFIG, TestConfigFactory.TEST_TOKEN);

        int differences = 0;
        if (dev.getTicketsPerEvent() != test.getTicketsPerEvent()) {
            differences++;
        }
        if (dev.getMaxTicketsPerOrder() != test.getMaxTicketsPerOrder()) {
            differences++;
        }
        if (!dev.getEnvironment().equals(test.getEnvironment())) {
            differences++;
        }
        if (!dev.getLoggingLevel().equals(test.getLoggingLevel())) {
            differences++;
        }
        assertTrue(differences >= 2,
                "Окружения должны отличаться минимум по двум параметрам, отличий: "
                        + differences);
    }

    @Test
    void testOptionalParametersUseDefaultValues() {
        Properties properties = TestConfigFactory.base();
        properties.remove("app.name");
        properties.remove("logging.level");

        ApplicationConfig config = ApplicationConfig.fromProperties(properties);

        assertEquals(ApplicationConfig.DEFAULT_APP_NAME, config.getAppName());
        assertEquals(ApplicationConfig.DEFAULT_LOGGING_LEVEL, config.getLoggingLevel());
    }

    @Test
    void testMissingRequiredParameterIsReported() {
        Properties properties = TestConfigFactory.base();
        properties.remove("tickets.per.event");

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(properties));

        assertTrue(error.getMessage().contains("tickets.per.event"),
                "Сообщение должно указывать отсутствующий параметр: "
                        + error.getMessage());
    }

    @Test
    void testMissingEnvironmentIsReported() {
        Properties properties = TestConfigFactory.base();
        properties.remove("app.environment");

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(properties));

        assertTrue(error.getMessage().contains("app.environment"),
                "Сообщение должно указывать отсутствующий параметр: "
                        + error.getMessage());
    }

    @Test
    void testUnsupportedEnvironmentIsRejected() {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("app.environment", "staging");

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(properties));

        assertTrue(error.getMessage().contains("app.environment"),
                "Сообщение должно указывать некорректный параметр: "
                        + error.getMessage());
    }

    @Test
    void testNonNumericValueIsRejected() {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("tickets.per.event", "abc");

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(properties));

        assertTrue(error.getMessage().contains("tickets.per.event"),
                "Сообщение должно указывать некорректный параметр: "
                        + error.getMessage());
    }

    @Test
    void testZeroAndNegativeValuesAreRejected() {
        Properties zero = TestConfigFactory.base();
        zero.setProperty("tickets.per.event", "0");
        assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(zero));

        Properties negative = TestConfigFactory.base();
        negative.setProperty("max.tickets.per.order", "-1");
        assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(negative));
    }

    @Test
    void testInvalidBooleanIsRejected() {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("ticket.sale.enabled", "perhaps");

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(properties));

        assertTrue(error.getMessage().contains("ticket.sale.enabled"),
                "Сообщение должно указывать некорректный параметр: "
                        + error.getMessage());
    }

    @Test
    void testMissingConfigFileIsReported() {
        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.load("config/does-not-exist.properties", TestConfigFactory.TEST_TOKEN));

        assertTrue(error.getMessage().contains("config/does-not-exist.properties"),
                "Сообщение должно указывать отсутствующий файл: "
                        + error.getMessage());
    }

    @Test
    void testMissingSecretIsReported() {
        Properties properties = TestConfigFactory.base();
        properties.remove("app.api.token");

        ConfigurationException error = assertThrows(ConfigurationException.class,
                () -> ApplicationConfig.fromProperties(properties));

        assertTrue(error.getMessage().contains("app.api.token"),
                "Сообщение должно указывать отсутствующий секрет: "
                        + error.getMessage());
    }

    @Test
    void testDescriptionDoesNotExposeSecret() {
        ApplicationConfig config = TestConfigFactory.permissive();

        String description = config.describe("config/dev.properties");

        assertFalse(description.contains(TestConfigFactory.TEST_TOKEN),
                "Описание конфигурации не должно содержать значение секрета");
        assertTrue(description.contains("app.api.token"),
                "Описание должно показывать наличие секрета");
    }
}
