// GistDTO.java
// 261219 - Created (backlog B8 Gists, step 1 - the answer of GET /blogapi/gists/{id}).
// ---------------------------------------------------------------
// PURPOSE        – The Quill editor turns a Gist link into a normal code block. For this it
//                  needs the Gist's files (name, language, code) and its link. This record is
//                  the answer that the backend sends to the editor.
// WHAT IT DOES   – Two Java records (a record is a small class that only holds values):
//                  GistDTO  – id, htmlUrl (the Gist page on GitHub), description, files;
//                  GistFile – filename, language (GitHub's name, e.g. "SQL", or null),
//                             content (the code), truncated (true when GitHub sent only
//                             the start of a large file).
//                  Spring (Jackson) writes them as JSON, for example:
//                  { "id": "5789de46…", "htmlUrl": "https://gist.github.com/zzpzaf/5789de46…",
//                    "description": "…", "files": [ { "filename": "categories.sql",
//                    "language": "SQL", "content": "CREATE TABLE …", "truncated": false } ] }
//                  Only these fields are sent; the other fields of GitHub's answer are dropped.
// HOW IT INTERACTS WITH THE OTHER FILES – GistService builds it from GitHub's answer and keeps
//                  it in its cache; GistController returns it. The caller is the frontend
//                  (src/app/shared/gist.ts, B8 step 2).
// DOCS (net2/docs) – general/gist-implementation.md §9, §10.1
// ---------------------------------------------------------------
package com.zzpzaf.se.blogbackdemo4;

import java.util.List;

public record GistDTO(String id, String htmlUrl, String description, List<GistFile> files) {

    public record GistFile(String filename, String language, String content, boolean truncated) {
    }
}
