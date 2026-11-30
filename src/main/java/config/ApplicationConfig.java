package config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

/**
 * Конфигурация приложения, загружаемая из внешнего файла .properties.
 *
 * <p>Класс отвечает за полный цикл работы с настройками: определяет, какой
 * файл читать, загружает его, преобразует текстовые значения в нужные типы и
 * проверяет корректность. Бизнес-логика получает готовые значения через
 * конструктор и не знает, откуда они пришли.
 *
 * <p>Приоритет выбора файла конфигурации:
 * <ol>
 *   <li>системное свойство {@code -Dapp.config=путь} - явно переданный
 *       параметр запуска, имеет наибольший приоритет;</li>
 *   <li>переменная окружения {@code APP_CONFIG=путь};</li>
 *   <li>переменная окружения {@code APP_ENV=имя} - файл
 *       {@code config/<имя>.properties};</li>
 *   <li>{@code config/dev.properties} - значение по умолчанию.</li>
 * </ol>
 *
 * <p>Секретный параметр {@code app.api.token} намеренно не хранится в
 * обычных файлах конфигурации, которые попадают в Git. Он берётся из
 * переменной окружения {@code TICKET_API_TOKEN} (Jenkins Credentials),
 * из системного свойства {@code -Dapp.api.token} или из локального файла
 * {@code config/local-secret.properties}, который добавлен в .gitignore.
 */
public final class ApplicationConfig {

    /** Системное свойство с путём к файлу конфигурации. */
    public static final String PROP_CONFIG_PATH = "app.config";

    /** Переменная окружения с путём к файлу конфигурации. */
    public static final String ENV_CONFIG_PATH = "APP_CONFIG";

    /** Переменная окружения с именем окружения. */
    public static final String ENV_ENVIRONMENT = "APP_ENV";

    /** Переменная окружения с секретным параметром. */
    public static final String ENV_API_TOKEN = "TICKET_API_TOKEN";

    /** Системное свойство с секретным параметром. */
    public static final String PROP_API_TOKEN = "app.api.token";

    /** Локальный файл с секретами (в Git не добавляется). */
    public static final String LOCAL_SECRET_FILE = "config/local-secret.properties";

    /** Файл конфигурации по умолчанию. */
    public static final String DEFAULT_CONFIG_FILE = "config/dev.properties";

    /** Имя приложения по умолчанию (необязательный параметр). */
    public static final String DEFAULT_APP_NAME = "ticket-system";

    /** Уровень журналирования по умолчанию (необязательный параметр). */
    public static final String DEFAULT_LOGGING_LEVEL = "INFO";

    /** Поддерживаемые окружения. */
    public static final List<String> SUPPORTED_ENVIRONMENTS =
            List.of("dev", "test", "prod");

    private static final String KEY_ENVIRONMENT = "app.environment";
    private static final String KEY_APP_NAME = "app.name";
    private static final String KEY_TICKETS_PER_EVENT = "tickets.per.event";
    private static final String KEY_MAX_TICKETS_PER_ORDER = "max.tickets.per.order";
    private static final String KEY_SALE_ENABLED = "ticket.sale.enabled";
    private static final String KEY_LOGGING_LEVEL = "logging.level";
    private static final String KEY_API_TOKEN = "app.api.token";

    private final String sourcePath;
    private final String environment;
    private final String appName;
    private final int ticketsPerEvent;
    private final int maxTicketsPerOrder;
    private final boolean ticketSaleEnabled;
    private final String loggingLevel;
    private final String apiToken;

    private ApplicationConfig(Properties properties, String sourcePath,
                              String explicitToken, boolean resolveExternal) {
        this.sourcePath = sourcePath;
        this.environment = requireText(properties, KEY_ENVIRONMENT);
        if (!SUPPORTED_ENVIRONMENTS.contains(environment)) {
            throw new ConfigurationException(
                    "Параметр '" + KEY_ENVIRONMENT + "' имеет недопустимое значение '"
                            + environment + "'. Допустимые значения: "
                            + SUPPORTED_ENVIRONMENTS);
        }
        this.appName = properties.getProperty(KEY_APP_NAME, DEFAULT_APP_NAME).trim();
        this.ticketsPerEvent = requirePositiveInt(properties, KEY_TICKETS_PER_EVENT);
        this.maxTicketsPerOrder = requirePositiveInt(properties, KEY_MAX_TICKETS_PER_ORDER);
        this.ticketSaleEnabled = requireBoolean(properties, KEY_SALE_ENABLED);
        this.loggingLevel = properties.getProperty(KEY_LOGGING_LEVEL,
                DEFAULT_LOGGING_LEVEL).trim();
        this.apiToken = explicitToken != null ? explicitToken.trim()
                : (resolveExternal ? resolveApiTokenExternally(properties)
                                   : trimmed(properties.getProperty(KEY_API_TOKEN)));
        if (apiToken == null) {
            throw new ConfigurationException(
                    "Отсутствует обязательный секрет '" + KEY_API_TOKEN + "'. Задайте "
                            + "переменную окружения " + ENV_API_TOKEN
                            + " (Jenkins Credentials), системное свойство -D"
                            + PROP_API_TOKEN + " или локальный файл "
                            + LOCAL_SECRET_FILE + " (в Git не добавляется).");
        }
    }

    /**
     * Загружает конфигурацию по умолчанию: файл выбирается по приоритету
     * системного свойства, переменных окружения и значения по умолчанию.
     *
     * @return проверенная конфигурация
     * @throws ConfigurationException если файл не найден или параметры некорректны
     */
    public static ApplicationConfig load() {
        return load(resolveConfigPath());
    }

    /**
     * Загружает конфигурацию из указанного файла.
     *
     * @param path путь к файлу .properties
     * @return проверенная конфигурация
     * @throws ConfigurationException если файл не найден или параметры некорректны
     */
    public static ApplicationConfig load(String path) {
        return load(path, null);
    }

    /**
     * Загружает конфигурацию из указанного файла с явно заданным секретом.
     * Вариант используется в тестах: он не зависит от наличия локального
     * файла с секретами и переменных окружения.
     *
     * @param path     путь к файлу .properties
     * @param apiToken значение секрета (если null - ищется во внешних источниках)
     * @return проверенная конфигурация
     * @throws ConfigurationException если файл не найден или параметры некорректны
     */
    public static ApplicationConfig load(String path, String apiToken) {
        Properties properties = readProperties(path);
        return new ApplicationConfig(properties, path, apiToken, true);
    }

    private static Properties readProperties(String path) {
        Properties properties = new Properties();
        Path file = Path.of(path);
        if (!Files.exists(file)) {
            throw new ConfigurationException(
                    "Файл конфигурации не найден: " + path
                            + ". Проверьте путь, параметр -D" + PROP_CONFIG_PATH
                            + " или переменную окружения " + ENV_CONFIG_PATH + ".");
        }
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        } catch (IOException e) {
            throw new ConfigurationException(
                    "Не удалось прочитать файл конфигурации " + path + ": "
                            + e.getMessage(), e);
        }
        return properties;
    }

    /**
     * Создаёт конфигурацию из готового набора свойств. Используется в тестах.
     * Внешние источники секрета (окружение, локальный файл) не читаются:
     * конфигурация полностью определяется переданными свойствами.
     *
     * @param properties набор параметров
     * @return проверенная конфигурация
     */
    public static ApplicationConfig fromProperties(Properties properties) {
        return new ApplicationConfig(properties, "in-memory", null, false);
    }

    /**
     * Определяет путь к файлу конфигурации по приоритету источников.
     *
     * @return путь к файлу конфигурации
     */
    public static String resolveConfigPath() {
        String fromProperty = trimmed(System.getProperty(PROP_CONFIG_PATH));
        if (fromProperty != null) {
            return fromProperty;
        }
        String fromEnvironment = trimmed(System.getenv(ENV_CONFIG_PATH));
        if (fromEnvironment != null) {
            return fromEnvironment;
        }
        String environment = trimmed(System.getenv(ENV_ENVIRONMENT));
        if (environment != null) {
            return "config/" + environment + ".properties";
        }
        return DEFAULT_CONFIG_FILE;
    }

    public String getSourcePath() {
        return sourcePath;
    }

    public String getEnvironment() {
        return environment;
    }

    public String getAppName() {
        return appName;
    }

    public int getTicketsPerEvent() {
        return ticketsPerEvent;
    }

    public int getMaxTicketsPerOrder() {
        return maxTicketsPerOrder;
    }

    public boolean isTicketSaleEnabled() {
        return ticketSaleEnabled;
    }

    public String getLoggingLevel() {
        return loggingLevel;
    }

    /**
     * Секретный тестовый ключ доступа. Значение не выводится в журнал.
     *
     * @return секретный ключ
     */
    public String getApiToken() {
        return apiToken;
    }

    /**
     * Текстовое представление конфигурации без секретного значения.
     *
     * @param sourcePath путь к файлу конфигурации
     * @return описание загруженных параметров
     */
    public String describe(String sourcePath) {
        return "file=" + sourcePath
                + ", " + KEY_ENVIRONMENT + "=" + environment
                + ", " + KEY_APP_NAME + "=" + appName
                + ", " + KEY_TICKETS_PER_EVENT + "=" + ticketsPerEvent
                + ", " + KEY_MAX_TICKETS_PER_ORDER + "=" + maxTicketsPerOrder
                + ", " + KEY_SALE_ENABLED + "=" + ticketSaleEnabled
                + ", " + KEY_LOGGING_LEVEL + "=" + loggingLevel
                + ", " + KEY_API_TOKEN + "=" + (apiToken == null
                        ? "не задан" : "задан (значение скрыто)");
    }

    private static String resolveApiTokenExternally(Properties properties) {
        String fromFile = trimmed(properties.getProperty(KEY_API_TOKEN));
        if (fromFile != null) {
            return fromFile;
        }
        String fromEnvironment = trimmed(System.getenv(ENV_API_TOKEN));
        if (fromEnvironment != null) {
            return fromEnvironment;
        }
        String fromProperty = trimmed(System.getProperty(PROP_API_TOKEN));
        if (fromProperty != null) {
            return fromProperty;
        }
        Path local = Path.of(LOCAL_SECRET_FILE);
        if (Files.exists(local)) {
            Properties secret = new Properties();
            try (InputStream in = Files.newInputStream(local)) {
                secret.load(in);
            } catch (IOException e) {
                throw new ConfigurationException(
                        "Не удалось прочитать локальный файл с секретами "
                                + LOCAL_SECRET_FILE + ": " + e.getMessage(), e);
            }
            return trimmed(secret.getProperty(KEY_API_TOKEN));
        }
        return null;
    }

    private static String requireText(Properties properties, String key) {
        String value = trimmed(properties.getProperty(key));
        if (value == null) {
            throw new ConfigurationException(
                    "Отсутствует обязательный параметр '" + key + "'.");
        }
        return value;
    }

    private static int requirePositiveInt(Properties properties, String key) {
        String raw = trimmed(properties.getProperty(key));
        if (raw == null) {
            throw new ConfigurationException(
                    "Отсутствует обязательный параметр '" + key + "'.");
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new ConfigurationException(
                    "Параметр '" + key + "' должен быть целым числом, получено '"
                            + raw + "'.");
        }
        if (value <= 0) {
            throw new ConfigurationException(
                    "Параметр '" + key + "' должен быть больше нуля, получено " + value
                            + ".");
        }
        return value;
    }

    private static boolean requireBoolean(Properties properties, String key) {
        String raw = trimmed(properties.getProperty(key));
        if (raw == null) {
            throw new ConfigurationException(
                    "Отсутствует обязательный параметр '" + key + "'.");
        }
        if ("true".equalsIgnoreCase(raw)) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw)) {
            return false;
        }
        throw new ConfigurationException(
                "Параметр '" + key + "' должен быть true или false, получено '"
                        + raw + "'.");
    }

    private static String trimmed(String value) {
        if (value == null) {
            return null;
        }
        String result = value.trim();
        return result.isEmpty() ? null : result;
    }
}
