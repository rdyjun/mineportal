package com.mineportal.server.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mineportal.server.account.AccountSessionManager;
import com.mineportal.server.account.AccountState;
import com.mineportal.server.account.Profile;
import com.mineportal.server.desktop.DesktopConnectionManager;
import com.mineportal.server.servers.ServerRegistry;
import com.mineportal.server.servers.ServersController;
import com.mineportal.server.servers.TrialServerAllowlist;
import com.mineportal.server.servers.TrialServerCatalog;
import com.mineportal.server.servers.TrialServerDenial;
import com.mineportal.server.status.PingService;
import com.mineportal.server.ws.EventBroadcaster;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.raphimc.minecraftauth.step.java.StepMCProfile;
import net.raphimc.minecraftauth.step.java.StepMCToken;
import net.raphimc.minecraftauth.step.java.session.StepFullJavaSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Uses the real relay, allowlist, and Minecraft connector. Listening sockets record the only ports
 * that receive a TCP connection.
 */
class TrialRelaySecurityTest {

  private final Map<ServerSocket, AtomicInteger> accepts = new ConcurrentHashMap<>();
  private ServerSocket honeypot;
  private ServerSocket plaza;
  private ServerSocket survival;
  private ServerSocket wild;
  private ServerSocket minigame;
  private MockMvc mvc;

  @BeforeEach
  void setup() throws Exception {
    honeypot = sink();
    plaza = sink();
    survival = sink();
    wild = sink();
    minigame = sink();
    String configured =
        "plaza=localhost:"
            + plaza.getLocalPort()
            + ",survival=localhost:"
            + survival.getLocalPort()
            + ",wild=localhost:"
            + wild.getLocalPort()
            + ",minigame=localhost:"
            + minigame.getLocalPort();
    mvc = stack(configured, Set.of("localhost"), "sid-live");
  }

  @AfterEach
  void closeSinks() throws Exception {
    for (ServerSocket socket : new ServerSocket[] {honeypot, plaza, survival, wild, minigame}) {
      if (socket != null) {
        socket.close();
      }
    }
  }

  @Test
  void eachDemoKeyOpensOnlyItsConfiguredPort() throws Exception {
    postKey("plaza", "{\"key\":\"plaza\"}", 200);
    postKey("survival", "{\"key\":\"SURVIVAL\"}", 200);
    postKey("WILD", "{\"key\":\"wild\"}", 200);
    postKey("Minigame", "{\"key\":\"minigame\"}", 200);
    Thread.sleep(500);

    assertTrue(accepted(plaza) >= 1);
    assertTrue(accepted(survival) >= 1);
    assertTrue(accepted(wild) >= 1);
    assertTrue(accepted(minigame) >= 1);
    assertEquals(0, accepted(honeypot));
  }

  @Test
  void hostilePayloadsStayOffTheHoneypot() throws Exception {
    int plazaBefore = accepted(plaza);
    postRaw("/api/servers/nope/connect", null, 403);
    postRaw("/api/servers/plaza/connect", "{\"key\":\"survival\"}", 403);
    postRaw("/api/servers/plaza/connect", "{\"key\":\"plaza\",\"host\":\"127.0.0.1\"}", 400);
    postRaw(
        "/api/servers/plaza/connect",
        "{\"key\":\"plaza\",\"port\":" + honeypot.getLocalPort() + "}",
        400);
    postRaw("/api/servers/plaza%00.evil/connect", "{\"key\":\"plaza\"}", 403);
    assertEquals(plazaBefore, accepted(plaza));
    assertEquals(0, accepted(honeypot));
  }

  @Test
  void extraFieldsAndQueryStringsCannotRedirectTheSocket() throws Exception {
    postRaw("/api/servers/plaza/connect", "{\"key\":\"\"}", 200);
    postRaw("/api/servers/plaza/connect", "{\"key\":null}", 200);
    postRaw(
        "/api/servers/plaza/connect",
        "{\"key\":\"plaza\",\"address\":\"127.0.0.1:"
            + honeypot.getLocalPort()
            + "\",\"version\":\"evil\"}",
        200);
    postRaw(
        "/api/servers/plaza/connect?host=127.0.0.1&port=" + honeypot.getLocalPort(),
        "{\"key\":\"plaza\"}",
        200);
    Thread.sleep(400);
    assertTrue(accepted(plaza) >= 1);
    assertEquals(0, accepted(honeypot));
    assertEquals(0, accepted(survival));
  }

  @Test
  void privateAllowlistAddressIsNotDialed() throws Exception {
    ServerSocket loopback = sink();
    try {
      MockMvc privateMvc =
          stack("plaza=127.0.0.1:" + loopback.getLocalPort(), Set.of(), "sid-private");
      privateMvc
          .perform(post("/api/servers/plaza/connect").requestAttr("sid", "sid-private"))
          .andExpect(status().isBadRequest());
      Thread.sleep(300);
      assertEquals(0, accepted(loopback));
    } finally {
      loopback.close();
    }
  }

  @Test
  void metadataAddressInTheAllowlistIsNotDialed() throws Exception {
    MockMvc metadataMvc = stack("plaza=169.254.169.254:80", Set.of(), "sid-meta");
    metadataMvc
        .perform(
            post("/api/servers/plaza/connect")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"plaza\",\"host\":\"169.254.169.254\",\"port\":80}")
                .requestAttr("sid", "sid-meta"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("trial-target-rejected"));
    metadataMvc
        .perform(post("/api/servers/plaza/connect").requestAttr("sid", "sid-meta"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void trialResponsesDoNotContainTheConfiguredAddress() throws Exception {
    String list =
        mvc.perform(get("/api/servers/trial").requestAttr("sid", "sid-live"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].key").value("plaza"))
            .andExpect(jsonPath("$[0].host").doesNotExist())
            .andExpect(jsonPath("$[0].port").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertFalse(list.contains("localhost"));
    assertFalse(list.contains(String.valueOf(plaza.getLocalPort())));

    String one =
        mvc.perform(get("/api/servers/plaza").requestAttr("sid", "sid-live"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.host").doesNotExist())
            .andExpect(jsonPath("$.port").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertFalse(one.contains("localhost"));
    assertFalse(one.contains(String.valueOf(plaza.getLocalPort())));
  }

  @Test
  void rapidRepeatsDoNotFanOut() throws Exception {
    for (int i = 0; i < 20; i++) {
      postKey("plaza", "{\"key\":\"plaza\"}", 200);
    }
    Thread.sleep(400);
    assertTrue(accepted(plaza) >= 1);
    assertTrue(accepted(plaza) < 20);
    assertEquals(0, accepted(honeypot));
  }

  private MockMvc stack(String configured, Set<String> internalHosts, String sid) {
    TrialServerAllowlist allowlist = new TrialServerAllowlist(configured);
    PingService ping = new PingService(internalHosts);
    TrialServerCatalog catalog = new TrialServerCatalog(allowlist, ping);
    ServerRegistry registry = new ServerRegistry(catalog);
    AccountSessionManager accounts = new AccountSessionManager(event -> {}, 60_000);
    AccountState state = accounts.get(sid);
    state.status = "logged-in";
    state.profile = new Profile("user-" + sid, "Tester");
    state.fullSession = session();
    DesktopConnectionManager desktop = new DesktopConnectionManager();
    EventBroadcaster broadcaster = new EventBroadcaster(registry, accounts, desktop);
    ConnectionController controller =
        new ConnectionController(
            registry,
            broadcaster,
            accounts,
            new McConnectionManager(broadcaster, allowlist),
            ping,
            desktop,
            allowlist);
    return MockMvcBuilders.standaloneSetup(controller, new ServersController(registry, accounts))
        .build();
  }

  private void postKey(String pathKey, String body, int expected) throws Exception {
    postRaw("/api/servers/" + pathKey + "/connect", body, expected);
  }

  private void postRaw(String path, String body, int expected) throws Exception {
    MockHttpServletRequestBuilder request = post(path).requestAttr("sid", "sid-live");
    if (body != null) {
      request = request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    ResultActions result = mvc.perform(request);
    if (expected == 403) {
      result
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value(TrialServerDenial.CODE));
    } else {
      result.andExpect(status().is(expected));
    }
  }

  private static StepFullJavaSession.FullJavaSession session() {
    UUID id = UUID.fromString("11111111-1111-1111-1111-111111111111");
    StepMCToken.MCToken token =
        new StepMCToken.MCToken(
            "dummy-access-token", "Bearer", System.currentTimeMillis() + 60_000, null);
    StepMCProfile.MCProfile profile = new StepMCProfile.MCProfile(id, "Tester", null, token);
    return new StepFullJavaSession.FullJavaSession(profile, null);
  }

  private ServerSocket sink() throws Exception {
    AtomicInteger count = new AtomicInteger();
    ServerSocket socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
    accepts.put(socket, count);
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
            "trial-sink");
    thread.setDaemon(true);
    thread.start();
    return socket;
  }

  private int accepted(ServerSocket socket) {
    AtomicInteger count = accepts.get(socket);
    return count == null ? 0 : count.get();
  }
}
