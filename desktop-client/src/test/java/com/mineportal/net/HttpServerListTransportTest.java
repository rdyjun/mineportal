package com.mineportal.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mineportal.play.ServerListMerge;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class HttpServerListTransportTest {

  @Test
  void uploadSendsAddressesOnlyAndDownloadReadsThemBack() throws Exception {
    AtomicReference<String> body = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/server-lists",
        exchange -> {
          if ("POST".equals(exchange.getRequestMethod())) {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response =
                "{\"code\":\"7K2M-9Q4R-HX3P\",\"expiresAt\":\"2026-12-10T00:00:00Z\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(201, response.length);
            exchange.getResponseBody().write(response);
          } else {
            byte[] response =
                "{\"servers\":[{\"label\":\"Hive\",\"host\":\"play.example.com\",\"port\":25565,\"version\":\"auto\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
          }
          exchange.close();
        });
    server.start();
    try {
      HttpServerListTransport transport =
          new HttpServerListTransport(
              java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
      var uploaded =
          transport.upload(
              List.of(new ServerListMerge.Entry("Hive", "play.example.com", 25565, "auto")));
      assertEquals("7K2M-9Q4R-HX3P", uploaded.code());
      assertFalse(body.get().contains("accessToken"));
      assertEquals("play.example.com", transport.download("7K2M-9Q4R-HX3P").get(0).host());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void downloadDropsAPortThatDoesNotFitInRange() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/server-lists",
        exchange -> {
          byte[] response =
              "{\"servers\":[{\"label\":\"Hive\",\"host\":\"play.example.com\",\"port\":4294992861,\"version\":\"auto\"}]}"
                  .getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });
    server.start();
    try {
      HttpServerListTransport transport =
          new HttpServerListTransport(
              java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
      IOException failure =
          assertThrows(IOException.class, () -> transport.download("0123456789AB"));
      assertEquals("가져온 목록에 쓸 수 있는 서버가 없어요.", failure.getMessage());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void downloadDropsAHostThatIsNotAnAddress() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/server-lists",
        exchange -> {
          byte[] response =
              "{\"servers\":[{\"label\":\"Hive\",\"host\":\"https://evil.example\",\"port\":25565,\"version\":\"auto\"}]}"
                  .getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });
    server.start();
    try {
      HttpServerListTransport transport =
          new HttpServerListTransport(
              java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
      IOException failure =
          assertThrows(IOException.class, () -> transport.download("0123456789AB"));
      assertEquals("가져온 목록에 쓸 수 있는 서버가 없어요.", failure.getMessage());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void missingCodeSurfacesTheServerMessage() throws Exception {
    AtomicReference<String> path = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/server-lists",
        exchange -> {
          path.set(exchange.getRequestURI().getPath());
          byte[] response =
              "{\"error\":\"코드를 찾을 수 없거나 일주일이 지났어요.\",\"code\":\"share-not-found\"}"
                  .getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(404, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });
    server.start();
    try {
      HttpServerListTransport transport =
          new HttpServerListTransport(
              java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
      IOException failure =
          assertThrows(IOException.class, () -> transport.download("0123456789AB"));
      assertEquals("코드를 찾을 수 없거나 일주일이 지났어요.", failure.getMessage());
      String firstPath = path.get();
      IOException traversed =
          assertThrows(IOException.class, () -> transport.download("../account"));
      assertEquals("코드 형식이 아니에요.", traversed.getMessage());
      assertEquals(firstPath, path.get());
      assertTrue(firstPath.startsWith("/api/server-lists/"));
    } finally {
      server.stop(0);
    }
  }
}
