// ClientLogController.java
// 261217 - Created (backlog B2 - the endpoint for the frontend's HttpErrorSink).
// ---------------------------------------------------------------
// PURPOSE        – Errors in visitors' browsers stay in their own console; we never see them.
//                  The frontend's HttpErrorSink sends each error here, and this controller
//                  writes it as ONE line to the backend log (logger name CLIENT).
// WHAT IT DOES   – POST /blogapi/logs (public, no login):
//                  1. rate limit (ClientLogRateLimiter)              -> 429 Too Many Requests
//                  2. reads at most MAX_BODY_BYTES (8 KB) of the body -> 413 Content Too Large
//                     (8 KB, not 4 KB: the sink sends up to 2054 characters, and in UTF-8 one
//                     character can take 3 bytes; logging-design.md §13.7.4); empty body -> 400
//                  3. parses the JSON of the sink: time, level, scope, message, path, error,
//                     stack, data. Unknown fields are ignored. A body that is not a JSON object
//                     is still logged, as raw="…" (logging-design.md §13.7.5).
//                  4. cuts each field to a maximum length (one line is at most about 3 KB);
//                  5. cleans each value against "log injection": line breaks become " | ",
//                     other control characters (and the Unicode line/direction characters)
//                     become '?', and " and \ are escaped. So one request = exactly one line;
//                  6. writes the line at WARN level (an error in a browser, not in the backend);
//                  7. answers 204 No Content.
//                  The content is treated only as text: it is never parsed as HTML or code.
// HOW IT INTERACTS WITH THE OTHER FILES – uses ClientLogRateLimiter and Spring's ObjectMapper
//                  (Jackson). The caller is the frontend's src/app/shared/logging/http-error-sink.ts.
//                  NGINX (net2/frontend/my-default.conf, location /blogapi/) sets X-Real-IP to the
//                  client's address and replaces any X-Real-IP the client sends; port 8080 is not
//                  published, so only NGINX reaches this endpoint and the header can be trusted.
// DOCS (net2/docs) – architecture/ARCHITECTURE_v19.md §3.2, §3.5;
//                  frontend/logging-design.md §13 (§13.7: body size, broken JSON);
//                  general/backlog.md B2
// ---------------------------------------------------------------
// 261219 - clientIp() is package-visible now, because GistController (backlog B8) needs the
//          same client address for its own limit.
package com.zzpzaf.se.blogbackdemo4;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;

@RestController
public class ClientLogController {

    static final int MAX_BODY_BYTES = 8192;
    // 413 is named PAYLOAD_TOO_LARGE in Spring 6.2 (the name CONTENT_TOO_LARGE, from RFC 9110,
    // comes with Spring 7). The number sent to the browser is the same: 413.

    // An IPv4 or IPv6 address: only digits, hex letters, '.' and ':'; at most 45 characters.
    private static final Pattern IP_PATTERN = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");

    private final Log clientLog = LogFactory.getLog("CLIENT");
    private final ObjectMapper mapper;
    private final ClientLogRateLimiter limiter;

    public ClientLogController(ObjectMapper mapper, ClientLogRateLimiter limiter) {
        this.mapper = mapper;
        this.limiter = limiter;
    }

    @PostMapping("/logs")
    public ResponseEntity<Void> receive(HttpServletRequest req) throws IOException {
        String ip = clientIp(req);

        // 1. Rate limit, before the body is read.
        if (!limiter.tryAcquire(ip)) {
            return new ResponseEntity<>(HttpStatus.TOO_MANY_REQUESTS);
        }

        // 2. At most MAX_BODY_BYTES. Content-Length is checked first (no reading at all), and
        //    the stream is read with a limit too (a body can be sent without Content-Length).
        if (req.getContentLengthLong() > MAX_BODY_BYTES) {
            clientLog.warn("ip=" + ip + " body too large (Content-Length " + req.getContentLengthLong() + "): 413");
            return new ResponseEntity<>(HttpStatus.PAYLOAD_TOO_LARGE);
        }
        byte[] body = req.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            clientLog.warn("ip=" + ip + " body too large (more than " + MAX_BODY_BYTES + " bytes): 413");
            return new ResponseEntity<>(HttpStatus.PAYLOAD_TOO_LARGE);
        }
        String text = new String(body, StandardCharsets.UTF_8);
        if (text.isBlank()) {
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }

        // 3. Parse. A body that is not a JSON object is still logged, as raw="…".
        JsonNode json;
        try {
            json = mapper.readTree(text);
        } catch (JsonProcessingException e) {
            json = null;
        }

        // 4.-6. One line, every value cut and cleaned.
        StringBuilder line = new StringBuilder("ip=").append(ip);
        if (json == null || !json.isObject()) {
            field(line, "raw", text, 500);
        } else {
            field(line, "path", value(json, "path"), 300);
            field(line, "scope", value(json, "scope"), 100);
            field(line, "message", value(json, "message"), 500);
            field(line, "error", value(json, "error"), 300);
            field(line, "stack", value(json, "stack"), 1000);
            field(line, "data", value(json, "data"), 500);
            field(line, "time", value(json, "time"), 40);
        }
        field(line, "ua", req.getHeader("User-Agent"), 150);
        clientLog.warn(line.toString());

        // 7.
        return new ResponseEntity<>(HttpStatus.NO_CONTENT);
    }

    /** The client's address: X-Real-IP from NGINX if it looks like an address, else the socket address. */
    // 261219 - Package-visible (was private): GistController uses it too (B8).
    static String clientIp(HttpServletRequest req) {
        String header = req.getHeader("X-Real-IP");
        if (header != null && IP_PATTERN.matcher(header).matches()) {
            return header;
        }
        return req.getRemoteAddr();
    }

    /** A field as text: a JSON string as it is, other JSON (an array, a number) as compact JSON. */
    private static String value(JsonNode json, String name) {
        JsonNode v = json.get(name);
        if (v == null || v.isNull()) return null;
        return v.isTextual() ? v.asText() : v.toString();
    }

    /** Appends  name="value"  (cut and cleaned). Empty values are left out. */
    private static void field(StringBuilder line, String name, String value, int max) {
        if (value == null || value.isEmpty()) return;
        line.append(' ').append(name).append("=\"").append(clean(value, max)).append('"');
    }

    /**
     * Cuts the text to max characters, then makes it safe for ONE log line:
     * CR LF / LF / CR -> " | ", tab -> space, other control characters and the Unicode line and
     * direction characters -> '?', and " and \ get a backslash (so a value cannot end its quotes).
     */
    static String clean(String text, int max) {
        String s = text.length() > max ? text.substring(0, max) + "…[cut]" : text;
        s = s.replace("\r\n", "\n");
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\r') {
                out.append(" | ");
            } else if (c == '\t') {
                out.append(' ');
            } else if (c < 0x20 || c == 0x7F || c == 0x85
                    || c == 0x2028 || c == 0x2029                // Unicode line/paragraph separator
                    || (c >= 0x202A && c <= 0x202E)              // direction overrides (text can look reversed)
                    || (c >= 0x2066 && c <= 0x2069)) {
                out.append('?');
            } else if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
