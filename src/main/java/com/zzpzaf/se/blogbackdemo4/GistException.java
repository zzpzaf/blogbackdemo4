// GistException.java
// 261219 - Created (backlog B8 Gists, step 1 - the errors of GET /blogapi/gists/{id}).
// ---------------------------------------------------------------
// PURPOSE        – GET /blogapi/gists/{id} can fail for several reasons (a wrong id, an
//                  unknown Gist, GitHub's limit, GitHub is slow or down). Each reason needs its
//                  own HTTP status, so that the editor can show a clear message.
// WHAT IT DOES   – A RuntimeException that carries the HTTP status for the answer:
//                  400 – the id is not a Gist id (GitHub is not called);
//                  404 – GitHub has no Gist with this id;
//                  413 – the Gist is too large for the editor;
//                  429 – too many Gist requests from this address (our own limit);
//                  503 – GitHub's limit for requests without a login is used up;
//                  502 – GitHub answered with another error;
//                  504 – GitHub did not answer in time, or could not be reached.
//                  The message is written by our own code (no data from GitHub), so it may be
//                  sent in the answer.
// HOW IT INTERACTS WITH THE OTHER FILES – GistService and GistController throw it;
//                  ApiExceptionHandler turns it into the answer (the usual short JSON body)
//                  and one WARN log line.
// DOCS (net2/docs) – general/gist-implementation.md §10.1
// ---------------------------------------------------------------
package com.zzpzaf.se.blogbackdemo4;

import org.springframework.http.HttpStatus;

public class GistException extends RuntimeException {

    private final HttpStatus status;

    public GistException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
