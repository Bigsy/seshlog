-- Synthetic OpenCode 2.4 storage. Only columns read by Seshlog are included.
PRAGMA journal_mode = WAL;
CREATE TABLE session_v2 (
    id text PRIMARY KEY,
    directory text NOT NULL,
    title text,
    parent_id text,
    time_created integer NOT NULL,
    time_updated integer NOT NULL,
    time_archived integer,
    time_suspended integer,
    time_busy integer,
    time_idle integer,
    idle_outcome text
);
CREATE TABLE session_message (
    id text PRIMARY KEY,
    session_id text NOT NULL,
    type text NOT NULL,
    seq integer NOT NULL,
    time_created integer NOT NULL,
    data text NOT NULL
);
CREATE TABLE session_part (
    message_id text NOT NULL,
    session_id text NOT NULL,
    ordinal integer NOT NULL,
    type text NOT NULL,
    data text NOT NULL,
    PRIMARY KEY (message_id, ordinal)
);

INSERT INTO session_v2 VALUES ('ses_v2', '/tmp/acme', NULL, NULL, 100, 400, NULL, NULL, 200, 500, 'succeeded');
INSERT INTO session_v2 VALUES ('ses_a', '/tmp/acme', 'Migrated and archived', NULL, 1788000000000, 1788000600000, 600, NULL, NULL, NULL, NULL);
INSERT INTO session_v2 VALUES ('ses_c', '/tmp/acme', 'Migrated session', NULL, 1788001000000, 1788001005000, NULL, NULL, NULL, NULL, NULL);
INSERT INTO session_v2 VALUES ('ses_child', '/tmp/acme', 'Child session', 'ses_v2', 150, 250, NULL, NULL, NULL, NULL, NULL);
INSERT INTO session_message VALUES ('msg_v2_system', 'ses_v2', 'system', 1, 110, '{"text":"Injected workspace context."}');
INSERT INTO session_message VALUES ('msg_v2_prompt', 'ses_v2', 'user', 2, 120, '{"text":"Inspect the sample project.","files":[{"uri":"media:fixture"}]}');
INSERT INTO session_message VALUES ('msg_v2_synthetic', 'ses_v2', 'synthetic', 3, 130, '{"text":"Injected assistant context."}');
INSERT INTO session_message VALUES ('msg_v2_inline', 'ses_v2', 'assistant', 4, 300, '{"content":[{"type":"reasoning","text":"Internal reasoning."},{"type":"text","text":"Found the test fixture."}]}');
INSERT INTO session_message VALUES ('msg_v2_split', 'ses_v2', 'assistant', 5, 290, '{"content":[{"type":"text","text":"End of report."}]}');
INSERT INTO session_part VALUES ('msg_v2_split', 'ses_v2', 10, 'text', '{"type":"text","text":"After checking the files."}');
INSERT INTO session_part VALUES ('msg_v2_split', 'ses_v2', 1, 'text', '{"type":"text","text":"Here is the result."}');
INSERT INTO session_part VALUES ('msg_v2_split', 'ses_v2', 2, 'tool', '{"type":"tool","id":"call_1","name":"read","state":{"status":"completed","input":{"path":"sample.txt"},"content":[{"type":"text","text":"Synthetic file output."}]}}');
INSERT INTO session_part VALUES ('msg_v2_split', 'ses_v2', 3, 'text', 'malformed json');
INSERT INTO session_message VALUES ('msg_v2_blank', 'ses_v2', 'assistant', 6, 410, '{"content":[{"type":"text","text":"\n "},5]}');
INSERT INTO session_message VALUES ('msg_v2_malformed', 'ses_v2', 'user', 7, 420, 'malformed json');
INSERT INTO session_message VALUES ('msg_v2_idle', 'ses_v2', 'idle', 8, 500, '{"outcome":"succeeded"}');
INSERT INTO session_message VALUES ('msg_c_v2', 'ses_c', 'user', 1, 1788001001000, '{"text":"Prompt from the migrated storage."}');
