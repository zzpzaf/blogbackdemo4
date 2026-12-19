// InvalidArticleException.java
// 261219 - Created (small fix from the 261219 remaining list - a userId below 1 gave 500).
// ---------------------------------------------------------------
// PURPOSE        – A request body with an impossible value must get 400 Bad Request, not 500.
//                  Found in the W2 tests (net2/docs/general/UUIDs.md §8.9): a New Post form
//                  opened with no open post sends userId -1. The id columns of `articles` are
//                  INT UNSIGNED, so MariaDB refused -1 with "Out of range value", and that
//                  error went to the 500 handler ("a server problem"), although the CLIENT sent
//                  the wrong value. categoryId and cont_type_id have the same problem.
// WHAT IT DOES   – A plain RuntimeException. Its message is written by our own code, names the
//                  field, and contains no SQL or data, so it may be sent in the answer.
// HOW IT INTERACTS WITH THE OTHER FILES – PostsController throws it (POST and PATCH /articles)
//                  before the repository is called, so nothing reaches the database.
//                  ApiExceptionHandler turns it into 400 with a short JSON body and one WARN line.
// DOCS (net2/docs) – architecture/ARCHITECTURE_v22.md §3.2, §5.25, §6.5;
//                  general/backlog.md B11 (the login removes the userId from the body later)
// ---------------------------------------------------------------
package com.zzpzaf.se.blogbackdemo4;

public class InvalidArticleException extends RuntimeException {

    public InvalidArticleException(String message) {
        super(message);
    }
}
