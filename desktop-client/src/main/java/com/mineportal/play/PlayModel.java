package com.mineportal.play;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server list, chat rooms, split layout, and direct Minecraft sessions. No UI toolkit and no
 * backend hop: a later desktop or mobile shell can drive this same model.
 */
public final class PlayModel {

  public enum Change {
    STRUCTURE,
    STATUS,
    CHAT
  }

  /** Home shows trial and multi together. Trial does not need an account. Multi does. */
  public enum Place {
    HOME,
    TRIAL,
    MULTI
  }

  public interface Listener {
    void changed(Change change, String serverId);
  }

  public interface Reachability {
    boolean online(String host, int port);
  }

  private final ServerListStore store;
  private final DirectConnector connector;
  private final Object lock = new Object();
  private final Map<String, PlayServer> servers = new LinkedHashMap<>();
  private final Map<String, ChatRooms.Room> rooms = new LinkedHashMap<>();
  private final Map<String, Link> links = new LinkedHashMap<>();
  private final List<String> memory = new ArrayList<>(Arrays.asList(null, null, null, null));
  private List<String> slots = new ArrayList<>(Arrays.asList((String) null));
  private int requestedLayout = 1;
  private boolean narrow;
  private int focused;
  private Place place = Place.HOME;
  private boolean signedIn;
  private boolean loginGate;
  private Listener listener = (change, id) -> {};

  public PlayModel(DemoCatalog demos, ServerListStore store, DirectConnector connector) {
    this.store = store;
    this.connector = connector;
    for (PlayServer server : demos.servers()) {
      remember(server);
    }
    for (PlayServer server : store.load()) {
      remember(server);
    }
  }

  public void setListener(Listener listener) {
    this.listener = listener == null ? (change, id) -> {} : listener;
  }

  public Place place() {
    synchronized (lock) {
      return place;
    }
  }

  public boolean signedIn() {
    synchronized (lock) {
      return signedIn;
    }
  }

  public boolean loginGate() {
    synchronized (lock) {
      return loginGate;
    }
  }

  public void showHome() {
    synchronized (lock) {
      place = Place.HOME;
      loginGate = false;
    }
    emit(Change.STRUCTURE, null);
  }

  public void enterTrial() {
    synchronized (lock) {
      place = Place.TRIAL;
      loginGate = false;
      hideSlotsFromOtherPlace();
    }
    emit(Change.STRUCTURE, null);
  }

  /** Opens multi, or asks for login and continues into multi once the account arrives. */
  public void enterMulti() {
    synchronized (lock) {
      if (!signedIn) {
        loginGate = true;
        place = Place.HOME;
      } else {
        loginGate = false;
        place = Place.MULTI;
        hideSlotsFromOtherPlace();
      }
    }
    emit(Change.STRUCTURE, null);
  }

  public void setSignedIn(boolean signedIn) {
    synchronized (lock) {
      this.signedIn = signedIn;
      if (signedIn && loginGate) {
        loginGate = false;
        place = Place.MULTI;
        hideSlotsFromOtherPlace();
      } else if (!signedIn && place == Place.MULTI) {
        place = Place.HOME;
        loginGate = false;
      }
    }
    emit(Change.STRUCTURE, null);
  }

  public List<PlayServer> visibleServers() {
    synchronized (lock) {
      List<PlayServer> shown = new ArrayList<>();
      for (PlayServer server : servers.values()) {
        if (place == Place.TRIAL && server.demo()) {
          shown.add(server);
        } else if (place == Place.MULTI && !server.demo()) {
          shown.add(server);
        }
      }
      return List.copyOf(shown);
    }
  }

  public int realCount() {
    synchronized (lock) {
      return realServers().size();
    }
  }

  public List<ServerListMerge.Entry> realEntries() {
    synchronized (lock) {
      List<ServerListMerge.Entry> entries = new ArrayList<>();
      for (PlayServer server : realServers()) {
        entries.add(
            new ServerListMerge.Entry(
                server.label(), server.host(), server.port(), server.version()));
      }
      return List.copyOf(entries);
    }
  }

  public LocalServerList.Outcome mergeImported(List<ServerListMerge.Entry> incoming) {
    List<String> removed;
    LocalServerList.Outcome outcome;
    synchronized (lock) {
      outcome = LocalServerList.merge(new ArrayList<>(servers.values()), incoming);
      removed = installReal(outcome.servers());
    }
    for (String id : removed) {
      connector.disconnect(id);
    }
    emit(Change.STRUCTURE, null);
    return outcome;
  }

  public LocalServerList.Outcome replaceImported(List<ServerListMerge.Entry> incoming) {
    List<String> removed;
    LocalServerList.Outcome outcome;
    synchronized (lock) {
      outcome = LocalServerList.replace(incoming);
      removed = installReal(outcome.servers());
    }
    for (String id : removed) {
      connector.disconnect(id);
    }
    emit(Change.STRUCTURE, null);
    return outcome;
  }

  public List<PlayServer> servers() {
    synchronized (lock) {
      return List.copyOf(servers.values());
    }
  }

  public List<String> slots() {
    synchronized (lock) {
      return new ArrayList<>(slots);
    }
  }

  public int layout() {
    return ChatRooms.layoutCount(requestedLayout, narrow);
  }

  public int focused() {
    synchronized (lock) {
      return focused;
    }
  }

  public ChatRooms.Room room(String serverId) {
    synchronized (lock) {
      return rooms.get(serverId);
    }
  }

  public Link link(String serverId) {
    synchronized (lock) {
      Link link = links.get(serverId);
      return link == null ? null : link.copy();
    }
  }

  public void setNarrow(boolean narrow) {
    synchronized (lock) {
      if (this.narrow == narrow) {
        return;
      }
      this.narrow = narrow;
      applyLayout();
    }
    emit(Change.STRUCTURE, null);
  }

  public void setLayout(int requested) {
    synchronized (lock) {
      requestedLayout = requested;
      applyLayout();
    }
    emit(Change.STRUCTURE, null);
  }

  public void focus(int index) {
    synchronized (lock) {
      if (index < 0 || index >= slots.size()) {
        return;
      }
      focused = index;
    }
    emit(Change.STRUCTURE, null);
  }

  public void choose(String serverId) {
    synchronized (lock) {
      if (!servers.containsKey(serverId)) {
        return;
      }
      int existing = slots.indexOf(serverId);
      if (existing >= 0) {
        focused = existing;
      } else {
        int index = focused >= 0 && focused < slots.size() ? focused : 0;
        slots.set(index, serverId);
        focused = index;
        writeMemory();
      }
      ChatRooms.Room room = rooms.get(serverId);
      if (room != null) {
        room.apply(ChatRooms.noteScroll(room, true));
      }
    }
    emit(Change.STRUCTURE, serverId);
  }

  public void addReal(String address, String version) {
    Parsed parsed = Parsed.of(address);
    String resolvedVersion = version == null || version.isBlank() ? "auto" : version.trim();
    if (parsed.host.isEmpty() || parsed.host.length() > 253 || resolvedVersion.length() > 64) {
      throw new IllegalArgumentException("host and version are required");
    }
    synchronized (lock) {
      for (PlayServer server : servers.values()) {
        if (server.host().equalsIgnoreCase(parsed.host) && server.port() == parsed.port) {
          throw new IllegalArgumentException("duplicate");
        }
      }
      String label = parsed.host + ":" + parsed.port;
      remember(
          new PlayServer(
              UUID.randomUUID().toString(),
              label,
              parsed.host,
              parsed.port,
              resolvedVersion,
              false));
      store.save(realServers());
    }
    emit(Change.STRUCTURE, null);
  }

  public void connect(String serverId) {
    PlayServer server;
    synchronized (lock) {
      server = servers.get(serverId);
      if (server == null) {
        return;
      }
      Link link = links.get(serverId);
      link.status = "connecting";
      link.phase = "active";
      link.connected = false;
    }
    emit(Change.STATUS, serverId);
    connector.connect(
        serverId,
        server.host(),
        server.port(),
        new DirectConnector.Listener() {
          @Override
          public void connected() {
            mark(serverId, "connected", "active", true, null);
          }

          @Override
          public void chat(String line) {
            append(serverId, line);
          }

          @Override
          public void disconnected(String reason) {
            mark(
                serverId,
                reason == null || reason.isBlank() ? "disconnected" : reason,
                "closed",
                false,
                reason);
          }
        });
  }

  public void disconnect(String serverId) {
    connector.disconnect(serverId);
    mark(serverId, "disconnected", "closed", false, null);
  }

  public void disconnectAll() {
    connector.disconnectAll();
    List<String> ids = new ArrayList<>();
    synchronized (lock) {
      for (Map.Entry<String, Link> entry : links.entrySet()) {
        Link link = entry.getValue();
        if (link.connected || "active".equals(link.phase)) {
          ids.add(entry.getKey());
        }
      }
    }
    for (String id : ids) {
      mark(id, "disconnected", "closed", false, null);
    }
  }

  public void sendChat(String serverId, String message) {
    if (message == null || message.isEmpty() || message.length() > 256) {
      return;
    }
    connector.chat(serverId, message);
  }

  public void noteStick(String serverId, boolean nearBottom) {
    synchronized (lock) {
      ChatRooms.Room room = rooms.get(serverId);
      if (room == null) {
        return;
      }
      room.apply(ChatRooms.noteScroll(room, nearBottom));
    }
    emit(Change.STATUS, serverId);
  }

  public void refreshOnline(Reachability reachability) {
    List<PlayServer> snapshot = servers();
    for (PlayServer server : snapshot) {
      boolean online;
      try {
        online = reachability.online(server.host(), server.port());
      } catch (RuntimeException ignored) {
        online = false;
      }
      boolean changed;
      synchronized (lock) {
        Link link = links.get(server.id());
        changed = link != null && (!link.onlineKnown || link.online != online);
        if (link != null) {
          link.online = online;
          link.onlineKnown = true;
        }
      }
      if (changed) {
        emit(Change.STATUS, server.id());
      }
    }
  }

  private void mark(
      String serverId, String status, String phase, boolean connected, String systemLine) {
    synchronized (lock) {
      Link link = links.get(serverId);
      if (link == null) {
        return;
      }
      link.status = status;
      link.phase = phase;
      link.connected = connected;
    }
    emit(Change.STATUS, serverId);
    if (systemLine != null && !systemLine.isBlank()) {
      append(serverId, systemLine);
    }
  }

  private void append(String serverId, String line) {
    synchronized (lock) {
      ChatRooms.Room room = rooms.get(serverId);
      if (room == null) {
        return;
      }
      boolean visible = slots.contains(serverId);
      room.apply(ChatRooms.pushLine(room, line, visible, ChatRooms.CHAT_LOG_LIMIT).room);
    }
    emit(Change.CHAT, serverId);
  }

  private void remember(PlayServer server) {
    servers.put(server.id(), server);
    rooms.putIfAbsent(server.id(), new ChatRooms.Room());
    links.putIfAbsent(server.id(), new Link());
  }

  private void hideSlotsFromOtherPlace() {
    for (int i = 0; i < slots.size(); i++) {
      PlayServer server = servers.get(slots.get(i));
      if (server == null) {
        continue;
      }
      boolean hidden =
          (place == Place.TRIAL && !server.demo()) || (place == Place.MULTI && server.demo());
      if (hidden) {
        slots.set(i, null);
      }
    }
  }

  private List<String> installReal(List<PlayServer> next) {
    Set<String> keep = new HashSet<>();
    for (PlayServer server : next) {
      keep.add(server.id());
    }
    List<String> removed = new ArrayList<>();
    for (PlayServer server : new ArrayList<>(servers.values())) {
      if (!server.demo() && !keep.contains(server.id())) {
        removed.add(server.id());
        servers.remove(server.id());
        rooms.remove(server.id());
        links.remove(server.id());
      }
    }
    for (int i = 0; i < slots.size(); i++) {
      if (removed.contains(slots.get(i))) {
        slots.set(i, null);
      }
    }
    for (int i = 0; i < memory.size(); i++) {
      if (removed.contains(memory.get(i))) {
        memory.set(i, null);
      }
    }
    for (PlayServer server : next) {
      if (!servers.containsKey(server.id())) {
        remember(server);
      }
    }
    store.save(realServers());
    return removed;
  }

  private List<PlayServer> realServers() {
    List<PlayServer> real = new ArrayList<>();
    for (PlayServer server : servers.values()) {
      if (!server.demo()) {
        real.add(server);
      }
    }
    return real;
  }

  private void applyLayout() {
    writeMemory();
    int count = ChatRooms.layoutCount(requestedLayout, narrow);
    slots = new ArrayList<>(ChatRooms.slotsForLayout(memory, count));
    if (focused >= slots.size()) {
      focused = 0;
    }
  }

  private void writeMemory() {
    for (int i = 0; i < slots.size() && i < memory.size(); i++) {
      memory.set(i, slots.get(i));
    }
  }

  private void emit(Change change, String serverId) {
    listener.changed(change, serverId);
  }

  public static final class Link {
    private String status = "idle";
    private String phase = "idle";
    private boolean connected;
    private boolean online;
    private boolean onlineKnown;

    public String status() {
      return status;
    }

    public String phase() {
      return phase;
    }

    public boolean connected() {
      return connected;
    }

    public boolean online() {
      return online;
    }

    public boolean onlineKnown() {
      return onlineKnown;
    }

    public String connectionKind() {
      return ConnectionKind.of(status, phase, connected);
    }

    private Link copy() {
      Link link = new Link();
      link.status = status;
      link.phase = phase;
      link.connected = connected;
      link.online = online;
      link.onlineKnown = onlineKnown;
      return link;
    }
  }

  private record Parsed(String host, int port) {
    static Parsed of(String raw) {
      String text = raw == null ? "" : raw.trim();
      int split = text.lastIndexOf(':');
      if (split <= 0) {
        return new Parsed(text, 25565);
      }
      try {
        int port = Integer.parseInt(text.substring(split + 1).trim());
        if (port < 1 || port > 65535) {
          return new Parsed(text, 25565);
        }
        return new Parsed(text.substring(0, split).trim(), port);
      } catch (NumberFormatException ignored) {
        return new Parsed(text, 25565);
      }
    }
  }
}
