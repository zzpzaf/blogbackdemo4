package com.zzpzaf.se.blogbackdemo4;

// 261218 - W2 (net2/docs/general/UUIDs.md §7.4): addArticle() returns AddResult, so the
//          controller can answer 201 for a new post and 200 for the same request sent again.

import java.util.List;

import com.zzpzaf.se.blogbackdemo4.dbObjects.Article;
import com.zzpzaf.se.blogbackdemo4.dbObjects.ArticleDTO;
import com.zzpzaf.se.blogbackdemo4.dbObjects.Category;
import com.zzpzaf.se.blogbackdemo4.dbObjects.ContentType;
public interface IPostsRepository {

    List<Category> getCategories();
    Category getCategoryById(int id);

    List<ContentType> getContentTypes();
    ContentType getContentTypeById(int id);


    List<Article> getArticles(); 
    List<Article> getCategoryArticles(int id); 

    ArticleDTO getArticleByClientUUID(String uuid);
    ArticleDTO getArticleByUUID(String uuid);

    ArticleDTO getArticleDTOById(int id);
    ArticleDTO getArticleDTOBySlug(String slug);

    /**
     * 261218 - W2: the result of addArticle(): the stored article, and created = true when this
     * request inserted it (201), or false when it was stored already by an earlier request with
     * the same articleClientUUID of the same user (200).
     */
    record AddResult(ArticleDTO article, boolean created) {}

    AddResult addArticle(Article newArticle);
    ArticleDTO updateArticle(Article newArticle);

    boolean deleteArticleByUUID(String uuid);

}


