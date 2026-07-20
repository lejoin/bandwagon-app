package com.example.currenttimedialog;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class KiwiApiClient {
    public interface Callback<T> { void onSuccess(T value); void onError(ApiError error); }

    public static final class ApiError extends Exception {
        public enum Kind { NETWORK, TIMEOUT, AUTH, RATE_LIMIT, SERVER, INVALID_RESPONSE }
        public final Kind kind;
        public ApiError(Kind kind, String message) { super(message); this.kind = kind; }
    }

    private static final String DEFAULT_BASE_URL = "https://api.64clouds.com/v1/";
    private final String baseUrl;
    private final ExecutorService executor = Executors.newFixedThreadPool(3);

    public KiwiApiClient() { this(DEFAULT_BASE_URL); }
    KiwiApiClient(String baseUrl) { this.baseUrl = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/"; }

    public void getServiceInfo(ServerCredential credential, Callback<ServerInfo> callback) {
        request(credential, KiwiActions.LIVE_INFO, Map.of(), new Callback<>() {
            @Override public void onSuccess(JSONObject value) { callback.onSuccess(ServerInfo.fromJson(value, System.currentTimeMillis())); }
            @Override public void onError(ApiError error) { callback.onError(error); }
        });
    }

    public void power(ServerCredential credential, String action, Callback<JSONObject> callback) {
        if (!action.matches("start|stop|restart|kill")) {
            callback.onError(new ApiError(ApiError.Kind.INVALID_RESPONSE, "不支持的电源操作"));
            return;
        }
        request(credential, action, Map.of(), callback);
    }

    /** basicShell uses the JSON error field as the remote process exit code. */
    public void basicShellExec(ServerCredential credential, String command, Callback<JSONObject> callback) {
        request(credential, KiwiActions.BASIC_SHELL_EXEC, Map.of("command", command), callback);
    }

    public void request(ServerCredential credential, String action, Map<String, String> parameters, Callback<JSONObject> callback) {
        String validation = KiwiActions.validate(action, parameters);
        if (validation != null) {
            callback.onError(new ApiError(ApiError.Kind.INVALID_RESPONSE, validation));
            return;
        }
        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(baseUrl + action);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(12_000);
                connection.setReadTimeout(20_000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "KiwiVM-Mobile/1.0 Android");

                Map<String, String> body = new LinkedHashMap<>();
                body.put("veid", credential.veid);
                body.put("api_key", credential.apiKey);
                body.putAll(parameters);
                byte[] bytes = encode(body).getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }

                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
                String response = read(stream);
                if (code == 401 || code == 403) throw new ApiError(ApiError.Kind.AUTH, "VEID 或 API Key 无效");
                if (code == 429) throw new ApiError(ApiError.Kind.RATE_LIMIT, "请求过于频繁，请稍后重试");
                if (code < 200 || code >= 300) throw new ApiError(ApiError.Kind.SERVER, "服务器暂时不可用（" + code + "）");
                JSONObject json = new JSONObject(response);
                if (json.optInt("error", 0) != 0 && !action.equals(KiwiActions.BASIC_SHELL_EXEC)) {
                    String message = json.optString("message", "操作失败");
                    ApiError.Kind kind = message.toLowerCase().matches(".*(key|auth|veid).*" ) ? ApiError.Kind.AUTH : ApiError.Kind.SERVER;
                    throw new ApiError(kind, sanitize(message));
                }
                callback.onSuccess(json);
            } catch (java.net.SocketTimeoutException e) {
                callback.onError(new ApiError(ApiError.Kind.TIMEOUT, "请求超时，结果可能未知"));
            } catch (ApiError e) {
                callback.onError(e);
            } catch (IOException e) {
                callback.onError(new ApiError(ApiError.Kind.NETWORK, "网络连接失败"));
            } catch (Exception e) {
                callback.onError(new ApiError(ApiError.Kind.INVALID_RESPONSE, "服务器返回了无法识别的数据"));
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    static String encode(Map<String, String> values) {
        StringBuilder result = new StringBuilder();
        values.forEach((key, value) -> {
            if (result.length() > 0) result.append('&');
            result.append(URLEncoder.encode(key, StandardCharsets.UTF_8));
            result.append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        return result.toString();
    }

    static String sanitize(String message) {
        if (message == null || message.isBlank()) return "操作失败";
        return message.replaceAll("(?i)(api[_ -]?key|password|veid)\\s*[:=]\\s*[^\\s,]+", "$1=***");
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line; while ((line = reader.readLine()) != null) result.append(line);
        }
        return result.toString();
    }

    public void shutdown() { executor.shutdownNow(); }
}
