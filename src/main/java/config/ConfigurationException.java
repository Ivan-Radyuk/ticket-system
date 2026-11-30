package config;

/**
 * Ошибка конфигурации приложения.
 *
 * <p>Выбрасывается, если конфигурация не может быть загружена или не проходит
 * проверку. Приложение не должно продолжать работу с произвольными значениями
 * по умолчанию: сообщение об ошибке должно однозначно указывать, что именно
 * не так и как это исправить.
 */
public class ConfigurationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ConfigurationException(String message) {
        super(message);
    }

    public ConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}
