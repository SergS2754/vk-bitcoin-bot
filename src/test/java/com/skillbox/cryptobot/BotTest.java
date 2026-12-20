package com.skillbox.cryptobot;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class BotTest {
  private BotTest() {}

  public static void main(String[] args) throws Exception {
    String url = BotService.env("DB_URL");
    String user = BotService.env("DB_USER");
    String password = BotService.env("DB_PASSWORD");
    String schema = "test_" + UUID.randomUUID().toString().replace("-", "");
    try (var connection = DriverManager.getConnection(url, user, password);
        var sql = connection.createStatement()) {
      sql.execute("CREATE SCHEMA " + schema);
      try {
        sql.execute("SET search_path TO " + schema);
        String scoped = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
        var db = new Subscriptions(scoped, user, password, 600);
        db.init();
        var commands = new Commands(db, () -> new BigDecimal("70000.20"));
        verifyCommands(commands, connection);
        verifyAlerts(db, connection);
        expect(commands.reply(1, "/unsubscribe").equals("Подписка отменена"));
        expect(commands.reply(1, "/unsubscribe").equals("Активные подписки отсутствуют"));
        expect(db.price(1).isEmpty());
        System.out.println("PASS: commands, PostgreSQL, alerts");
      } finally {
        sql.execute("DROP SCHEMA " + schema + " CASCADE");
      }
    }
  }

  private static void verifyCommands(Commands commands, Connection db) throws Exception {
    commands.reply(1, "/start");
    try (var sql = db.createStatement();
        var rows = sql.executeQuery("SELECT id, price FROM subscribers WHERE peer_id = 1")) {
      expect(rows.next() && rows.getObject(1) != null && rows.getObject(2) == null);
    }
    expect(commands.reply(1, "/get_price").endsWith("70000,2 USD"));
    expect(commands.reply(1, "/subscribe 74900").contains("70000,2 USD"));
    commands.reply(1, "/subscribe 80000,12");
    commands.reply(1, "/start");
    for (String bad : List.of("", "0", "-3", "1e5", "42 x", "1.123456789")) {
      expect(commands.reply(1, "/subscribe " + bad).startsWith("Укажите"));
    }
    expect(commands.reply(1, "/get_subscription")
        .equals("Вы подписаны на стоимость биткоина 80000,12 USD"));
    commands.reply(2, "/subscribe 70000");
  }

  private static void verifyAlerts(Subscriptions db, Connection connection) throws Exception {
    var sent = new ArrayList<Integer>();
    Messenger messenger = (peer, text) -> {
      expect(text.equals("Пора покупать, стоимость биткоина 70000 USD"));
      sent.add(peer);
    };
    Commands.Quote quote = () -> new BigDecimal("70000");
    BotService.check(db, quote, messenger);
    expect(sent.isEmpty());
    try (var sql = connection.createStatement()) {
      sql.executeUpdate("UPDATE subscribers SET next_alert = next_alert - interval '599 seconds'");
      expect(db.due(quote.fetch()).isEmpty());
      sql.executeUpdate("UPDATE subscribers SET next_alert = now()");
      BotService.check(db, quote, messenger);
      BotService.check(db, quote, messenger);
      expect(sent.equals(List.of(1)));
      sql.executeUpdate("UPDATE subscribers SET next_alert = now()");
      BotService.check(db, quote, messenger);
      expect(sent.equals(List.of(1, 1)));
    }
  }

  private static void expect(boolean result) {
    if (!result) {
      throw new AssertionError();
    }
  }
}
