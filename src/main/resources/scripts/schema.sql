
/*
 Blog backend Test schema
 --------------------------
 schema.sql
 ----------------------------------------------------------------------------
 MariaDB/MySQL Tables and Data Objectsc for Jdbc default 
 Requires MariaDB version 10.2.1 or MySQL version 8.0.13 and aftrward. 
 (C)opyright Panos Zafeiropoulos - 2024


 ----------------------------------------------------------------------------
 Last update: 241123 - PZ
 261218 - Rewritten to match the real database testblog2 (MariaDB 11.5.2), read with
          SHOW CREATE TABLE / SHOW TRIGGERS on 2026-12-18 (architecture §5.1 #7).
          Before, the file created `testcategories`, and `articles` had no
          cont_type_id, no articleClientUUID, a 300-character slug, no ON UPDATE
          clause and no BEFORE_ARTICLE_UPDATE trigger.
          New in the database too (one-time script 261218_add_keys.sql, in this
          folder):
          - articles.cont_type_id is NOT NULL (before: DEFAULT NULL);
          - a unique key on articles.articleClientUUID (backlog B4);
          - foreign keys from articles to categories, users and content_types
            (architecture §6.11): ON DELETE RESTRICT = a category, user or content
            type that still has articles cannot be deleted.
          Removed: BEGIN/COMMIT (in MariaDB each CREATE/DROP TABLE commits by itself)
          and the broken `--@` and `--DELIMITER @` lines.
 261219 - The "last modified" time of an article is fixed (one-time script
          261219_fix_article_update_trigger.sql, in this folder,
          docs: net2/docs/database/articles-update-trigger.md, option B):
          - articleLastUpdTimestamp has no ON UPDATE clause any more;
          - the trigger BEFORE_ARTICLE_UPDATE uses the NULL-safe `<=>` and
            CURRENT_TIMESTAMP(6). Now the time changes only when the text changes.
          - SET NAMES utf8mb4 below: a trigger keeps the character set of the client
            that created it (the plain mariadb client uses latin1). Also run this
            file as user1, or the triggers get another DEFINER (the account they
            run as; the database has user1@%). See 261219_fix_trigger_charset_definer.sql.
 261219 - Moved by Panos from src/main/resources/ to src/main/resources/scripts/, with
          data.sql and the one-time database scripts: all database scripts are kept
          here from now on. Spring looks for schema.sql and data.sql only in the
          root of the classpath, so it would not run them even with
          spring.sql.init.mode=always.
 -----------------------------------------------------------------------------
 HOW TO USE
 - Spring does NOT run this file (application.properties: spring.sql.init.mode=never).
   It documents the schema, and it can build an EMPTY database again.
 - WARNING: it DROPS the 4 tables (all posts are lost). Back up first:
   docker compose exec -T database mariadb-dump -u root -p --databases testblog2
 - The statement separator is @ (spring.sql.init.separator=@), because the
   triggers have ; inside them. In the mariadb client run it after: DELIMITER @
 - Seed data: data.sql in this folder (out of date, see its header).
 - The one-time scripts YYMMDD_*.sql in this folder changed the live database;
   this file describes the state after all of them.
 - 261222 - A database from the older blog posts (no cont_type_id, no articleClientUUID):
   261222_update_old_database.sql updates it to this state and keeps the rows.
 -----------------------------------------------------------------------------
*/


USE `testblog2`;
@
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
@

-- -----------------------------------------------------------------------
-- Drop in the reverse order of the foreign keys: articles points to the
-- other three tables, so it goes first. Dropping a table drops its triggers.
-- -----------------------------------------------------------------------
DROP TABLE IF EXISTS `articles`;
@
DROP TABLE IF EXISTS `categories`;
@
DROP TABLE IF EXISTS `users`;
@
DROP TABLE IF EXISTS `content_types`;
@


-- ------------------------------------
-- Table structure for categories
-- ------------------------------------
CREATE TABLE `categories` (
  `categoryId` int(10) unsigned NOT NULL AUTO_INCREMENT,
  `categoryTitle` varchar(100) NOT NULL,
  `categoryStatusId` int(3) unsigned NOT NULL DEFAULT 1,
  `categoryUUID` varchar(36) NOT NULL DEFAULT uuid(),
  PRIMARY KEY (`categoryId`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
@


-- ------------------------------------
-- Table structure for users
-- ------------------------------------
CREATE TABLE `users` (
  `userId` int(10) unsigned NOT NULL AUTO_INCREMENT,
  `userSlugName` varchar(15) NOT NULL,
  `userName` varchar(40) NOT NULL,
  `userSurname` varchar(120) DEFAULT NULL,
  `userPassword` varchar(80) NOT NULL,
  `userEmail` varchar(40) NOT NULL,
  `userIsAuthor` tinyint(1) DEFAULT 1,
  `userIsEnabled` tinyint(1) DEFAULT 1,
  `userStatusId` int(3) unsigned NOT NULL DEFAULT 1,
  `userUUID` varchar(36) NOT NULL DEFAULT uuid(),
  `userCreationTimestamp` timestamp(6) NULL DEFAULT current_timestamp(6),
  `userClientUUID` varchar(40) DEFAULT NULL,
  PRIMARY KEY (`userId`),
  UNIQUE KEY `userSlugName` (`userSlugName`),
  UNIQUE KEY `userEmail` (`userEmail`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
@


-- ------------------------------------
-- Table structure for content_types
-- 250612
-- ------------------------------------
CREATE TABLE `content_types` (
  `cont_type_id` int(10) unsigned NOT NULL AUTO_INCREMENT,
  `cont_type_identifier` varchar(10) NOT NULL,
  PRIMARY KEY (`cont_type_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
@


-- ------------------------------------
-- Table structure for articles
-- ------------------------------------
-- articleClientUUID: a UUID for the new post (backlog B4); unique, so the same
--   new post cannot be stored twice.
-- articleLastUpdTimestamp: a new post gets the creation time (DEFAULT). After that,
--   ONLY the trigger BEFORE_ARTICLE_UPDATE below changes it (no ON UPDATE clause,
--   261219), so it changes only when the text of the post changes.
CREATE TABLE `articles` (
  `articleId` int(10) unsigned NOT NULL AUTO_INCREMENT,
  `categoryId` int(10) unsigned NOT NULL,
  `userId` int(10) unsigned NOT NULL,
  `cont_type_id` int(10) unsigned NOT NULL,
  `articleTitle` varchar(100) NOT NULL,
  `articleSubTitle` varchar(200) NOT NULL,
  `articleContent` mediumtext DEFAULT NULL,
  `articleStatusId` int(3) unsigned NOT NULL DEFAULT 1,
  `articleClientUUID` varchar(36) NOT NULL,
  `articleUUID` varchar(36) NOT NULL DEFAULT uuid(),
  `articleCreationTimestamp` timestamp(6) NULL DEFAULT current_timestamp(6),
  `articleLastUpdTimestamp` timestamp(6) NULL DEFAULT current_timestamp(6),
  `articleSlug` varchar(500) DEFAULT NULL,
  `articleDescription` varchar(250) DEFAULT NULL,
  PRIMARY KEY (`articleId`),
  UNIQUE KEY `slug` (`articleSlug`),
  UNIQUE KEY `articleClientUUID` (`articleClientUUID`),
  KEY `fk_articles_category` (`categoryId`),
  KEY `fk_articles_user` (`userId`),
  KEY `fk_articles_content_type` (`cont_type_id`),
  CONSTRAINT `fk_articles_category` FOREIGN KEY (`categoryId`)
    REFERENCES `categories` (`categoryId`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_articles_user` FOREIGN KEY (`userId`)
    REFERENCES `users` (`userId`) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT `fk_articles_content_type` FOREIGN KEY (`cont_type_id`)
    REFERENCES `content_types` (`cont_type_id`) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
@


-- ----------------------------------------
-- Trigger for auto-hashing of password
-- ----------------------------------------
CREATE TRIGGER `INS_USER_PASSW`
BEFORE INSERT ON `users`
FOR EACH ROW
BEGIN
    DECLARE salt VARCHAR(16);
    -- Check if the password is 80 characters and hexadecimal
    IF CHAR_LENGTH(NEW.`userPassword`) = 80 AND
       NEW.`userPassword` REGEXP '^[0-9a-fA-F]+$' THEN
        -- Leave the password unchanged
        SET NEW.`userPassword` = NEW.`userPassword`;
    ELSE
        -- Generate salt and hash the password
        SET salt = SUBSTRING(SHA2(RAND(), 256), 1, 16);
        SET NEW.`userPassword` = CONCAT(salt, SHA2(CONCAT(salt, NEW.`userPassword`), 256));
    END IF;
END;
@


-- ------------------------------------------------------------------------------
-- Trigger: update time of an article (since 2025-06-25; fixed 261219)
-- ------------------------------------------------------------------------------
-- It sets articleLastUpdTimestamp only when the title, subtitle, slug, description
-- or content changes. A change of only the category, the status etc. keeps the time.
-- 261219 - Fixed the 3 problems found on 261218 (net2/docs/database/
--          articles-update-trigger.md):
--   1. The column's ON UPDATE clause changed the time on EVERY update -> removed
--      from the column (above).
--   2. `<>` does not see a change from or to NULL -> NOT (a <=> b), the NULL-safe
--      comparison (NULL <=> NULL is true, NULL <=> 'x' is false).
--   3. CURRENT_TIMESTAMP had whole seconds only -> CURRENT_TIMESTAMP(6), with
--      microseconds, as the column.
CREATE TRIGGER `BEFORE_ARTICLE_UPDATE`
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
END;
@
