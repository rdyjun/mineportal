package com.mineportal.play;

/** Host and port typed by a person. Invalid text is null, before a row is stored. */
public record ServerAddress(String host, int port) {

  public static ServerAddress parse(String raw) {
    String text = raw == null ? "" : raw.trim();
    if (text.isEmpty()) {
      return null;
    }
    int split = text.lastIndexOf(':');
    if (split <= 0) {
      return new ServerAddress(text, 25565);
    }
    String suffix = text.substring(split + 1).trim();
    if (suffix.isEmpty() || !suffix.chars().allMatch(Character::isDigit)) {
      return null;
    }
    try {
      int port = Integer.parseInt(suffix);
      if (port < 1 || port > 65535) {
        return null;
      }
      String host = text.substring(0, split).trim();
      return host.isEmpty() ? null : new ServerAddress(host, port);
    } catch (NumberFormatException ignored) {
      return null;
    }
  }
}
