-- one row per (what went wrong, build, phone model); the same thing again only counts up
CREATE TABLE IF NOT EXISTS reports (
  sig TEXT NOT NULL, build INTEGER NOT NULL, model TEXT NOT NULL,
  kind TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL,
  android INTEGER, gpu TEXT, ram_mb INTEGER, mode TEXT,
  n INTEGER NOT NULL DEFAULT 1, first_at TEXT NOT NULL, last_at TEXT NOT NULL,
  PRIMARY KEY (sig, build, model)
);
CREATE TABLE IF NOT EXISTS quota (day TEXT PRIMARY KEY, n INTEGER NOT NULL);
