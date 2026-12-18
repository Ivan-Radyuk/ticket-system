package notification;

/**
 * Штатная реализация уведомлений: выводит сообщение в консоль.
 */
public class ConsoleNotificationService implements NotificationService {

    @Override
    public void sendNotification(String message) {
        System.out.println("Notification: " + message);
    }
}
