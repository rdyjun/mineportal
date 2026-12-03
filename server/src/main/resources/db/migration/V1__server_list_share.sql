CREATE TABLE server_list_share (
  code TEXT PRIMARY KEY,
  payload TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);

CREATE INDEX server_list_share_expires ON server_list_share (expires_at);
