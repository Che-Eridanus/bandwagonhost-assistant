package app.vpsdesk.android;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;

import javax.net.ssl.HttpsURLConnection;

final class ReleaseUpdate {
    static final String APK_NAME = "BandwagonHost-Assistant-";
    private static final String VERSION_PATTERN = "[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}";
    private static final int MAX_RELEASE_BYTES = 512 * 1024;
    private static final long MAX_APK_BYTES = 64L * 1024 * 1024;

    record Release(String version, URL download, long size, String sha256) {}

    static Release latest(String currentVersion) throws Exception {
        URL api = new URL("https://api.github.com/repos/" + BuildConfig.UPDATE_REPOSITORY + "/releases/latest");
        HttpsURLConnection request = open(api, "application/vnd.github+json");
        JSONObject json;
        try {
            int status = request.getResponseCode();
            if (status == 404) {
                return null;
            }
            if (status != 200) {
                throw new IOException("GitHub 接口错误（HTTP " + status + "）。");
            }
            try (InputStream input = request.getInputStream(); ByteArrayOutputStream data = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (data.size() + count > MAX_RELEASE_BYTES) {
                        throw new IOException("版本信息超出大小限制。");
                    }
                    data.write(buffer, 0, count);
                }
                json = new JSONObject(data.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {
            request.disconnect();
        }
        String tag = json.getString("tag_name");
        if (!tag.matches("v" + VERSION_PATTERN) || !currentVersion.matches(VERSION_PATTERN)) {
            throw new IOException("发布版本格式无效。");
        }
        String version = tag.substring(1);
        if (compareVersions(version, currentVersion) <= 0) {
            return null;
        }
        String name = APK_NAME + version + ".apk";
        URL download = new URL("https://github.com/" + BuildConfig.UPDATE_REPOSITORY
                + "/releases/download/" + tag + "/" + name);
        JSONArray assets = json.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (!name.equals(asset.optString("name"))) {
                continue;
            }
            String digest = asset.optString("digest");
            long size = asset.optLong("size", -1);
            if (size <= 0 || size > MAX_APK_BYTES || !digest.matches("sha256:[0-9a-fA-F]{64}")) {
                throw new IOException("发布包缺少有效的大小或 SHA-256 校验值。");
            }
            return new Release(version, download, size, digest.substring(7).toLowerCase(Locale.ROOT));
        }
        throw new IOException("新版本的发布包暂不可下载。");
    }

    static File download(Context context, Release release, IntConsumer progress) throws Exception {
        File staging = File.createTempFile("assistant-update-", ".apk", context.getCacheDir());
        HttpsURLConnection request = null;
        try {
            request = downloadRequest(release.download());
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            long received = 0;
            int previous = -1;
            try (InputStream input = request.getInputStream(); FileOutputStream output = new FileOutputStream(staging)) {
                byte[] block = new byte[32 * 1024];
                int count;
                while ((count = input.read(block)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("下载已取消。");
                    }
                    received += count;
                    if (received > release.size()) {
                        throw new IOException("下载内容与发布包大小不一致。");
                    }
                    sha256.update(block, 0, count);
                    output.write(block, 0, count);
                    int percent = (int) (received * 100 / release.size());
                    if (percent != previous) {
                        previous = percent;
                        progress.accept(percent);
                    }
                }
            }
            if (received != release.size() || !release.sha256().equals(hex(sha256.digest()))) {
                throw new IOException("发布包的完整性校验失败。");
            }
            validatePackage(context, staging, release.version());
            if (Thread.currentThread().isInterrupted()) {
                throw new IOException("下载已取消。");
            }
            File ready = UpdateApkProvider.file(context);
            Files.move(staging.toPath(), ready.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            return ready;
        } finally {
            if (request != null) {
                request.disconnect();
            }
            Files.deleteIfExists(staging.toPath());
        }
    }

    @SuppressWarnings("deprecation")
    static void validatePackage(Context context, File apk, String version) throws Exception {
        PackageManager manager = context.getPackageManager();
        boolean signingInfo = Build.VERSION.SDK_INT >= 28;
        int flags = signingInfo ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo installed = manager.getPackageInfo(context.getPackageName(), flags);
        PackageInfo update = manager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (update == null || !installed.packageName.equals(update.packageName) || !version.equals(update.versionName)) {
            throw new IOException("发布包的应用名称或版本与更新信息不一致。");
        }
        long oldCode = signingInfo ? installed.getLongVersionCode() : installed.versionCode;
        long newCode = signingInfo ? update.getLongVersionCode() : update.versionCode;
        if (newCode <= oldCode) {
            throw new IOException("发布包的版本未高于已安装版本。");
        }
        boolean sameSigner;
        if (signingInfo && installed.signingInfo != null && update.signingInfo != null) {
            Signature[] current = installed.signingInfo.getApkContentsSigners();
            Signature[] next = update.signingInfo.getApkContentsSigners();
            Signature[] history = update.signingInfo.getSigningCertificateHistory();
            sameSigner = current.length > 0 && (Arrays.equals(current, next)
                    || current.length == 1 && history != null && Arrays.asList(history).contains(current[0]));
        } else {
            sameSigner = !signingInfo && installed.signatures != null && installed.signatures.length > 0
                    && Arrays.equals(installed.signatures, update.signatures);
        }
        if (!sameSigner) {
            throw new IOException("发布包的签名与本机应用不匹配。");
        }
    }

    private static HttpsURLConnection downloadRequest(URL start) throws IOException {
        URL url = start;
        for (int hop = 0; hop < 5; hop++) {
            String host = url.getHost();
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                    || (url.getPort() != -1 && url.getPort() != 443)
                    || !("github.com".equals(host) || "release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host))) {
                throw new IOException("下载地址不在 GitHub 发布源内。");
            }
            HttpsURLConnection request = open(url, "application/octet-stream");
            boolean keep = false;
            try {
                int status = request.getResponseCode();
                if (status == 200) {
                    keep = true;
                    return request;
                }
                String location = request.getHeaderField("Location");
                if (status < 300 || status >= 400 || location == null) {
                    throw new IOException("GitHub 下载失败（HTTP " + status + "）。");
                }
                url = new URL(url, location);
            } finally {
                if (!keep) {
                    request.disconnect();
                }
            }
        }
        throw new IOException("GitHub 下载重定向次数过多。");
    }

    private static HttpsURLConnection open(URL url, String accept) throws IOException {
        HttpsURLConnection request = (HttpsURLConnection) url.openConnection();
        request.setInstanceFollowRedirects(false);
        request.setConnectTimeout(12_000);
        request.setReadTimeout(20_000);
        request.setRequestProperty("Accept", accept);
        request.setRequestProperty("User-Agent", "BandwagonHost-Assistant");
        if ("api.github.com".equals(url.getHost())) {
            request.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        }
        return request;
    }

    private static int compareVersions(String left, String right) {
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        for (int i = 0; i < a.length; i++) {
            int order = Integer.compare(Integer.parseInt(a[i]), Integer.parseInt(b[i]));
            if (order != 0) {
                return order;
            }
        }
        return 0;
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(Character.forDigit((value & 255) >>> 4, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }
}
