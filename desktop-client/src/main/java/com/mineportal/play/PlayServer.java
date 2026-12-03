package com.mineportal.play;

/**
 * One row in the desktop server list. Demo rows use a closed key as {@code id}. Real rows are
 * stored on this PC.
 */
public record PlayServer(
    String id, String label, String host, int port, String version, boolean demo) {}
