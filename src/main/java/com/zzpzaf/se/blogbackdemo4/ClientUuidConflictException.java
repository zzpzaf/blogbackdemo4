// ClientUuidConflictException.java
// 261218 - Created (backlog B4 - duplicate new posts, the same-user check).
// ---------------------------------------------------------------
// PURPOSE        – A new post carries an articleClientUUID that the browser creates once per
//                  "New Post" form. If an article with this UUID exists already, the backend
//                  returns that article: it is the same request sent again. But it may do so
//                  ONLY for the same user. If the stored article belongs to ANOTHER user, the
//                  request must not get that article (each user gets only the article they
//                  created). This exception stops the request in that case.
// WHAT IT DOES   – A plain RuntimeException with a message for the log. Nothing else.
// HOW IT INTERACTS WITH THE OTHER FILES – PostsRepository.addArticle() throws it (nothing is
//                  inserted). ApiExceptionHandler turns it into 409 Conflict with a short JSON
//                  body and one WARN log line. Being a RuntimeException, it also makes
//                  @Transactional roll back (there is nothing to roll back here).
// DOCS (net2/docs) – general/UUIDs.md; architecture/ARCHITECTURE_v20.md §3.2, §5.23;
//                  general/backlog.md B4
// ---------------------------------------------------------------
package com.zzpzaf.se.blogbackdemo4;

public class ClientUuidConflictException extends RuntimeException {

    public ClientUuidConflictException(String message) {
        super(message);
    }
}
