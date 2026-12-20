package com.skillbox.cryptobot;

import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
final class CryptoBot implements ApplicationRunner {
  private final Api api;
  private final Subscriptions db;

  CryptoBot(@Value("${notification.seconds}") int delay, @Value("${price.url}") String url)
      throws Exception {
    if (delay < 600) {
      throw new IllegalArgumentException("notification.seconds must be at least 600");
    }
    var config = new Properties();
    config.setProperty("price.url", url);
    api = new Api(config,
        BotService.env("VK_TOKEN"), Integer.parseInt(BotService.env("VK_GROUP_ID")));
    db = new Subscriptions(
        BotService.env("DB_URL"), BotService.env("DB_USER"), BotService.env("DB_PASSWORD"), delay);
    db.init();
  }

  @Override
  public void run(ApplicationArguments args) throws InterruptedException {
    listen(api, new Commands(db, api));
  }

  static void listen(Api api, Commands commands) throws InterruptedException {
    while (!Thread.currentThread().isInterrupted()) {
      try {
        api.listen(commands);
      } catch (Exception error) {
        BotService.report("VK Long Poll", error);
      }
      Thread.sleep(3000);
    }
  }

  @Scheduled(fixedRateString = "${poll.seconds}", timeUnit = java.util.concurrent.TimeUnit.SECONDS)
  void notifySubscribers() {
    BotService.check(db, api, api);
  }
}
