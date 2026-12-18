package notification;

/**
 * Управляемая имитация недоступности службы уведомлений.
 *
 * <p>Используется в тестах надёжности и демонстрационном сценарии ЛР №9 для
 * проверки отказа дополнительной зависимости без подключения к внешнему
 * сервису.
 */
public class FailingNotificationService implements NotificationService {

    private static final String MESSAGE = "Notification service is unavailable";

    @Override
    public void sendNotification(String message) {
        throw new IllegalStateException(MESSAGE);
    }
}
