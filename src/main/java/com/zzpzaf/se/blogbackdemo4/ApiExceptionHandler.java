// ApiExceptionHandler.java
// 261217 - Created (backend error handling - fixes architecture risk §6.9).
// ---------------------------------------------------------------
// PURPOSE        – one place that turns database errors into correct HTTP answers and log
//                  lines. Before, PostsRepository caught every exception and returned an empty
//                  object or null: a duplicate slug gave 501, nothing was logged, and
//                  @Transactional never rolled back.
// WHAT IT DOES   – DuplicateKeyException (a unique key, e.g. articleSlug)  -> 409 Conflict
//                  other DataIntegrityViolationException (e.g. a missing
//                  required field, a value too long)                     -> 400 Bad Request
//                  any other DataAccessException (DB down, bad SQL)       -> 500, ERROR log with stack
//                  ClientUuidConflictException (B4: a new post's client UUID
//                  belongs to another user's article)                    -> 409 Conflict
//                  The answer body is a short JSON (timestamp, status, error, message, path),
//                  like Spring Boot's own error answer. It never contains SQL text or data.
//                  Other exceptions (bad JSON, wrong method, ...) keep Spring's own handling.
// HOW IT INTERACTS WITH THE OTHER FILES – Spring calls it for exceptions thrown by any
//                  @RestController (PostsController); PostsRepository lets the exceptions go up.
// DOCS (net2/docs/architecture) – ARCHITECTURE_v17.md §3.2 (endpoints and answers),
//                  §3.3 (data access), §6.9 (the risk this fixes)
// ---------------------------------------------------------------
// 261218 - Added the 409 handler for ClientUuidConflictException (backlog B4,
//          net2/docs/general/UUIDs.md).
// 261219 - Added the 400 handler for InvalidArticleException (an id below 1 in the request
//          body, e.g. userId -1; before: 500 "Out of range value" from the database).
// 261219 - Added the handler for GistException (backlog B8, GET /blogapi/gists/{id}): the
//          status that the exception carries (400, 404, 413, 429, 502, 503, 504) and its message.
// 261222 - Comment corrected at dataIntegrity(): the order of the methods does not matter.
package com.zzpzaf.se.blogbackdemo4;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

    private final Log logger = LogFactory.getLog(getClass());

    // A unique key was broken. Today the only unique value a client sends is articleSlug.
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Map<String, Object>> duplicateKey(DuplicateKeyException e, HttpServletRequest req) {
        logger.warn(where(req) + " 409 duplicate key: " + rootMessage(e));
        return answer(HttpStatus.CONFLICT,
                "A record with the same unique value (for example the same slug) already exists.", req);
    }

    // 261218 - B4: the client UUID of a new post belongs to another user's article. The other
    // article is never returned to this user; nothing is inserted.
    @ExceptionHandler(ClientUuidConflictException.class)
    public ResponseEntity<Map<String, Object>> clientUuidConflict(ClientUuidConflictException e, HttpServletRequest req) {
        logger.warn(where(req) + " 409 " + e.getMessage());
        return answer(HttpStatus.CONFLICT,
                "This articleClientUUID already belongs to another article. Open a new form and try again.", req);
    }

    // 261219 - A wrong value in the request body that our own code found (e.g. userId -1).
    // The message is our own text (it names the field), so it is safe to send.
    @ExceptionHandler(InvalidArticleException.class)
    public ResponseEntity<Map<String, Object>> invalidArticle(InvalidArticleException e, HttpServletRequest req) {
        logger.warn(where(req) + " 400 " + e.getMessage());
        return answer(HttpStatus.BAD_REQUEST, e.getMessage(), req);
    }

    // 261219 - B8: GET /blogapi/gists/{id} failed (a wrong id, an unknown Gist, a limit,
    // GitHub slow or down). The message is our own text, so it is safe to send.
    @ExceptionHandler(GistException.class)
    public ResponseEntity<Map<String, Object>> gist(GistException e, HttpServletRequest req) {
        logger.warn(where(req) + " " + e.getStatus().value() + " " + e.getMessage());
        return answer(e.getStatus(), e.getMessage(), req);
    }

    // DuplicateKeyException is also a DataIntegrityViolationException, but it goes to duplicateKey():
    // Spring picks the most specific handler (the order of the methods does not matter).
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> dataIntegrity(DataIntegrityViolationException e, HttpServletRequest req) {
        logger.warn(where(req) + " 400 data integrity: " + rootMessage(e));
        return answer(HttpStatus.BAD_REQUEST,
                "The data breaks a database rule (for example a required field is missing or a value is too long).", req);
    }

    // Everything else from the database: a server problem. The stack trace goes to the log.
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>> dataAccess(DataAccessException e, HttpServletRequest req) {
        logger.error(where(req) + " 500 database error: " + rootMessage(e), e);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, "A database error occurred.", req);
    }

    // Repository checks that "cannot happen" (e.g. an INSERT that changed 0 rows).
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> illegalState(IllegalStateException e, HttpServletRequest req) {
        logger.error(where(req) + " 500 " + e.getMessage(), e);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, "The request could not be completed.", req);
    }

    private static String where(HttpServletRequest req) {
        return req.getMethod() + " " + req.getRequestURI();
    }

    // The driver's own message (e.g. "Duplicate entry 'ai-intro' for key 'articleSlug'"),
    // without Spring's long wrapper text. Only for the log, never for the answer.
    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage();
    }

    private static ResponseEntity<Map<String, Object>> answer(HttpStatus status, String message, HttpServletRequest req) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", OffsetDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("path", req.getRequestURI());
        return new ResponseEntity<>(body, status);
    }
}
