package com.mineportal.net;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mineportal.play.ServerListMerge;
import com.mineportal.play.ServerListTransport;
import com.mineportal.play.ShareCode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Talks to POST/GET /api/server-lists. The body is names and addresses only. */
public final class HttpServerListTransport implements ServerListTransport {

  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
  private final Gson gson = new Gson();
  private final URI origin;

  public HttpServerListTransport(URI origin) {
    this.origin = origin;
  }

  public static HttpServerListTransport fromEnvironment() {
    String ws = System.getenv().getOrDefault("MINEPORTAL_WS_URL", "wss://mineportal.kr/app-ws");
    URI uri = URI.create(ws);
    String scheme = "wss".equals(uri.getScheme()) ? "https" : "http";
    String port = uri.getPort() > 0 ? ":" + uri.getPort() : "";
    return new HttpServerListTransport(URI.create(scheme + "://" + uri.getHost() + port));
  }

  @Override
  public Uploaded upload(List<ServerListMerge.Entry> servers) throws IOException {
    JsonArray rows = new JsonArray();
    for (ServerListMerge.Entry entry : servers) {
      JsonObject row = new JsonObject();
      row.addProperty("label", entry.label());
      row.addProperty("host", entry.host());
      row.addProperty("port", entry.port());
      row.addProperty("version", entry.version());
      rows.add(row);
    }
    JsonObject body = new JsonObject();
    body.add("servers", rows);
    JsonObject response = send("POST", "/api/server-lists", gson.toJson(body));
    return new Uploaded(
        response.get("code").getAsString(), response.get("expiresAt").getAsString());
  }

  @Override
  public List<ServerListMerge.Entry> download(String code) throws IOException {
    String canonical = ShareCode.canonical(code);
    if (canonical == null) {
      throw new IOException("코드 형식이 아니에요.");
    }
    JsonObject response = send("GET", "/api/server-lists/" + ShareCode.format(canonical), null);
    List<ServerListMerge.Entry> entries = new ArrayList<>();
    for (var row : response.getAsJsonArray("servers")) {
      JsonObject item = row.getAsJsonObject();
      Integer port = portOf(item);
      if (port == null) {
        continue;
      }
      ServerListMerge.Entry entry =
          ServerListMerge.checked(
              text(item, "label"), text(item, "host"), port, text(item, "version"));
      if (entry != null) {
        entries.add(entry);
      }
    }
    if (entries.isEmpty()) {
      throw new IOException("가져온 목록에 쓸 수 있는 서버가 없어요.");
    }
    return List.copyOf(entries);
  }

  private static Integer portOf(JsonObject item) {
    if (!item.has("port") || !item.get("port").isJsonPrimitive()) {
      return null;
    }
    String raw = item.get("port").getAsJsonPrimitive().getAsString();
    if (!raw.matches("[0-9]{1,5}")) {
      return null;
    }
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  private JsonObject send(String method, String path, String body) throws IOException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(origin.resolve(path)).timeout(Duration.ofSeconds(15));
    if (body == null) {
      request.GET();
    } else {
      request
          .header("Content-Type", "application/json")
          .method(method, HttpRequest.BodyPublishers.ofString(body));
    }
    try {
      HttpResponse<String> response =
          http.send(request.build(), HttpResponse.BodyHandlers.ofString());
      JsonObject parsed = gson.fromJson(response.body(), JsonObject.class);
      if (response.statusCode() / 100 != 2) {
        String message =
            parsed != null && parsed.has("error")
                ? parsed.get("error").getAsString()
                : response.body();
        throw new IOException(message);
      }
      return parsed;
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted");
    }
  }

  private static String text(JsonObject item, String field) {
    return item.has(field) && !item.get(field).isJsonNull() ? item.get(field).getAsString() : "";
  }
}
