package com.mineportal.protocol;

import java.util.Locale;

/**
 * Closed set of demo worlds the web relay and the desktop app both know. The wire value is the
 * only identifier a browser may send. Addresses stay in server or app configuration.
 */
public enum DemoServerKey {
  PLAZA("plaza", "광장"),
  SURVIVAL("survival", "생존"),
  WILD("wild", "야생"),
  MINIGAME("minigame", "미니게임");

  private final String wire;
  private final String label;

  DemoServerKey(String wire, String label) {
    this.wire = wire;
    this.label = label;
  }

  public String wire() {
    return wire;
  }

  public String label() {
    return label;
  }

  /** Null when {@code raw} is not one of the four wire values. */
  public static DemoServerKey fromWire(String raw) {
    if (raw == null) {
      return null;
    }
    String text = raw.trim().toLowerCase(Locale.ROOT);
    for (DemoServerKey key : values()) {
      if (key.wire.equals(text)) {
        return key;
      }
    }
    return null;
  }
}
