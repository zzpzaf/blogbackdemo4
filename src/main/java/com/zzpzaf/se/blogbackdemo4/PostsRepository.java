package com.zzpzaf.se.blogbackdemo4;

// 261217 - Error handling (architecture §6.9): the single-item reads return null ONLY when no row
//          is found (EmptyResultDataAccessException); the controller answers 404 for it. Before,
//          every exception was caught and an empty object was returned, so a missing item gave
//          200 and a database error was invisible. All other exceptions now go up to
//          ApiExceptionHandler (409/400/500 and a log line), and @Transactional rolls back the
//          writes. updateArticle() returns null when no row has the given articleUUID (404).
//          The per-request info lines are now debug lines.
// 261218 - Backlog B4 (duplicate new posts; net2/docs/general/UUIDs.md): addArticle() uses the
//          articleClientUUID that the browser sends (one per "New Post" form), if it is a
//          version-4 UUID; otherwise it creates one, as before. If an article with this UUID
//          exists already, the request is the same one sent again: the existing article is
//          returned (nothing is inserted), but only to the same user; for another user it
//          throws ClientUuidConflictException (409). The database's unique key on
//          articleClientUUID (261218_add_keys.sql) covers two requests at the same moment.
// 261218 - W2 (UUIDs.md §7.4): addArticle() returns AddResult: created = true after the INSERT,
//          false when the stored article is returned. The controller answers 201 or 200.

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.zzpzaf.se.blogbackdemo4.dbObjects.Article;
import com.zzpzaf.se.blogbackdemo4.dbObjects.ArticleDTO;
import com.zzpzaf.se.blogbackdemo4.dbObjects.Category;
import com.zzpzaf.se.blogbackdemo4.dbObjects.ContentType;

@Repository
public class PostsRepository implements IPostsRepository {

    private final Log logger = LogFactory.getLog(getClass());

    @Autowired
    private JdbcTemplate jdbcTemplate;

    static final String CATEGORIES_TABLE = "categories";
    static final String ARTICLES_TABLE = "articles";
    static final String USERS_TABLE = "users";
    static final String CONTENT_TYPES_TABLE = "content_types";

    // 261218 - B4: a version-4 UUID (RFC 9562), lowercase: 8-4-4-4-12 hexadecimal digits, the
    // version digit is 4 and the variant digit is 8, 9, a or b. This is the form that Java's
    // UUID.randomUUID() and the browser's crypto.randomUUID() both create.
    private static final Pattern UUID_V4 =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");

    // 261217 - The columns of an ArticleDTO, used by the 4 single-article queries below
    // (before: the same list was written 4 times).
    private static final String ARTICLE_DTO_SELECT = String.format("""
                SELECT
                    a.articleId,
                    a.categoryId,
                    a.userId,
                    a.cont_type_id,
                    a.articleTitle,
                    a.articleSubTitle,
                    a.articleSlug,
                    a.articleDescription,
                    a.articleContent,
                    a.articleStatusId,
                    a.articleClientUUID,
                    a.articleUUID,
                    a.articleCreationTimestamp,
                    a.articleLastUpdTimestamp,
                    u.userSlugName,
                    u.userName,
                    u.userSurname
                FROM %s a
                JOIN %s u
                ON a.userId = u.userId
                """, ARTICLES_TABLE, USERS_TABLE);

    // 261217 - Runs a query that returns at most one row. Returns null when there is no row
    // (the only "expected" case); every other exception goes up to ApiExceptionHandler.
    private <T> T queryForOneOrNull(String sql, Class<T> type, Object arg) {
        try {
            return jdbcTemplate.queryForObject(sql, BeanPropertyRowMapper.newInstance(type), arg);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    @Override
    public List<Category> getCategories() {
        logger.debug("PostsRepository - getCategories");
        String sql = "SELECT * FROM " + CATEGORIES_TABLE;
        return jdbcTemplate.query(sql, BeanPropertyRowMapper.newInstance(Category.class));
    }

    @Override
    public Category getCategoryById(int id) {
        String selQuery = "SELECT * FROM " + CATEGORIES_TABLE + " WHERE categoryId = ?";
        return queryForOneOrNull(selQuery, Category.class, id);
    }


    @Override
    public List<ContentType> getContentTypes () {
        logger.debug("PostsRepository - getContentTypes");
        String sql = "SELECT * FROM " + CONTENT_TYPES_TABLE;
        return jdbcTemplate.query(sql, BeanPropertyRowMapper.newInstance(ContentType.class));
    }

    public ContentType getContentTypeById(int id) {
        String selQuery = "SELECT * FROM " + CONTENT_TYPES_TABLE + " WHERE cont_type_id = ?";
        return queryForOneOrNull(selQuery, ContentType.class, id);
    }




    @Override
    public List<Article> getArticles() {
        String sql = "SELECT * FROM " + ARTICLES_TABLE;
        return jdbcTemplate.query(sql, BeanPropertyRowMapper.newInstance(Article.class));
    }

    @Override
    public List<Article> getCategoryArticles(int id) {
        String sql = "SELECT * FROM " + ARTICLES_TABLE + " WHERE categoryId = ?";
        return jdbcTemplate.query(sql, BeanPropertyRowMapper.newInstance(Article.class), id);
    }

    @Override
    public ArticleDTO getArticleDTOById(int id) {
        // String selQuery = "SELECT * FROM testarticles WHERE articleId = ?";
        ArticleDTO article = queryForOneOrNull(ARTICLE_DTO_SELECT + "WHERE a.articleId = ?", ArticleDTO.class, id);
        logger.debug(">===>> PostsRepository getArticleDTOById(" + id + ") found: " + (article != null));
        return article;
    }

    @Override
    public ArticleDTO getArticleDTOBySlug(String slug) {
        // String selQuery = "SELECT * FROM testarticles WHERE articleSlug = ?";
        return queryForOneOrNull(ARTICLE_DTO_SELECT + "WHERE a.articleSlug = ?", ArticleDTO.class, slug);
    }

    @Override
    @Transactional(rollbackFor = java.lang.Exception.class)
    public AddResult addArticle(Article newArticle) {
        // 261218 - B4: 1. The UUID: the browser's (if it is a version-4 UUID) or a new one.
        String sent = newArticle.getArticleClientUUID();
        String uuid = clientUuidOrNull(sent);
        if (uuid == null) {
            // No UUID (an old frontend still open in a tab, curl, a script) or a wrong form:
            // the server creates one, as before B4. The answer still returns THIS article,
            // because it is read back below with this UUID; only a repeat cannot be detected.
            uuid = UUID.randomUUID().toString();
            if (sent != null && !sent.isBlank()) {
                logger.warn(">===>> PostsRepository - addArticle() - articleClientUUID is not a version-4 UUID; the server created one");
            }
        } else {
            // 2. Was this post stored already? Then the request is the same one sent again.
            ArticleDTO existing = getArticleByClientUUID(uuid);
            if (existing != null) {
                return sameUserOrConflict(existing, newArticle, "found before the insert");
            }
        }
        newArticle.setArticleClientUUID(uuid);
        logger.debug(">===>> PostsRepository - addArticle() - New Article UUID: " + uuid);
        // newArticle.setArticleStatusId(0);
        String insQuery = "INSERT INTO " + ARTICLES_TABLE + " ( " +
                "categoryId, " +
                "userId, " +
                "cont_type_id, " +
                "articleTitle, " +
                "articleSubTitle, " +
                "articleSlug, " +
                "articleDescription, " +
                "articleContent, " +
                "articleClientUUID" +
                ")" +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

        // 261217 - No try/catch: a database error (e.g. a duplicate slug) goes up to
        // ApiExceptionHandler, and @Transactional rolls back.
        // 261218 - B4: one exception is caught: a duplicate key, to cover two requests with the
        // same UUID at the same moment (both found nothing in step 2, the unique key refused the
        // second INSERT). A refused statement does not end the transaction in MariaDB.
        int status;
        try {
            status = jdbcTemplate.update(insQuery, newArticle.getCategoryId(), newArticle.getUserId(), newArticle.getCont_type_id(),
                    newArticle.getArticleTitle(), newArticle.getArticleSubTitle(), newArticle.getArticleSlug(),
                    newArticle.getArticleDescription(),  newArticle.getArticleContent(), newArticle.getArticleClientUUID() );
        } catch (DuplicateKeyException e) {
            // A LOCKING read: it sees the row that the other request has just committed. A
            // plain SELECT would not: it reads the snapshot that step 2 started (InnoDB's
            // REPEATABLE READ), in which the row did not exist yet.
            ArticleDTO existing = queryForOneOrNull(
                    ARTICLE_DTO_SELECT + "WHERE a.articleClientUUID = ? LOCK IN SHARE MODE", ArticleDTO.class, uuid);
            if (existing == null) {
                throw e;   // another unique key (the slug): 409 from ApiExceptionHandler, as before
            }
            return sameUserOrConflict(existing, newArticle, "a parallel request inserted it first");
        }
        if (status != 1) {
            throw new IllegalStateException("addArticle: the INSERT changed " + status + " rows instead of 1");
        }
        ArticleDTO added = getArticleByClientUUID(uuid);
        if (added == null) {
            // The row was inserted, but the JOIN with users found nothing (e.g. an unknown userId).
            // The exception makes @Transactional roll the INSERT back.
            throw new IllegalStateException("addArticle: the new article cannot be read back (userId " + newArticle.getUserId() + ")");
        }
        logger.info(">===>> PostsRepository - addArticle() - added: slug=" + added.getArticleSlug());
        return new AddResult(added, true);   // 261218 - W2: inserted now -> 201
    }


    /** 261218 - B4: the sent value as a lowercase version-4 UUID, or null if it is not one. */
    static String clientUuidOrNull(String sent) {
        if (sent == null) return null;
        String s = sent.trim().toLowerCase(Locale.ROOT);
        return UUID_V4.matcher(s).matches() ? s : null;
    }

    /**
     * 261218 - B4: an article with the request's UUID exists already. It is the same request sent
     * again only if the same user sent it: then return the stored article (the first request
     * wins; nothing is inserted). Another user must never get it: 409.
     * (Until the login exists, backlog B11, userId comes from the request body.)
     * 261218 - W2: returns AddResult with created = false (the controller answers 200).
     */
    private AddResult sameUserOrConflict(ArticleDTO existing, Article newArticle, String when) {
        if (existing.getUserId() == newArticle.getUserId()) {
            logger.info(">===>> PostsRepository - addArticle() - the same request again (" + when
                    + "): returned the existing article id=" + existing.getArticleId() + ", nothing inserted");
            return new AddResult(existing, false);
        }
        throw new ClientUuidConflictException("addArticle: articleClientUUID belongs to article id="
                + existing.getArticleId() + " of userId " + existing.getUserId()
                + ", but the request is from userId " + newArticle.getUserId());
    }

    @Override
    @Transactional(rollbackFor = java.lang.Exception.class)
    public ArticleDTO updateArticle(Article article) {
        logger.debug(">===>> PostsRepository - updateArticle() - Article UUID: " + article.getArticleUUID());
        String updateQuery = "UPDATE " + ARTICLES_TABLE + " SET " +
                "categoryId = ?, " +
                "userId = ?, " +
                "cont_type_id = ?, " +
                "articleTitle = ?, " +
                "articleSubTitle = ?, " +
                "articleSlug = ?, " +
                "articleDescription = ?, " +
                "articleContent = ? " +
                "WHERE articleUUID = ?";

        // 261217 - No try/catch (see addArticle). 0 rows = no article with this UUID -> null (404).
        int status = jdbcTemplate.update(updateQuery, article.getCategoryId(), article.getUserId(), article.getCont_type_id(),
                article.getArticleTitle(), article.getArticleSubTitle(), article.getArticleSlug(),
                article.getArticleDescription(), article.getArticleContent(), article.getArticleUUID());
        if (status == 0) {
            logger.warn(">===>> PostsRepository - updateArticle() - no article with UUID " + article.getArticleUUID());
            return null;
        }
        logger.info(">===>> PostsRepository - updateArticle() - updated: slug=" + article.getArticleSlug());
        return getArticleByUUID(article.getArticleUUID());
    }




    @Override
    public ArticleDTO getArticleByClientUUID(String uuid) {
        return queryForOneOrNull(ARTICLE_DTO_SELECT + "WHERE a.articleClientUUID = ?", ArticleDTO.class, uuid);
    }

    @Override
    public ArticleDTO getArticleByUUID(String uuid) {
        return queryForOneOrNull(ARTICLE_DTO_SELECT + "WHERE a.articleUUID = ?", ArticleDTO.class, uuid);
    }


    // ...existing code...

    @Override
    @Transactional(rollbackFor = java.lang.Exception.class)
    public boolean deleteArticleByUUID(String uuid) {
        String deleteQuery = "DELETE FROM " + ARTICLES_TABLE + " WHERE articleUUID = ?";
        // 261217 - No try/catch (see addArticle).
        int rowsAffected = jdbcTemplate.update(deleteQuery, uuid);
        logger.info(">===>> PostsRepository - deleteArticleByUUID() - Deleted rows: " + rowsAffected);
        return rowsAffected == 1; // Return true if 1 row/record was deleted
    }


}
