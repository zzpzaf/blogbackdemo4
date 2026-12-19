// GistService.java
// 261219 - Created (backlog B8 Gists, step 1 - reads a Gist from GitHub for the Quill editor).
// ---------------------------------------------------------------
// PURPOSE        – The editor turns a Gist link into a normal code block (B8). The browser may
//                  not call api.github.com itself: the site's Content-Security-Policy allows
//                  only our own site (connect-src 'self'), and Panos decided to keep it so
//                  (decision D3). So the backend reads the Gist from GitHub for the editor.
// WHAT IT DOES   – getGist(id, ip):
//                  1. checks the id: only hex characters, 1 to 40 (new Gists have 32, old ones
//                     fewer). Anything else -> 400, and GitHub is NOT called. So this class can
//                     only ever ask GitHub for a Gist, never for another address;
//                  2. looks in a small cache in memory (at most 200 Gists, each kept 1 hour).
//                     GitHub allows only 60 requests per hour without a login, and an author
//                     often asks for the same Gist twice (paste, undo, paste again);
//                  3. our own limit: at most 30 GitHub requests per hour per IP address (cache
//                     hits are free). The endpoint is public until the login (B11), and without
//                     a limit one visitor could use up GitHub's 60 requests for everybody;
//                  4. GET https://api.github.com/gists/{id} (3 s to connect, 5 s to read; GitHub
//                     needs a User-Agent header);
//                  5. keeps only what the editor needs (GistDTO). A Gist larger than 300,000
//                     characters of code -> 413 (too large for the editor);
//                  6. one INFO line per GitHub request, with GitHub's "requests left this hour".
//                  Errors become a GistException with the HTTP status (see GistException.java).
// HOW IT INTERACTS WITH THE OTHER FILES – GistController calls it. It uses Spring's RestClient
//                  (from spring-boot-starter-web, no new dependency) and Jackson's ObjectMapper.
//                  The client's address comes from ClientLogController.clientIp() (X-Real-IP,
//                  set by NGINX). net2 needs no change: NGINX already sends /blogapi/ here, and
//                  the backend container may open connections to the internet.
// DOCS (net2/docs) – general/gist-implementation.md §9 (decision D3), §10.1
// ---------------------------------------------------------------
package com.zzpzaf.se.blogbackdemo4;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class GistService {

    static final Pattern ID_PATTERN = Pattern.compile("^[0-9a-fA-F]{1,40}$");
    static final long CACHE_MILLIS = 60 * 60 * 1000L;     // 1 hour
    static final int CACHE_MAX = 200;
    static final int MAX_CONTENT_CHARS = 300_000;
    static final int PER_IP_LIMIT_PER_HOUR = 30;
    static final int MAX_TRACKED_IPS = 1_000;

    private final Log logger = LogFactory.getLog(getClass());
    private final RestClient github;
    private final ObjectMapper mapper;

    // The cache. A LinkedHashMap in "access order" with removeEldestEntry: when it has more than
    // CACHE_MAX entries, the Gist that was used least recently is removed. Used only inside
    // the synchronized methods fromCache() and toCache().
    private record CacheEntry(GistDTO gist, long expiresAt) {
    }

    private final Map<String, CacheEntry> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
            return size() > CACHE_MAX;
        }
    };

    // Our own limit: GitHub requests per IP address in the current hour of the clock.
    // Used only inside the synchronized method tryAcquire().
    private long limitWindow = -1;
    private final Map<String, Integer> perIp = new HashMap<>();

    public GistService(RestClient.Builder builder, ObjectMapper mapper) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.github = builder
                .baseUrl("https://api.github.com")
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .defaultHeader(HttpHeaders.USER_AGENT, "blogbackdemo4-gist-reader")
                .build();
        this.mapper = mapper;
    }

    /** Returns the Gist with this id, from the cache or from GitHub. Throws GistException. */
    public GistDTO getGist(String id, String ip) {
        // 1. The id.
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            throw new GistException(HttpStatus.BAD_REQUEST,
                    "This is not a Gist id. A Gist id has only the characters 0-9 and a-f (at most 40).");
        }
        String key = id.toLowerCase(Locale.ROOT);

        // 2. The cache.
        GistDTO cached = fromCache(key);
        if (cached != null) {
            return cached;
        }

        // 3. Our own limit (only for requests that go to GitHub).
        if (!tryAcquire(ip)) {
            throw new GistException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many Gist requests from your address in this hour (at most "
                            + PER_IP_LIMIT_PER_HOUR + "). Try again later.");
        }

        // 4. GitHub.
        ResponseEntity<String> response;
        try {
            response = github.get().uri("/gists/{id}", key).retrieve().toEntity(String.class);
        } catch (HttpClientErrorException e) {
            int code = e.getStatusCode().value();
            String left = e.getResponseHeaders() == null ? null
                    : e.getResponseHeaders().getFirst("X-RateLimit-Remaining");
            if (code == 404) {
                throw new GistException(HttpStatus.NOT_FOUND, "GitHub has no Gist with this id.");
            }
            if (code == 429 || (code == 403 && "0".equals(left))) {
                throw new GistException(HttpStatus.SERVICE_UNAVAILABLE,
                        "GitHub's limit for Gist requests is used up for this hour. Try again later.");
            }
            throw new GistException(HttpStatus.BAD_GATEWAY, "GitHub answered with the error " + code + ".");
        } catch (HttpServerErrorException e) {
            throw new GistException(HttpStatus.BAD_GATEWAY,
                    "GitHub answered with the error " + e.getStatusCode().value() + ".");
        } catch (ResourceAccessException e) {
            // A time-out, or no connection (no internet, DNS).
            throw new GistException(HttpStatus.GATEWAY_TIMEOUT, "GitHub did not answer in time.");
        } catch (RestClientException e) {
            throw new GistException(HttpStatus.BAD_GATEWAY, "GitHub's answer could not be read.");
        }

        // 5. Keep only what the editor needs.
        GistDTO gist = toDto(key, response.getBody());

        // 6. One log line per GitHub request.
        logger.info("GitHub gist " + key + " read: " + gist.files().size() + " file(s), GitHub requests left this hour: "
                + response.getHeaders().getFirst("X-RateLimit-Remaining"));

        toCache(key, gist);
        return gist;
    }

    private GistDTO toDto(String key, String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body == null ? "" : body);
        } catch (JsonProcessingException e) {
            throw new GistException(HttpStatus.BAD_GATEWAY, "GitHub's answer could not be read.");
        }
        if (root == null || !root.path("files").isObject()) {
            throw new GistException(HttpStatus.BAD_GATEWAY, "GitHub's answer has no files.");
        }

        List<GistDTO.GistFile> files = new ArrayList<>();
        long total = 0;
        for (JsonNode f : root.path("files")) {          // the values of the "files" object
            String content = f.path("content").asText("");
            total += content.length();
            files.add(new GistDTO.GistFile(
                    f.path("filename").asText(""),
                    textOrNull(f.path("language")),
                    content,
                    f.path("truncated").asBoolean(false)));
        }
        if (total > MAX_CONTENT_CHARS) {
            throw new GistException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "This Gist is too large for the editor (more than " + MAX_CONTENT_CHARS + " characters of code).");
        }
        return new GistDTO(root.path("id").asText(key), textOrNull(root.path("html_url")),
                textOrNull(root.path("description")), files);
    }

    /** A JSON text value, or null for a missing, null or empty value. */
    private static String textOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        String s = node.asText();
        return s.isEmpty() ? null : s;
    }

    private synchronized GistDTO fromCache(String key) {
        CacheEntry entry = cache.get(key);
        if (entry == null) return null;
        if (entry.expiresAt() < System.currentTimeMillis()) {
            cache.remove(key);
            return null;
        }
        return entry.gist();
    }

    private synchronized void toCache(String key, GistDTO gist) {
        cache.put(key, new CacheEntry(gist, System.currentTimeMillis() + CACHE_MILLIS));
    }

    /** True if this address may send one more request to GitHub in this hour. */
    private synchronized boolean tryAcquire(String ip) {
        long hour = System.currentTimeMillis() / CACHE_MILLIS;
        if (hour != limitWindow) {                        // a new hour: start again
            limitWindow = hour;
            perIp.clear();
        }
        Integer count = perIp.get(ip);
        if (count == null && perIp.size() >= MAX_TRACKED_IPS) return false;
        if (count != null && count >= PER_IP_LIMIT_PER_HOUR) return false;
        perIp.put(ip, count == null ? 1 : count + 1);
        return true;
    }
}
