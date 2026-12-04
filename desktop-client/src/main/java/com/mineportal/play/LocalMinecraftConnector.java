package com.mineportal.play;

import com.mineportal.auth.Account;
import com.mineportal.mc.ChatClient;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Minecraft protocol sessions owned by this process. The backend is not on the path. */
public final class LocalMinecraftConnector implements DirectConnector {

  private final Supplier<Account> accounts;
  private final Map<String, ChatClient> clients = new ConcurrentHashMap<>();
  private final SocketAttempts attempts = new SocketAttempts();

  public LocalMinecraftConnector(Supplier<Account> accounts) {
    this.accounts = accounts;
  }

  @Override
  public void connect(String serverId, String host, int port, Listener listener) {
    Account account = accounts.get();
    if (account == null) {
      listener.disconnected("Microsoft 로그인이 필요해요");
      return;
    }
    ChatClient previous = clients.remove(serverId);
    if (previous != null) {
      previous.disconnect();
    }
    int token = attempts.begin(serverId);
    AtomicReference<ChatClient> self = new AtomicReference<>();
    ChatClient client =
        new ChatClient(
            account,
            new ChatClient.Listener() {
              @Override
              public void onConnected() {
                if (!attempts.owns(serverId, token) || !listener.accept()) {
                  attempts.drop(serverId, token);
                  clients.remove(serverId, self.get());
                  self.get().disconnect();
                  return;
                }
                listener.connected();
              }

              @Override
              public void onChat(String line) {
                if (attempts.owns(serverId, token)) {
                  listener.chat(line);
                }
              }

              @Override
              public void onDisconnected(String reason) {
                clients.remove(serverId, self.get());
                if (attempts.owns(serverId, token)) {
                  listener.disconnected(reason == null ? "" : reason);
                }
              }
            });
    self.set(client);
    clients.put(serverId, client);
    try {
      client.connect(host, port, 0, -1);
    } catch (RuntimeException failure) {
      clients.remove(serverId, client);
      String reason = failure.getMessage();
      listener.disconnected(reason == null ? failure.getClass().getSimpleName() : reason);
    }
  }

  @Override
  public void disconnect(String serverId) {
    attempts.clear(serverId);
    ChatClient client = clients.remove(serverId);
    if (client != null) {
      client.disconnect();
    }
  }

  @Override
  public void disconnectAll() {
    attempts.clearAll();
    clients.values().forEach(ChatClient::disconnect);
    clients.clear();
  }

  @Override
  public void chat(String serverId, String message) {
    ChatClient client = clients.get(serverId);
    if (client != null) {
      client.sendChat(message);
    }
  }
}
