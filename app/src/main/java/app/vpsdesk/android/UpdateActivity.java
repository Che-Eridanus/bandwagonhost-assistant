package app.vpsdesk.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class UpdateActivity extends Activity {
    private static final int ALLOW_INSTALL = 1;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private DeskTheme theme;
    private TextView status;
    private Button action;
    private ProgressBar progress;
    private File downloaded;

    @Override public void onCreate(Bundle state) {
        theme = DeskTheme.load(this);
        setTheme(theme.style);
        super.onCreate(state);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(theme.background);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(4), dp(16), dp(24));
        scroll.addView(content);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(this, null, android.R.attr.borderlessButtonStyle);
        back.setText("←");
        back.setTextColor(theme.ink);
        back.setContentDescription("返回");
        back.setOnClickListener(view -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(52)));
        TextView title = label("检查更新", 21, theme.ink);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        toolbar.addView(title);
        content.addView(toolbar);

        TextView version = label("当前版本 " + BuildConfig.VERSION_NAME, 14, theme.muted);
        version.setPadding(0, dp(12), 0, dp(10));
        content.addView(version);
        status = label("", 16, theme.ink);
        status.setMinHeight(dp(48));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(status);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(theme.accent));
        progress.setIndeterminateTintList(ColorStateList.valueOf(theme.accent));
        content.addView(progress, new LinearLayout.LayoutParams(-1, dp(4)));
        action = new Button(this);
        action.setAllCaps(false);
        action.setMinHeight(dp(48));
        action.setBackgroundTintList(ColorStateList.valueOf(theme.accent));
        action.setTextColor(theme.onAccent);
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(-1, -2);
        slot.topMargin = dp(12);
        content.addView(action, slot);

        DeskTheme.installContent(this, scroll);
        theme.colorSystemBars(this);
        check();
    }

    private void check() {
        loading("正在检查 GitHub Release…", true);
        worker.execute(() -> {
            try {
                ReleaseUpdate.Release release = ReleaseUpdate.latest(BuildConfig.VERSION_NAME);
                show(() -> {
                    if (release == null) {
                        ready("暂无可安装的更新。", "重新检查", this::check);
                    } else {
                        String size = KiwiData.bytes(release.size());
                        ready("发现新版本 " + release.version() + " · " + size,
                                "下载更新", () -> download(release));
                    }
                });
            } catch (Exception error) {
                show(() -> ready("检查更新失败。\n" + message(error), "重新检查", this::check));
            }
        });
    }

    private void download(ReleaseUpdate.Release release) {
        loading("正在下载 " + release.version() + "…", false);
        worker.execute(() -> {
            try {
                File apk = ReleaseUpdate.download(this, release,
                        value -> show(() -> progress.setProgress(value)));
                show(() -> {
                    downloaded = apk;
                    ready("已校验版本 " + release.version() + "。", "安装更新", this::install);
                });
            } catch (Exception error) {
                show(() -> ready("下载更新失败。\n" + message(error),
                        "重新下载", () -> download(release)));
            }
        });
    }

    private void install() {
        if (downloaded == null || !downloaded.isFile()) {
            ready("更新文件已失效。", "重新检查", this::check);
            return;
        }
        if (!getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this).setTitle("允许安装更新")
                    .setMessage("在系统设置里允许此应用安装 APK，返回后即可确认安装。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("前往设置", (dialog, button) -> openInstallSettings())
                    .show();
            return;
        }
        openInstaller();
    }

    @SuppressWarnings("deprecation")
    private void openInstallSettings() {
        Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivityForResult(settings, ALLOW_INSTALL);
        } catch (ActivityNotFoundException error) {
            status.setText("无法打开系统安装权限设置。");
        }
    }

    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == ALLOW_INSTALL && getPackageManager().canRequestPackageInstalls()) {
            install();
        }
    }

    @SuppressWarnings("deprecation")
    private void openInstaller() {
        Uri apk = UpdateApkProvider.uri(this);
        Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        intent.setDataAndType(apk, UpdateApkProvider.MIME_TYPE);
        intent.setClipData(ClipData.newRawUri("APK", apk));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException error) {
            status.setText(R.string.update_installer_unavailable);
        }
    }

    private void loading(String message, boolean indeterminate) {
        status.setText(message);
        progress.setIndeterminate(indeterminate);
        progress.setProgress(0);
        progress.setVisibility(View.VISIBLE);
        action.setVisibility(View.GONE);
    }

    private void ready(String message, String name, Runnable callback) {
        status.setText(message);
        progress.setVisibility(View.GONE);
        action.setText(name);
        action.setOnClickListener(view -> callback.run());
        action.setVisibility(View.VISIBLE);
    }

    private void show(Runnable update) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                update.run();
            }
        });
    }

    private static String message(Exception error) {
        if (error instanceof SocketTimeoutException) {
            return "连接 GitHub 超时。";
        }
        if (error instanceof UnknownHostException) {
            return "无法解析 GitHub 地址。";
        }
        String text = error.getMessage();
        return text != null && text.matches("^[\\p{IsHan}G].*。$") ? text : "请检查网络或稍后重试。";
    }

    private TextView label(String text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private int dp(int size) {
        return Math.round(getResources().getDisplayMetrics().density * size);
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
