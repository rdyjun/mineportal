const test = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");

const source = fs.readFileSync(path.join(__dirname, "index.html"), "utf8");

function slice(start, end) {
  const from = source.indexOf(start);
  const to = source.indexOf(end, from + start.length);
  assert.ok(from >= 0 && to > from, start + " must be found");
  return source.slice(from, to);
}

function load(context) {
  vm.runInNewContext(slice("function usesTrialCatalog()", "const translations"), context);
}

test("a web trial connect sends only the closed demo key", () => {
  const context = {
    IS_DESKTOP: false,
    WEB_CLIENT: true,
    currentPlayMode: "trial",
    servers: [{ id: "plaza", key: "plaza", host: "evil.test", port: 1, version: "auto" }],
  };
  load(context);
  const body = JSON.parse(context.connectInit("plaza").body);
  assert.deepEqual(body, { key: "plaza" });
  assert.equal(Object.hasOwn(body, "host"), false);
  assert.equal(Object.hasOwn(body, "port"), false);
});

test("a plain host uses the default port and a bad port is rejected", () => {
  const context = {
    IS_DESKTOP: true,
    WEB_CLIENT: false,
    currentPlayMode: "real",
    servers: [],
  };
  load(context);
  const plain = context.parseServerAddress("play.example.com");
  assert.equal(plain.host, "play.example.com");
  assert.equal(plain.port, 25565);
  const custom = context.parseServerAddress("play.example.com:25570");
  assert.equal(custom.host, "play.example.com");
  assert.equal(custom.port, 25570);
  assert.equal(context.parseServerAddress("play.example.com:99999"), null);
  assert.equal(context.parseServerAddress("https://evil.example"), null);
  assert.equal(context.parseServerAddress(""), null);
});

test("an unknown server id does not send an address", () => {
  const context = {
    IS_DESKTOP: false,
    WEB_CLIENT: true,
    currentPlayMode: "trial",
    servers: [{ id: "plaza", key: "plaza", host: "evil.test", port: 1, version: "auto" }],
  };
  load(context);
  const missing = context.connectInit("missing");
  assert.equal(missing.method, "POST");
  assert.equal(missing.body, undefined);
});

test("a saved desktop server still sends its own address", () => {
  const context = {
    IS_DESKTOP: true,
    WEB_CLIENT: false,
    currentPlayMode: "real",
    servers: [{ id: "local-1", host: "play.example.com", port: 25570, version: "1.21" }],
  };
  load(context);
  const body = JSON.parse(context.connectInit("local-1").body);
  assert.equal(body.host, "play.example.com");
  assert.equal(body.port, 25570);
  assert.equal(body.version, "1.21");
});
