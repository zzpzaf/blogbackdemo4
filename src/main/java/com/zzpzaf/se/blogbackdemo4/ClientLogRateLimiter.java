// ClientLogRateLimiter.java
// 261217 - Created (backlog B2, POST /blogapi/logs - the rate limit for the public log endpoint).
// ---------------------------------------------------------------
// PURPOSE        – POST /blogapi/logs is public (no login, architecture §6.5). Without a limit,
//                  one visitor or bot could fill the backend log with millions of lines. This
//                  class decides if one more request may be written to the log.
// WHAT IT DOES   – Counts requests in fixed one-minute windows (the current minute of the
//                  clock). When the minute changes, every counter starts again at 0.
//                  - at most PER_IP_LIMIT (30) requests per IP address in one minute;
//                  - at most GLOBAL_LIMIT (300) requests in total in one minute;
//                  - at most MAX_TRACKED_IPS (10,000) different addresses in one minute; a new
//                    address after that counts as "over the limit" (memory cannot grow).
//                  A refused request is not counted. The first refusal in a minute writes ONE
//                  warning line (logger CLIENT); later refusals in the same minute write nothing.
//                  In memory only, no library: the counters are lost on a restart (that is fine).
// HOW IT INTERACTS WITH THE OTHER FILES – ClientLogController calls tryAcquire(ip) before it
//                  reads the body, and answers 429 when it returns false. It is a Spring
//                  @Component, so there is one shared instance.
// DOCS (net2/docs) – architecture/ARCHITECTURE_v19.md §3.2, §3.5;
//                  frontend/logging-design.md §13.6, §13.7; general/backlog.md B2
// ---------------------------------------------------------------
package com.zzpzaf.se.blogbackdemo4;

import java.util.HashMap;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.stereotype.Component;

@Component
public class ClientLogRateLimiter {

    static final int PER_IP_LIMIT = 30;
    static final int GLOBAL_LIMIT = 300;
    static final int MAX_TRACKED_IPS = 10_000;

    private final Log clientLog = LogFactory.getLog("CLIENT");

    // All fields are used only inside the synchronized method below. The traffic on this
    // endpoint is small, so one lock is simpler and safe enough.
    private long window = -1;                          // the current minute (epoch minutes)
    private final Map<String, Integer> perIp = new HashMap<>();
    private int global = 0;
    private boolean warnedInThisWindow = false;

    /** Returns true if one more request from this address may be logged now. */
    public synchronized boolean tryAcquire(String ip) {
        long minute = System.currentTimeMillis() / 60_000;
        if (minute != window) {                        // a new minute: start again
            window = minute;
            perIp.clear();
            global = 0;
            warnedInThisWindow = false;
        }

        Integer count = perIp.get(ip);
        String reason = null;
        if (global >= GLOBAL_LIMIT) {
            reason = "global limit " + GLOBAL_LIMIT + "/min";
        } else if (count == null && perIp.size() >= MAX_TRACKED_IPS) {
            reason = "more than " + MAX_TRACKED_IPS + " addresses in this minute";
        } else if (count != null && count >= PER_IP_LIMIT) {
            reason = "per-IP limit " + PER_IP_LIMIT + "/min";
        }

        if (reason != null) {
            if (!warnedInThisWindow) {
                warnedInThisWindow = true;
                clientLog.warn("rate limit reached (ip=" + ip + ", " + reason
                        + "); more refusals in this minute are not logged");
            }
            return false;
        }

        perIp.put(ip, count == null ? 1 : count + 1);
        global++;
        return true;
    }
}
