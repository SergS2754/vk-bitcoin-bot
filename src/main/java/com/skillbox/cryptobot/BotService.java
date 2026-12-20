package com.skillbox.cryptobot;

import java.util.Objects;

final class BotService {
  private BotService() {}

  static String env(String name) {
    return Objects.requireNonNull(System.getenv(name), "Missing " + name);
  }

  static void check(Subscriptions db, Commands.Quote quote, Messenger messenger) {
    try {
      var price = quote.fetch();
      db.due(price).forEach(peer -> {
        try {
          db.notifyIfDue(peer, price, messenger);
        } catch (Exception error) {
          report("Notification", error);
        }
      });
    } catch (Exception error) {
      report("Price check", error);
    }
  }

  static void report(String source, Exception error) {
    if (error instanceof InterruptedException) {
      Thread.currentThread().interrupt();
    }
    String detail = error instanceof java.io.IOException
        && String.valueOf(error.getMessage()).matches("(VK|HTTP) [0-9]+")
        ? error.getMessage() : error.getClass().getSimpleName();
    System.err.println(source + ": " + detail);
  }
}
