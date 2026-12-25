package nl.dxjungle.jl1;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JungleBBS internet client (v0.2.23) — pure Java, no Android,
 * no external dependencies, so the JVM tests cover the wire
 * logic (tests/Jl1Test.java). HttpURLConnection only.
 *
 * Server contract as verified 2026-12-25 against the live
 * DX Jungle site (server side is Codex's; this client only
 * hooks into the existing API as-is, nothing server-side is
 * changed here):
 *   - Login: POST form fields login+password to
 *     /login/index.php -> session cookie DXJUNGLESESSID,
 *     redirect to /account/dashboard.php (or a recovery-code
 *     page when the account needs one).
 *   - GET /tech/junglebbs.php (authenticated) carries
 *     data-csrf="TOKEN" in the page.
 *   - API: POST /api/junglebbs.php, JSON
 *     {action:start|command|heartbeat, session, command},
 *     header X-CSRF-Token + the session cookie. start returns
 *     the BBS session id (48 hex) + text/prompt; command
 *     returns text/prompt/clear/disconnected. Server limits:
 *     120 commands/min, heartbeat every 30 s, presence
 *     expires after 2 min without heartbeat.
 *   - Jungle Signal Reporter (separate from the BBS):
 *     GET /api/psk-reporter.php with the same auth session
 *     returns {ok, loggedIn, reports:[{txCall, rxCall,
 *     txGrid, rxGrid, band, mode, frequencyMHz, distanceKm,
 *     bearing, ageSeconds, ...}], status:{connected,
 *     lastMessageAt}, profile, stats, available}.
 *
 * The base URL is configurable so the same client works
 * against dxjungle.nl (default, HTTPS) or a home server the
 * operator switches on (LAN address, possibly plain HTTP —
 * the UI warns and asks before sending a password over
 * cleartext; see docs/BBS-CLIENT.md).
 *
 * Secrets: the password is only ever held by the caller and
 * passed to login(); this class never stores or logs it.
 * The session cookie + CSRF token + BBS session id live in
 * memory only and are dropped by clear(). Error messages
 * never contain credentials, cookies or tokens.
 *
 * Since v0.2.24 this client also fetches the one-use
 * HTTPS grants for the JL1 BBS-via-radio visitor client
 * (BbsRadio) from /api/junglelink-bbs.php, reusing the
 * same login session + CSRF. No password or grant token
 * is ever logged. See docs/BBS-CLIENT.md.
 */
public final class BbsClient {

    public static final String DEFAULT_BASE_URL = "https://dxjungle.nl";
    /** Server presence expiry is 2 min; heartbeat at 30 s. */
    public static final long HEARTBEAT_MS = 30000L;
    static final int CONNECT_TIMEOUT_MS = 10000;
    static final int READ_TIMEOUT_MS = 15000;
    static final int MAX_BODY_BYTES = 512 * 1024;
    static final String USER_AGENT =
            "JL1Chat/0.2.24 (Android; DXJungle.nl)";

    /** What went wrong, in terms the UI can act on. */
    public enum Kind {
        /** Server off / unreachable / DNS / timeout. */
        NETWORK,
        /** Wrong username/password, or recovery code needed. */
        AUTH,
        /** Was logged in, session gone: ask to log in again. */
        SESSION_EXPIRED,
        /** Server answered with an error status. */
        SERVER,
        /** Answer did not match the expected contract. */
        PROTOCOL,
        /** Server rate limit (120 commands/min). */
        RATE_LIMIT
    }

    public static final class BbsException extends Exception {
        public final Kind kind;
        public BbsException(Kind kind, String message) {
            super(message);
            this.kind = kind;
        }
    }

    /** One BBS API answer (start/command/heartbeat). */
    public static final class Result {
        public String session = "";
        public String text = "";
        public String prompt = "";
        public boolean clear;
        public boolean disconnected;
    }

    private final String baseUrl;
    private final Map<String, String> cookies =
            new LinkedHashMap<>();
    private String csrfToken = "";
    private String sessionId = "";
    private boolean loggedIn;

    public BbsClient(String baseUrl) throws BbsException {
        String normalized = normalizeBaseUrl(baseUrl);
        if (normalized == null) {
            throw new BbsException(Kind.PROTOCOL,
                    "That server address does not look right. "
                            + "Use e.g. https://dxjungle.nl or "
                            + "http://192.168.1.10:8080 for a "
                            + "home server.");
        }
        this.baseUrl = normalized;
    }

    public String baseUrl() { return baseUrl; }
    public boolean isLoggedIn() { return loggedIn; }
    public boolean hasSession() {
        return loggedIn && !sessionId.isEmpty();
    }
    public boolean isCleartext() { return isCleartext(baseUrl); }

    /** Drop cookie, CSRF token and BBS session (logout). */
    public synchronized void clear() {
        cookies.clear();
        csrfToken = "";
        sessionId = "";
        loggedIn = false;
    }

    // ---------------------------------------------------- URL rules

    /**
     * Normalize a user-typed server address, or null when it
     * cannot be a BBS server: only http/https, a real host,
     * no embedded credentials, no query/fragment. A missing
     * scheme means https:// (never silently cleartext). A
     * path is allowed (home server under a sub-path); the
     * trailing slash is stripped so endpoint joins are clean.
     */
    public static String normalizeBaseUrl(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ' || c == '"' || c == '<' || c == '>') {
                return null;
            }
        }
        String lower = s.toLowerCase(Locale.US);
        if (!lower.startsWith("http://")
                && !lower.startsWith("https://")) {
            if (s.contains("://")) return null; // other scheme
            s = "https://" + s;
        }
        URL url;
        try {
            url = new URL(s);
        } catch (MalformedURLException e) {
            return null;
        }
        String protocol = url.getProtocol().toLowerCase(Locale.US);
        if (!protocol.equals("http") && !protocol.equals("https")) {
            return null;
        }
        if (url.getUserInfo() != null) return null;
        if (url.getQuery() != null || url.getRef() != null) {
            return null;
        }
        String host = url.getHost();
        if (host == null || host.isEmpty()) return null;
        int port = url.getPort();
        if (port == 0 || port > 65535) return null;
        String path = url.getPath() == null ? "" : url.getPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        StringBuilder out = new StringBuilder();
        out.append(protocol).append("://").append(host);
        if (port > 0) out.append(':').append(port);
        out.append(path);
        return out.toString();
    }

    public static boolean isCleartext(String normalizedBaseUrl) {
        return normalizedBaseUrl != null
                && normalizedBaseUrl.startsWith("http://");
    }

    /**
     * LAN / loopback / .local host: plain HTTP there is the
     * normal home-server case (still warned about in the UI,
     * because the password crosses the LAN in cleartext).
     */
    public static boolean isLocalHost(String normalizedBaseUrl) {
        if (normalizedBaseUrl == null) return false;
        String host;
        try {
            host = new URL(normalizedBaseUrl).getHost()
                    .toLowerCase(Locale.US);
        } catch (MalformedURLException e) {
            return false;
        }
        if (host.equals("localhost") || host.endsWith(".local")
                || host.equals("::1")) {
            return true;
        }
        String[] parts = host.split("\\.");
        if (parts.length == 4) {
            int[] n = new int[4];
            for (int i = 0; i < 4; i++) {
                try {
                    n[i] = Integer.parseInt(parts[i]);
                } catch (NumberFormatException e) {
                    return false;
                }
                if (n[i] < 0 || n[i] > 255) return false;
            }
            return n[0] == 10 || n[0] == 127
                    || (n[0] == 172 && n[1] >= 16 && n[1] <= 31)
                    || (n[0] == 192 && n[1] == 168)
                    || (n[0] == 169 && n[1] == 254);
        }
        return false;
    }

    // ---------------------------------------------------- login flow

    /** Where a login POST redirect landed. */
    public enum LoginOutcome { OK, BAD_CREDENTIALS, RECOVERY, UNKNOWN }

    /**
     * Classify the login redirect: dashboard (or straight to
     * the BBS page) = logged in; back at the login page =
     * wrong credentials; a recovery page = the account needs
     * its recovery code on the website first. A 200 without
     * redirect means the login form came back: bad login.
     */
    public static LoginOutcome classifyLogin(int status,
                                             String location) {
        String loc = location == null ? ""
                : location.toLowerCase(Locale.US);
        if (loc.contains("recovery")) return LoginOutcome.RECOVERY;
        if (loc.contains("/account/dashboard")
                || loc.contains("junglebbs")) {
            return LoginOutcome.OK;
        }
        if (loc.contains("/login")) {
            return LoginOutcome.BAD_CREDENTIALS;
        }
        if (status == 200) return LoginOutcome.BAD_CREDENTIALS;
        if (status >= 300 && status < 400 && !loc.isEmpty()) {
            // Some other authenticated landing page.
            return LoginOutcome.OK;
        }
        return LoginOutcome.UNKNOWN;
    }

    /**
     * Log in with the website account and fetch the CSRF
     * token from the BBS page. Does not start a BBS session
     * yet (see start()). The password is used for this call
     * only and never stored.
     */
    public synchronized void login(String username, String password)
            throws BbsException {
        clear();
        if (username == null || username.trim().isEmpty()
                || password == null || password.isEmpty()) {
            throw new BbsException(Kind.AUTH,
                    "Enter your DX Jungle username and password.");
        }
        // Prime the session cookie jar like a browser would.
        request("GET", "/login/index.php", null, null, false);
        String form = "login=" + formEncode(username.trim())
                + "&password=" + formEncode(password);
        Response resp = request("POST", "/login/index.php", form,
                "application/x-www-form-urlencoded", false);
        LoginOutcome outcome = classifyLogin(resp.status,
                resp.location);
        if (outcome == LoginOutcome.RECOVERY) {
            clear();
            throw new BbsException(Kind.AUTH,
                    "This account needs its recovery code first. "
                            + "Log in once on the website to "
                            + "finish that, then try here again.");
        }
        if (outcome != LoginOutcome.OK) {
            clear();
            throw new BbsException(Kind.AUTH,
                    "Login failed — wrong username or password?");
        }
        // Authenticated BBS page carries the CSRF token.
        Response page = request("GET", "/tech/junglebbs.php",
                null, null, true);
        if (page.status == 401 || page.status == 403
                || isLoginRedirect(page)) {
            clear();
            throw new BbsException(Kind.AUTH,
                    "Login failed — wrong username or password?");
        }
        if (page.status != 200) {
            throw mapHttpError(page.status, page.body);
        }
        csrfToken = extractCsrf(page.body);
        if (csrfToken.isEmpty()) {
            throw new BbsException(Kind.PROTOCOL,
                    "Logged in, but the BBS page gave no CSRF "
                            + "token. The server may have changed; "
                            + "try the website BBS to check.");
        }
        loggedIn = true;
    }

    private static boolean isLoginRedirect(Response resp) {
        return resp.status >= 300 && resp.status < 400
                && resp.location != null
                && resp.location.toLowerCase(Locale.US)
                        .contains("/login");
    }

    private static final Pattern CSRF_PATTERN = Pattern.compile(
            "data-csrf\\s*=\\s*\"([^\"]+)\""
                    + "|data-csrf\\s*=\\s*'([^']+)'");

    /** Extract data-csrf="TOKEN" from the BBS page, or "". */
    public static String extractCsrf(String html) {
        if (html == null) return "";
        Matcher m = CSRF_PATTERN.matcher(html);
        if (!m.find()) return "";
        String token = m.group(1) != null ? m.group(1) : m.group(2);
        return token == null ? "" : token.trim();
    }

    // ---------------------------------------------------- BBS API

    /** Start a BBS session; returns the welcome text/prompt. */
    public synchronized Result start() throws BbsException {
        Result r = api("start", "");
        if (!r.session.isEmpty()) sessionId = r.session;
        if (sessionId.isEmpty()) {
            throw new BbsException(Kind.PROTOCOL,
                    "The BBS started without a session id.");
        }
        r.session = sessionId;
        return r;
    }

    /** Send one BBS command line (B, M, READ 3, POST, . …). */
    public synchronized Result command(String command)
            throws BbsException {
        if (!hasSession()) {
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Not connected to the BBS — log in first.");
        }
        Result r = api("command", command == null ? "" : command);
        if (r.disconnected) sessionId = "";
        return r;
    }

    /** Keep presence alive (call every HEARTBEAT_MS). */
    public synchronized Result heartbeat() throws BbsException {
        if (!hasSession()) {
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Not connected to the BBS — log in first.");
        }
        Result r = api("heartbeat", "");
        if (r.disconnected) sessionId = "";
        return r;
    }


    // -------------------------------------- JL1 radio BBS grants
    // /api/junglelink-bbs.php (dxjungle PR #1): GET returns
    // {csrf, gateways:[{identity,username}], publicOnly};
    // POST {action:"grant",identity,gateway,operation,link,
    // command} returns {request,token,gateway}; POST
    // {action:"verify",request,wire} returns {verified}.
    // The grant binds account + session + radio identity +
    // gateway + operation + exact command for 180 s; only
    // the token travels over the radio. Never log it.

    /** One active gateway from the status answer. */
    public static final class Gateway {
        public String identity = "";
        public String username = "";
    }

    /** A one-use radio grant. Token: radio only, never log. */
    public static final class Grant {
        public String request = "";
        public String token = "";
        /** Resolved gateway radio identity to address. */
        public String gateway = "";
    }

    /** Active gateways; also refreshes the CSRF token. */
    public synchronized java.util.List<Gateway> radioGateways()
            throws BbsException {
        Map<String, Object> map = radioApi("GET", null);
        java.util.List<Gateway> out =
                new java.util.ArrayList<Gateway>();
        Object rows = map.get("gateways");
        if (rows instanceof java.util.List) {
            for (Object row : (java.util.List<?>) rows) {
                if (!(row instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> r =
                        (Map<String, Object>) row;
                Gateway g = new Gateway();
                g.identity = stringField(r, "identity");
                g.username = stringField(r, "username");
                if (!g.identity.isEmpty()) out.add(g);
            }
        }
        return out;
    }

    /**
     * Fetch a one-use grant for one radio operation. The
     * command must already be cleaned (BbsRadio.cleanCommand)
     * so the wire text equals the granted text exactly.
     */
    public synchronized Grant radioGrant(String identity,
                                         String gateway,
                                         String operation,
                                         String link,
                                         String command)
            throws BbsException {
        String json = "{\"action\":\"grant\""
                + ",\"identity\":\"" + jsonEscape(identity)
                + "\",\"gateway\":\"" + jsonEscape(gateway)
                + "\",\"operation\":\""
                + jsonEscape(operation)
                + "\",\"link\":\"" + jsonEscape(link)
                + "\",\"command\":\"" + jsonEscape(command)
                + "\"}";
        Map<String, Object> map = radioApi("POST", json);
        Grant g = new Grant();
        g.request = stringField(map, "request");
        g.token = stringField(map, "token");
        g.gateway = stringField(map, "gateway");
        if (!BbsRadio.isHex(g.request, 32)
                || !BbsRadio.isHex(g.token, 48)
                || g.gateway.isEmpty()) {
            throw new BbsException(Kind.PROTOCOL,
                    "The BBS grant answer did not match the "
                            + "expected form. The server may "
                            + "have changed; try again later.");
        }
        return g;
    }

    /**
     * Receipt check: true only when the exact received wire
     * bytes match the server-stored response for this
     * request. Returns a boolean, never replacement content.
     */
    public synchronized boolean radioVerify(String request,
                                            String wire)
            throws BbsException {
        String json = "{\"action\":\"verify\""
                + ",\"request\":\"" + jsonEscape(request)
                + "\",\"wire\":\"" + jsonEscape(wire)
                + "\"}";
        Map<String, Object> map = radioApi("POST", json);
        return Boolean.TRUE.equals(map.get("verified"));
    }

    private Map<String, Object> radioApi(String method,
                                         String json)
            throws BbsException {
        if (!loggedIn) {
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Not logged in — log in with your DX "
                            + "Jungle account first (BBS tab, "
                            + "internet section).");
        }
        Response resp = request(method,
                "/api/junglelink-bbs.php", json,
                json == null ? null : "application/json",
                false);
        if (resp.status == 401 || isLoginRedirect(resp)) {
            loggedIn = false;
            sessionId = "";
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Your login session expired. Log in again "
                            + "to use the BBS via radio.");
        }
        Map<String, Object> map = tryParseObject(resp.body);
        if (resp.status == 404) {
            throw new BbsException(Kind.SERVER,
                    "This server has no JL1 radio BBS gateway "
                            + "API yet (404). It needs the "
                            + "updated JungleLink Studio BBS "
                            + "gateway on dxjungle.nl.");
        }
        if (resp.status != 200) {
            // 403 = CSRF, 409 = busy / no gateway / session
            // expired: the server message is written for the
            // visitor, show it as-is (it never holds tokens).
            String error = map == null ? ""
                    : stringField(map, "error");
            if (!error.isEmpty()) {
                throw new BbsException(
                        resp.status == 429
                                ? Kind.RATE_LIMIT : Kind.SERVER,
                        error);
            }
            throw mapHttpError(resp.status, resp.body);
        }
        if (map == null) {
            throw new BbsException(Kind.PROTOCOL,
                    "The radio BBS API sent an answer the app "
                            + "could not read.");
        }
        String csrf = stringField(map, "csrf");
        if (!csrf.isEmpty()) csrfToken = csrf;
        return map;
    }

    private Result api(String action, String command)
            throws BbsException {
        if (!loggedIn) {
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Not logged in — log in first.");
        }
        String json = buildApiJson(action, sessionId, command);
        Response resp = request("POST", "/api/junglebbs.php", json,
                "application/json", false);
        if (resp.status == 429) {
            throw new BbsException(Kind.RATE_LIMIT,
                    "Slow down — the BBS allows 120 commands "
                            + "per minute.");
        }
        if (resp.status == 401 || resp.status == 403
                || isLoginRedirect(resp)) {
            sessionId = "";
            loggedIn = false;
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Your login session expired. Log in again "
                            + "to reconnect to the BBS.");
        }
        Map<String, Object> map = tryParseObject(resp.body);
        if (resp.status != 200) {
            throw mapHttpError(resp.status, resp.body);
        }
        if (map == null) {
            throw new BbsException(Kind.PROTOCOL,
                    "The BBS sent an answer the app could not "
                            + "read. Try again, or check the "
                            + "website BBS.");
        }
        String error = stringField(map, "error");
        if (!error.isEmpty()
                && !Boolean.TRUE.equals(map.get("ok"))) {
            throw mapApiError(error);
        }
        Result r = new Result();
        r.session = firstNonEmpty(stringField(map, "session"),
                stringField(map, "sessionId"),
                stringField(map, "id"));
        r.text = firstNonEmpty(stringField(map, "text"),
                stringField(map, "output"),
                stringField(map, "message"));
        r.prompt = stringField(map, "prompt");
        r.clear = Boolean.TRUE.equals(map.get("clear"));
        r.disconnected =
                Boolean.TRUE.equals(map.get("disconnected"));
        return r;
    }

    /** Map a server error string to a friendly, actionable one. */
    public static BbsException mapApiError(String error) {
        String e = error == null ? ""
                : error.toLowerCase(Locale.US);
        if (e.contains("session") || e.contains("login")
                || e.contains("auth") || e.contains("expired")
                || e.contains("csrf")) {
            return new BbsException(Kind.SESSION_EXPIRED,
                    "Your login session expired. Log in again "
                            + "to reconnect to the BBS.");
        }
        if (e.contains("rate") || e.contains("too many")
                || e.contains("limit")) {
            return new BbsException(Kind.RATE_LIMIT,
                    "Slow down — the BBS allows 120 commands "
                            + "per minute.");
        }
        return new BbsException(Kind.SERVER,
                "The BBS said: " + error);
    }

    public static BbsException mapHttpError(int status, String body) {
        if (status == 429) {
            return new BbsException(Kind.RATE_LIMIT,
                    "Slow down — the BBS allows 120 commands "
                            + "per minute.");
        }
        if (status == 401 || status == 403) {
            return new BbsException(Kind.SESSION_EXPIRED,
                    "Your login session expired. Log in again "
                            + "to reconnect to the BBS.");
        }
        if (status == 404) {
            return new BbsException(Kind.SERVER,
                    "No JungleBBS found at this server address "
                            + "(404). Check the server URL — a "
                            + "home server must run the DX Jungle "
                            + "site with the BBS switched on.");
        }
        Map<String, Object> map = tryParseObject(body);
        if (map != null) {
            String error = stringField(map, "error");
            if (!error.isEmpty()) return mapApiError(error);
        }
        if (status >= 500) {
            return new BbsException(Kind.SERVER,
                    "The server hit a problem (HTTP " + status
                            + "). Is the home server fully "
                            + "started? Try again in a moment.");
        }
        return new BbsException(Kind.SERVER,
                "The server answered HTTP " + status + ".");
    }

    // ---------------------------------------------------- Signal Reporter

    /**
     * Latest Jungle Signal Reporter spots as display lines
     * (empty list when the feed has nothing / is not
     * available). Needs the login session, like the website.
     */
    public synchronized List<String> signalReporter()
            throws BbsException {
        if (!loggedIn) {
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Log in first — the Signal Reporter uses "
                            + "your DX Jungle login.");
        }
        Response resp = request("GET",
                "/api/psk-reporter.php?perspective=all-live"
                        + "&minutes=60&band=all&mode=all&limit=50",
                null, null, false);
        if (resp.status == 401 || resp.status == 403
                || isLoginRedirect(resp)) {
            loggedIn = false;
            sessionId = "";
            throw new BbsException(Kind.SESSION_EXPIRED,
                    "Your login session expired. Log in again.");
        }
        if (resp.status == 404) {
            List<String> lines = new ArrayList<>();
            lines.add("Signal Reporter is not available on "
                    + "this server.");
            return lines;
        }
        if (resp.status != 200) {
            throw mapHttpError(resp.status, resp.body);
        }
        return formatReporter(resp.body);
    }

    /**
     * Format a psk-reporter API answer as terminal lines.
     * Field names follow site/js/reporter.js: reports[]
     * {txCall, rxCall, txGrid, rxGrid, band, mode,
     * frequencyMHz, distanceKm, bearing, ageSeconds} and
     * status{connected, lastMessageAt}. There is no SNR
     * field in the feed, so none is shown. Unknown/missing
     * fields degrade to a shorter line, never a crash.
     */
    public static List<String> formatReporter(String json) {
        List<String> lines = new ArrayList<>();
        Map<String, Object> map = tryParseObject(json);
        if (map == null) {
            lines.add("Signal Reporter: unreadable answer "
                    + "from the server.");
            return lines;
        }
        Object statusObj = map.get("status");
        if (statusObj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> status =
                    (Map<String, Object>) statusObj;
            boolean connected =
                    Boolean.TRUE.equals(status.get("connected"));
            lines.add("Jungle Signal Reporter — PSK Reporter "
                    + "feed " + (connected ? "live" : "cached/down"));
        } else {
            lines.add("Jungle Signal Reporter");
        }
        Object reportsObj = map.get("reports");
        if (!(reportsObj instanceof List)
                || ((List<?>) reportsObj).isEmpty()) {
            lines.add("No spots in the last hour yet. "
                    + "No bananas flying 🍌");
            return lines;
        }
        List<?> reports = (List<?>) reportsObj;
        int shown = 0;
        for (Object item : reports) {
            if (!(item instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> r = (Map<String, Object>) item;
            lines.add(reporterLine(r));
            if (++shown >= 30) break;
        }
        if (reports.size() > shown) {
            lines.add("… and " + (reports.size() - shown)
                    + " more spots (website map shows all).");
        }
        return lines;
    }

    static String reporterLine(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder();
        String tx = stringField(r, "txCall");
        String rx = stringField(r, "rxCall");
        sb.append(tx.isEmpty() ? "?" : tx);
        if (!rx.isEmpty()) sb.append(" → ").append(rx);
        String band = stringField(r, "band");
        String mode = stringField(r, "mode");
        if (!band.isEmpty() || !mode.isEmpty()) {
            sb.append(" · ").append(band);
            if (!mode.isEmpty()) sb.append(' ').append(mode);
        }
        double freq = numberField(r, "frequencyMHz");
        if (freq > 0) {
            sb.append(' ').append(String.format(Locale.US,
                    "%.4f MHz", freq));
        }
        String txGrid = stringField(r, "txGrid");
        String rxGrid = stringField(r, "rxGrid");
        if (!txGrid.isEmpty() || !rxGrid.isEmpty()) {
            sb.append(" · ").append(txGrid);
            if (!rxGrid.isEmpty()) sb.append("→").append(rxGrid);
        }
        double km = numberField(r, "distanceKm");
        if (km > 0) {
            sb.append(" · ").append(Math.round(km)).append(" km");
        }
        double age = numberField(r, "ageSeconds");
        if (age >= 0 && r.containsKey("ageSeconds")) {
            sb.append(" · ").append(ageLabel(age)).append(" ago");
        }
        return sb.toString();
    }

    static String ageLabel(double seconds) {
        long s = Math.max(0, Math.round(seconds));
        if (s < 60) return s + "s";
        if (s < 3600) return Math.round(s / 60.0) + "m";
        return Math.round(s / 3600.0) + "h";
    }

    // ---------------------------------------------------- JSON (minimal)

    /** {"action":…,"session":…,"command":…} with escaping. */
    public static String buildApiJson(String action, String session,
                                      String command) {
        return "{\"action\":\"" + jsonEscape(action)
                + "\",\"session\":\"" + jsonEscape(session)
                + "\",\"command\":\"" + jsonEscape(command)
                + "\"}";
    }

    public static String jsonEscape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US,
                                "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    /** Parse a JSON object, or null when it is not one. */
    public static Map<String, Object> tryParseObject(String json) {
        if (json == null) return null;
        try {
            Object value = new JsonParser(json).parse();
            if (value instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) value;
                return map;
            }
        } catch (RuntimeException ignored) {
            // fall through: not JSON we can use
        }
        return null;
    }

    static String stringField(Map<String, Object> map, String key) {
        Object v = map == null ? null : map.get(key);
        return v instanceof String ? (String) v : "";
    }

    static double numberField(Map<String, Object> map, String key) {
        Object v = map == null ? null : map.get(key);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.isEmpty()) return v;
        }
        return "";
    }

    /**
     * Tiny recursive-descent JSON parser (objects, arrays,
     * strings with escapes incl. surrogate pairs, numbers,
     * true/false/null). Enough for the BBS + reporter APIs;
     * bounded input size keeps a hostile/broken server from
     * exhausting memory. Throws IllegalArgumentException on
     * malformed input.
     */
    static final class JsonParser {
        private final String s;
        private int pos;

        JsonParser(String s) { this.s = s; }

        Object parse() {
            Object value = value(0);
            skipWs();
            if (pos != s.length()) throw fail();
            return value;
        }

        private IllegalArgumentException fail() {
            return new IllegalArgumentException(
                    "bad JSON at " + pos);
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n'
                        || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private Object value(int depth) {
            if (depth > 64) throw fail();
            skipWs();
            if (pos >= s.length()) throw fail();
            char c = s.charAt(pos);
            switch (c) {
                case '{': return object(depth);
                case '[': return array(depth);
                case '"': return string();
                case 't': return literal("true", Boolean.TRUE);
                case 'f': return literal("false", Boolean.FALSE);
                case 'n': return literal("null", null);
                default: return number();
            }
        }

        private Object literal(String word, Object value) {
            if (!s.startsWith(word, pos)) throw fail();
            pos += word.length();
            return value;
        }

        private Map<String, Object> object(int depth) {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++; // {
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != '"') {
                    throw fail();
                }
                String key = string();
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != ':') {
                    throw fail();
                }
                pos++;
                map.put(key, value(depth + 1));
                skipWs();
                if (pos >= s.length()) throw fail();
                char c = s.charAt(pos);
                if (c == '}') { pos++; return map; }
                if (c != ',') throw fail();
                pos++;
            }
        }

        private List<Object> array(int depth) {
            List<Object> list = new ArrayList<>();
            pos++; // [
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(value(depth + 1));
                skipWs();
                if (pos >= s.length()) throw fail();
                char c = s.charAt(pos);
                if (c == ']') { pos++; return list; }
                if (c != ',') throw fail();
                pos++;
            }
        }

        private String string() {
            StringBuilder sb = new StringBuilder();
            pos++; // opening quote
            while (true) {
                if (pos >= s.length()) throw fail();
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= s.length()) throw fail();
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) throw fail();
                            int code;
                            try {
                                code = Integer.parseInt(
                                        s.substring(pos, pos + 4),
                                        16);
                            } catch (NumberFormatException e) {
                                throw fail();
                            }
                            pos += 4;
                            sb.append((char) code);
                            break;
                        default: throw fail();
                    }
                } else {
                    sb.append(c);
                }
            }
        }

        private Double number() {
            int start = pos;
            while (pos < s.length()
                    && "-+0123456789.eE".indexOf(s.charAt(pos)) >= 0) {
                pos++;
            }
            if (start == pos) throw fail();
            try {
                return Double.valueOf(s.substring(start, pos));
            } catch (NumberFormatException e) {
                throw fail();
            }
        }
    }

    // ---------------------------------------------------- HTTP plumbing

    /** application/x-www-form-urlencoded encoding (login). */
    public static String formEncode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value,
                    "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    static final class Response {
        int status;
        String location;
        String body = "";
    }

    /**
     * One HTTP request with the cookie jar. Redirects are
     * never auto-followed: login needs the Location, and a
     * redirect to /login is how session expiry shows up.
     * followGet follows up to 5 GET redirects manually
     * (the BBS page may canonicalize its URL).
     */
    private Response request(String method, String path, String body,
                             String contentType, boolean followGet)
            throws BbsException {
        String url = baseUrl + path;
        for (int hop = 0; hop <= 5; hop++) {
            Response resp = requestOnce(method, url, body,
                    contentType);
            boolean redirect = resp.status == 301
                    || resp.status == 302 || resp.status == 303
                    || resp.status == 307 || resp.status == 308;
            if (!followGet || !redirect || resp.location == null
                    || resp.location.isEmpty()) {
                return resp;
            }
            try {
                url = new URL(new URL(url), resp.location)
                        .toString();
            } catch (MalformedURLException e) {
                return resp;
            }
            if (resp.status == 303) {
                method = "GET";
                body = null;
                contentType = null;
            }
        }
        throw new BbsException(Kind.PROTOCOL,
                "The server kept redirecting. Check the "
                        + "server URL.");
    }

    private Response requestOnce(String method, String url,
                                 String body, String contentType)
            throws BbsException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod(method);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept",
                    "application/json, text/html");
            if (!cookies.isEmpty()) {
                StringBuilder cookie = new StringBuilder();
                for (Map.Entry<String, String> e
                        : cookies.entrySet()) {
                    if (cookie.length() > 0) cookie.append("; ");
                    cookie.append(e.getKey()).append('=')
                            .append(e.getValue());
                }
                conn.setRequestProperty("Cookie", cookie.toString());
            }
            if (!csrfToken.isEmpty()
                    && url.contains("/api/")) {
                conn.setRequestProperty("X-CSRF-Token", csrfToken);
            }
            if (body != null) {
                byte[] bytes = body.getBytes("UTF-8");
                conn.setDoOutput(true);
                if (contentType != null) {
                    conn.setRequestProperty("Content-Type",
                            contentType);
                }
                conn.setRequestProperty("Content-Length",
                        String.valueOf(bytes.length));
                OutputStream out = conn.getOutputStream();
                out.write(bytes);
                out.close();
            }
            Response resp = new Response();
            resp.status = conn.getResponseCode();
            resp.location = conn.getHeaderField("Location");
            storeCookies(conn);
            InputStream in = resp.status >= 400
                    ? conn.getErrorStream()
                    : conn.getInputStream();
            resp.body = readBounded(in);
            return resp;
        } catch (UnknownHostException e) {
            throw new BbsException(Kind.NETWORK,
                    "Server not found — check the server URL "
                            + "and your connection. Is the home "
                            + "server switched on?");
        } catch (SocketTimeoutException e) {
            throw new BbsException(Kind.NETWORK,
                    "The server did not answer in time. Is "
                            + "the home server switched on?");
        } catch (IOException e) {
            throw new BbsException(Kind.NETWORK,
                    "Could not reach the server ("
                            + e.getClass().getSimpleName()
                            + "). Is the home server switched "
                            + "on, and are you on the same "
                            + "network?");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void storeCookies(HttpURLConnection conn) {
        for (Map.Entry<String, List<String>> header
                : conn.getHeaderFields().entrySet()) {
            if (header.getKey() == null
                    || !header.getKey()
                            .equalsIgnoreCase("Set-Cookie")) {
                continue;
            }
            for (String value : header.getValue()) {
                if (value == null) continue;
                String pair = value.split(";", 2)[0].trim();
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String name = pair.substring(0, eq).trim();
                String cookieValue =
                        pair.substring(eq + 1).trim();
                if (cookieValue.isEmpty()
                        || cookieValue.equalsIgnoreCase("deleted")) {
                    cookies.remove(name);
                } else {
                    cookies.put(name, cookieValue);
                }
            }
        }
    }

    private static String readBounded(InputStream in)
            throws IOException {
        if (in == null) return "";
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BODY_BYTES) break;
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            try { in.close(); } catch (IOException ignored) { }
        }
    }
}
