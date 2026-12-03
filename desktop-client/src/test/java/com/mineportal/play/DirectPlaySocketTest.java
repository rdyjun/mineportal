package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mineportal.auth.Account;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The desktop connector opens the Minecraft port on this machine and no other port. */
class DirectPlaySocketTest {

  @Test
  void demoAndRealConnectsReachOnlyTheRequestedPort() throws Exception {
    Account account = new Account(UUID.randomUUID(), "Tester", "dummy-token", null);
    LocalMinecraftConnector connector = new LocalMinecraftConnector(() -> account);
    try (ServerSocket demo = listen();
        ServerSocket real = listen();
        ServerSocket backend = listen()) {
      AtomicInteger demoAccepts = count(demo);
      AtomicInteger realAccepts = count(real);
      AtomicInteger backendAccepts = count(backend);

      connector.connect("plaza", "127.0.0.1", demo.getLocalPort(), ignore());
      connector.connect("real", "127.0.0.1", real.getLocalPort(), ignore());
      Thread.sleep(1500);

      assertTrue(demoAccepts.get() >= 1);
      assertTrue(realAccepts.get() >= 1);
      assertEquals(0, backendAccepts.get());
      connector.disconnectAll();
    }
  }

  private static DirectConnector.Listener ignore() {
    return new DirectConnector.Listener() {
      @Override
      public void connected() {
        // The socket test only checks which port accepted the TCP connection.
      }

      @Override
      public void chat(String line) {
        // No chat is expected from a sink that closes immediately.
      }

      @Override
      public void disconnected(String reason) {
        // A sink that does not speak Minecraft disconnects the attempt.
      }
    };
  }

  private static ServerSocket listen() throws Exception {
    return new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
  }

  private static AtomicInteger count(ServerSocket socket) {
    AtomicInteger count = new AtomicInteger();
    Thread thread =
        new Thread(
            () -> {
              while (!socket.isClosed()) {
                try {
                  Socket client = socket.accept();
                  count.incrementAndGet();
                  client.close();
                } catch (Exception closed) {
                  return;
                }
              }
            },
            "direct-play-sink");
    thread.setDaemon(true);
    thread.start();
    return count;
  }
}
