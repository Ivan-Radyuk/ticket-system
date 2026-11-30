package config;

import java.util.Properties;

/**
 * Фабрика конфигураций для тестов.
 *
 * <p>Конфигурация собирается из набора свойств напрямую, поэтому тесты не
 * зависят от наличия локального файла с секретами и от переменных окружения.
 */
public final class TestConfigFactory {

    /** Тестовый секретный ключ доступа. */
    public static final String TEST_TOKEN = "test-access-key";

    private TestConfigFactory() {
    }

    /**
     * Конфигурация без практических ограничений - для тестов ЛР №5, которые
     * проверяют логирование и запросы, а не конфигурацию.
     *
     * @return конфигурация с большими лимитами
     */
    public static ApplicationConfig permissive() {
        Properties properties = base();
        properties.setProperty("tickets.per.event", "1000");
        properties.setProperty("max.tickets.per.order", "100");
        return ApplicationConfig.fromProperties(properties);
    }

    /**
     * Базовый набор обязательных параметров.
     *
     * @return свойства с обязательными параметрами
     */
    public static Properties base() {
        Properties properties = new Properties();
        properties.setProperty("app.environment", "test");
        properties.setProperty("app.name", "ticket-system");
        properties.setProperty("tickets.per.event", "2");
        properties.setProperty("max.tickets.per.order", "1");
        properties.setProperty("ticket.sale.enabled", "true");
        properties.setProperty("app.api.token", TEST_TOKEN);
        return properties;
    }
}
