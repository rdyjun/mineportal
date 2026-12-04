package com.mineportal.play;

/**
 * Opens a Minecraft session on this machine. Implementations must not send the socket through
 * MinePortal.
 */
public interface DirectConnector {

  void connect(String serverId, String host, int port, Listener listener);

  void disconnect(String serverId);

  void disconnectAll();

  void chat(String serverId, String message);

  interface Listener {
    void connected();

    void chat(String line);

    void disconnected(String reason);

    /** False when this attempt's generation was cancelled. The socket must close. */
    default boolean accept() {
      return true;
    }
  }
}
