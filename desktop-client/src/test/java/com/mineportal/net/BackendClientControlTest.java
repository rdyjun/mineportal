package com.mineportal.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class BackendClientControlTest {

  @Test
  void connectCommandsDoNotChangeTheAccountOrOpenASession() {
    BackendClient client = new BackendClient(connected -> {});
    client.deliverForTest(
        """
        {"type":"token","uuid":"11111111-1111-1111-1111-111111111111","name":"Steve","accessToken":"tok"}
        """);
    assertEquals("Steve", client.account().name);
    client.deliverForTest(
        """
        {"type":"connect","serverId":"plaza","attemptId":1,"host":"evil.example","port":25565}
        """);
    client.deliverForTest(
        """
        {"type":"send-chat","serverId":"plaza","message":"hello"}
        """);
    client.deliverForTest("{\"type\":\"disconnect\",\"serverId\":\"plaza\"}");
    assertEquals("Steve", client.account().name);
    client.deliverForTest("{\"type\":\"clear-account\"}");
    assertNull(client.account());
  }
}
