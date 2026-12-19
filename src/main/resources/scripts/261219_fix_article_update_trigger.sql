-- 261219_fix_article_update_trigger.sql
-- 261219 - Created (the "last modified" time of an article: option B of
--          net2/docs/database/articles-update-trigger.md, chosen by Panos 2026-12-19).
-- ---------------------------------------------------------------
-- INFO (in Short)
-- This script:
-- 1. It shows the column and the trigger as they are now.
-- 2. ALTER TABLE … MODIFY articleLastUpdTimestamp timestamp(6) NULL DEFAULT current_timestamp(6): this removes the ON UPDATE rule. A new post still gets the time by default, and the stored dates stay the same (D2).
-- 3. DROP TRIGGER + CREATE TRIGGER:
--    - it uses NOT (NEW.x <=> OLD.x) for the 5 text columns, so a change from or to NULL is also seen;
--    - it uses CURRENT_TIMESTAMP(6), so the time keeps its microseconds.
-- 4. It shows the result: the column's EXTRA must now be empty, and the trigger must contain <=> and (6).
-- 
-- You can run it twice without harm.
-- ---------------------------------------------------------------
-- PURPOSE        – articles.articleLastUpdTimestamp must change ONLY when the text of a post
--                  changes (title, subtitle, slug, description, content). This was the
--                  intention of the trigger BEFORE_ARTICLE_UPDATE (2025-06-25), but 3 problems
--                  stopped it:
--                  1. the column rule ON UPDATE current_timestamp(6) set the time on EVERY
--                     change of the row (e.g. only the category), and the trigger cannot stop it;
--                  2. `<>` does not see a change from or to NULL;
--                  3. CURRENT_TIMESTAMP (without (6)) cut the time to whole seconds.
-- WHAT IT DOES   – 1. Shows the state before (the column and the trigger).
--                  2. ALTER TABLE: removes ON UPDATE from the column. The DEFAULT stays, so a
--                     new post still gets the creation time. The stored values do not change
--                     (decision D2: keep today's dates).
--                  3. DROP TRIGGER + CREATE TRIGGER with the NULL-safe comparison `<=>` and
--                     CURRENT_TIMESTAMP(6) (microseconds, as the column).
--                  4. Shows the state after.
--                  It can be run twice without harm (the same end state).
-- HOW TO RUN     – FIRST a backup of testblog2 (CLAUDE.md), then, from the backend repo folder
--                  (blogbackdemo4):
--                    docker compose -f ~/DOCKER_SHARE1/net2/docker-compose.yaml exec -T database \
--                      mariadb -u root -p testblog2 < src/main/resources/scripts/261219_fix_article_update_trigger.sql
--                  (moved by Panos from net2/database/data/backups/ to the backend repo,
--                  src/main/resources/scripts/, 261219)
--                  NOTE: the plain mariadb client creates the trigger with latin1 and
--                  DEFINER root@localhost. 261219_fix_trigger_charset_definer.sql sets them
--                  back to utf8mb4 and user1@% (as before); run it after this script.
--                  Between the DROP and the CREATE (a few milliseconds) an edit would not
--                  change the time; nobody edits posts while the script runs.
-- UNDO           – ALTER TABLE articles MODIFY articleLastUpdTimestamp timestamp(6) NULL
--                    DEFAULT current_timestamp(6) ON UPDATE current_timestamp(6);
--                  and the old trigger from backend schema.sql at commit 4775a38
--                  (`<>` and CURRENT_TIMESTAMP), or restore the backup.
-- HOW IT INTERACTS WITH THE OTHER FILES – src/main/resources/scripts/schema.sql must describe the
--                  same end state (changed in the same step). PostsRepository.updateArticle()
--                  (PATCH) is the only writer; it does not set this column, so the trigger
--                  decides. Inserts are not affected (no INSERT trigger; the DEFAULT is kept).
-- DOCS (net2/docs) – database/articles-update-trigger.md; architecture/ARCHITECTURE_v23.md §4.2
-- ---------------------------------------------------------------

USE `testblog2`;

-- 1. Before
SELECT COLUMN_DEFAULT, EXTRA
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = 'testblog2' AND TABLE_NAME = 'articles'
   AND COLUMN_NAME = 'articleLastUpdTimestamp';
SELECT TRIGGER_NAME, ACTION_STATEMENT
  FROM information_schema.TRIGGERS
 WHERE TRIGGER_SCHEMA = 'testblog2' AND EVENT_OBJECT_TABLE = 'articles';

-- 2. The column without ON UPDATE (the same type, NULL and DEFAULT as before)
ALTER TABLE `articles`
  MODIFY `articleLastUpdTimestamp` timestamp(6) NULL DEFAULT current_timestamp(6);

-- 3. The trigger, done correctly
DROP TRIGGER IF EXISTS `BEFORE_ARTICLE_UPDATE`;

DELIMITER @
CREATE TRIGGER `BEFORE_ARTICLE_UPDATE`
BEFORE UPDATE ON `articles`
FOR EACH ROW
BEGIN
    -- NOT (a <=> b) is true when the value changed, also from or to NULL.
    IF  NOT (NEW.articleTitle       <=> OLD.articleTitle)
     OR NOT (NEW.articleSubTitle    <=> OLD.articleSubTitle)
     OR NOT (NEW.articleSlug        <=> OLD.articleSlug)
     OR NOT (NEW.articleDescription <=> OLD.articleDescription)
     OR NOT (NEW.articleContent     <=> OLD.articleContent)
    THEN
        SET NEW.articleLastUpdTimestamp = CURRENT_TIMESTAMP(6);
    END IF;
END@
DELIMITER ;

-- 4. After: EXTRA must be empty (no "on update ..."), and the trigger must use <=> and (6)
SELECT COLUMN_DEFAULT, EXTRA
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = 'testblog2' AND TABLE_NAME = 'articles'
   AND COLUMN_NAME = 'articleLastUpdTimestamp';
SELECT TRIGGER_NAME, ACTION_STATEMENT
  FROM information_schema.TRIGGERS
 WHERE TRIGGER_SCHEMA = 'testblog2' AND EVENT_OBJECT_TABLE = 'articles';
