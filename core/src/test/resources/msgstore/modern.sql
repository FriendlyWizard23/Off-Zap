-- Synthetic msgstore.db in the 2022+ layout ("message" table). Tables and columns follow the
-- schema of a WhatsApp 2.26 database, trimmed to what Off-Zap reads. All data is invented.

CREATE TABLE jid (_id INTEGER PRIMARY KEY AUTOINCREMENT, user TEXT NOT NULL, server TEXT NOT NULL, agent INTEGER, type INTEGER, raw_string TEXT, device INTEGER);
CREATE TABLE jid_map (lid_row_id INTEGER PRIMARY KEY NOT NULL, jid_row_id INTEGER NOT NULL, sort_id INTEGER);
CREATE TABLE lid_display_name (lid_row_id INTEGER PRIMARY KEY NOT NULL, display_name TEXT NOT NULL, username TEXT);
CREATE TABLE chat (_id INTEGER PRIMARY KEY AUTOINCREMENT, jid_row_id INTEGER UNIQUE, hidden INTEGER, subject TEXT, created_timestamp INTEGER, archived INTEGER, sort_timestamp INTEGER, group_type INTEGER NOT NULL DEFAULT 0, account_jid_row_id INTEGER);
CREATE TABLE message (_id INTEGER PRIMARY KEY AUTOINCREMENT, chat_row_id INTEGER NOT NULL, from_me INTEGER NOT NULL, key_id TEXT NOT NULL, sender_jid_row_id INTEGER, status INTEGER, broadcast INTEGER, origin INTEGER, timestamp INTEGER, received_timestamp INTEGER, message_type INTEGER, text_data TEXT, starred INTEGER, lookup_tables INTEGER, sort_id INTEGER NOT NULL DEFAULT 0);
CREATE TABLE message_media (message_row_id INTEGER PRIMARY KEY, chat_row_id INTEGER, transferred INTEGER, file_path TEXT, file_size INTEGER, width INTEGER, height INTEGER, gif_attribution INTEGER, mime_type TEXT, file_length INTEGER, media_name TEXT, file_hash TEXT, media_duration INTEGER, page_count INTEGER, media_caption TEXT);
CREATE TABLE message_quoted (message_row_id INTEGER PRIMARY KEY AUTOINCREMENT, chat_row_id INTEGER NOT NULL, parent_message_chat_row_id INTEGER NOT NULL, from_me INTEGER NOT NULL, sender_jid_row_id INTEGER, key_id TEXT NOT NULL, timestamp INTEGER, message_type INTEGER, text_data TEXT);
CREATE TABLE message_quoted_media (message_row_id INTEGER PRIMARY KEY, file_path TEXT, mime_type TEXT, media_name TEXT, media_caption TEXT);
CREATE TABLE message_system (message_row_id INTEGER PRIMARY KEY, action_type INTEGER NOT NULL);
CREATE TABLE message_system_chat_participant (message_row_id INTEGER, user_jid_row_id INTEGER);
CREATE TABLE message_system_value_change (message_row_id INTEGER PRIMARY KEY, old_data TEXT);
CREATE TABLE message_system_photo_change (message_row_id INTEGER PRIMARY KEY, new_photo_id TEXT, old_photo BLOB, new_photo BLOB);
CREATE TABLE message_location (message_row_id INTEGER PRIMARY KEY, chat_row_id INTEGER, latitude REAL, longitude REAL, place_name TEXT, place_address TEXT, url TEXT, live_location_share_duration INTEGER);
CREATE TABLE message_text (message_row_id INTEGER PRIMARY KEY, description TEXT, page_title TEXT, url TEXT);
CREATE TABLE message_revoked (message_row_id INTEGER PRIMARY KEY, revoked_key_id TEXT NOT NULL, admin_jid_row_id INTEGER, revoke_timestamp INTEGER);
CREATE TABLE message_forwarded (message_row_id INTEGER PRIMARY KEY, forward_score INTEGER, forward_origin INTEGER);
CREATE TABLE message_edit_info (message_row_id INTEGER PRIMARY KEY, original_key_id TEXT NOT NULL, edited_timestamp INTEGER NOT NULL, sender_timestamp INTEGER NOT NULL);
CREATE TABLE message_add_on (_id INTEGER PRIMARY KEY AUTOINCREMENT, chat_row_id INTEGER, from_me INTEGER, key_id TEXT NOT NULL, sender_jid_row_id INTEGER, parent_message_row_id INTEGER, timestamp INTEGER, status INTEGER, message_add_on_type INTEGER);
CREATE TABLE message_add_on_reaction (message_add_on_row_id INTEGER PRIMARY KEY, reaction TEXT, sender_timestamp INTEGER);
CREATE TABLE message_vcard (_id INTEGER PRIMARY KEY AUTOINCREMENT, message_row_id INTEGER, vcard TEXT);
CREATE TABLE message_poll_option (_id INTEGER PRIMARY KEY AUTOINCREMENT, message_row_id INTEGER, option_name TEXT, vote_total INTEGER);
CREATE TABLE message_thumbnail (message_row_id INTEGER PRIMARY KEY, thumbnail BLOB);
CREATE TABLE group_participant_user (_id INTEGER PRIMARY KEY AUTOINCREMENT, group_jid_row_id INTEGER NOT NULL, user_jid_row_id INTEGER NOT NULL, rank INTEGER, pending INTEGER);
CREATE TABLE message_call_log (message_row_id INTEGER PRIMARY KEY, call_log_row_id INTEGER);
CREATE TABLE call_log (_id INTEGER PRIMARY KEY AUTOINCREMENT, jid_row_id INTEGER, from_me INTEGER, call_id TEXT, timestamp INTEGER, video_call INTEGER, duration INTEGER, call_result INTEGER);
CREATE TABLE deleted_chat_job (_id INTEGER PRIMARY KEY AUTOINCREMENT, chat_row_id INTEGER NOT NULL, block_size INTEGER, deleted_message_row_id INTEGER, deleted_starred_message_row_id INTEGER, deleted_messages_remove_files BOOLEAN, deleted_categories_message_row_id INTEGER, deleted_categories_starred_message_row_id INTEGER, deleted_categories_remove_files BOOLEAN, deleted_message_categories TEXT, singular_message_delete_rows_id TEXT, delete_files_singular_delete BOOLEAN);
-- Simplified version of WhatsApp's view: hides what a "clear chat" job has not purged yet.
CREATE VIEW available_message_view AS SELECT message._id AS _id, message.sort_id AS sort_id, message.chat_row_id AS chat_row_id FROM message LEFT JOIN deleted_chat_job AS job ON job.chat_row_id = message.chat_row_id WHERE IFNULL(NOT((IFNULL(message.starred, 0) = 0 AND message.sort_id <= IFNULL(job.deleted_message_row_id, -9223372036854775808)) OR (IFNULL(message.starred, 0) = 1 AND message.sort_id <= IFNULL(job.deleted_starred_message_row_id, -9223372036854775808))), 0);

INSERT INTO jid (_id, user, server, type) VALUES (1, '15550001111', 's.whatsapp.net', 0);
INSERT INTO jid (_id, user, server, type) VALUES (2, '393331112222', 's.whatsapp.net', 0);
INSERT INTO jid (_id, user, server, type) VALUES (3, '120363000000000001', 'g.us', 1);
INSERT INTO jid (_id, user, server, type) VALUES (4, '99999999999999', 'lid', 0);
INSERT INTO jid (_id, user, server, type) VALUES (5, '447700900123', 's.whatsapp.net', 0);
INSERT INTO jid (_id, user, server, type) VALUES (6, '88888888888888', 'lid', 0);
INSERT INTO jid (_id, user, server, type) VALUES (7, '15550003333', 's.whatsapp.net', 0);

INSERT INTO jid_map (lid_row_id, jid_row_id) VALUES (4, 5);
INSERT INTO lid_display_name (lid_row_id, display_name) VALUES (6, 'Dora');

INSERT INTO chat (_id, jid_row_id, subject, created_timestamp, archived, hidden) VALUES (1, 1, NULL, NULL, 0, 0);
INSERT INTO chat (_id, jid_row_id, subject, created_timestamp, archived, hidden) VALUES (2, 3, 'Trip 2020', 1546300800000, 1, 0);
INSERT INTO chat (_id, jid_row_id, subject, created_timestamp, archived, hidden) VALUES (3, 7, NULL, NULL, 0, 0);

INSERT INTO group_participant_user (group_jid_row_id, user_jid_row_id) VALUES (3, 2);
INSERT INTO group_participant_user (group_jid_row_id, user_jid_row_id) VALUES (3, 4);
INSERT INTO group_participant_user (group_jid_row_id, user_jid_row_id) VALUES (3, 6);

-- Chat 1: one-to-one with 15550001111.
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, timestamp, received_timestamp, message_type, text_data, starred, sort_id) VALUES (1, 1, 0, 'A1', 0, 0, 1600000000000, 1600000000500, 0, 'Hello there', 0, 1);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, timestamp, received_timestamp, message_type, text_data, starred, sort_id) VALUES (2, 1, 1, 'A2', 0, 13, 1600000060000, 0, 0, 'Hi Alice', 1, 2);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, timestamp, received_timestamp, message_type, text_data, starred, sort_id) VALUES (3, 1, 0, 'A3', 0, 0, 1600000120000, 0, 1, NULL, 0, 3);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, origin, timestamp, message_type, text_data, sort_id) VALUES (4, 1, 0, 'A4', 0, 0, 1, 1600000180000, 2, NULL, 4);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, timestamp, message_type, text_data, sort_id) VALUES (5, 1, 1, 'A5', 0, 5, 1600000240000, 15, NULL, 5);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, timestamp, message_type, text_data, sort_id) VALUES (6, 1, 0, 'A6', 0, 0, 1600000300000, 0, 'see https://example.org', 6);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, timestamp, message_type, text_data, sort_id) VALUES (7, 1, 1, 'A7', 0, 0, 1600000360000, 90, NULL, 7);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, status, timestamp, received_timestamp, message_type, text_data, sort_id) VALUES (8, 1, 0, 'A8', 0, 0, 0, 1600000420000, 9, 'Contract', 8);

INSERT INTO message_quoted (message_row_id, chat_row_id, parent_message_chat_row_id, from_me, sender_jid_row_id, key_id, message_type, text_data) VALUES (2, 1, 1, 0, 1, 'A1', 0, 'Hello there');
INSERT INTO message_media (message_row_id, chat_row_id, file_path, file_size, width, height, mime_type, file_hash, media_caption) VALUES (3, 1, 'Media/WhatsApp Images/IMG-20200913-WA0001.jpg', 1234, 800, 600, 'image/jpeg', 'q1w2e3=', 'Beach');
INSERT INTO message_thumbnail (message_row_id, thumbnail) VALUES (3, X'FFD8FFE000104A464946');
INSERT INTO message_media (message_row_id, chat_row_id, file_path, file_size, mime_type, media_duration) VALUES (4, 1, 'Media/WhatsApp Voice Notes/202037/PTT-20200913-WA0002.opus', 4321, 'audio/ogg; codecs=opus', 7);
INSERT INTO message_revoked (message_row_id, revoked_key_id) VALUES (5, 'A5');
INSERT INTO message_text (message_row_id, description, page_title, url) VALUES (6, 'An example page', 'Example', 'https://example.org');
INSERT INTO message_forwarded (message_row_id, forward_score) VALUES (6, 1);
INSERT INTO message_edit_info (message_row_id, original_key_id, edited_timestamp, sender_timestamp) VALUES (6, 'A6', 1600000310000, 1600000310000);
INSERT INTO call_log (_id, jid_row_id, from_me, call_id, timestamp, video_call, duration, call_result) VALUES (1, 1, 1, 'C1', 1600000360000, 1, 125, 5);
INSERT INTO message_call_log (message_row_id, call_log_row_id) VALUES (7, 1);
INSERT INTO message_media (message_row_id, chat_row_id, file_path, file_size, mime_type, media_name, page_count) VALUES (8, 1, 'Media/WhatsApp Documents/contract.pdf', 99999, 'application/pdf', 'contract.pdf', 3);

-- Reactions: my thumbs-up replaced by a heart; a reaction on message 3 that was removed again.
INSERT INTO message_add_on (_id, chat_row_id, from_me, key_id, sender_jid_row_id, parent_message_row_id, timestamp, message_add_on_type) VALUES (1, 1, 1, 'R1', 0, 1, 1600000010000, 56);
INSERT INTO message_add_on_reaction (message_add_on_row_id, reaction, sender_timestamp) VALUES (1, '👍', 1600000010000);
INSERT INTO message_add_on (_id, chat_row_id, from_me, key_id, sender_jid_row_id, parent_message_row_id, timestamp, message_add_on_type) VALUES (2, 1, 1, 'R2', 0, 1, 1600000020000, 56);
INSERT INTO message_add_on_reaction (message_add_on_row_id, reaction, sender_timestamp) VALUES (2, '❤️', 1600000020000);
INSERT INTO message_add_on (_id, chat_row_id, from_me, key_id, sender_jid_row_id, parent_message_row_id, timestamp, message_add_on_type) VALUES (3, 1, 0, 'R3', 1, 3, 1600000130000, 56);
INSERT INTO message_add_on_reaction (message_add_on_row_id, reaction, sender_timestamp) VALUES (3, '', 1600000130000);

-- Chat 2: group.
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (10, 2, 0, 'G10', 2, 1546300800000, 7, 'Trip 2019', 10);
INSERT INTO message_system (message_row_id, action_type) VALUES (10, 11);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (11, 2, 0, 'G11', 2, 1546300860000, 7, NULL, 11);
INSERT INTO message_system (message_row_id, action_type) VALUES (11, 12);
INSERT INTO message_system_chat_participant (message_row_id, user_jid_row_id) VALUES (11, 4);
INSERT INTO message_system_chat_participant (message_row_id, user_jid_row_id) VALUES (11, 6);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (12, 2, 0, 'G12', 4, 1546300920000, 0, 'Ciao a tutti', 12);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (13, 2, 0, 'G13', 6, 1546300980000, 0, 'Hey', 13);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (14, 2, 1, 'G14', 0, 1546301040000, 66, 'Where to?', 14);
INSERT INTO message_poll_option (message_row_id, option_name, vote_total) VALUES (14, 'Rome', 2);
INSERT INTO message_poll_option (message_row_id, option_name, vote_total) VALUES (14, 'Paris', 1);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (15, 2, 0, 'G15', 2, 1546301100000, 4, 'Zed', 15);
INSERT INTO message_vcard (message_row_id, vcard) VALUES (15, 'BEGIN:VCARD
VERSION:3.0
FN:Zed
TEL:+15550009999
END:VCARD');
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (16, 2, 0, 'G16', 2, 1546301160000, 5, NULL, 16);
INSERT INTO message_location (message_row_id, chat_row_id, latitude, longitude, place_name, place_address) VALUES (16, 2, 41.8902, 12.4922, 'Colosseum', 'Piazza del Colosseo, Rome');
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (17, 2, 1, 'G17', 0, 1546301220000, 7, 'Trip 2020', 17);
INSERT INTO message_system (message_row_id, action_type) VALUES (17, 1);
INSERT INTO message_system_value_change (message_row_id, old_data) VALUES (17, 'Trip 2019');
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (18, 2, 0, 'G18', 2, 1546301280000, 7, NULL, 18);
INSERT INTO message_system (message_row_id, action_type) VALUES (18, 6);
INSERT INTO message_system_photo_change (message_row_id, new_photo_id, new_photo) VALUES (18, 'p1', X'89504E470D0A1A0A0000000D49484452');

-- Chat 3: cleared in WhatsApp up to message 21; message 22 arrived afterwards.
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (20, 3, 0, 'E20', 0, 1700000000000, 0, 'old 1', 20);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (21, 3, 1, 'E21', 0, 1700000060000, 0, 'old 2', 21);
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (22, 3, 0, 'E22', 0, 1700000120000, 0, 'after clearing', 22);
INSERT INTO deleted_chat_job (chat_row_id, deleted_message_row_id) VALUES (3, 21);

-- A message whose chat no longer exists.
INSERT INTO message (_id, chat_row_id, from_me, key_id, sender_jid_row_id, timestamp, message_type, text_data, sort_id) VALUES (30, 99, 0, 'X30', 0, 1700000180000, 0, 'orphan', 30);
