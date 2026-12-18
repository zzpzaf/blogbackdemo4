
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
          New in the database too (one-time script 261218_add_keys.sql in
          net2/database/data/backups/):
          - articles.cont_type_id is NOT NULL (before: DEFAULT NULL);
          - a unique key on articles.articleClientUUID (backlog B4);
          - foreign keys from articles to categories, users and content_types
            (architecture §6.11): ON DELETE RESTRICT = a category, user or content
            type that still has articles cannot be deleted.
          Removed: BEGIN/COMMIT (in MariaDB each CREATE/DROP TABLE commits by itself)
          and the broken `--@` and `--DELIMITER @` lines.
 -----------------------------------------------------------------------------
 HOW TO USE
 - Spring does NOT run this file (application.properties: spring.sql.init.mode=never).
   It documents the schema, and it can build an EMPTY database again.
 - WARNING: it DROPS the 4 tables (all posts are lost). Back up first:
   docker compose exec -T database mariadb-dump -u root -p --databases testblog2
 - The statement separator is @ (spring.sql.init.separator=@), because the
   triggers have ; inside them. In the mariadb client run it after: DELIMITER @
 - Seed data: data.sql (out of date, see its header).
 -----------------------------------------------------------------------------
*/


USE `testblog2`;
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
-- articleLastUpdTimestamp: ON UPDATE sets it on EVERY update of the row (see the
--   note at the trigger BEFORE_ARTICLE_UPDATE below).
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
  `articleLastUpdTimestamp` timestamp(6) NULL DEFAULT current_timestamp(6) ON UPDATE current_timestamp(6),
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
-- Trigger: update time of an article (as it is in the database since 2025-06-25)
-- ------------------------------------------------------------------------------
-- 261218 - KNOWN PROBLEMS (not changed here; documented only):
--   1. The column already has ON UPDATE current_timestamp(6), so the time changes
--      on EVERY update (for example when only categoryId changes), not only when
--      the text changes, which is what this trigger wants.
--   2. `<>` with NULL is never true: a change from NULL to a text (for example in
--      articleDescription) is not seen by the IF.
--   3. CURRENT_TIMESTAMP has no microseconds; the column has 6 digits.
CREATE TRIGGER `BEFORE_ARTICLE_UPDATE`
BEFORE UPDATE ON `articles`
FOR EACH ROW
BEGIN
    IF
        NEW.articleTitle <> OLD.articleTitle OR
        NEW.articleSubTitle <> OLD.articleSubTitle OR
        NEW.articleSlug <> OLD.articleSlug OR
        NEW.articleDescription <> OLD.articleDescription OR
        NEW.articleContent <> OLD.articleContent
    THEN
        SET NEW.articleLastUpdTimestamp = CURRENT_TIMESTAMP;
    END IF;
END;
@
