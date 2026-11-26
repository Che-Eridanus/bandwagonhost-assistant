package app.vpsdesk.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSchException;

import org.json.JSONObject;
import org.json.JSONException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

public final class SshTerminalActivity extends Activity {
    private static final int PICK_KEY = 1;
    private static final String ASSETS_HOST = "appassets.androidplatform.net";
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Semaphore outputReady = new Semaphore(1);
    private volatile CompletableFuture<Boolean> hostDecision;
    private volatile SshShell shell;
    private LinearLayout root;
    private EditText address, port, username, secret;
    private TextView hint, validation, status;
    private Button passwordTab, keyTab, keyButton, forgetButton;
    private View passwordMark, keyMark;
    private CheckBox remember;
    private WebView webView;
    private Uri keyUri;
    private byte[] loginSecret;
    private SshPasswordStore passwords;
    private SshPasswordStore.Saved saved;
    private String profile;
    private boolean started, privateKeyMode;
    private DeskTheme theme;

    @Override protected void onCreate(Bundle state) {
        theme = DeskTheme.load(this);
        setTheme(theme.style);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        passwords = new SshPasswordStore(this);
        profile = getIntent().getStringExtra("hostId");
        root = vertical();
        root.setBackgroundColor(theme.background);
        DeskTheme.installContent(this, root);
        theme.colorSystemBars(this);
        showLogin();
    }

    private void showLogin() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout form = vertical();
        form.setPadding(dp(12), 0, dp(12), dp(20));
        form.setFocusableInTouchMode(true);
        scroll.addView(form);
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("←", this::finish);
        back.setContentDescription("返回");
        back.setTextSize(24);
        back.setPadding(0, 0, 0, 0);
        styleAction(back, theme.ink, Color.TRANSPARENT);
        heading.addView(back, new LinearLayout.LayoutParams(dp(48), dp(52)));
        TextView title = label("SSH 终端", 21, theme.ink);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.addView(title);
        form.addView(heading);
        String name = getIntent().getStringExtra("hostName");
        if (name != null && !name.isEmpty()) {
            LinearLayout host = vertical();
            host.setBackground(surfaceShape(theme.surface, 8, theme.line));
            host.setPadding(dp(14), dp(10), dp(14), dp(10));
            TextView subtitle = label(name, 23, theme.ink);
            subtitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            host.addView(subtitle);
            String stateText = getIntent().getStringExtra("hostStatus");
            String ip = getIntent().getStringExtra("address");
            if (stateText != null && !stateText.isEmpty()) {
                LinearLayout state = new LinearLayout(this);
                state.addView(label("●  " + stateText, 14, "运行中".equals(stateText) ? theme.accent : theme.muted));
                if (ip != null && !ip.isEmpty()) {
                    TextView addressText = label("  ·  " + ip, 14, theme.muted);
                    addressText.setTypeface(Typeface.MONOSPACE);
                    state.addView(addressText, new LinearLayout.LayoutParams(0, -2, 1));
                }
                host.addView(state);
            }
            form.addView(host);
        }
        boolean invalidSaved = false;
        if (profile != null) {
            try {
                saved = passwords.load(profile);
            } catch (JSONException error) {
                invalidSaved = true;
            }
        }
        LinearLayout methods = new LinearLayout(this);
        LinearLayout.LayoutParams methodSlot = new LinearLayout.LayoutParams(-1, -2);
        methodSlot.topMargin = dp(8);
        methodSlot.bottomMargin = dp(10);
        form.addView(methods, methodSlot);
        passwordTab = button("密码", () -> changeAuthentication(false));
        keyTab = button("私钥", () -> changeAuthentication(true));
        passwordMark = new View(this);
        keyMark = new View(this);
        addMethod(methods, passwordTab, passwordMark);
        addMethod(methods, keyTab, keyMark);
        address = field(form, "主机", saved == null ? getIntent().getStringExtra("address") : saved.host(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        int savedPort = saved == null ? getIntent().getIntExtra("port", 22) : saved.port();
        port = field(form, "端口", Integer.toString(savedPort > 0 ? savedPort : 22),
                InputType.TYPE_CLASS_NUMBER);
        username = field(form, "用户名", saved == null ? "root" : saved.user(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hint = label("密码", 14, theme.ink);
        secret = editText(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fieldRow(form, hint, secret);
        keyButton = button("选择私钥文件", this::chooseKey);
        styleAction(keyButton, theme.accent, theme.tint);
        form.addView(keyButton);
        remember = new CheckBox(this);
        remember.setText(R.string.ssh_remember_password);
        remember.setTextColor(theme.ink);
        remember.setButtonTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[0]},
                new int[]{theme.accent, theme.muted}));
        remember.setMinHeight(dp(48));
        remember.setChecked(saved != null);
        form.addView(remember);
        forgetButton = button("删除已保存的密码", this::forgetPassword);
        styleAction(forgetButton, theme.muted, Color.TRANSPARENT);
        forgetButton.setVisibility(saved != null || invalidSaved ? View.VISIBLE : View.GONE);
        form.addView(forgetButton);
        validation = label(invalidSaved ? getString(R.string.ssh_password_unavailable) : "", 14, theme.muted);
        validation.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(validation);
        Button connect = button("连接 SSH", this::connect);
        styleAction(connect, theme.onAccent, theme.accent);
        LinearLayout.LayoutParams connectSlot = new LinearLayout.LayoutParams(-1, -2);
        connectSlot.topMargin = dp(4);
        form.addView(connect, connectSlot);
        TextWatcher updateHint = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { refreshPasswordHint(); }
        };
        address.addTextChangedListener(updateHint);
        port.addTextChangedListener(updateHint);
        username.addTextChangedListener(updateHint);
        showAuthentication();
        form.requestFocus();
    }

    private void addMethod(LinearLayout methods, Button button, View mark) {
        LinearLayout slot = vertical();
        slot.addView(button);
        slot.addView(mark, new LinearLayout.LayoutParams(-1, dp(2)));
        methods.addView(slot, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void changeAuthentication(boolean useKey) {
        if (privateKeyMode != useKey) {
            privateKeyMode = useKey;
            keyUri = null;
            secret.setText("");
            if (!useKey) {
                keyButton.setText("选择私钥文件");
            }
            validation.setText("");
            showAuthentication();
        }
    }

    private void showAuthentication() {
        passwordTab.setSelected(!privateKeyMode);
        keyTab.setSelected(privateKeyMode);
        styleAction(passwordTab, privateKeyMode ? theme.ink : theme.accent, Color.TRANSPARENT);
        styleAction(keyTab, privateKeyMode ? theme.accent : theme.ink, Color.TRANSPARENT);
        passwordMark.setBackgroundColor(privateKeyMode ? theme.line : theme.accent);
        keyMark.setBackgroundColor(privateKeyMode ? theme.accent : theme.line);
        hint.setText(privateKeyMode ? "私钥口令" : "密码");
        keyButton.setVisibility(privateKeyMode ? View.VISIBLE : View.GONE);
        remember.setVisibility(privateKeyMode || profile == null ? View.GONE : View.VISIBLE);
        refreshPasswordHint();
    }

    private int destinationPort() {
        try {
            return Integer.parseInt(port.getText().toString().trim());
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private void refreshPasswordHint() {
        boolean matches = saved != null && !privateKeyMode && saved.matches(address.getText().toString().trim(),
                destinationPort(), username.getText().toString().trim());
        secret.setHint(privateKeyMode ? "可选" : matches ? getString(R.string.ssh_saved_password) : "输入密码");
    }

    private void forgetPassword() {
        passwords.forget(profile);
        saved = null;
        remember.setChecked(false);
        forgetButton.setVisibility(View.GONE);
        refreshPasswordHint();
        validation.setText(R.string.ssh_password_forgotten);
    }

    private void chooseKey() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("*/*");
        startActivityForResult(picker, PICK_KEY);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_KEY && result == RESULT_OK && data != null && data.getData() != null) {
            keyUri = data.getData();
            secret.setText("");
            keyButton.setText("已选择私钥 · 更换");
            validation.setText("");
        }
    }

    private void connect() {
        String host = address.getText().toString().trim();
        String user = username.getText().toString().trim();
        int destination = destinationPort();
        if (host.isEmpty() || user.isEmpty() || destination < 1 || destination > 65535) {
            validation.setText(R.string.ssh_invalid_details);
            return;
        }
        if (privateKeyMode && keyUri == null) {
            validation.setText("请选择私钥文件。");
            return;
        }
        boolean matches = keyUri == null && saved != null && saved.matches(host, destination, user);
        boolean useSaved = matches && secret.length() == 0;
        if (keyUri == null && secret.length() == 0 && !useSaved) {
            validation.setText(R.string.ssh_missing_credentials);
            return;
        }
        try {
            loginSecret = useSaved ? passwords.unlock(profile, saved)
                    : secret.getText().toString().getBytes(StandardCharsets.UTF_8);
        } catch (Exception error) {
            validation.setText(R.string.ssh_password_unavailable);
            return;
        }
        boolean save = keyUri == null && profile != null && remember.isChecked() && !useSaved;
        boolean forget = matches && !remember.isChecked();
        SshShell.Login login = new SshShell.Login(host, destination, user, loginSecret);
        secret.setText("");
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(secret.getWindowToken(), 0);
        showTerminal(login, keyUri, save, forget);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void showTerminal(SshShell.Login login, Uri privateKey, boolean save, boolean forget) {
        root.removeAllViews();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), 0, dp(8), 0);
        status = label("正在加载终端…", 14, theme.ink);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        top.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = button("关闭终端", this::finish);
        styleAction(close, theme.accent, Color.TRANSPARENT);
        top.addView(close);
        root.addView(top);

        webView = new WebView(this);
        webView.setBackgroundColor(theme.background);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setAllowFileAccess(false);
        webView.getSettings().setAllowContentAccess(false);
        webView.setWebViewClient(new TerminalAssets());
        webView.addJavascriptInterface(new TerminalBridge(login, privateKey, save, forget), "VpsDeskTerminal");
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1));
        webView.loadUrl("https://" + ASSETS_HOST + "/terminal/index.html#"
                + (theme == DeskTheme.DARK ? "dark" : "light"));
    }

    private void startShell(SshShell.Login login, Uri key, boolean save, boolean forget, int columns, int rows) {
        if (started || isFinishing() || isDestroyed()) {
            return;
        }
        started = true;
        status.setText(R.string.ssh_connecting);
        SshShell connection = new SshShell();
        shell = connection;
        reader.execute(() -> {
            try {
                byte[] privateKey = key == null ? null : readKey(key);
                boolean[] credentialError = {false};
                int exit = connection.run(login, privateKey, (keyType, fingerprint) -> verifyPin(login, keyType, fingerprint),
                        columns, rows, () -> {
                            try {
                                if (save) {
                                    passwords.save(profile, login);
                                } else if (forget) {
                                    passwords.forget(profile);
                                }
                            } catch (Exception error) {
                                credentialError[0] = true;
                            }
                        }, () -> showStatus(credentialError[0] ? "SSH 已连接 · 密码未保存" : "SSH 已连接"),
                        this::writeTerminal);
                showStatus(exit < 0 ? "SSH 已断开" : String.format(Locale.ROOT, "SSH 已断开 · 退出码 %d", exit));
            } catch (JSchException error) {
                showStatus(connectionError(error));
            } catch (IOException error) {
                showStatus("SSH 连接中断，或无法读取私钥。");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                Arrays.fill(login.secret(), (byte) 0);
            }
        });
    }

    private byte[] readKey(Uri file) throws IOException {
        try (InputStream stream = getContentResolver().openInputStream(file);
             ByteArrayOutputStream key = new ByteArrayOutputStream()) {
            if (stream == null) {
                throw new IOException("Cannot open key file");
            }
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (key.size() + count > 256 * 1024) {
                    throw new IOException("Key file too large");
                }
                key.write(buffer, 0, count);
            }
            return key.toByteArray();
        }
    }

    private int verifyPin(SshShell.Login login, String keyType, String fingerprint) {
        if (shell == null) {
            return HostKeyRepository.NOT_INCLUDED;
        }
        android.content.SharedPreferences pins = getSharedPreferences("ssh_host_keys", MODE_PRIVATE);
        String server = login.host().toLowerCase(Locale.ROOT) + ":" + login.port();
        String previous = pins.getString(server, null);
        if (previous != null) {
            return previous.equals(fingerprint) ? HostKeyRepository.OK : HostKeyRepository.CHANGED;
        }
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        hostDecision = decision;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                decision.complete(false);
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("核对 SSH 主机指纹")
                    .setMessage(server + "\n\n" + keyType + "\n" + fingerprint + "\n\n请与 VPS 的 SSH 主机指纹核对。")
                    .setPositiveButton("指纹一致，连接", (dialog, button) -> decision.complete(true))
                    .setNegativeButton("取消", (dialog, button) -> decision.complete(false))
                    .setOnCancelListener(dialog -> decision.complete(false))
                    .show();
        });
        boolean accepted = decision.join();
        hostDecision = null;
        if (!accepted) {
            return HostKeyRepository.NOT_INCLUDED;
        }
        pins.edit().putString(server, fingerprint).apply();
        return HostKeyRepository.OK;
    }

    private String connectionError(JSchException error) {
        String reason = String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
        if (reason.contains("hostkey has been changed") || reason.contains("host key has been changed")) {
            return "SSH 主机指纹已变更，连接已拒绝。";
        }
        if (reason.contains("reject hostkey") || reason.contains("unknownhostkey")) {
            return "SSH 主机指纹未获确认。";
        }
        if (reason.contains("auth") || reason.contains("privatekey") || reason.contains("passphrase")) {
            return "SSH 登录失败，请检查用户名、密码或私钥。";
        }
        if (reason.contains("timeout") || reason.contains("refused") || reason.contains("unreachable")) {
            return "无法连接 SSH，请检查地址、端口和网络。";
        }
        return "SSH 连接失败，请检查服务器的 SSH 配置。";
    }

    private void writeTerminal(byte[] data, int length) throws InterruptedException {
        outputReady.acquire();
        String encoded = Base64.getEncoder().encodeToString(Arrays.copyOf(data, length));
        runOnUiThread(() -> {
            if (webView == null || isFinishing()) {
                outputReady.release();
                return;
            }
            webView.evaluateJavascript("terminalReceive(" + JSONObject.quote(encoded) + ")", null);
        });
    }

    private void showStatus(String message) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                status.setText(message);
            }
        });
    }

    @Override protected void onDestroy() {
        CompletableFuture<Boolean> decision = hostDecision;
        if (decision != null) {
            decision.complete(false);
        }
        SshShell connection = shell;
        shell = null;
        if (loginSecret != null) {
            Arrays.fill(loginSecret, (byte) 0);
        }
        if (connection != null) {
            writer.execute(connection::close);
        }
        reader.shutdownNow();
        writer.shutdown();
        if (webView != null) {
            root.removeView(webView);
            webView.removeJavascriptInterface("VpsDeskTerminal");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private EditText field(LinearLayout form, String title, String initial, int inputType) {
        TextView caption = label(title, 14, theme.ink);
        EditText edit = editText(inputType);
        edit.setText(initial);
        fieldRow(form, caption, edit);
        return edit;
    }

    private void fieldRow(LinearLayout form, TextView caption, EditText field) {
        caption.setLabelFor(field.getId());
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(6));
        caption.setPadding(0, 0, dp(6), 0);
        row.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(field, new LinearLayout.LayoutParams(0, -2, 3.1f));
        form.addView(row);
    }

    private EditText editText(int type) {
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        field.setSingleLine(true);
        field.setInputType(type);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setMinHeight(dp(48));
        field.setPadding(dp(11), dp(6), dp(11), dp(6));
        field.setTextColor(theme.ink);
        field.setHintTextColor(theme.muted);
        field.setTextSize(16);
        field.setTypeface(Typeface.MONOSPACE);
        StateListDrawable fieldStyle = new StateListDrawable();
        fieldStyle.addState(new int[]{android.R.attr.state_focused}, surfaceShape(theme.surface, 6, theme.accent));
        fieldStyle.addState(new int[0], surfaceShape(theme.surface, 6, theme.fieldOutline));
        field.setBackground(fieldStyle);
        return field;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView label(String text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private Button button(String title, Runnable action) {
        Button control = new Button(this);
        control.setAllCaps(false);
        control.setText(title);
        control.setTextSize(14);
        control.setMinHeight(dp(48));
        control.setOnClickListener(view -> action.run());
        return control;
    }

    private void styleAction(Button control, int color, int fill) {
        control.setTextColor(color);
        control.setStateListAnimator(null);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, surfaceShape(fill, 8, color));
        states.addState(new int[0], surfaceShape(fill, 8, Color.TRANSPARENT));
        control.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.ripple), states,
                surfaceShape(Color.WHITE, 8, Color.TRANSPARENT)));
    }

    private GradientDrawable surfaceShape(int color, int radius, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (border != Color.TRANSPARENT) {
            shape.setStroke(dp(1), border);
        }
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class TerminalBridge {
        private final SshShell.Login login;
        private final Uri privateKey;
        private final boolean save, forget;

        TerminalBridge(SshShell.Login login, Uri privateKey, boolean save, boolean forget) {
            this.login = login;
            this.privateKey = privateKey;
            this.save = save;
            this.forget = forget;
        }

        @JavascriptInterface public void ready(int columns, int rows) {
            runOnUiThread(() -> startShell(login, privateKey, save, forget, columns, rows));
        }

        @JavascriptInterface public void send(String data) {
            runOnUiThread(() -> {
                SshShell connection = shell;
                if (connection != null) {
                    writer.execute(() -> {
                        try {
                            connection.send(data.getBytes(StandardCharsets.UTF_8));
                        } catch (IOException error) {
                            connection.close();
                            showStatus("SSH 写入失败，连接已断开。");
                        }
                    });
                }
            });
        }

        @JavascriptInterface public void resize(int columns, int rows) {
            runOnUiThread(() -> {
                SshShell connection = shell;
                if (connection != null) {
                    writer.execute(() -> connection.resize(columns, rows));
                }
            });
        }

        @JavascriptInterface public void consumed() {
            outputReady.release();
        }
    }

    private final class TerminalAssets extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return true;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if ("https".equals(url.getScheme()) && ASSETS_HOST.equals(url.getHost())) {
                String path = url.getPath();
                String type = path == null ? null : switch (path) {
                    case "/terminal/index.html" -> "text/html";
                    case "/terminal/xterm.css", "/terminal/terminal.css" -> "text/css";
                    case "/terminal/xterm.js", "/terminal/addon-fit.js", "/terminal/terminal.js" ->
                            "application/javascript";
                    default -> null;
                };
                if (type != null) {
                    try {
                        return new WebResourceResponse(type, "UTF-8", getAssets().open(path.substring(1)));
                    } catch (IOException error) {
                        showStatus("无法加载终端文件。");
                    }
                }
            }
            return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
        }
    }
}
