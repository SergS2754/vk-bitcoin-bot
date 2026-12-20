package com.skillbox.cryptobot;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vk.api.sdk.client.VkApiClient;
import com.vk.api.sdk.client.actors.GroupActor;
import com.vk.api.sdk.httpclient.HttpTransportClient;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

final class Api implements Messenger, Commands.Quote {
  private final HttpClient client = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(8)).build();
  private final VkApiClient vk = new VkApiClient(new HttpTransportClient());
  private final GroupActor actor;
  private final Long group;
  private final String priceUrl;

  Api(Properties config, String token, int groupId) {
    group = (long) groupId;
    actor = new GroupActor(group, token);
    priceUrl = config.getProperty("price.url");
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private JsonObject request(HttpRequest.Builder builder, int seconds) throws Exception {
    var request = builder.timeout(Duration.ofSeconds(seconds)).build();
    var response = client.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() != 200) {
      throw new IOException("HTTP " + response.statusCode());
    }
    return JsonParser.parseString(response.body()).getAsJsonObject();
  }

  @Override
  public BigDecimal fetch() throws Exception {
    var data = request(HttpRequest.newBuilder(URI.create(priceUrl)), 10);
    var value = data.get("price").getAsBigDecimal();
    if (value.signum() <= 0) {
      throw new IOException("Invalid quote");
    }
    return value;
  }

  @Override
  public void send(int peer, String message) throws Exception {
    int id = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
    String result = vk.messages().sendUserIds(actor)
        .peerId((long) peer)
        .message(message)
        .dontParseLinks(true)
        .randomId(id)
        .executeAsString();
    var response = JsonParser.parseString(result).getAsJsonObject();
    if (!response.has("response")) {
      throw new IOException("VK " + response.getAsJsonObject("error").get("error_code").getAsInt());
    }
  }

  void listen(Commands commands) throws Exception {
    var server = vk.groups().getLongPollServer(actor, group).execute();
    String url = server.getServer() + "?act=a_check&wait=25&key="
        + encode(server.getKey()) + "&ts=";
    String ts = server.getTs();
    while (!Thread.currentThread().isInterrupted()) {
      var data = request(HttpRequest.newBuilder(URI.create(url + encode(ts))), 35);
      if (data.has("failed") && data.get("failed").getAsInt() != 1) {
        return;
      }
      ts = data.get("ts").getAsString();
      if (data.has("updates")) {
        data.getAsJsonArray("updates").forEach(event -> handle(commands, event.getAsJsonObject()));
      }
    }
  }

  private void handle(Commands commands, JsonObject event) {
    try {
      if (!"message_new".equals(event.get("type").getAsString())) {
        return;
      }
      var message = event.getAsJsonObject("object").getAsJsonObject("message");
      int peer = message.get("peer_id").getAsInt();
      if (peer != message.get("from_id").getAsInt()) {
        return;
      }
      String reply;
      try {
        reply = commands.reply(peer, message.get("text").getAsString());
      } catch (java.sql.SQLException failure) {
        BotService.report("Database", failure);
        reply = "База данных временно недоступна. Повторите команду позже.";
      }
      send(peer, reply);
    } catch (Exception error) {
      BotService.report("Message", error);
    }
  }
}
