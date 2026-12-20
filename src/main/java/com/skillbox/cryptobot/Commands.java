package com.skillbox.cryptobot;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Map;
import java.util.regex.Pattern;

final class Commands {
  private static final String EMPTY = "Активные подписки отсутствуют";
  private static final String HELP = """
      Привет! Отслеживаю стоимость биткоина.
      /subscribe 74900 — задать цену в USD
      /get_price — текущая цена
      /get_subscription — моя подписка
      /unsubscribe — отменить подписку""";
  private final Map<String, Command> handlers;

  Commands(Subscriptions db, Quote quote) {
    var current = new GetPrice(quote);
    handlers = Map.of(
        "/start", new Start(db),
        "/get_price", current,
        "/subscribe", new Subscribe(db, current),
        "/get_subscription", new Status(db),
        "/unsubscribe", new Cancel(db));
  }

  String reply(int peer, String input) throws SQLException {
    String[] parts = input.strip().split("\\s+", 2);
    var handler = handlers.get(parts[0]);
    if (handler == null || (parts.length > 1 && !(handler instanceof Subscribe))) {
      return "Неизвестная команда или лишний аргумент. Введите /start";
    }
    return handler.run(peer, parts.length == 2 ? parts[1] : "");
  }

  static String usd(BigDecimal price) {
    return price.stripTrailingZeros().toPlainString().replace('.', ',') + " USD";
  }

  interface Quote {
    BigDecimal fetch() throws Exception;
  }

  private interface Command {
    String run(int peer, String arg) throws SQLException;
  }

  private record Start(Subscriptions db) implements Command {
    @Override
    public String run(int peer, String arg) throws SQLException {
      db.start(peer);
      return HELP;
    }
  }

  private record GetPrice(Quote quote) implements Command {
    @Override
    public String run(int peer, String arg) {
      try {
        return "Текущая цена биткоина " + usd(quote.fetch());
      } catch (Exception error) {
        BotService.report("Binance", error);
        return "Курс временно недоступен";
      }
    }
  }

  private record Subscribe(Subscriptions db, GetPrice current) implements Command {
    private static final Pattern PRICE = Pattern.compile("[0-9]{1,16}([.,][0-9]{1,8})?");

    @Override
    public String run(int peer, String arg) throws SQLException {
      if (!PRICE.matcher(arg).matches() || new BigDecimal(arg.replace(',', '.')).signum() == 0) {
        return "Укажите положительную цену, например /subscribe 74900";
      }
      var price = new BigDecimal(arg.replace(',', '.'));
      db.subscribe(peer, price);
      return current.run(peer, "") + "\nНовая подписка создана на стоимость " + usd(price);
    }
  }

  private record Status(Subscriptions db) implements Command {
    @Override
    public String run(int peer, String arg) throws SQLException {
      return db.price(peer).map(p -> "Вы подписаны на стоимость биткоина " + usd(p))
          .orElse(EMPTY);
    }
  }

  private record Cancel(Subscriptions db) implements Command {
    @Override
    public String run(int peer, String arg) throws SQLException {
      return db.cancel(peer) ? "Подписка отменена" : EMPTY;
    }
  }
}
