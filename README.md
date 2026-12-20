# ВК-бот для отслеживания биткоина

Проект на базе [шаблона Skillbox](https://gitlab.skillbox.ru/pub/java_practice_vk_bot).
Java 17–22, Spring Boot, VK SDK, PostgreSQL и JDBC. Бот принимает личные сообщения сообщества.
Источник курса — средняя цена BTCUSDT Binance. По условию в ответах указано USD.

## Запуск в Git Bash

Нужны Docker Desktop и JDK. При первом запуске Gradle загружает зависимости.
Из корня проекта выполните команды ниже. При повторном запуске используйте тот же пароль базы.

```bash
export JAVA_HOME="/c/Program Files/Java/jdk-22"
export PATH="$JAVA_HOME/bin:$PATH"
export DB_USER=vkbot
export DB_URL=jdbc:postgresql://127.0.0.1:55438/vkbot
read -rsp "Пароль новой базы: " DB_PASSWORD
echo
export DB_PASSWORD
docker compose up -d --wait
bash gradlew clean integrationTest
```

Тест создаёт временную схему, проверяет команды, границу цены, задержки и удаляет схему.
Для него не нужны ключи ВК. При успешной проверке выводится PASS.

Включите сообщения сообщества и Bots Long Poll API с событием message_new.
Создайте ключ сообщества с доступом к сообщениям. В той же консоли выполните

```bash
read -rp "Числовой ID сообщества без минуса: " VK_GROUP_ID
read -rsp "Токен сообщества: " VK_TOKEN
echo
export VK_GROUP_ID VK_TOKEN
bash gradlew run
```

Остановка — Ctrl+C и затем `docker compose down`. Подписки остаются в томе data.

## Ручная проверка

1. Отправьте /start дважды. В subscribers должна появиться одна строка с UUID и пустой ценой.
2. Запросите /get_price. Отправьте /subscribe 74900 и проверьте /get_subscription.
3. Повторите подписку с ценой выше текущего курса. Команда /subscribe -1 не должна её менять.
4. Если курс остаётся ниже порога, ожидайте уведомление на первой проверке после 10 минут.
5. Отправьте /unsubscribe дважды. Сначала придёт «Подписка отменена», затем «Активные подписки отсутствуют».

Интервалы заданы в src/main/resources/application.properties в секундах.
Проверка выполняется каждые 120 секунд. От подписки, изменения порога или успешной отправки
до следующего уведомления должно пройти минимум 600 секунд. При равенстве цен отправки нет.
Если Binance недоступна, подписка сохраняется. Проверка курса повторяется по расписанию.

```bash
docker compose exec db psql -U vkbot -d vkbot -c "SELECT * FROM subscribers;"
```
