-- 261222_update_old_database.sql
-- 261222 - Created (blog post 11 - for readers whose database comes from the older posts).
-- ---------------------------------------------------------------
-- PURPOSE        – The schema.sql of the older posts (backend 6da404f and 6b1a3f5) has no
--                  cont_type_id and no articleClientUUID in `articles`, and it names the
--                  categories table `testcategories`. The current backend needs all of them, and
--                  261218_add_keys.sql fails without them. This script updates such an old
--                  database and KEEPS all its rows. (schema.sql is only for an empty database:
--                  it drops the tables.)
-- WHAT IT DOES   – 1. Shows the accounts named user1 (step 7 needs user1@%).
--                  2. Renames `testcategories` to `categories`, only if `categories` is missing.
--                  3. Creates `content_types` and its 3 rows (1 plain, 2 mark, 3 html), if missing.
--                  4. Adds the 2 missing columns, makes the slug longer (300 -> 500), and removes
--                     ON UPDATE from articleLastUpdTimestamp. The old trigger is dropped first,
--                     so the "last modified" times stay as they are.
--                  5. Fills the new columns: a UUID for every article; the content type is html (3)
--                     if the text starts with an HTML tag, else mark (2). This is only a good
--                     guess: check your posts, and correct the type in the editor (Edit).
--                  6. Checks (every count must be 0), and STOPS with an error if one is not. Then
--                     it adds NOT NULL, the unique key and the 3 foreign keys, in ONE ALTER
--                     TABLE. Why the script stops by itself: MariaDB 11.5.2 can add a foreign key
--                     although some rows break it (innodb_alter_copy_bulk = ON, the default).
--                  7. Creates the trigger BEFORE_ARTICLE_UPDATE (the same body as in schema.sql).
--                  8. Shows the result.
--                  It can be run again without harm: a step that is already done changes nothing.
--                  If it stops at step 6, a count is not 0: correct these rows and run it again.
-- NOT NEEDED     – for a database built with the current schema.sql, or one that already had
--                  261218_add_keys.sql and the two 261219_*.sql scripts.
-- HOW TO RUN     – From the net2 folder (docker-compose.yaml). FIRST a backup:
--                    docker compose exec database sh -c "mariadb-dump -u root -p --databases testblog2 > /tmp/backup.sql"
--                    docker compose cp database:/tmp/backup.sql ./backup.sql
--                  Then copy this script into the container, and run it as root:
--                    docker compose cp <this file> database:/tmp/update.sql
--                    docker compose exec database mariadb -u root -p testblog2 -e "source /tmp/update.sql"
--                  (Not "exec -T ... mariadb -p < file": without a terminal, the client reads
--                  the first line of the file as the password.)
--                  Step 1 must show user1 with Host '%'. If your backend uses another account,
--                  change `user1`@`%` in step 7 first (a trigger with a missing DEFINER fails).
-- UNDO           – Restore the backup.
-- HOW IT INTERACTS WITH THE OTHER FILES – the end state is the one that schema.sql describes
--                  (only the order of the columns, the name of the slug key and the character
--                  set of old tables can differ). It replaces 261218_add_keys.sql and the
--                  261219_*.sql scripts for an old database. Keep the trigger body the same as
--                  in schema.sql.
-- DOCS (net2/docs) – posts/post11/; database/articles-update-trigger.md
-- ---------------------------------------------------------------

USE `testblog2`;
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 1. The account of the trigger (step 7)
SELECT User, Host FROM mysql.user WHERE User = 'user1';

-- 2. testcategories -> categories (the name that the backend uses)
SET @rename = IF(
  EXISTS (SELECT 1 FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = 'testblog2' AND TABLE_NAME = 'testcategories')
  AND NOT EXISTS (SELECT 1 FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = 'testblog2' AND TABLE_NAME = 'categories'),
  'RENAME TABLE `testcategories` TO `categories`',
  'DO 0');   -- DO 0 = do nothing
PREPARE stmt FROM @rename;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. The content types
CREATE TABLE IF NOT EXISTS `content_types` (
  `cont_type_id` int(10) unsigned NOT NULL AUTO_INCREMENT,
  `cont_type_identifier` varchar(10) NOT NULL,
  PRIMARY KEY (`cont_type_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

INSERT INTO `content_types` (`cont_type_id`, `cont_type_identifier`)
SELECT n.id, n.identifier
  FROM (SELECT 1 AS id, 'plain' AS identifier
        UNION ALL SELECT 2, 'mark'
        UNION ALL SELECT 3, 'html') AS n
 WHERE n.id NOT IN (SELECT `cont_type_id` FROM `content_types`);

-- 4. The columns
DROP TRIGGER IF EXISTS `BEFORE_ARTICLE_UPDATE`;

ALTER TABLE `articles`
  ADD COLUMN IF NOT EXISTS `cont_type_id` int(10) unsigned DEFAULT NULL AFTER `userId`,
  ADD COLUMN IF NOT EXISTS `articleClientUUID` varchar(36) DEFAULT NULL AFTER `articleStatusId`,
  MODIFY `articleSlug` varchar(500) DEFAULT NULL,
  MODIFY `articleLastUpdTimestamp` timestamp(6) NULL DEFAULT current_timestamp(6);

-- 5. Their values (only where they are missing)
UPDATE `articles`
   SET `articleClientUUID` = UUID()
 WHERE `articleClientUUID` IS NULL OR `articleClientUUID` = '';

UPDATE `articles`
   SET `cont_type_id` = IF(`articleContent` REGEXP '^[[:space:]]*<[a-zA-Z]', 3, 2)
 WHERE `cont_type_id` IS NULL;

-- 6. Checks: every value must be 0. Then the rules.
SELECT
  (SELECT COUNT(*) FROM articles a LEFT JOIN categories c ON a.categoryId = c.categoryId
     WHERE c.categoryId IS NULL)                                         AS no_category,
  (SELECT COUNT(*) FROM articles a LEFT JOIN users u ON a.userId = u.userId
     WHERE u.userId IS NULL)                                             AS no_user,
  (SELECT COUNT(*) FROM articles a LEFT JOIN content_types t ON a.cont_type_id = t.cont_type_id
     WHERE t.cont_type_id IS NULL)                                       AS no_type,
  (SELECT COUNT(*) - COUNT(DISTINCT articleClientUUID) FROM articles)    AS repeated_client_uuid;

DELIMITER //
BEGIN NOT ATOMIC
  IF EXISTS (SELECT 1 FROM articles a
               LEFT JOIN categories    c ON a.categoryId   = c.categoryId
               LEFT JOIN users         u ON a.userId       = u.userId
               LEFT JOIN content_types t ON a.cont_type_id = t.cont_type_id
              WHERE c.categoryId IS NULL OR u.userId IS NULL OR t.cont_type_id IS NULL)
  THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT =
      'STOPPED: some articles have an unknown category, user or content type. Correct them and run this script again.';
  END IF;
END//
DELIMITER ;

ALTER TABLE `articles`
  MODIFY `cont_type_id` int(10) unsigned NOT NULL,
  MODIFY `articleClientUUID` varchar(36) NOT NULL,
  ADD UNIQUE KEY IF NOT EXISTS `articleClientUUID` (`articleClientUUID`),
  ADD KEY IF NOT EXISTS `fk_articles_category` (`categoryId`),
  ADD KEY IF NOT EXISTS `fk_articles_user` (`userId`),
  ADD KEY IF NOT EXISTS `fk_articles_content_type` (`cont_type_id`),
  ADD CONSTRAINT `fk_articles_category` FOREIGN KEY IF NOT EXISTS (`categoryId`)
    REFERENCES `categories` (`categoryId`) ON DELETE RESTRICT ON UPDATE CASCADE,
  ADD CONSTRAINT `fk_articles_user` FOREIGN KEY IF NOT EXISTS (`userId`)
    REFERENCES `users` (`userId`) ON DELETE RESTRICT ON UPDATE CASCADE,
  ADD CONSTRAINT `fk_articles_content_type` FOREIGN KEY IF NOT EXISTS (`cont_type_id`)
    REFERENCES `content_types` (`cont_type_id`) ON DELETE RESTRICT ON UPDATE CASCADE;

-- 7. The trigger for "last modified" (DELIMITER is //, not @, because of the @ in `user1`@`%`)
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

-- 8. The result
SHOW CREATE TABLE `articles`\G
SELECT t.cont_type_identifier, COUNT(a.articleId) AS articles
  FROM content_types t LEFT JOIN articles a ON a.cont_type_id = t.cont_type_id
 GROUP BY t.cont_type_id, t.cont_type_identifier;
SELECT TRIGGER_NAME, DEFINER, CHARACTER_SET_CLIENT, COLLATION_CONNECTION
  FROM information_schema.TRIGGERS
 WHERE TRIGGER_SCHEMA = 'testblog2';
