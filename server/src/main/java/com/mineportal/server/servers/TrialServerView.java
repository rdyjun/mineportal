package com.mineportal.server.servers;

/** 체험하기에 보여주는 제공 서버 한 줄. id와 key는 같은 닫힌 식별자다. 주소는 넣지 않는다. 브라우저는 이 키만 다시 보내고, 릴레이가 설정에서 주소를 고른다. */
public record TrialServerView(
    String id,
    String key,
    String version,
    String status,
    String phase,
    boolean connected,
    String displayName,
    String motd,
    boolean online,
    Integer playersOnline,
    Integer playersMax) {}
