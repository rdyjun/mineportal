package com.mineportal.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PlayCopyTest {

  @Test
  void addServerExplainsADuplicateAndABadAddress() {
    assertEquals("이미 있는 주소예요.", PlayPane.explainAdd(true, "duplicate"));
    assertEquals("주소 형식이 아니에요. 예: play.example.com:25565", PlayPane.explainAdd(true, "invalid"));
    assertEquals("That address is already in the list.", PlayPane.explainAdd(false, "duplicate"));
    assertEquals(
        "Use a host and optional port, such as play.example.com:25565.",
        PlayPane.explainAdd(false, "something else"));
  }
}
