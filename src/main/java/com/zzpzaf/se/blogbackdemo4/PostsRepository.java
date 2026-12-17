package com.zzpzaf.se.blogbackdemo4;

// 261217 - Error handling (architecture §6.9): the single-item reads return null ONLY when no row
//          is found (EmptyResultDataAccessException); the controller answers 404 for it. Before,
//          every exception was caught and an empty object was returned, so a missing item gave
//          200 and a database error was invisible. All other exceptions now go up to
//          ApiExceptionHandler (409/400/500 and a log line), and @Transactional rolls back the
//          writes. updateArticle() returns null when no row has the given articleUUID (404).
//          The per-request info lines are now debug lines.

import java.util.List;
import java.util.UUID;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
    public ArticleDTO addArticle(Article newArticle) {
        String uuid = UUID.randomUUID().toString();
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
        int status = jdbcTemplate.update(insQuery, newArticle.getCategoryId(), newArticle.getUserId(), newArticle.getCont_type_id(),
                newArticle.getArticleTitle(), newArticle.getArticleSubTitle(), newArticle.getArticleSlug(),
                newArticle.getArticleDescription(),  newArticle.getArticleContent(), newArticle.getArticleClientUUID() );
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
        return added;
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
