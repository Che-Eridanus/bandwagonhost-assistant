package app.vpsdesk.android;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;

class KiwiApi {
    private static final String BASE = "https://api.64clouds.com/v1/";

    JSONObject call(Host host, Endpoint endpoint, Map<String, String> parameters) throws Failure {
        HttpsURLConnection connection = null;
        try {
            byte[] body = form(host, parameters).getBytes(StandardCharsets.UTF_8);
            connection = (HttpsURLConnection) new URL(BASE + endpoint.path).openConnection();
            connection.setConnectTimeout(12_000);
            connection.setReadTimeout(35_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }

            int status = connection.getResponseCode();
            if (status == 429) {
                throw new Failure("KiwiVM 请求过于频繁，请稍后再试。", false);
            }
            if (status < 200 || status >= 300) {
                throw new Failure("KiwiVM 返回 HTTP " + status + "。", endpoint.writes);
            }
            try (InputStream stream = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                StringBuilder json = new StringBuilder();
                char[] buffer = new char[8192];
                int count;
                while ((count = reader.read(buffer)) != -1) {
                    if (json.length() + count > 12 * 1024 * 1024) {
                        throw new Failure("KiwiVM 返回的数据过大。", endpoint.writes);
                    }
                    json.append(buffer, 0, count);
                }
                return parse(json.toString(), endpoint);
            }
        } catch (SocketTimeoutException e) {
            throw new Failure("连接 KiwiVM 超时。", endpoint.writes);
        } catch (IOException e) {
            throw new Failure("无法连接 KiwiVM，请检查手机网络。", endpoint.writes);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    static JSONObject parse(String json, Endpoint endpoint) throws Failure {
        try {
            JSONObject response = new JSONObject(json);
            int error = response.getInt("error");
            if (error != 0) {
                String detail = switch (error) {
                    case 700001, 700002, 700003, 700004, 700005 -> "请检查 VEID 和 API Key。";
                    case 788888 -> "KiwiVM 正在执行其他主机任务，请稍后刷新。";
                    default -> "KiwiVM 拒绝了请求。";
                };
                throw new Failure(detail + "（API " + error + "）", false);
            }
            return response;
        } catch (JSONException e) {
            throw new Failure("无法识别 KiwiVM 的响应。", endpoint.writes);
        }
    }

    static String form(Host host, Map<String, String> parameters) throws IOException {
        StringBuilder body = new StringBuilder("veid=").append(encode(host.veid()))
                .append("&api_key=").append(encode(host.key()));
        for (Map.Entry<String, String> entry : parameters.entrySet()) {
            body.append('&').append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        return body.toString();
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, "UTF-8");
    }

    enum Endpoint {
        SERVICE("getServiceInfo", false),
        LIVE("getLiveServiceInfo", false),
        USAGE("getRawUsageStats", false),
        START("start", true),
        STOP("stop", true),
        RESTART("restart", true),
        KILL("kill", true),
        OS_LIST("getAvailableOS", false),
        REINSTALL("reinstallOS", true),
        RESET_PASSWORD("resetRootPassword", true),
        LOCATIONS("migrate/getLocations", false),
        MIGRATE("migrate/start", true),
        SNAPSHOTS("snapshot/list", false),
        SNAPSHOT_CREATE("snapshot/create", true),
        SNAPSHOT_DELETE("snapshot/delete", true),
        SNAPSHOT_RESTORE("snapshot/restore", true),
        SNAPSHOT_STICKY("snapshot/toggleSticky", true),
        BACKUPS("backup/list", false),
        BACKUP_COPY("backup/copyToSnapshot", true);

        final String path;
        final boolean writes;

        Endpoint(String path, boolean writes) {
            this.path = path;
            this.writes = writes;
        }
    }

    static final class Failure extends Exception {
        final boolean uncertain;

        Failure(String message, boolean uncertain) {
            super(message);
            this.uncertain = uncertain;
        }
    }
}
