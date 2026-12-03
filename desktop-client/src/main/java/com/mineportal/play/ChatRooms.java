package com.mineportal.play;

import java.util.ArrayList;
import java.util.List;

/** Chat pane state shared with the website model: line cap, unread, and 1/2/4 slots. */
public final class ChatRooms {

  public static final int CHAT_LOG_LIMIT = 500;

  private ChatRooms() {}

  public static final class Room {
    private final List<String> lines = new ArrayList<>();
    private int unread;
    private boolean stickToBottom = true;

    public List<String> lines() {
      return List.copyOf(lines);
    }

    public int unread() {
      return unread;
    }

    public boolean stickToBottom() {
      return stickToBottom;
    }

    void apply(Room next) {
      lines.clear();
      lines.addAll(next.lines);
      unread = next.unread;
      stickToBottom = next.stickToBottom;
    }
  }

  public static final class Pushed {
    public final Room room;
    public final boolean follow;

    Pushed(Room room, boolean follow) {
      this.room = room;
      this.follow = follow;
    }
  }

  public static Pushed pushLine(Room room, String line, boolean visible, int limit) {
    Room next = copy(room);
    next.lines.add(line);
    if (next.lines.size() > limit) {
      next.lines.subList(0, next.lines.size() - limit).clear();
    }
    if (visible && room.stickToBottom) {
      next.unread = 0;
      return new Pushed(next, true);
    }
    next.unread = room.unread + 1;
    return new Pushed(next, false);
  }

  public static Room noteScroll(Room room, boolean nearBottom) {
    Room next = copy(room);
    next.stickToBottom = nearBottom;
    if (nearBottom) {
      next.unread = 0;
    }
    return next;
  }

  public static int layoutCount(int requested, boolean narrow) {
    if (narrow) {
      return 1;
    }
    return requested == 2 || requested == 4 ? requested : 1;
  }

  public static List<String> slotsForLayout(List<String> memory, int count) {
    List<String> next = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (int i = 0; i < count; i++) {
      String id = i < memory.size() ? memory.get(i) : null;
      if (id != null && seen.contains(id)) {
        next.add(null);
      } else {
        if (id != null) {
          seen.add(id);
        }
        next.add(id);
      }
    }
    return next;
  }

  private static Room copy(Room room) {
    Room next = new Room();
    next.lines.addAll(room.lines);
    next.unread = room.unread;
    next.stickToBottom = room.stickToBottom;
    return next;
  }
}
