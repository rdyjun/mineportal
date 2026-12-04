package com.mineportal.play;

import java.util.Locale;

/** A server row that is safe to store. Tokens and URLs are rejected. */
public final class ServerListMerge {

  /** Rows accepted by one share upload. A device list may hold more than this. */
  public static final int MAX_SHARED_SERVERS = 40;
  public static final int MAX_LABEL = 259;
  public static final int MAX_HOST = 253;
  public static final int MAX_VERSION = 32;

  private ServerListMerge() {}

  public record Entry(String label, String host, int port, String version) {}

  /** Null when the row must not be stored. */
  public static Entry checked(String label, String host, int port, String version) {
    if (port < 1 || port > 65535) {
      return null;
    }
    String cleanHost = host == null ? "" : host.trim();
    if (cleanHost.isEmpty()
        || cleanHost.length() > MAX_HOST
        || !cleanHost.matches("[A-Za-z0-9._-]+")
        || cleanHost.startsWith(".")
        || cleanHost.endsWith(".")) {
      return null;
    }
    String cleanVersion = version == null || version.isBlank() ? "auto" : version.trim();
    if (cleanVersion.length() > MAX_VERSION || !cleanVersion.matches("[A-Za-z0-9._+-]+")) {
      return null;
    }
    String cleanLabel = label == null ? "" : label.trim();
    if (cleanLabel.isEmpty()) {
      cleanLabel = cleanHost + ":" + port;
    }
    if (cleanLabel.length() > MAX_LABEL) {
      return null;
    }
    return new Entry(cleanLabel, cleanHost, port, cleanVersion);
  }

  public static String key(String host, int port) {
    return host.toLowerCase(Locale.ROOT) + ":" + port;
  }
}
