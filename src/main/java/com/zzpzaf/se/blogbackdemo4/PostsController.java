package com.zzpzaf.se.blogbackdemo4;

// 261217 - Error handling (architecture §6.9): the try/catch blocks that returned 500 without a log
//          line are removed; a database error now goes to ApiExceptionHandler (409/400/500 and a
//          log line). The single-item GETs answer 404 when the repository returns null (before:
//          200 with an empty object). PATCH answers 404 for an unknown articleUUID (before: 501).
//          Lists still answer 404 when they are empty (the frontend expects it, backlog B5).
// 261218 - W2 (net2/docs/general/UUIDs.md §7.4): POST /articles answers 201 Created for a new post
//          and 200 OK when the same request (same articleClientUUID, same user) is sent again
//          and the stored post is returned. Before: 200 in both cases.
// 261219 - POST and PATCH /articles answer 400 (InvalidArticleException) when userId,
//          categoryId or cont_type_id is below 1. Before: 500 "Out of range value".

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.zzpzaf.se.blogbackdemo4.dbObjects.Article;
import com.zzpzaf.se.blogbackdemo4.dbObjects.ArticleDTO;
import com.zzpzaf.se.blogbackdemo4.dbObjects.Category;
import com.zzpzaf.se.blogbackdemo4.dbObjects.ContentType;

import org.springframework.web.bind.annotation.PostMapping;
// import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;


@RestController
public class PostsController {

    private final Log logger = LogFactory.getLog(getClass());

    @Autowired
    private IPostsRepository postsRepository;
    
    @GetMapping("/categories")
    public ResponseEntity<List<Category>> getCategories() {
        logger.debug("PostsController - Categories");
        List<Category> returnCategoriesList = postsRepository.getCategories();
        if (returnCategoriesList.size() > 0) {
            return new ResponseEntity<>(returnCategoriesList, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(null, HttpStatus.NOT_FOUND);
        }
    }
   
    @GetMapping(value = "/categories" + "/categoryId/{id}")
    public ResponseEntity<Category> getCategoryById(@PathVariable int id) {
        Category category;
        category = postsRepository.getCategoryById(id);
        if (category != null) {
            return new ResponseEntity<>(category, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
    }


    @GetMapping("/contenttypes")
    public ResponseEntity<List<com.zzpzaf.se.blogbackdemo4.dbObjects.ContentType>> getContentTypes() {
        logger.debug("PostsController - Content Types");
        List<ContentType> returnContentTypesList = postsRepository.getContentTypes();
        if (returnContentTypesList.size() > 0) {
            return new ResponseEntity<>(returnContentTypesList, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(null, HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping(value = "/contenttypes" + "/contentTypeId/{id}")
    public ResponseEntity<ContentType> getContentTypeById(@PathVariable int id) {
        ContentType contentType;
        contentType = postsRepository.getContentTypeById(id);
        if (contentType != null) {
            return new ResponseEntity<>(contentType, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
    }





    @GetMapping("/articles")
    public ResponseEntity<List<Article>> getArticles() {
        List<Article> returnArticlesList = postsRepository.getArticles();
        if (returnArticlesList.size() > 0) {
            return new ResponseEntity<>(returnArticlesList, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(null, HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping("/articles"+ "/categoryId/{id}")
    public ResponseEntity<List<Article>> getCategoryArticles(@PathVariable int id) {
        List<Article> returnCategoriesList = postsRepository.getCategoryArticles(id);
        if (returnCategoriesList.size() > 0) {
            return new ResponseEntity<>(returnCategoriesList, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(null, HttpStatus.NOT_FOUND);
        }
    }


    @GetMapping(value = "/articles" + "/articleId/{id}")
    public ResponseEntity<ArticleDTO> getArticleById(@PathVariable int id) {
        ArticleDTO article;
        article = postsRepository.getArticleDTOById(id);
        if (article != null) {
            return new ResponseEntity<>(article, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping(value = "/articles" + "/articleSlug/{slug}")
    public ResponseEntity<ArticleDTO> getArticleBySlug(@PathVariable String slug) {
        ArticleDTO article;
        article = postsRepository.getArticleDTOBySlug(slug);
        if (article != null) {
            return new ResponseEntity<>(article, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
    }

    // 261217 - The repository returns the new article or throws (ApiExceptionHandler: e.g. 409
    // for a duplicate slug). Before: 501 for any database error.
    @PostMapping(value = "/articles")
    public ResponseEntity<ArticleDTO> addArticle(@RequestBody Article article) {
        checkIds(article);   // 261219 - 400 for an id below 1 (before: 500 from the database)
        // 261218 - W2: 201 = inserted now; 200 = this form's post was stored by an earlier request.
        IPostsRepository.AddResult result = postsRepository.addArticle(article);
        return new ResponseEntity<>(result.article(), result.created() ? HttpStatus.CREATED : HttpStatus.OK);
    }
    
    @PatchMapping(value = "/articles")
    public ResponseEntity<ArticleDTO> updateArticle(@RequestBody Article article) {
        checkIds(article);   // 261219 - 400 for an id below 1 (before: 500 from the database)
        ArticleDTO updatedArticle = postsRepository.updateArticle(article);
        if (updatedArticle != null) {
            return new ResponseEntity<>(updatedArticle, HttpStatus.OK);
        } else {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);   // 261217 - no article with this articleUUID (was 501)
        }
    }

    /**
     * 261219 - The 3 id columns of `articles` are INT UNSIGNED and must point to an existing row
     * (foreign keys). A negative value (e.g. userId -1 from a New Post form with no open post)
     * made MariaDB answer "Out of range value", which became 500. The client sent the wrong
     * value, so the answer is 400, and the database is not called. 0 (a missing field in the
     * JSON) is caught here too. An unknown id of 1 or more (e.g. userId 999) is refused by the
     * foreign keys, also with 400, through ApiExceptionHandler.
     */
    private static void checkIds(Article article) {
        if (article.getUserId() < 1) {
            throw new InvalidArticleException("userId must be 1 or more (was " + article.getUserId() + ").");
        }
        if (article.getCategoryId() < 1) {
            throw new InvalidArticleException("categoryId must be 1 or more (was " + article.getCategoryId() + ").");
        }
        if (article.getCont_type_id() < 1) {
            throw new InvalidArticleException("cont_type_id must be 1 or more (was " + article.getCont_type_id() + ").");
        }
    }


    @DeleteMapping(value = "/articles")
    public ResponseEntity<Void> deleteArticle(@RequestBody Article article) {
        if (article == null || article.getArticleUUID() == null) {
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }
        boolean deleted = postsRepository.deleteArticleByUUID(article.getArticleUUID());
        if (deleted) {
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } else {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
    }

}
