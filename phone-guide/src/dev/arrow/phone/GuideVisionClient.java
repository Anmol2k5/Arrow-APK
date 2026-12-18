package dev.arrow.phone;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

/** Single-use client for a user-configured HTTPS vision relay. Never stores screenshots or tokens. */
public final class GuideVisionClient {
    public static final int MAX_PNG_BYTES = 1_000_000;
    public static final int MAX_QUESTION_CHARS = 1000;
    private static final int MAX_ANSWER_CHARS = 4000;
    private static final int MAX_RESPONSE_BYTES = 32 * 1024;
    private static final byte[] PNG_MAGIC = {(byte)137,80,78,71,13,10,26,10};
    private final URL endpoint;
    private String token;
    private HttpsURLConnection active;
    private boolean used, cancelled;

    public GuideVisionClient(String endpoint, String token) {
        this.endpoint = validateEndpoint(endpoint);
        this.token = token == null ? "" : token.trim();
        if (!this.token.matches("[A-Za-z0-9_-]{32,128}")) {
            throw new IllegalArgumentException("Enter a relay token of 32 to 128 letters, digits, hyphens, or underscores.");
        }
    }

    private static URL validateEndpoint(String raw) {
        if (raw == null || raw.length() > 2048) {
            throw new IllegalArgumentException("Enter the HTTPS vision relay URL.");
        }
        try {
            URI value = new URI(raw.trim());
            if (!"https".equalsIgnoreCase(value.getScheme()) || value.getHost() == null
                    || value.getRawUserInfo() != null || value.getRawFragment() != null
                    || value.getRawQuery() != null || value.getPort() == 0
                    || value.getPort() > 65535) {
                throw new IllegalArgumentException();
            }
            return value.toURL();
        } catch (Exception ex) {
            throw new IllegalArgumentException("Enter an HTTPS relay URL without credentials, a query, or a fragment.");
        }
    }

    /** Marks this request cancelled. The UI must also ignore results from a replaced preview. */
    public void cancel() {
        final HttpsURLConnection connection;
        synchronized (this) {
            cancelled = true;
            token = null;
            connection = active;
        }
        if (connection != null) {
            Thread disconnect = new Thread(connection::disconnect, "ArrowVisionCancel");
            disconnect.setDaemon(true);
            disconnect.start();
        }
    }

    /** Blocking call, for a worker thread only. The approved image must be exactly the preview PNG. */
    public Result analyze(String question, byte[] previewPng) throws IOException {
        String trimmedQuestion = question == null ? "" : question.trim();
        if (trimmedQuestion.isEmpty() || trimmedQuestion.length() > MAX_QUESTION_CHARS) {
            throw new IllegalArgumentException("Enter a question of 1 to 1,000 characters.");
        }
        if (previewPng == null || previewPng.length <= PNG_MAGIC.length || previewPng.length > MAX_PNG_BYTES) {
            throw new IllegalArgumentException("Choose a PNG preview no larger than 1 MB.");
        }
        byte[] approved = previewPng.clone();
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (approved[i] != PNG_MAGIC[i]) throw new IllegalArgumentException("The crop preview is not a PNG.");
        }
        byte[] request;
        try {
            request = new JSONObject().put("question", trimmedQuestion)
                    .put("image_data_url", "data:image/png;base64," + Base64.getEncoder().encodeToString(approved))
                    .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException ex) {
            throw new IOException("Could not prepare the vision request.");
        }

        final HttpsURLConnection connection = (HttpsURLConnection) endpoint.openConnection();
        Timer deadline = new Timer("ArrowVisionDeadline", true);
        AtomicBoolean timedOut = new AtomicBoolean();
        try {
            final String authorization;
            synchronized (this) {
                if (cancelled) throw new IOException("Analysis cancelled.");
                if (used) throw new IOException("Create a new request to analyze another crop.");
                used = true;
                authorization = token;
                token = null;
                active = connection;
            }
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(25_000);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            if (authorization != null && !authorization.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + authorization);
            }
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(request.length);
            checkCancelled();
            deadline.schedule(new TimerTask() {
                @Override public void run() {
                    timedOut.set(true);
                    connection.disconnect();
                }
            }, 35_000L);
            try (OutputStream stream = connection.getOutputStream()) {
                stream.write(request);
            }
            checkCancelled();
            int code = connection.getResponseCode();
            if (code == 401 || code == 403) throw new IOException("Relay access denied. Check the relay token.");
            if (code == 413) throw new IOException("The crop is too large for the vision relay.");
            if (code == 429) throw new IOException("Relay limit reached. Try again later.");
            if (code < 200 || code >= 300) throw new IOException("The vision relay could not complete the request.");
            if (connection.getContentLengthLong() > MAX_RESPONSE_BYTES) throw invalidResponse();
            Result result;
            try (InputStream stream = connection.getInputStream()) {
                result = decodeResponse(readBounded(stream));
            }
            checkCancelled();
            if (timedOut.get()) throw new IOException("Vision relay timed out.");
            return result;
        } catch (IOException ex) {
            checkCancelled();
            // Do not leak URLs, server output, tokens, or device paths from transport exceptions.
            if (timedOut.get()) throw new IOException("Vision relay timed out.");
            if (ex instanceof SafeException) throw ex;
            throw new IOException(safeMessage(ex.getMessage()));
        } finally {
            deadline.cancel();
            connection.disconnect();
            synchronized (this) {
                if (active == connection) active = null;
            }
        }
    }

    private synchronized void checkCancelled() throws IOException {
        if (cancelled) throw new IOException("Analysis cancelled.");
    }

    private byte[] readBounded(InputStream stream) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        long deadline = System.nanoTime() + 25_000_000_000L;
        while ((read = stream.read(buffer)) != -1) {
            checkCancelled();
            if (System.nanoTime() >= deadline) throw new IOException("Vision relay timed out.");
            if (bytes.size() + read > MAX_RESPONSE_BYTES) throw invalidResponse();
            bytes.write(buffer, 0, read);
        }
        return bytes.toByteArray();
    }

    static Result decodeResponse(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_RESPONSE_BYTES) throw invalidResponse();
        try {
            String body = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if (body.indexOf((char) 0) >= 0) throw invalidResponse();
            org.json.JSONTokener tokener = new org.json.JSONTokener(body);
            Object next = tokener.nextValue();
            if (!(next instanceof JSONObject) || tokener.nextClean() != 0) throw invalidResponse();
            JSONObject response = (JSONObject) next;
            if (!(response.opt("answer") instanceof String)) throw invalidResponse();
            String answer = ((String) response.opt("answer")).trim();
            if (answer.isEmpty() || answer.length() > MAX_ANSWER_CHARS) throw invalidResponse();
            Highlight highlight = null;
            if (!response.isNull("highlight")) {
                JSONObject region = response.optJSONObject("highlight");
                if (region == null) throw invalidResponse();
                double l = coordinate(region, "left"), t = coordinate(region, "top");
                double r = coordinate(region, "right"), b = coordinate(region, "bottom");
                if ((float) r <= (float) l || (float) b <= (float) t) throw invalidResponse();
                highlight = new Highlight((float) l, (float) t, (float) r, (float) b);
            }
            return new Result(answer, highlight);
        } catch (JSONException | java.nio.charset.CharacterCodingException ex) {
            throw invalidResponse();
        }
    }

    private static double coordinate(JSONObject box, String key) throws IOException {
        Object raw = box.opt(key);
        if (!(raw instanceof Number)) throw invalidResponse();
        double num = ((Number) raw).doubleValue();
        if (!Double.isFinite(num) || num < 0 || num > 1) throw invalidResponse();
        return num;
    }

    private static String safeMessage(String message) {
        if ("Relay access denied. Check the relay token.".equals(message)
                || "The crop is too large for the vision relay.".equals(message)
                || "Relay limit reached. Try again later.".equals(message)
                || "The vision relay could not complete the request.".equals(message)
                || "Create a new request to analyze another crop.".equals(message)
                || "Vision relay timed out.".equals(message)) return message;
        return "Could not contact the vision relay. Check the HTTPS URL and connection.";
    }

    private static SafeException invalidResponse() { return new SafeException("The vision relay returned an invalid answer."); }
    private static final class SafeException extends IOException {
        SafeException(String message) { super(message); }
    }

    public static final class Result {
        public final String answer;
        public final Highlight highlight;
        Result(String answer, Highlight highlight) { this.answer = answer; this.highlight = highlight; }
    }

    public static final class Highlight {
        public final float left, top, right, bottom;
        Highlight(float left, float top, float right, float bottom) {
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
    }
}
