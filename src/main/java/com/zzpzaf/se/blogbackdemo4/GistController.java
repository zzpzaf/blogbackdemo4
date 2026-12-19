// GistController.java
// 261219 - Created (backlog B8 Gists, step 1 - the endpoint GET /blogapi/gists/{id}).
// ---------------------------------------------------------------
// PURPOSE        – The Quill editor turns a Gist link into a normal code block, with the Gist
//                  link below it (B8, net2/docs/general/gist-implementation.md §9). The editor
//                  gets the Gist's files from this endpoint, because the browser may not call
//                  GitHub itself (Content-Security-Policy connect-src 'self', decision D3).
// WHAT IT DOES   – GET /blogapi/gists/{id} (public, no login, like the other GET endpoints):
//                  200 with a GistDTO (id, htmlUrl, description, files), or an error answer
//                  (400, 404, 413, 429, 502, 503, 504; see GistException.java).
//                  Example: GET /blogapi/gists/d0c9a8750399c6b71603b0b323bc90aa
//                  -> { "id": "d0c9a875…", "htmlUrl": "https://gist.github.com/zzpzaf/d0c9a875…",
//                       "files": [ { "filename": "categories-table-desc1.sql", "language": "SQL", … } ] }
// HOW IT INTERACTS WITH THE OTHER FILES – all the work is in GistService (the id check, the
//                  cache, the limit, the call to GitHub). The client's address comes from
//                  ClientLogController.clientIp() (X-Real-IP from NGINX). ApiExceptionHandler
//                  turns a GistException into the answer. The caller is the frontend
//                  (src/app/shared/gist.ts, B8 step 2).
// DOCS (net2/docs) – general/gist-implementation.md §10.1
// ---------------------------------------------------------------
package com.zzpzaf.se.blogbackdemo4;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

@RestController
public class GistController {

    private final GistService gistService;

    public GistController(GistService gistService) {
        this.gistService = gistService;
    }

    @GetMapping("/gists/{id}")
    public GistDTO getGist(@PathVariable String id, HttpServletRequest req) {
        return gistService.getGist(id, ClientLogController.clientIp(req));
    }
}
