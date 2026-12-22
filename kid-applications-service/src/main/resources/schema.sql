CREATE TABLE IF NOT EXISTS kid_applications (
    id         SERIAL PRIMARY KEY,
    parent_id  INTEGER NOT NULL,
    child_name TEXT NOT NULL,
    group_name TEXT NOT NULL,
    age        INTEGER NOT NULL DEFAULT 0,
    approved   BOOLEAN NOT NULL DEFAULT FALSE
);
