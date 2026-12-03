package com.mineportal.play;

import java.security.SecureRandom;

/**
 * Transfer code for a server list. Twelve Crockford base32 characters (60 bits). The alphabet has
 * 32 symbols and 256 is divisible by 32, so taking a random byte modulo 32 has no bias. Shown in
 * groups of four so it can be read aloud. I, L, and O are accepted as 1 and 0.
 */
public final class ShareCode {

  public static final int LENGTH = 12;
  static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

  private ShareCode() {}

  public static String generate(SecureRandom random) {
    byte[] bytes = new byte[LENGTH];
    random.nextBytes(bytes);
    char[] raw = new char[LENGTH];
    for (int i = 0; i < LENGTH; i++) {
      raw[i] = ALPHABET.charAt((bytes[i] & 0xff) % ALPHABET.length());
    }
    return format(new String(raw));
  }

  /** Canonical 12-character form, or null when the text is not a code. */
  public static String canonical(String typed) {
    if (typed == null) {
      return null;
    }
    StringBuilder builder = new StringBuilder(LENGTH);
    for (int i = 0; i < typed.length(); i++) {
      char symbol = Character.toUpperCase(typed.charAt(i));
      if (symbol == '-' || symbol == ' ' || symbol == '\t') {
        continue;
      }
      if (symbol == 'I' || symbol == 'L') {
        symbol = '1';
      } else if (symbol == 'O') {
        symbol = '0';
      }
      if (ALPHABET.indexOf(symbol) < 0) {
        return null;
      }
      builder.append(symbol);
      if (builder.length() > LENGTH) {
        return null;
      }
    }
    if (builder.length() != LENGTH) {
      return null;
    }
    return builder.toString();
  }

  public static String format(String canonical) {
    return canonical.substring(0, 4)
        + "-"
        + canonical.substring(4, 8)
        + "-"
        + canonical.substring(8, 12);
  }
}
