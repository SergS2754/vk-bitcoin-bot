package com.skillbox.cryptobot;

interface Messenger {
  void send(int peer, String message) throws Exception;
}
