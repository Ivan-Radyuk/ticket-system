package application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Временный тест для эксперимента ЛР №8: проверяет, что сбой на этапе
 * Test останавливает Pipeline до этапов Package, Deploy и Run and Verify.
 * Файл удаляется сразу после эксперимента.
 */
public class IntentionalFailureTest {

    @Test
    void testIntentionalFailure() {
        assertEquals(1, 2, "Намеренная ошибка для проверки блокировки развёртывания");
    }
}
