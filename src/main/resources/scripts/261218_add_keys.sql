-- 261218_add_keys.sql
-- 261218 - Created (backend schema.sql update, architecture §5.1 #7 and §6.11; backlog B4).
-- 261219 - Moved by Panos from net2/database/data/backups/ (git-ignored) to the backend repo,
--          src/main/resources/scripts/ (in git); the paths below are updated.
-- 261222 - Corrected step 1 below: MariaDB 11.5.2 does NOT always refuse the ALTER for a wrong row.
--          Only the text changed. For a database from the older posts use
--          261222_update_old_database.sql instead (it stops by itself).
-- ---------------------------------------------------------------
-- PURPOSE        – The real database testblog2 has no foreign keys, articles.cont_type_id
--                  allows NULL, and articleClientUUID is not unique. This ONE-TIME script
--                  changes the existing table `articles` (it keeps all rows), so that the
--                  database matches the new backend schema.sql.
-- WHAT IT DOES   – 1. Checks (SELECT only): rows that would break the new rules. Every
--                     count must be 0. If one is not 0, STOP and correct the rows first: with
--                     innodb_alter_copy_bulk = ON (the default in 11.5.2) MariaDB adds a foreign
--                     key without checking the existing rows (MariaDB bug MDEV-34756).
--                  2. ONE ALTER TABLE (InnoDB does it as one operation: all or nothing):
--                     - cont_type_id NOT NULL (before: DEFAULT NULL);
--                     - UNIQUE KEY articleClientUUID (backlog B4);
--                     - foreign keys to categories, users and content_types, with
--                       ON DELETE RESTRICT (a parent row that still has articles cannot be
--                       deleted) and ON UPDATE CASCADE (if an id changes, articles follow).
--                  3. Shows the result (SHOW CREATE TABLE articles).
-- HOW TO RUN     – FIRST a backup (CLAUDE.md), then, from the backend repo folder
--                  (blogbackdemo4):
--                    docker compose -f ~/DOCKER_SHARE1/net2/docker-compose.yaml exec -T database \
--                      mariadb -u root -p testblog2 < src/main/resources/scripts/261218_add_keys.sql
--                  Running it a second time fails with "Duplicate key name": that is
--                  expected, and it changes nothing.
-- UNDO           – ALTER TABLE articles DROP FOREIGN KEY fk_articles_category,
--                    DROP FOREIGN KEY fk_articles_user, DROP FOREIGN KEY fk_articles_content_type,
--                    DROP KEY articleClientUUID,
--                    MODIFY cont_type_id int(10) unsigned DEFAULT NULL;
--                  (the 3 KEY fk_articles_* indexes may stay), or restore the backup.
-- HOW IT INTERACTS WITH THE OTHER FILES – src/main/resources/scripts/schema.sql (261218)
--                  describes the same end state. The backend's ApiExceptionHandler turns a
--                  broken key into 400 (DataIntegrityViolationException) or 409 (DuplicateKey).
-- DOCS (net2/docs) – architecture/ARCHITECTURE_v20.md §4.2, §5.1 #7, §6.11; general/backlog.md B4
-- ---------------------------------------------------------------

USE `testblog2`;

-- 1. Checks: every value must be 0
SELECT
  (SELECT COUNT(*) FROM articles a LEFT JOIN categories c ON a.categoryId = c.categoryId
     WHERE c.categoryId IS NULL)                                         AS no_category,
  (SELECT COUNT(*) FROM articles a LEFT JOIN users u ON a.userId = u.userId
     WHERE u.userId IS NULL)                                             AS no_user,
  (SELECT COUNT(*) FROM articles a LEFT JOIN content_types t ON a.cont_type_id = t.cont_type_id
     WHERE t.cont_type_id IS NULL)                                       AS no_or_null_type,
  (SELECT COUNT(*) - COUNT(DISTINCT articleClientUUID) FROM articles)    AS repeated_client_uuid;

-- 2. The change (one statement)
ALTER TABLE `articles`
  MODIFY `cont_type_id` int(10) unsigned NOT NULL,
  ADD UNIQUE KEY `articleClientUUID` (`articleClientUUID`),
  ADD KEY `fk_articles_category` (`categoryId`),
  ADD KEY `fk_articles_user` (`userId`),
  ADD KEY `fk_articles_content_type` (`cont_type_id`),
  ADD CONSTRAINT `fk_articles_category` FOREIGN KEY (`categoryId`)
    REFERENCES `categories` (`categoryId`) ON DELETE RESTRICT ON UPDATE CASCADE,
  ADD CONSTRAINT `fk_articles_user` FOREIGN KEY (`userId`)
    REFERENCES `users` (`userId`) ON DELETE RESTRICT ON UPDATE CASCADE,
  ADD CONSTRAINT `fk_articles_content_type` FOREIGN KEY (`cont_type_id`)
    REFERENCES `content_types` (`cont_type_id`) ON DELETE RESTRICT ON UPDATE CASCADE;

-- 3. The result
SHOW CREATE TABLE `articles`\G
