-- 261219_fix_trigger_charset_definer.sql
-- 261219 - Created (the "last modified" fix, follow-up of 261219_fix_article_update_trigger.sql
--          - the new trigger got other settings than the old one; Panos: "I think it will be
--          fine to have from now").
-- 261219 - The delimiter is // (was @). With DELIMITER @ the client cut the statement at the
--          @ in `user1`@`%`: "ERROR 1064 near ''" after the DROP TRIGGER had run, so the
--          trigger was missing. Running this script again creates it.
-- ---------------------------------------------------------------
-- PURPOSE        – A trigger keeps 3 settings from the moment it is created:
--                  - character_set_client / collation_connection: the character set of the
--                    client that sent CREATE TRIGGER. MariaDB uses it to read the trigger's
--                    text again (for example Greek text in a string inside the trigger).
--                  - DEFINER: the account whose rights the trigger uses when it runs.
--                  261219_fix_article_update_trigger.sql was run with the plain mariadb
--                  client as root, so BEFORE_ARTICLE_UPDATE got:
--                      latin1 / latin1_swedish_ci / DEFINER root@localhost
--                  Before (backup testblog2_backup_261219_trigger.sql) and in the other
--                  trigger INS_USER_PASSW it is:
--                      utf8mb4 / utf8mb4_unicode_ci / DEFINER user1@%
--                  This script creates the same trigger again with the old settings.
--                  The trigger's logic does not change.
-- WHAT IT DOES   – 1. Shows the settings of both triggers, and that the account user1@% exists.
--                  2. SET NAMES utf8mb4: from here on this connection is utf8mb4, so the new
--                     trigger stores utf8mb4 / utf8mb4_unicode_ci (no command-line option needed).
--                  3. DROP TRIGGER + CREATE DEFINER=`user1`@`%` TRIGGER (the same body as in
--                     261219_fix_article_update_trigger.sql and backend schema.sql).
--                  4. Shows the settings again: both rows must be the same.
--                  It can be run twice without harm (the same end state).
-- HOW TO RUN     – A backup is not needed for this one (no table or data changes), but it is
--                  cheap: testblog2_backup_261219_trigger.sql is from just before. From
--                  the backend repo folder (blogbackdemo4):
--                    docker compose -f ~/DOCKER_SHARE1/net2/docker-compose.yaml exec -T database \
--                      mariadb -u root -p testblog2 < src/main/resources/scripts/261219_fix_trigger_charset_definer.sql
--                  Step 1 must show one row for user1 with Host '%'. If it shows none, stop:
--                  a trigger with a missing DEFINER fails when it runs (every PATCH would fail).
-- UNDO           – Run 261219_fix_article_update_trigger.sql again (it creates the trigger
--                  with the client's settings and DEFINER = the user who runs it).
-- HOW IT INTERACTS WITH THE OTHER FILES – the trigger body must stay the same as in
--                  261219_fix_article_update_trigger.sql and schema.sql (all in src/main/resources/scripts/).
-- DOCS (net2/docs) – database/articles-update-trigger.md §9.4; architecture/ARCHITECTURE_v23.md §5.26
-- ---------------------------------------------------------------

USE `testblog2`;

-- 1. Before
SELECT TRIGGER_NAME, DEFINER, CHARACTER_SET_CLIENT, COLLATION_CONNECTION
  FROM information_schema.TRIGGERS
 WHERE TRIGGER_SCHEMA = 'testblog2';
SELECT User, Host FROM mysql.user WHERE User = 'user1';

-- 2. The connection's character set (stored with the trigger)
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 3. The same trigger, with the old DEFINER
DROP TRIGGER IF EXISTS `BEFORE_ARTICLE_UPDATE`;

DELIMITER //
CREATE DEFINER=`user1`@`%` TRIGGER `BEFORE_ARTICLE_UPDATE`
BEFORE UPDATE ON `articles`
FOR EACH ROW
BEGIN
    IF  NOT (NEW.articleTitle       <=> OLD.articleTitle)
     OR NOT (NEW.articleSubTitle    <=> OLD.articleSubTitle)
     OR NOT (NEW.articleSlug        <=> OLD.articleSlug)
     OR NOT (NEW.articleDescription <=> OLD.articleDescription)
     OR NOT (NEW.articleContent     <=> OLD.articleContent)
    THEN
        SET NEW.articleLastUpdTimestamp = CURRENT_TIMESTAMP(6);
    END IF;
END//
DELIMITER ;

-- 4. After: both triggers must show user1@% / utf8mb4 / utf8mb4_unicode_ci
SELECT TRIGGER_NAME, DEFINER, CHARACTER_SET_CLIENT, COLLATION_CONNECTION
  FROM information_schema.TRIGGERS
 WHERE TRIGGER_SCHEMA = 'testblog2';
