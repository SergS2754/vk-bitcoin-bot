package com.skillbox.cryptobot;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

record Subscriptions(String url, String user, String password, int delay) {
  private Connection open() throws SQLException {
    return DriverManager.getConnection(url, user, password);
  }

  void init() throws SQLException {
    update("""
        CREATE TABLE IF NOT EXISTS subscribers (
          id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
          peer_id integer UNIQUE NOT NULL,
          price numeric(24,8) CHECK (price > 0),
          next_alert timestamptz,
          CHECK ((price IS NULL) = (next_alert IS NULL))
        )
        """);
  }

  void start(int peer) throws SQLException {
    update("INSERT INTO subscribers(peer_id) VALUES (?) ON CONFLICT DO NOTHING", peer);
  }

  void subscribe(int peer, BigDecimal price) throws SQLException {
    update("""
        INSERT INTO subscribers(peer_id, price, next_alert)
        VALUES (?, ?, clock_timestamp() + ? * interval '1 second')
        ON CONFLICT(peer_id) DO UPDATE SET price = excluded.price,
          next_alert = clock_timestamp() + ? * interval '1 second'
        """, peer, price, delay, delay);
  }

  boolean cancel(int peer) throws SQLException {
    return update("""
        UPDATE subscribers SET price = NULL, next_alert = NULL
        WHERE peer_id = ? AND price IS NOT NULL
        """, peer) > 0;
  }

  Optional<BigDecimal> price(int peer) throws SQLException {
    try (var db = open();
        var query = db.prepareStatement("SELECT price FROM subscribers WHERE peer_id = ?")) {
      query.setInt(1, peer);
      try (var rows = query.executeQuery()) {
        return rows.next() ? Optional.ofNullable(rows.getBigDecimal(1)) : Optional.empty();
      }
    }
  }

  List<Integer> due(BigDecimal price) throws SQLException {
    var peers = new ArrayList<Integer>();
    try (var db = open();
        var query = db.prepareStatement("""
            SELECT peer_id FROM subscribers WHERE price > ? AND next_alert <= now()
            """)) {
      query.setBigDecimal(1, price);
      try (var rows = query.executeQuery()) {
        while (rows.next()) {
          peers.add(rows.getInt(1));
        }
      }
    }
    return peers;
  }

  void notifyIfDue(int peer, BigDecimal price, Messenger messenger) throws Exception {
    try (var db = open()) {
      db.setAutoCommit(false);
      try (var lock = db.prepareStatement("""
          SELECT peer_id FROM subscribers
          WHERE peer_id = ? AND price > ? AND next_alert <= now() FOR UPDATE SKIP LOCKED
          """)) {
        lock.setInt(1, peer);
        lock.setBigDecimal(2, price);
        try (var rows = lock.executeQuery()) {
          if (rows.next()) {
            messenger.send(peer, "Пора покупать, стоимость биткоина " + Commands.usd(price));
            postpone(db, peer);
          }
        }
        db.commit();
      } catch (Exception failure) {
        db.rollback();
        throw failure;
      }
    }
  }

  private void postpone(Connection db, int peer) throws SQLException {
    try (var query = db.prepareStatement("""
        UPDATE subscribers SET next_alert = clock_timestamp() + ? * interval '1 second'
        WHERE peer_id = ?
        """)) {
      query.setInt(1, delay);
      query.setInt(2, peer);
      query.executeUpdate();
    }
  }

  private int update(String sql, Object... args) throws SQLException {
    try (var db = open(); PreparedStatement query = db.prepareStatement(sql)) {
      for (int i = 0; i < args.length; i++) {
        query.setObject(i + 1, args[i]);
      }
      return query.executeUpdate();
    }
  }
}
