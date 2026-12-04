package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SocketAttemptsTest {

  @Test
  void theCurrentAttemptOwnsTheServerAndAStaleDropDoesNotRemoveIt() {
    SocketAttempts attempts = new SocketAttempts();
    int first = attempts.begin("plaza");
    assertTrue(attempts.owns("plaza", first));

    int second = attempts.begin("plaza");
    assertTrue(attempts.owns("plaza", second));
    assertFalse(attempts.owns("plaza", first));
    assertFalse(attempts.drop("plaza", first));
    assertTrue(attempts.owns("plaza", second));

    assertTrue(attempts.drop("plaza", second));
    assertFalse(attempts.owns("plaza", second));
  }

  @Test
  void clearCancelsTheAttemptSoALateCallbackDoesNotOwnIt() {
    SocketAttempts attempts = new SocketAttempts();
    int token = attempts.begin("plaza");
    attempts.clear("plaza");
    assertFalse(attempts.owns("plaza", token));
    assertFalse(attempts.drop("plaza", token));
  }
}
