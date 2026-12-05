package io.github.qaechi.client;

import io.github.qaechi.contracts.Extraction;
import io.github.qaechi.contracts.JobRequest;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A client for the qaechi-parser HTTP API. Immutable and thread-safe; build one per parser and
 * share it.
 *
 * <p>Calls throw {@link QaechiHttpException} for an HTTP error status, {@link QaechiException}
 * when the parser cannot be reached or answers something unreadable. Waiting calls throw
 * {@link QaechiJobFailedException} and {@link QaechiTimeoutException}; when the waiting thread is
 * interrupted they throw {@link QaechiException} with the interrupt flag set again.
 */
public final class QaechiClient {

    /** The header the parser reads the shared token from. */
    public static final String TOKEN_HEADER = "X-Internal-Token";

    private static final TypeReference<List<ParserInfo>> PARSERS = new TypeReference<>() { };
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };

    private final URI baseUrl;
    private final String token;
    private final Duration requestTimeout;
    private final Duration pollInterval;
    private final Duration jobTimeout;
    private final HttpClient http;
    private final JsonMapper json;
    private final Sleeper sleeper;

    private QaechiClient(Builder b) {
        String url = b.baseUrl.toString();
        this.baseUrl = URI.create(url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
        this.token = b.token;
        this.requestTimeout = b.requestTimeout;
        this.pollInterval = b.pollInterval;
        this.jobTimeout = b.jobTimeout;
        // HTTP/1.1: on plain http the JDK client would otherwise ask to upgrade to HTTP/2 (h2c),
        // which uvicorn refuses, and the request body never arrives.
        this.http = b.httpClient != null ? b.httpClient : HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(b.connectTimeout)
                .build();
        this.json = JsonMapper.builder().build();
        this.sleeper = b.sleeper;
    }

    /**
     * Start building a client.
     *
     * @param baseUrl where the parser listens, for example {@code http://127.0.0.1:3100}
     * @return a builder
     */
    public static Builder builder(URI baseUrl) {
        return new Builder(baseUrl);
    }

    /**
     * Where this client sends requests.
     *
     * @return the parser's base URL, without a trailing slash
     */
    public URI baseUrl() {
        return baseUrl;
    }

    /**
     * Submit a job: {@code POST /jobs}. Returns at once; the parser works in the background.
     *
     * @param request what to parse
     * @return the queued job
     */
    public Job submit(JobRequest request) {
        Objects.requireNonNull(request, "request");
        return send("POST", "/jobs", json.writeValueAsString(request), Job.class);
    }

    /**
     * Look up a job: {@code GET /jobs/{id}}.
     *
     * @param jobId the job
     * @return the job's current state
     * @throws QaechiHttpException with {@link QaechiHttpException#notFound()} for an unknown job
     */
    public Job job(String jobId) {
        return send("GET", "/jobs/" + segment(jobId), null, Job.class);
    }

    /**
     * Wait for a job to finish, polling at the configured interval up to the configured job timeout.
     *
     * @param jobId the job
     * @return the job, succeeded
     * @throws QaechiJobFailedException when the job failed
     * @throws QaechiTimeoutException   when it is still running at the deadline
     */
    public Job waitFor(String jobId) {
        return waitFor(jobId, jobTimeout);
    }

    /**
     * Wait for a job to finish, polling at the configured interval.
     *
     * @param jobId   the job
     * @param timeout how long to wait
     * @return the job, succeeded
     * @throws QaechiJobFailedException when the job failed
     * @throws QaechiTimeoutException   when it is still running at the deadline
     */
    public Job waitFor(String jobId, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        while (true) {
            Job job = job(jobId);
            if (job.succeeded()) {
                return job;
            }
            if (Job.FAILED.equals(job.status())) {
                throw new QaechiJobFailedException(job);
            }
            if (!Instant.now().isBefore(deadline)) {
                throw new QaechiTimeoutException(job);
            }
            try {
                sleeper.sleep(pollInterval);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new QaechiException("interrupted while waiting for job " + jobId, e);
            }
        }
    }

    /**
     * Read a result: {@code GET /results/{id}}.
     *
     * @param resultId the result, from {@link Job#resultId()} or a result event
     * @return the extraction
     * @throws QaechiHttpException with {@link QaechiHttpException#notFound()} for an unknown result
     */
    public Extraction result(String resultId) {
        return send("GET", "/results/" + segment(resultId), null, Extraction.class);
    }

    /**
     * List results, newest first: {@code GET /results}.
     *
     * @param documentId only results for this document, or null for all
     * @param limit      page size, 1 to 200
     * @param offset     results to skip
     * @return one page
     */
    public ResultPage results(String documentId, int limit, int offset) {
        if (limit < 1 || limit > 200 || offset < 0) {
            throw new IllegalArgumentException("limit must be 1 to 200 and offset at least 0");
        }
        String query = "?limit=" + limit + "&offset=" + offset
                + (documentId == null ? "" : "&documentId=" + URLEncoder.encode(documentId, StandardCharsets.UTF_8));
        return send("GET", "/results" + query, null, ResultPage.class);
    }

    /**
     * Submit a job, wait for it and read its result.
     *
     * @param request what to parse
     * @return the extraction
     * @throws QaechiJobFailedException when the job failed
     * @throws QaechiTimeoutException   when it is still running after the job timeout
     */
    public Extraction extract(JobRequest request) {
        Job done = waitFor(submit(request).jobId());
        return result(done.resultId());
    }

    /**
     * The parser plugins: {@code GET /parsers}.
     *
     * @return the loaded plugins
     */
    public List<ParserInfo> parsers() {
        return send("GET", "/parsers", null, PARSERS);
    }

    /**
     * The parser's health report: {@code GET /health}. Needs no token.
     *
     * @return the report, for example {@code status}, {@code version} and {@code queue}
     */
    public Map<String, Object> health() {
        return send("GET", "/health", null, MAP);
    }

    private <T> T send(String method, String path, String body, Class<T> type) {
        String text = exchange(method, path, body);
        try {
            return json.readValue(text, type);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new QaechiException(method + " " + path + ": unreadable response", e);
        }
    }

    private <T> T send(String method, String path, String body, TypeReference<T> type) {
        String text = exchange(method, path, body);
        try {
            return json.readValue(text, type);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new QaechiException(method + " " + path + ": unreadable response", e);
        }
    }

    private String exchange(String method, String path, String body) {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header(TOKEN_HEADER, token);
        if (body == null) {
            req.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            req.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        HttpResponse<String> resp;
        try {
            resp = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new QaechiException(method + " " + path + ": " + baseUrl + " not reachable: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new QaechiException(method + " " + path + ": interrupted", e);
        }
        if (resp.statusCode() / 100 != 2) {
            throw new QaechiHttpException(method, path.replaceFirst("\\?.*", ""), resp.statusCode(),
                    detail(resp.body()));
        }
        return resp.body();
    }

    /** FastAPI errors are {"detail": "..."} or, for validation, {"detail": [...]}. */
    private String detail(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        try {
            JsonNode node = json.readTree(body).get("detail");
            if (node != null) {
                return node.isString() ? node.stringValue() : node.toString();
            }
        } catch (JacksonException e) {
            // not JSON: keep the text
        }
        return body.length() > 500 ? body.substring(0, 500) + "..." : body;
    }

    private static String segment(String id) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("id is required");
        }
        return URLEncoder.encode(id, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Waits between polls; replaced in tests. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    /** Builds a {@link QaechiClient}. */
    public static final class Builder {
        private final URI baseUrl;
        private String token;
        private Duration connectTimeout = Duration.ofSeconds(10);
        private Duration requestTimeout = Duration.ofSeconds(30);
        private Duration pollInterval = Duration.ofMillis(500);
        private Duration jobTimeout = Duration.ofMinutes(10);
        private HttpClient httpClient;
        private Sleeper sleeper = d -> Thread.sleep(d.toMillis());

        private Builder(URI baseUrl) {
            this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
            if (!"http".equals(baseUrl.getScheme()) && !"https".equals(baseUrl.getScheme())) {
                throw new IllegalArgumentException("baseUrl must be http or https: " + baseUrl);
            }
        }

        /**
         * The shared token, {@code QAECHI_INTERNAL_TOKEN} of the parser. Required.
         *
         * @param token the token
         * @return this builder
         */
        public Builder token(String token) {
            this.token = token;
            return this;
        }

        /**
         * Time to open a connection. Default 10 seconds. Ignored with {@link #httpClient(HttpClient)}.
         *
         * @param connectTimeout the timeout
         * @return this builder
         */
        public Builder connectTimeout(Duration connectTimeout) {
            this.connectTimeout = positive("connectTimeout", connectTimeout);
            return this;
        }

        /**
         * Time for one request. Default 30 seconds.
         *
         * @param requestTimeout the timeout
         * @return this builder
         */
        public Builder requestTimeout(Duration requestTimeout) {
            this.requestTimeout = positive("requestTimeout", requestTimeout);
            return this;
        }

        /**
         * Time between polls while waiting for a job. Default 500 ms.
         *
         * @param pollInterval the interval
         * @return this builder
         */
        public Builder pollInterval(Duration pollInterval) {
            this.pollInterval = positive("pollInterval", pollInterval);
            return this;
        }

        /**
         * How long {@link QaechiClient#waitFor(String)} and {@link QaechiClient#extract(JobRequest)} wait.
         * Default 10 minutes.
         *
         * @param jobTimeout the timeout
         * @return this builder
         */
        public Builder jobTimeout(Duration jobTimeout) {
            this.jobTimeout = positive("jobTimeout", jobTimeout);
            return this;
        }

        /**
         * Use your own JDK client, for a proxy, TLS settings or an executor. Keep it on HTTP/1.1 when
         * the parser is reached over plain http.
         *
         * @param httpClient the client
         * @return this builder
         */
        public Builder httpClient(HttpClient httpClient) {
            this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
            return this;
        }

        Builder sleeper(Sleeper sleeper) {
            this.sleeper = sleeper;
            return this;
        }

        /**
         * Build the client.
         *
         * @return the client
         * @throws IllegalStateException when the token is missing
         */
        public QaechiClient build() {
            if (token == null || token.isBlank()) {
                throw new IllegalStateException("the parser token is not set (QAECHI_INTERNAL_TOKEN of qaechi-parser)");
            }
            return new QaechiClient(this);
        }

        private static Duration positive(String name, Duration d) {
            if (d == null || d.isZero() || d.isNegative()) {
                throw new IllegalArgumentException(name + " must be positive");
            }
            return d;
        }
    }
}
