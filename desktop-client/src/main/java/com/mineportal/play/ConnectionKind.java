package com.mineportal.play;

/**
 * Same connection pill the website uses. Online/offline is a separate value and is not decided
 * here.
 */
public final class ConnectionKind {

  private ConnectionKind() {}

  public static String of(String status, String phase, boolean connected) {
    String normalized = status == null ? "" : status.trim().toLowerCase(java.util.Locale.ROOT);
    if (connected || "connected".equals(normalized)) {
      return "connected";
    }
    if ("reconnecting".equals(normalized) || normalized.startsWith("reconnecting")) {
      return "reconnecting";
    }
    if ("connecting".equals(normalized) || ("active".equals(phase) && !connected)) {
      return "connecting";
    }
    if (normalized.isEmpty() || "idle".equals(normalized)) {
      return null;
    }
    if ("error".equals(normalized)
        || normalized.startsWith("error:")
        || normalized.startsWith("connection failed")
        || normalized.contains("failed")) {
      return "error";
    }
    return "disconnected";
  }
}
