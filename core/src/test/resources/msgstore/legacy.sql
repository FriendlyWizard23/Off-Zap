-- Synthetic pre-2022 ("messages" table) WhatsApp database for LegacyMsgstoreReader tests.
-- Every value is invented. Statements end with ";" at the end of a line.

CREATE TABLE messages (_id INTEGER PRIMARY KEY AUTOINCREMENT, key_remote_jid TEXT NOT NULL, key_from_me INTEGER, key_id TEXT NOT NULL, status INTEGER, needs_push INTEGER, data TEXT, timestamp INTEGER, media_url TEXT, media_mime_type TEXT, media_wa_type TEXT, media_size INTEGER, media_name TEXT, media_caption TEXT, media_hash TEXT, media_duration INTEGER, origin INTEGER, latitude REAL, longitude REAL, thumb_image TEXT, remote_resource TEXT, received_timestamp INTEGER, raw_data BLOB, starred INTEGER, quoted_row_id INTEGER, edit_version INTEGER, forwarded INTEGER);
CREATE TABLE messages_quotes (_id INTEGER PRIMARY KEY AUTOINCREMENT, key_remote_jid TEXT, key_from_me INTEGER, key_id TEXT, status INTEGER, data TEXT, media_wa_type TEXT, media_name TEXT, media_caption TEXT, remote_resource TEXT);
CREATE TABLE chat_list (_id INTEGER PRIMARY KEY AUTOINCREMENT, key_remote_jid TEXT UNIQUE, message_table_id INTEGER, subject TEXT, creation INTEGER, archived INTEGER);
CREATE TABLE group_participants (_id INTEGER PRIMARY KEY AUTOINCREMENT, gjid TEXT NOT NULL, jid TEXT NOT NULL, admin INTEGER, pending INTEGER);
CREATE TABLE missed_call_logs (_id INTEGER PRIMARY KEY AUTOINCREMENT, message_row_id INTEGER, timestamp INTEGER, video_call INTEGER);
CREATE TABLE messages_vcards (_id INTEGER PRIMARY KEY AUTOINCREMENT, message_row_id INTEGER, sender_jid TEXT, vcard TEXT, chat_jid TEXT);
CREATE TABLE message_thumbnails (thumbnail BLOB, timestamp DATETIME, key_remote_jid TEXT NOT NULL, key_from_me INTEGER, key_id TEXT NOT NULL);
CREATE TABLE message_system (message_row_id INTEGER PRIMARY KEY, action_type INTEGER NOT NULL);

INSERT INTO chat_list (_id, key_remote_jid, message_table_id, subject, creation, archived) VALUES (1, '15550004444@s.whatsapp.net', 12, NULL, NULL, 0);
INSERT INTO chat_list (_id, key_remote_jid, message_table_id, subject, creation, archived) VALUES (2, '15550005555-1400000000@g.us', 11, 'Old friends', 1400000000000, 1);

INSERT INTO group_participants (gjid, jid, admin, pending) VALUES ('15550005555-1400000000@g.us', '15550005555@s.whatsapp.net', 1, 0);
INSERT INTO group_participants (gjid, jid, admin, pending) VALUES ('15550005555-1400000000@g.us', '', 0, 0);
INSERT INTO group_participants (gjid, jid, admin, pending) VALUES ('15550005555-1400000000@g.us', '15550006666@s.whatsapp.net', 0, 0);

-- WhatsApp's placeholder first row.
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, timestamp) VALUES (1, '-1', 0, '-1', -1, 0);

INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, data, timestamp, media_wa_type, received_timestamp, starred) VALUES (2, '15550004444@s.whatsapp.net', 0, 'L2', 0, 'Old hello', 1420000000000, '0', 1420000000100, 0);
INSERT INTO messages_quotes (_id, key_remote_jid, key_from_me, key_id, status, data, media_wa_type) VALUES (1, '15550004444@s.whatsapp.net', 0, 'L2', 0, 'Old hello', '0');
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, data, timestamp, media_wa_type, starred, quoted_row_id, forwarded) VALUES (3, '15550004444@s.whatsapp.net', 1, 'L3', 13, 'Old reply', 1420000060000, '0', 1, 1, 1);
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, timestamp, media_wa_type, media_mime_type, media_size, media_caption, media_hash, raw_data) VALUES (4, '15550004444@s.whatsapp.net', 0, 'L4', 0, 1420000120000, '1', 'image/jpeg', 2048, 'Sunset', 'aGFzaA==', X'FFD8FFE000104A464946');
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, timestamp, media_wa_type, media_mime_type, media_size, media_duration, origin) VALUES (5, '15550004444@s.whatsapp.net', 0, 'L5', 0, 1420000180000, '2', 'audio/ogg; codecs=opus', 3000, 12, 1);
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, timestamp, media_wa_type) VALUES (6, '15550004444@s.whatsapp.net', 0, 'L6', 0, 1420000240000, '0');
INSERT INTO missed_call_logs (message_row_id, timestamp, video_call) VALUES (6, 1420000240000, 1);
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, timestamp, media_wa_type, edit_version) VALUES (7, '15550004444@s.whatsapp.net', 1, 'L7', 5, 1420000300000, '0', 7);

INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, data, timestamp, media_wa_type, remote_resource) VALUES (8, '15550005555-1400000000@g.us', 0, 'L8', 6, 'Old friends', 1400000000000, '0', '15550005555@s.whatsapp.net');
INSERT INTO message_system (message_row_id, action_type) VALUES (8, 11);
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, data, timestamp, media_wa_type, remote_resource) VALUES (9, '15550005555-1400000000@g.us', 0, 'L9', 0, 'Hi group', 1400000060000, '0', '15550006666@s.whatsapp.net');
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, data, timestamp, media_wa_type, media_name, remote_resource) VALUES (10, '15550005555-1400000000@g.us', 0, 'L10', 0, 'BEGIN:VCARD
VERSION:3.0
FN:Old Zed
TEL:+15550008888
END:VCARD', 1400000120000, '4', 'Old Zed', '15550005555@s.whatsapp.net');
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, timestamp, media_wa_type, latitude, longitude, remote_resource) VALUES (11, '15550005555-1400000000@g.us', 1, 'L11', 13, 1400000180000, '5', 45.4642, 9.19, NULL);

INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, timestamp, media_wa_type, media_mime_type, media_size, media_name) VALUES (12, '15550004444@s.whatsapp.net', 0, 'L12', 0, 1420000360000, '9', 'text/plain', 10, 'notes.txt');

-- A conversation that only exists in the messages table.
INSERT INTO messages (_id, key_remote_jid, key_from_me, key_id, status, data, timestamp, media_wa_type) VALUES (13, '15550007777@s.whatsapp.net', 0, 'L13', 0, 'No chat_list row', 1430000000000, '0');
