package com.mineportal.play;

/**
 * Limits the desktop model, the phone, and the web chat route share. The share upload cap is
 * {@link ServerListMerge#MAX_SHARED_SERVERS}. A device list is not limited to that count.
 */
public final class PlayLimits {

  public static final int MAX_CHAT = 256;

  private PlayLimits() {}
}
