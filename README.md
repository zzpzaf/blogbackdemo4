# blogbackdemo4 – a REST API backend for a blog

A **Spring Boot 3.5** (Java 17, Maven) REST API that serves and stores the posts of a blog.
It is the backend of the Angular SSR blog
**[angular20.0.0-SSR-SEO-SupportBlog2](https://github.com/zzpzaf/angular20.0.0-SSR-SEO-SupportBlog2)**,
and it uses a **MariaDB** database.

The project is based on the earlier repository
[blogbackdemo3](https://github.com/zzpzaf/blogbackdemo3).

---

## Contents

- [Features](#features)
- [Where it runs](#where-it-runs)
- [Technologies](#technologies)
- [Project structure](#project-structure)
- [API endpoints](#api-endpoints)
- [Configuration](#configuration)
- [Database scripts](#database-scripts)
- [Build and run](#build-and-run)
- [Security notes](#security-notes)
- [Related repositories and posts](#related-repositories-and-posts)

---

## Features

- **Posts, categories and content types** (plain text, Markdown, HTML) through a small REST API.
- **Clear HTTP answers.** A missing item answers **404**, a duplicate slug **409**, a wrong id in
  the request body **400**, a database error **500**. Each error writes one log line, and the
  answer never contains SQL text or data.
- **No duplicate posts.** The browser sends its own UUID (a unique id) with a new post. If the
  same request arrives again (for example after a lost answer), the API returns the stored post
  (**200**) instead of storing a second one (**201** for a new post).
- **Browser errors in the server log.** `POST /blogapi/logs` writes errors from visitors'
  browsers into the backend log, with a size limit, a rate limit and protection against fake log
  lines.
- **GitHub Gists for the editor.** `GET /blogapi/gists/{id}` reads a Gist from GitHub, so the
  frontend editor can insert its code as a normal code block. It has a cache and a limit.
- **"Last modified" time** of a post changes only when its text changes (a database trigger).

---

## Where it runs

The backend is one of **4 Docker containers** of the stack
[docker-compose-net2](https://github.com/zzpzaf/docker-compose-net2):

```text
Browser ──► NGINX + Angular SSR (frontend, port 8001)
               └── /blogapi/ ──► this API (backend, port 8080, internal) ──► MariaDB (database)
```

In the `backend` container, **supervisord** (a process manager) runs
`java -jar /usr/share1/api/app.jar` and restarts it if it stops. Port 8080 is not published:
only NGINX reaches the API.

---

## Technologies

| Part | Version |
|---|---|
| Java | 17 |
| Spring Boot | 3.5.16 (Spring Framework 6.2.19, embedded Tomcat 10.1.55, Jackson 2.21) |
| Data access | Spring JDBC (`JdbcTemplate`), HikariCP 6.3 connection pool |
| Database driver | mariadb-java-client 3.5 |
| Database | MariaDB 11.5 |
| Build | Maven 3.9 through the Maven Wrapper (`./mvnw`) |

> **Planned:** Spring Boot 3.5 is the last 3.x release, and the 3.x line no longer gets free
> security fixes. An update to **Spring Boot 4.2** (Spring Framework 7, Tomcat 11, Jackson 3)
> is planned for the future.

---

## Project structure

```text
src/main/java/com/zzpzaf/se/blogbackdemo4/
├── Blogbackdemo4Application.java    the Spring Boot application
├── PostsController.java             /categories, /contenttypes, /articles
├── IPostsRepository.java            the repository interface
├── PostsRepository.java             SQL with JdbcTemplate (all values as ? parameters)
├── ApiExceptionHandler.java         errors → 400 / 404 / 409 / 500 + one log line
├── InvalidArticleException.java     400: an id below 1 in POST/PATCH /articles
├── ClientUuidConflictException.java 409: the client UUID belongs to another user's article
├── ClientLogController.java         POST /logs: browser errors → the log
├── ClientLogRateLimiter.java        the in-memory limit for /logs
├── GistController.java              GET /gists/{id}
├── GistService.java                 id check, cache, limit, the call to GitHub
├── GistDTO.java, GistException.java the Gist answer and its errors
├── WebConfig.java                   CORS settings (commented out; not needed behind NGINX)
└── dbObjects/                       Article, ArticleDTO, Category, ContentType, User
src/main/resources/
├── application.properties
└── scripts/                         all database scripts (see "Database scripts")
```

---

## API endpoints

The base path is **`/blogapi`** (`server.servlet.context-path`).

| Method | Path | What it does | Answers |
|---|---|---|---|
| GET | `/categories` | all categories | 200, 404 if none |
| GET | `/categories/categoryId/{id}` | one category | 200, 404 |
| GET | `/contenttypes` | all content types (`plain`, `mark`, `html`) | 200, 404 if none |
| GET | `/contenttypes/contentTypeId/{id}` | one content type | 200, 404 |
| GET | `/articles` | all articles | 200, 404 if none |
| GET | `/articles/categoryId/{id}` | the articles of a category | 200, 404 if none |
| GET | `/articles/articleId/{id}` | one article with its author (`ArticleDTO`) | 200, 404, 400 (not a number) |
| GET | `/articles/articleSlug/{slug}` | one article by its slug | 200, 404 |
| POST | `/articles` | a new article (body: `ArticleDTO`) | **201** new, **200** the same request again, 409 duplicate slug, 400 |
| PATCH | `/articles` | change an article, found by `articleUUID` | 200, 404, 409, 400 |
| DELETE | `/articles` | delete an article, found by `articleUUID` in the body | 204, 400, 404 |
| POST | `/logs` | one error from a visitor's browser | 204, 400, 413 (> 8 KB), 429 (rate limit) |
| GET | `/gists/{id}` | one GitHub Gist (files, languages, code) | 200, 400 (not an id), 404, 413, 429, 502, 503, 504 |

Example:

```bash
curl http://localhost:8001/blogapi/categories
```

(Port 8001 is NGINX of the Docker stack. Run directly, the API is on
`http://localhost:8080/blogapi/`.)

---

## Configuration

Settings are in `src/main/resources/application.properties`:

| Key | Value |
|---|---|
| `spring.datasource.url` | `jdbc:mariadb://net2-database-mariadb:3306/testblog2` (the database container's name) |
| `spring.datasource.username` | `user1` |
| `spring.datasource.password` | from the environment variable **`SPRING_DATASOURCE_PASSWORD`** |
| `server.servlet.context-path` | `/blogapi` |
| `spring.sql.init.mode` | `never` (Spring does not run any database script) |

### The database password

The password is **never** in git. Give it in one of two ways:

- **In the Docker container:** the stack's `.env` file, through `env_file` in
  `docker-compose.yaml`.
- **When you run the project yourself** (IDE or `./mvnw`): create a file **`.env`** in the
  project folder. Copy `.env.example` and set the value:

  ```properties
  SPRING_DATASOURCE_PASSWORD=your-password
  ```

  Spring reads it through `spring.config.import=optional:file:.env[.properties]`. The file
  `.env` is in `.gitignore`.

If the password is missing, the start fails with `Access denied for user 'user1'`.

**Note:** the database address uses the container name, so the jar connects only inside the
Docker network. To use a database on your own computer, change `spring.datasource.url`
(for example to `jdbc:mariadb://localhost:3306/testblog2`).

---

## Database scripts

All database scripts are in **`src/main/resources/scripts/`**. Spring never runs them; you run
them yourself, as the database `root` user:

| File | What it is |
|---|---|
| `schema.sql` | the full structure of the database `testblog2` (tables, keys, trigger), as it is today |
| `data.sql` | old example data (marked "out of date" in the file) |
| `create_content_types_table.sql` | the content types table |
| `261218_add_keys.sql` | one-time script: the foreign keys and unique keys |
| `261219_fix_article_update_trigger.sql` | one-time script: the "last modified" trigger |
| `261219_fix_trigger_charset_definer.sql` | one-time script: the trigger's character set and owner |
| `261222_update_old_database.sql` | updates a database from the older blog posts to the structure of `schema.sql`, and keeps its rows |

Example (from this project folder, with the Docker stack running):

```bash
docker compose -f ~/DOCKER_SHARE1/net2/docker-compose.yaml cp src/main/resources/scripts/<file>.sql database:/tmp/script.sql
docker compose -f ~/DOCKER_SHARE1/net2/docker-compose.yaml exec database \
  mariadb -u root -p testblog2 -e "source /tmp/script.sql"
```

**Back up the database before you run a script that changes it:**

```bash
docker compose -f ~/DOCKER_SHARE1/net2/docker-compose.yaml exec -T database \
  mariadb-dump -u root -p --databases testblog2 > testblog2_backup.sql
```

---

## Build and run

### Build

```bash
./mvnw -DskipTests package
```

The jar is written to `target/`.

### Run on your computer

```bash
./mvnw spring-boot:run
```

It needs the `.env` file and a reachable database (see [Configuration](#configuration)).

### Deploy into the Docker stack

```bash
./build-and-deploy.sh
```

What it does:
1. builds the jar with the Maven Wrapper (it stops if the build fails);
2. copies it to `net2/backend/api/app.jar.tmp`, then renames it to `app.jar`;
3. restarts Java with `supervisorctl restart blogapp` in the `backend` container;
4. fails unless `blogapp` is `RUNNING` again.

The API is down for about 2 seconds during the restart.

Useful commands (in the `net2` folder):

```bash
docker compose exec backend supervisorctl status blogapp
```

```bash
docker compose exec backend tail -n 50 /var/log/supervisor/blogapp.log
```

---

## Security notes

- **There is no login yet.** Every endpoint, also POST, PATCH and DELETE, can be called by
  anyone who reaches the API. Do not run it on a public server before a login is added.
- The API stores the post content as it is sent. The frontend cleans HTML when it shows a post,
  but the API itself does not check the content yet.
- SQL injection is not possible: every value is sent to the database as a `?` parameter.
- `POST /logs` and `GET /gists/{id}` are public on purpose, with size and rate limits.

---

## Related repositories and posts

Repositories:
- **[blogbackdemo4](https://github.com/zzpzaf/blogbackdemo4)** – this backend
- **[angular20.0.0-SSR-SEO-SupportBlog2](https://github.com/zzpzaf/angular20.0.0-SSR-SEO-SupportBlog2)** – the Angular SSR frontend
- **[docker-compose-net2](https://github.com/zzpzaf/docker-compose-net2)** – the Docker stack
- **[blogbackdemo3](https://github.com/zzpzaf/blogbackdemo3)** – the earlier version

Posts:
- **[Medium](https://medium.com/@zzpzaf.se)**
- **[DevXperiences](https://www.devxperiences.com/developers-posts/)**
