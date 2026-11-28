package app.vpsdesk.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static app.vpsdesk.android.KiwiApi.Endpoint.*;
import static app.vpsdesk.android.KiwiData.*;
import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;

public final class MainActivity extends Activity {
    private static final String[] TAB_LABELS = {"概览", "用量", "运维", "设置"};
    private static final int[] TAB_ICONS = {
            R.drawable.nav_overview, R.drawable.nav_usage, R.drawable.nav_ops, R.drawable.nav_settings
    };

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final KiwiApi api = new KiwiApi();
    private HostStore store;
    private List<Host> hosts = new ArrayList<>();
    private Host selected;
    private JSONObject overview, history, snapshots, backups;
    private Host previewHost;
    private long lastUpdated;
    private String storageError, notice;
    private boolean busy;
    private int page; // 0=概览, 1=用量, 2=运维, 3=设置
    private int opsSubTab; // 0=电源与维护, 1=快照与备份

    private ThemeTokens th;
    private LinearLayout root, topBar, topActions, body, nav;
    private FrameLayout stage, fab;
    private ProgressBar progressBar;
    private ScrollView scroll;
    private TextView hostTitleView;
    private View brandDot;

    @Override
    public void onCreate(Bundle state) {
        th = new ThemeTokens(this);
        setTheme(th.dark ? R.style.AppThemeDark : R.style.AppTheme);
        super.onCreate(state);
        if (state != null) {
            page = Math.max(0, Math.min(TAB_LABELS.length - 1, state.getInt("page")));
            opsSubTab = state.getInt("opsSubTab");
        }
        store = new HostStore(this);
        try {
            hosts = store.load();
            selected = findHost(store.selected());
            if (selected == null && !hosts.isEmpty()) {
                selected = hosts.get(0);
            }
        } catch (Exception e) {
            storageError = "无法解密此设备上的主机资料。";
        }
        buildScaffold();
        if (selected != null) {
            refreshOverview();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", page);
        out.putInt("opsSubTab", opsSubTab);
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void buildScaffold() {
        th = new ThemeTokens(this);
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        } else {
            w.setStatusBarColor(th.bg);
            w.setNavigationBarColor(th.surface);
        }

        root = column();
        root.setBackgroundColor(th.bg);

        // Compact M3 TopAppBar with clickable Host Switcher
        topBar = row(root);
        topBar.setMinimumHeight(dp(56));
        topBar.setPadding(dp(18), dp(8), dp(14), dp(8));

        brandDot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.setMarginEnd(dp(10));
        topBar.addView(brandDot, dotLp);

        LinearLayout titleWrap = row(null);
        titleWrap.setPadding(dp(4), dp(6), dp(8), dp(6));
        hostTitleView = boldLabel(getString(R.string.app_name), 21, th.fg);
        hostTitleView.setSingleLine(true);
        hostTitleView.setEllipsize(TextUtils.TruncateAt.END);
        titleWrap.addView(hostTitleView);
        titleWrap.setOnClickListener(v -> {
            if (selected != null) hostPicker();
        });
        topBar.addView(titleWrap, new LinearLayout.LayoutParams(0, -2, 1));

        topActions = new LinearLayout(this);
        topActions.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(topActions);

        // Thin indeterminate request progress bar
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setIndeterminateTintList(ColorStateList.valueOf(th.primary));
        progressBar.setVisibility(View.INVISIBLE);
        root.addView(progressBar, new LinearLayout.LayoutParams(-1, dp(3)));

        // Stage: ScrollView + 56dp FlClash Squircle FAB
        stage = new FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        scroll.setVerticalScrollBarEnabled(false);
        body = column();
        body.setPadding(dp(16), dp(6), dp(16), dp(104));
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        stage.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        fab = new FrameLayout(this);
        fab.setElevation(dp(8));
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM | Gravity.END);
        fabLp.setMargins(0, 0, dp(18), dp(18));
        stage.addView(fab, fabLp);

        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        // Hairline + 4-Tab M3 Navigation Bar
        View navLine = new View(this);
        navLine.setBackgroundColor(th.border);
        root.addView(navLine, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

        nav = new LinearLayout(this);
        nav.setBackgroundColor(th.surface);
        nav.setPadding(dp(8), dp(8), dp(8), dp(6));
        root.addView(nav, new LinearLayout.LayoutParams(-1, -2));

        root.setOnApplyWindowInsetsListener((v, i) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                var bars = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = bars.left; t = bars.top; r = bars.right; b = bars.bottom;
            } else {
                l = i.getSystemWindowInsetLeft(); t = i.getSystemWindowInsetTop();
                r = i.getSystemWindowInsetRight(); b = i.getSystemWindowInsetBottom();
            }
            topBar.setPadding(dp(18) + l, dp(8) + t, dp(14) + r, dp(8));
            scroll.setPadding(l, 0, r, 0);
            nav.setPadding(dp(8) + l, dp(8), dp(8) + r, dp(8) + b);
            return i;
        });

        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController ic = w.getInsetsController();
            if (ic != null) ic.setSystemBarsAppearance(th.dark ? 0 : lightBars, lightBars);
        } else {
            View decor = w.getDecorView();
            int mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(th.dark ? flags & ~mask : flags | mask);
        }

        render(false, false);
    }

    private void render(boolean preserveScroll) {
        render(preserveScroll, false);
    }

    private void render(boolean preserveScroll, boolean animate) {
        if (body == null) return;
        int savedY = preserveScroll ? scroll.getScrollY() : 0;

        progressBar.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);

        // Top App Bar
        String stateStr = overview == null ? "" : status(overview);
        boolean running = "运行中".equals(stateStr);
        brandDot.setVisibility(selected != null && page != 3 ? View.VISIBLE : View.GONE);
        brandDot.setBackground(th.rounded(
                selected == null ? th.muted : running ? th.ok : stateStr.isEmpty() ? th.warn : th.err, 5));

        if (page == 3) {
            hostTitleView.setText("设置");
        } else if (selected != null) {
            hostTitleView.setText(selected.name() + (hosts.size() > 1 ? " ▾" : ""));
        } else {
            hostTitleView.setText(getString(R.string.app_name));
        }

        topActions.removeAllViews();
        if (selected != null && page != 3) {
            if (page == 0 || page == 1) {
                topActions.addView(topIconBtn(R.drawable.ic_refresh, "刷新数据",
                        page == 0 ? this::refreshOverview : this::refreshUsage));
            } else if (page == 2) {
                topActions.addView(topIconBtn(R.drawable.ic_refresh, "刷新",
                        opsSubTab == 1 ? this::fetchRecovery : this::refreshOverview));
            }
            if (page != 0) {
                topActions.addView(topIconBtn(R.drawable.ic_terminal, "SSH 终端", this::openSshTerminal));
            }
        }

        // Compact 56dp FlClash Squircle FAB
        fab.removeAllViews();
        if (selected != null && page == 0) {
            fab.setVisibility(View.VISIBLE);
            fab.setContentDescription("打开 SSH 终端");
            fab.setBackground(th.ripple(th.rounded(th.primary, 18), 18));
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_terminal);
            iv.setColorFilter(th.onPrimary);
            fab.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            fab.setOnClickListener(v -> openSshTerminal());
        } else if (page == 2 && opsSubTab == 1 && selected != null) {
            fab.setVisibility(View.VISIBLE);
            fab.setContentDescription("创建快照");
            fab.setBackground(th.ripple(th.rounded(th.primary, 18), 18));
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_add);
            iv.setColorFilter(th.onPrimary);
            fab.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            fab.setOnClickListener(v -> newSnapshot());
        } else {
            fab.setVisibility(View.GONE);
        }

        // 4-Tab M3 Navigation Bar
        nav.removeAllViews();
        for (int i = 0; i < TAB_LABELS.length; i++) {
            final int idx = i;
            boolean active = i == page;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setContentDescription(TAB_LABELS[i]);
            item.setPadding(0, dp(2), 0, dp(2));

            FrameLayout indicator = new FrameLayout(this);
            if (active) indicator.setBackground(th.rounded(th.primaryContainer, 16));
            ImageView iv = new ImageView(this);
            iv.setImageResource(TAB_ICONS[i]);
            iv.setColorFilter(active ? th.onPrimaryContainer : th.muted);
            indicator.addView(iv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            item.addView(indicator, new LinearLayout.LayoutParams(dp(62), dp(30)));

            spacer(item, 4);
            TextView lbl = label(TAB_LABELS[i], 12, active ? th.fg : th.muted);
            lbl.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
            lbl.setGravity(Gravity.CENTER);
            item.addView(lbl);

            item.setOnClickListener(v -> {
                if (page == idx) {
                    scroll.smoothScrollTo(0, 0);
                } else {
                    openPage(idx);
                }
            });
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }

        // Page Body
        body.removeAllViews();
        if (notice != null) {
            LinearLayout banner = row(body);
            banner.setBackground(th.outlined(th.primaryContainer, th.alpha(th.primary, 0x44), 16));
            banner.setPadding(dp(14), dp(11), dp(12), dp(11));
            LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) banner.getLayoutParams();
            blp.bottomMargin = dp(12);
            TextView msg = label(notice, 13, th.onPrimaryContainer);
            banner.addView(msg, new LinearLayout.LayoutParams(0, -2, 1));
            TextView dismiss = boldLabel("✕", 13, th.onPrimaryContainer);
            dismiss.setPadding(dp(10), dp(4), dp(4), dp(4));
            dismiss.setOnClickListener(v -> { notice = null; render(true); });
            banner.addView(dismiss);
        }

        if (storageError != null) {
            LinearLayout errCard = card(body);
            errCard.addView(boldLabel("主机资料异常", 16, th.err));
            spacer(errCard, 6);
            errCard.addView(label(storageError, 14, th.muted));
        } else if (selected == null && page != 3) {
            emptyState();
        } else {
            switch (page) {
                case 1 -> usagePage();
                case 2 -> opsPage();
                case 3 -> settingsPage();
                default -> overviewPage();
            }
        }

        if (animate) {
            body.setAlpha(0.35f);
            body.setTranslationY(dp(10));
            body.animate().alpha(1f).translationY(0f).setDuration(190)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        scroll.post(() -> scroll.scrollTo(0, savedY));
    }

    private void emptyState() {
        LinearLayout c = card(body);
        c.setPadding(dp(22), dp(28), dp(22), dp(24));
        c.addView(boldLabel("添加第一台搬瓦工 VPS", 21, th.fg));
        spacer(c, 8);
        c.addView(label("在 KiwiVM 控制面板的 API 页面获取 VEID 和 API Key，即可实时监控流量、负载并一键连接 SSH。", 14, th.muted));
        spacer(c, 20);
        TextView addBtn = mediumLabel("＋ 添加主机", 14, th.onPrimary);
        addBtn.setGravity(Gravity.CENTER);
        addBtn.setBackground(th.rippleTonal(th.primary, 14));
        addBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
        addBtn.setOnClickListener(v -> editHost(null));
        c.addView(addBtn, new LinearLayout.LayoutParams(-1, -2));
    }

    private void openPage(int next) {
        page = next;
        notice = null;
        render(false, true);
        if (selected == null) return;
        if (page == 0 && overview == null) {
            refreshOverview();
        } else if (page == 1 && history == null && previewHost != selected) {
            refreshUsage();
        } else if (page == 2 && opsSubTab == 1 && snapshots == null && backups == null) {
            fetchRecovery();
        }
    }

    // ==================== TAB 0: FLAGSHIP FLCLASH VPS OVERVIEW ====================

    private void overviewPage() {
        JSONObject data = overview == null ? new JSONObject() : overview;
        String state = status(data);
        List<String> addresses = strings(data.optJSONArray("ip_addresses"));
        String ip4 = addresses.isEmpty() ? "" : addresses.get(0);
        String loc = text(data, "node_location_id");

        double used = number(data, "data_counter");
        double quota = number(data, "plan_monthly_data");
        double multiplier = number(data, "monthly_data_multiplier");
        if (multiplier > 0) {
            used *= multiplier;
            quota *= multiplier;
        }
        double bwRatio = (Double.isFinite(used) && Double.isFinite(quota) && quota > 0)
                ? Math.max(0.0, Math.min(1.0, used / quota)) : 0.0;

        // 1. HERO BANDWIDTH & STATUS CARD (FlClash Expressive Gradient + Ring Gauge)
        FrameLayout heroWrap = new FrameLayout(this);
        heroWrap.setBackground(th.gradient(th.heroStart, th.heroEnd, 26));
        heroWrap.setClipToOutline(true);
        heroWrap.setElevation(dp(2));
        heroWrap.addView(new HeroAuraView(), new FrameLayout.LayoutParams(-1, -1));

        LinearLayout heroBody = column();
        heroBody.setPadding(dp(20), dp(18), dp(18), dp(18));

        LinearLayout pillRow = row(heroBody);
        TextView stPill = mediumLabel("●  " + state + (loc.isEmpty() ? "" : " · " + loc), 11, th.heroInk);
        stPill.setSingleLine(true);
        stPill.setBackground(th.rounded(0x28ffffff, 12));
        stPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        pillRow.addView(stPill);
        if (!ip4.isEmpty()) {
            hSpacer(pillRow, 8);
            TextView ipPill = label(ip4, 11, th.heroInk);
            ipPill.setSingleLine(true);
            ipPill.setTypeface(Typeface.MONOSPACE);
            ipPill.setBackground(th.rounded(0x1fffffff, 12));
            ipPill.setPadding(dp(10), dp(4), dp(10), dp(4));
            ipPill.setOnClickListener(v -> copyText("IP 地址", ip4));
            pillRow.addView(ipPill);
        }

        spacer(heroBody, 12);
        LinearLayout heroRow = row(heroBody);

        LinearLayout heroLeft = column();
        heroLeft.addView(label("本周期已用流量", 11, th.heroMuted));
        spacer(heroLeft, 2);
        LinearLayout bwLine = row(heroLeft);
        TextView bigBw = boldLabel(Double.isFinite(used) ? bytes(used) : "—", 32, th.heroInk);
        bigBw.setSingleLine(true);
        bigBw.setIncludeFontPadding(false);
        bwLine.addView(bigBw);
        if (Double.isFinite(quota)) {
            TextView qView = label(" / " + bytes(quota), 14, th.heroMuted);
            qView.setSingleLine(true);
            qView.setPadding(dp(4), dp(10), 0, 0);
            bwLine.addView(qView);
        }

        spacer(heroLeft, 8);
        String resetAt = date(data.optLong("data_next_reset"));
        String heroFoot = !resetAt.isEmpty() ? "流量重置 · " + resetAt
                : (lastUpdated > 0 ? "更新于 " + date(lastUpdated) : "正在连接 KiwiVM…");
        heroLeft.addView(label(heroFoot, 11, th.heroMuted));
        heroRow.addView(heroLeft, new LinearLayout.LayoutParams(0, -2, 1));

        String ringPct = Double.isFinite(quota) && quota > 0
                ? (bwRatio * 100 < 10 ? String.format(Locale.US, "%.1f%%", bwRatio * 100)
                : Math.round(bwRatio * 100) + "%") : "—";
        heroRow.addView(new HeroRingView((float) bwRatio, ringPct), new LinearLayout.LayoutParams(dp(80), dp(80)));

        heroWrap.addView(heroBody, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams hwLp = new LinearLayout.LayoutParams(-1, -2);
        hwLp.bottomMargin = dp(12);
        body.addView(heroWrap, hwLp);

        // 2. 2-Col Alternating Tonal Bento Row: RAM + DISK with mini progress bars!
        double ramTotal = number(data, "plan_ram");
        double ramUsed = ramTotal - number(data, "mem_available_kb") * 1024;
        double diskUsed = number(data, "ve_used_disk_space_b");
        double diskTotal = number(data, "plan_disk");
        if (!Double.isFinite(diskTotal)) diskTotal = number(data, "ve_disk_quota_gb") * 1024 * 1024 * 1024;

        LinearLayout bento = row(body);
        LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) bento.getLayoutParams();
        blp.bottomMargin = dp(12);

        resourceTile(bento, th.secondaryContainer, R.drawable.ic_memory, "内存 RAM",
                ramUsed, ramTotal);
        hSpacer(bento, 12);
        resourceTile(bento, th.tertiaryContainer, R.drawable.ic_disk, "磁盘空间",
                diskUsed, diskTotal);

        // 3. Live Sparklines Card (CPU / Network / Disk)
        List<Sample> plot = history == null ? emptyList() : samples(history);
        plot = plot.subList(Math.max(0, plot.size() - 32), plot.size());
        double cpu = plot.isEmpty() ? Double.NaN : plot.get(plot.size() - 1).values()[0];
        String loadAvg = text(data, "load_average");

        LinearLayout sparkCard = card(body);
        LinearLayout sh = row(sparkCard);
        sh.addView(boldLabel("实时监控曲线", 15, th.fg), new LinearLayout.LayoutParams(0, -2, 1));
        TextView moreUsage = mediumLabel("详细图表 ›", 12, th.primary);
        moreUsage.setPadding(dp(8), dp(4), dp(2), dp(4));
        moreUsage.setOnClickListener(v -> openPage(1));
        sh.addView(moreUsage);

        spacer(sparkCard, 8);
        sparkRow(sparkCard, "CPU", Double.isFinite(cpu) ? measure(cpu, true) : "—",
                loadAvg.isEmpty() ? "处理器占用" : "负载 " + loadAvg, plot, 0);
        divider(sparkCard);
        sparkRow(sparkCard, "网络 I/O", Double.isFinite(used) ? bytes(used) : "—",
                "入站 / 出站趋势", plot, 1);
        divider(sparkCard);
        sparkRow(sparkCard, "磁盘 I/O", Double.isFinite(diskUsed) ? bytes(diskUsed) : "—",
                "读写速率趋势", plot, 3);
        sparkCard.setOnClickListener(v -> openPage(1));

        // 4. Compact 2-Column Host Specs Card (Replaces ugly 9-row table!)
        if (overview != null) {
            LinearLayout specCard = card(body);
            LinearLayout sph = row(specCard);
            sph.addView(boldLabel("主机规格与网络", 15, th.fg), new LinearLayout.LayoutParams(0, -2, 1));
            if (lastUpdated > 0) {
                sph.addView(label("更新 " + date(lastUpdated).substring(Math.max(0, date(lastUpdated).length() - 5)), 11, th.muted));
            }
            spacer(specCard, 12);

            String[][] specs = {
                    {"主机名", text(data, "hostname")},
                    {"机房节点", join(text(data, "node_location_id"), text(data, "node_alias"))},
                    {"套餐方案", text(data, "plan")},
                    {"操作系统", text(data, "os")},
                    {"SSH 端口", text(data, "ssh_port")},
                    {"VEID", selected.veid()}
            };
            for (int i = 0; i < specs.length; i += 2) {
                LinearLayout gr = row(specCard);
                if (i > 0) ((LinearLayout.LayoutParams) gr.getLayoutParams()).topMargin = dp(8);
                specTile(gr, specs[i][0], specs[i][1]);
                hSpacer(gr, 8);
                specTile(gr, specs[i + 1][0], specs[i + 1][1]);
            }

            // Extra Swap / Throttling badges + Copyable IPs
            double swap = number(data, "swap_total_kb") * 1024;
            if (!Double.isFinite(swap)) swap = number(data, "plan_swap");
            double swapUsed = swap - number(data, "swap_available_kb") * 1024;
            String swapStr = resourceValue(swapUsed, swap);

            if (!addresses.isEmpty() || !swapStr.isEmpty()
                    || flag(data, "is_cpu_throttled") || flag(data, "is_disk_throttled")) {
                spacer(specCard, 12);
                divider(specCard);
                spacer(specCard, 10);
                for (String ip : addresses) {
                    LinearLayout ipRow = row(specCard);
                    ipRow.setBackground(th.rippleTonal(th.surfaceLow, 12));
                    ipRow.setPadding(dp(12), dp(9), dp(12), dp(9));
                    ((LinearLayout.LayoutParams) ipRow.getLayoutParams()).bottomMargin = dp(6);
                    ipRow.addView(label(ip.contains(":") ? "IPv6" : "IPv4", 11, th.muted));
                    hSpacer(ipRow, 10);
                    TextView ipt = label(ip, 12, th.fg);
                    ipt.setTypeface(Typeface.MONOSPACE);
                    ipt.setSingleLine(true);
                    ipt.setEllipsize(TextUtils.TruncateAt.END);
                    ipRow.addView(ipt, new LinearLayout.LayoutParams(0, -2, 1));
                    ipRow.addView(mediumLabel("复制", 11, th.primary));
                    ipRow.setOnClickListener(v -> copyText("IP 地址", ip));
                }
                if (!swapStr.isEmpty()) {
                    spacer(specCard, 2);
                    specCard.addView(label("交换空间 (Swap)：" + swapStr, 12, th.muted));
                }
                if (flag(data, "is_cpu_throttled") || flag(data, "is_disk_throttled")) {
                    spacer(specCard, 6);
                    LinearLayout warnRow = row(specCard);
                    if (flag(data, "is_cpu_throttled")) {
                        warnRow.addView(pill("CPU 限速已触发", th.warn, th.warnBg, 11));
                        hSpacer(warnRow, 6);
                    }
                    if (flag(data, "is_disk_throttled")) {
                        warnRow.addView(pill("磁盘 I/O 限速已触发", th.warn, th.warnBg, 11));
                    }
                }
            }
        }
    }

    private void resourceTile(LinearLayout parent, int bgFill, int iconRes, String title, double used, double total) {
        LinearLayout c = column();
        c.setBackground(th.outlined(bgFill, th.border, 22));
        c.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout top = row(c);
        top.addView(iconBadge(iconRes, 28, 15, th.primary, th.surface));
        hSpacer(top, 8);
        top.addView(mediumLabel(title, 12, th.muted));

        spacer(c, 12);
        boolean validUsed = Double.isFinite(used) && used >= 0;
        boolean validTotal = Double.isFinite(total) && total > 0;
        TextView val = boldLabel(validUsed ? bytes(used) : "—", 20, th.fg);
        val.setSingleLine(true);
        val.setIncludeFontPadding(false);
        c.addView(val);

        spacer(c, 8);
        float pct = (validUsed && validTotal) ? (float) Math.max(0.0, Math.min(1.0, used / total)) : 0f;
        c.addView(new MiniBarView(pct, pct > 0.85f ? th.err : th.primary), new LinearLayout.LayoutParams(-1, dp(6)));

        spacer(c, 6);
        String subText = validTotal
                ? "共 " + bytes(total) + (validUsed ? " · " + Math.round(pct * 100) + "%" : "")
                : "等待数据";
        TextView sub = label(subText, 11, th.muted);
        sub.setSingleLine(true);
        c.addView(sub);

        parent.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void sparkRow(LinearLayout parent, String title, String reading, String caption,
                          List<Sample> points, int series) {
        LinearLayout r = row(parent);
        r.setPadding(0, dp(10), 0, dp(10));

        LinearLayout left = column();
        left.addView(mediumLabel(title, 13, th.muted));
        spacer(left, 2);
        TextView num = boldLabel(reading, 16, th.fg);
        num.setSingleLine(true);
        left.addView(num);
        spacer(left, 2);
        TextView cap = label(caption, 10, th.muted);
        cap.setSingleLine(true);
        cap.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(cap);
        r.addView(left, new LinearLayout.LayoutParams(0, -2, 1.05f));

        boolean pair = series != 0;
        double max = chartMax(points, series, pair);
        if (Double.isFinite(max)) {
            UsageChart uc = new UsageChart(this, points, series, pair, Math.max(1, max),
                    th.primary, th.chartSecondary, th.border, true);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, dp(42), 1.55f);
            ulp.setMarginStart(dp(10));
            r.addView(uc, ulp);
        } else {
            TextView empty = label(previewHost == selected ? "读取采样中…" : "暂无采样", 12, th.muted);
            empty.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            r.addView(empty, new LinearLayout.LayoutParams(0, dp(42), 1.55f));
        }
    }

    private void specTile(LinearLayout parent, String k, String v) {
        LinearLayout box = column();
        box.setBackground(th.rounded(th.surfaceLow, 14));
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(label(k, 10, th.muted));
        spacer(box, 2);
        TextView val = mediumLabel(v.isEmpty() ? "—" : v, 13, th.fg);
        val.setSingleLine(true);
        val.setEllipsize(TextUtils.TruncateAt.END);
        val.setTextIsSelectable(true);
        box.addView(val);
        parent.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
    }

    // ==================== TAB 1: USAGE CHARTS ====================

    private void usagePage() {
        if (history == null) {
            LinearLayout c = card(body);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(20), dp(36), dp(20), dp(36));
            c.addView(label(busy || previewHost == selected ? "正在加载 KiwiVM 监控采样…" : "点击右上角刷新获取用量图表", 14, th.muted));
            return;
        }
        List<Sample> samples = samples(history);
        if (samples.isEmpty()) {
            LinearLayout c = card(body);
            c.addView(label("KiwiVM 当前没有可显示的采样数据。", 14, th.muted));
            return;
        }
        String first = date(samples.get(0).time());
        String last = date(samples.get(samples.size() - 1).time());
        LinearLayout rangeRow = row(body);
        ((LinearLayout.LayoutParams) rangeRow.getLayoutParams()).bottomMargin = dp(12);
        rangeRow.addView(pill("采样范围 · " + (first.equals(last) ? first : first + " 至 " + last),
                th.muted, th.surface, 11));

        chartCard(samples, "CPU 占用", "CPU", "", 0);
        chartCard(samples, "网络 I/O", "入站", "出站", 1);
        chartCard(samples, "磁盘 I/O", "读取", "写入", 3);
    }

    private void chartCard(List<Sample> points, String title, String first, String second, int series) {
        LinearLayout c = card(body);
        LinearLayout head = row(c);
        head.addView(boldLabel(title, 16, th.fg), new LinearLayout.LayoutParams(0, -2, 1));

        double firstMax = peak(points, series);
        boolean pair = !second.isEmpty();
        double secondMax = pair ? peak(points, series + 1) : Double.NaN;
        double max = Math.max(Double.isFinite(firstMax) ? firstMax : 0,
                Double.isFinite(secondMax) ? secondMax : 0);

        if (Double.isFinite(firstMax) || Double.isFinite(secondMax)) {
            spacer(c, 8);
            LinearLayout peaks = row(c);
            peaks.addView(pill(first + "峰值 " + measure(firstMax, series == 0), th.onPrimaryContainer, th.primaryContainer, 11));
            if (pair) {
                hSpacer(peaks, 8);
                peaks.addView(pill(second + "峰值 " + measure(secondMax, false), th.ok, th.okBg, 11));
            }
            spacer(c, 14);
            c.addView(new UsageChart(this, points, series, pair, Math.max(1, max),
                    th.primary, th.chartSecondary, th.border, false),
                    new LinearLayout.LayoutParams(-1, dp(124)));
        } else {
            spacer(c, 8);
            c.addView(label("该指标暂无采样数据", 13, th.muted));
        }
    }

    // ==================== TAB 2: UNIFIED OPS (POWER + SNAPSHOTS + BACKUPS) ====================

    private void opsPage() {
        segmentedControl(body, new String[]{"电源与系统维护", "快照与自动备份"}, opsSubTab, idx -> {
            opsSubTab = idx;
            render(false, true);
            if (opsSubTab == 1 && snapshots == null && backups == null) {
                fetchRecovery();
            }
        });
        spacer(body, 12);
        if (opsSubTab == 1) {
            recoverySection();
        } else {
            maintenanceSection();
        }
    }

    private void maintenanceSection() {
        // 2x2 Power Control Card
        LinearLayout powerCard = card(body);
        LinearLayout ph = row(powerCard);
        ph.addView(iconBadge(R.drawable.ic_power, 28, 15, th.primary, th.primaryContainer));
        hSpacer(ph, 8);
        ph.addView(boldLabel("电源控制", 14, th.fg), new LinearLayout.LayoutParams(0, -2, 1));
        ph.addView(label("VEID " + selected.veid(), 11, th.muted));
        spacer(powerCard, 12);

        LinearLayout pRow1 = row(powerCard);
        powerBtn(pRow1, "开机", "启动 VPS", th.ok, th.okBg,
                () -> power("开机", "启动 VPS。", START));
        hSpacer(pRow1, 10);
        powerBtn(pRow1, "重启", "软重启系统", th.onPrimaryContainer, th.primaryContainer,
                () -> power("重启", "VPS 会短暂中断服务。", RESTART));
        spacer(powerCard, 10);
        LinearLayout pRow2 = row(powerCard);
        powerBtn(pRow2, "关机", "等待正常关机", th.fg, th.surfaceHigh,
                () -> power("关机", "等待系统正常关机。", STOP));
        hSpacer(pRow2, 10);
        powerBtn(pRow2, "强制关机", "立即切断电源", th.err, th.errBg,
                () -> power("强制关机", "立即切断电源，未保存的数据可能丢失。", KILL));

        // System Maintenance Card
        LinearLayout sysCard = card(body);
        sysCard.addView(boldLabel("系统维护", 14, th.primary));
        spacer(sysCard, 6);
        navRow(sysCard, "SSH 终端", "一键连接", th.primary, this::openSshTerminal);
        divider(sysCard);
        navRow(sysCard, "重置 root 密码", "生成新密码", th.fg,
                () -> confirm("重置 root 密码", "KiwiVM 会生成新密码，原密码将失效。",
                        null, RESET_PASSWORD, emptyMap(), result -> showPassword(result, "password", "root 密码已更新")));
        divider(sysCard);
        navRow(sysCard, "重装系统", "选择 OS 镜像", th.fg, this::chooseOs);
        divider(sysCard);
        navRow(sysCard, "迁移机房", "更换数据中心", th.fg, this::chooseLocation);

        // Local Host Profile Card
        LinearLayout profCard = card(body);
        profCard.addView(boldLabel("本机主机资料", 14, th.primary));
        spacer(profCard, 6);
        navRow(profCard, "编辑主机信息", selected.name(), th.fg, () -> editHost(selected));
        divider(profCard);
        navRow(profCard, "移除本机主机资料", "不影响云端服务器", th.err, this::removeHost);
    }

    private void powerBtn(LinearLayout parent, String title, String sub, int fgColor, int bgColor, Runnable onClick) {
        LinearLayout b = column();
        b.setBackground(th.rippleTonal(bgColor, 16));
        b.setPadding(dp(14), dp(14), dp(14), dp(14));
        b.setEnabled(!busy);
        b.setAlpha(busy ? 0.55f : 1f);
        b.addView(boldLabel(title, 15, fgColor));
        spacer(b, 2);
        b.addView(label(sub, 11, th.alpha(fgColor, 0xb8)));
        b.setOnClickListener(v -> onClick.run());
        parent.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void recoverySection() {
        // Snapshots Card
        LinearLayout snapCard = card(body);
        LinearLayout sh = row(snapCard);
        sh.addView(boldLabel("快照管理", 15, th.fg), new LinearLayout.LayoutParams(0, -2, 1));
        TextView refreshBtn = mediumLabel("刷新", 12, th.primary);
        refreshBtn.setPadding(dp(10), dp(6), dp(6), dp(6));
        refreshBtn.setOnClickListener(v -> fetchRecovery());
        sh.addView(refreshBtn);
        spacer(snapCard, 8);

        if (snapshots == null) {
            snapCard.addView(label(busy ? "正在加载快照列表…" : "点击刷新获取快照列表", 13, th.muted));
        } else {
            JSONArray items = snapshots.optJSONArray("snapshots");
            if (items == null || items.length() == 0) {
                snapCard.addView(label("当前主机暂无快照，可点击右下角 ＋ 创建。", 13, th.muted));
            } else {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.optJSONObject(i);
                    if (item == null || text(item, "fileName").isEmpty()) continue;
                    boolean sticky = flag(item, "sticky");
                    recoveryItem(snapCard, i > 0, snapshotTitle(item),
                            join(text(item, "os"), bytes(number(item, "size"))),
                            sticky ? "已保留" : null, "管理", () -> snapshotMenu(item));
                }
            }
        }

        // Auto Backups Card
        LinearLayout bkCard = card(body);
        LinearLayout bh = row(bkCard);
        bh.addView(boldLabel("自动备份", 15, th.fg), new LinearLayout.LayoutParams(0, -2, 1));
        TextView refBk = mediumLabel("刷新备份", 12, th.primary);
        refBk.setPadding(dp(10), dp(6), dp(6), dp(6));
        refBk.setOnClickListener(v -> request(selected, BACKUPS, emptyMap(), response -> backups = response));
        bh.addView(refBk);
        spacer(bkCard, 8);

        if (backups == null) {
            bkCard.addView(label("点击「刷新备份」拉取 KiwiVM 自动备份记录。", 13, th.muted));
        } else {
            List<Item> entries = backups(backups);
            if (entries.isEmpty()) {
                bkCard.addView(label("此主机暂无自动备份。", 13, th.muted));
            } else {
                for (int i = 0; i < entries.size(); i++) {
                    Item item = entries.get(i);
                    String at = date(item.data().optLong("timestamp"));
                    String title = at.isEmpty() ? "自动备份" : at;
                    String detail = join(text(item.data(), "os"), bytes(number(item.data(), "size")));
                    recoveryItem(bkCard, i > 0, title, detail, null,
                            item.id().isEmpty() ? null : "转快照",
                            item.id().isEmpty() ? null : () -> confirm("复制为快照",
                                    "将 " + title + " 的备份复制为快照。", null, BACKUP_COPY,
                                    singletonMap("backupToken", item.id()), this::recoveryChanged));
                }
            }
        }
    }

    private void recoveryItem(LinearLayout parent, boolean addGap, String title, String sub,
                              String tag, String actionLabel, Runnable action) {
        LinearLayout item = row(parent);
        item.setBackground(th.rounded(th.surfaceLow, 14));
        item.setPadding(dp(12), dp(11), dp(12), dp(11));
        if (addGap) ((LinearLayout.LayoutParams) item.getLayoutParams()).topMargin = dp(8);

        LinearLayout left = column();
        LinearLayout tr = row(left);
        TextView tv = mediumLabel(title, 14, th.fg);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tr.addView(tv);
        if (tag != null) {
            hSpacer(tr, 6);
            tr.addView(pill(tag, th.ok, th.okBg, 10));
        }
        if (!sub.isEmpty()) {
            spacer(left, 2);
            left.addView(label(sub, 11, th.muted));
        }
        item.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        if (actionLabel != null && action != null) {
            hSpacer(item, 8);
            TextView btn = mediumLabel(actionLabel, 12, th.onPrimaryContainer);
            btn.setBackground(th.rippleTonal(th.primaryContainer, 10));
            btn.setPadding(dp(12), dp(7), dp(12), dp(7));
            btn.setOnClickListener(v -> action.run());
            item.addView(btn);
        }
    }

    // ==================== TAB 3: FLAGSHIP SETTINGS ====================

    private void settingsPage() {
        // 1. Appearance & Theme Card
        LinearLayout themeCard = card(body);
        LinearLayout thHead = row(themeCard);
        thHead.addView(iconBadge(R.drawable.ic_appearance, 28, 15, th.primary, th.primaryContainer));
        hSpacer(thHead, 8);
        thHead.addView(boldLabel("外观与主题", 14, th.fg));
        spacer(themeCard, 12);

        segmentedControl(themeCard, new String[]{"跟随系统", "浅色", "深色"}, th.mode, i -> {
            ThemeTokens.saveMode(this, i);
            recreate();
        });

        spacer(themeCard, 10);
        switchRow(themeCard, "纯黑深色模式 (AMOLED)", "深色下使用纯黑背景，更省电护眼",
                ThemeTokens.prefs(this).getBoolean(ThemeTokens.KEY_AMOLED, false), v -> {
                    ThemeTokens.saveAmoled(this, v);
                    buildScaffold();
                });

        if (Build.VERSION.SDK_INT >= 31) {
            divider(themeCard);
            switchRow(themeCard, "跟随系统动态取色", "启用 Android Material You 壁纸色系",
                    ThemeTokens.prefs(this).getBoolean(ThemeTokens.KEY_DYNAMIC, false), v -> {
                        ThemeTokens.saveDynamic(this, v);
                        buildScaffold();
                    });
        }

        if (!th.dynamic) {
            divider(themeCard);
            spacer(themeCard, 12);
            LinearLayout swRow = row(themeCard);
            LinearLayout swLbl = column();
            swLbl.addView(mediumLabel("主题配色", 14, th.fg));
            swLbl.addView(label("当前：" + ThemeTokens.SEEDS[th.seedIndex].name(), 11, th.muted));
            swRow.addView(swLbl, new LinearLayout.LayoutParams(0, -2, 1));
            for (int i = 0; i < ThemeTokens.SEEDS.length; i++) {
                final int idx = i;
                ThemeTokens.Seed s = ThemeTokens.SEEDS[i];
                FrameLayout dot = new FrameLayout(this);
                boolean sel = idx == th.seedIndex;
                GradientDrawable gd = th.rounded(s.swatch(), 17);
                if (sel) gd.setStroke(dp(2), th.fg);
                dot.setBackground(gd);
                if (sel) {
                    TextView ck = boldLabel("✓", 13, Color.WHITE);
                    ck.setGravity(Gravity.CENTER);
                    dot.addView(ck, new FrameLayout.LayoutParams(-1, -1));
                }
                dot.setContentDescription(s.name());
                dot.setOnClickListener(v -> {
                    ThemeTokens.saveSeed(this, idx);
                    buildScaffold();
                });
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(32), dp(32));
                dlp.setMarginStart(dp(8));
                swRow.addView(dot, dlp);
            }
        }

        // 2. Saved Hosts Management Card
        LinearLayout hostCard = card(body);
        LinearLayout hh = row(hostCard);
        hh.addView(iconBadge(R.drawable.nav_ops, 28, 15, th.primary, th.primaryContainer));
        hSpacer(hh, 8);
        hh.addView(boldLabel("主机管理", 14, th.fg), new LinearLayout.LayoutParams(0, -2, 1));
        TextView addHost = mediumLabel("＋ 添加主机", 12, th.primary);
        addHost.setPadding(dp(8), dp(6), dp(2), dp(6));
        addHost.setOnClickListener(v -> editHost(null));
        hh.addView(addHost);
        spacer(hostCard, 10);

        if (hosts.isEmpty()) {
            hostCard.addView(label("暂未添加任何搬瓦工主机。", 13, th.muted));
        } else {
            for (int i = 0; i < hosts.size(); i++) {
                Host h = hosts.get(i);
                boolean cur = h == selected;
                LinearLayout item = row(hostCard);
                item.setBackground(th.rippleTonal(cur ? th.primaryContainer : th.surfaceLow, 14));
                item.setPadding(dp(12), dp(11), dp(12), dp(11));
                if (i > 0) ((LinearLayout.LayoutParams) item.getLayoutParams()).topMargin = dp(8);
                LinearLayout col = column();
                col.addView(mediumLabel(h.name(), 14, cur ? th.onPrimaryContainer : th.fg));
                col.addView(label("VEID " + h.veid(), 11, cur ? th.onPrimaryContainer : th.muted));
                item.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                item.addView(pill(cur ? "当前" : "切换",
                        cur ? th.onPrimary : th.muted, cur ? th.primary : th.surfaceHigh, 11));
                item.setOnClickListener(v -> {
                    if (h != selected) {
                        store.select(h.veid());
                        select(h);
                        refreshOverview();
                    } else {
                        openPage(0);
                    }
                });
            }
        }

        // 3. About & Update Card
        LinearLayout aboutCard = card(body);
        LinearLayout ah = row(aboutCard);
        ah.addView(iconBadge(R.drawable.ic_update, 28, 15, th.primary, th.primaryContainer));
        hSpacer(ah, 8);
        ah.addView(boldLabel("搬瓦工助手", 14, th.fg), new LinearLayout.LayoutParams(0, -2, 1));
        ah.addView(pill("v" + BuildConfig.VERSION_NAME, th.onPrimaryContainer, th.primaryContainer, 11));
        spacer(aboutCard, 6);
        navRow(aboutCard, "检查应用更新", "GitHub Release", th.fg,
                () -> startActivity(new Intent(this, UpdateActivity.class)));
        divider(aboutCard);
        navRow(aboutCard, "源码仓库", "GitHub", th.fg,
                () -> startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/" + BuildConfig.UPDATE_REPOSITORY))));
    }

    // ==================== CUSTOM CANVAS VISUALIZATIONS ====================

    final class HeroAuraView extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        HeroAuraView() { super(MainActivity.this); }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x14ffffff);
            c.drawCircle(w * 0.92f, h * 0.14f, h * 0.68f, p);
            p.setColor(0x0cffffff);
            c.drawCircle(w * 0.72f, h * 0.96f, h * 0.52f, p);
        }
    }

    final class HeroRingView extends View {
        final float ratio;
        final String centerText;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        HeroRingView(float ratio, String centerText) {
            super(MainActivity.this);
            this.ratio = Math.max(0f, Math.min(1f, ratio));
            this.centerText = centerText;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float sw = dp(6);
            float r = Math.min(cx, cy) - sw;

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(sw);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0x36ffffff);
            canvas.drawCircle(cx, cy, r, paint);

            if (ratio > 0f) {
                paint.setColor(Color.WHITE);
                float sweep = Math.max(8f, 360f * ratio);
                canvas.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, sweep, false, paint);
            }

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            paint.setTextSize(dp(15));
            canvas.drawText(centerText, cx, cy - (paint.ascent() + paint.descent()) / 2f, paint);
        }
    }

    final class MiniBarView extends View {
        final float pct;
        final int color;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        MiniBarView(float pct, int color) {
            super(MainActivity.this);
            this.pct = Math.max(0f, Math.min(1f, pct));
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            paint.setColor(th.alpha(th.fg, th.dark ? 0x22 : 0x16));
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
            if (pct > 0f) {
                paint.setColor(color);
                canvas.drawRoundRect(0, 0, Math.max(h, w * pct), h, r, r, paint);
            }
        }
    }

    // ==================== KIWIVM API & ACTIONS (100% PRESERVED) ====================

    private void refreshOverview() {
        request(selected, LIVE, emptyMap(), response -> {
            overview = response;
            lastUpdated = System.currentTimeMillis() / 1000;
            if (page == 0) refreshPreview(selected);
        });
    }

    private void refreshPreview(Host host) {
        if (previewHost == host) return;
        previewHost = host;
        worker.execute(() -> {
            JSONObject response = null;
            String warning = null;
            try {
                response = api.call(host, USAGE, emptyMap());
            } catch (KiwiApi.Failure error) {
                warning = error.getMessage();
            }
            JSONObject data = response;
            String message = warning;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || previewHost != host) return;
                previewHost = null;
                if (selected == host) {
                    if (data != null) history = data;
                    else if (page == 1 && history == null) notice = message;
                    if (page == 0 || page == 1) render(true);
                }
            });
        });
    }

    private void refreshUsage() {
        if (previewHost != selected) {
            request(selected, USAGE, emptyMap(), response -> history = response);
        }
    }

    private void fetchRecovery() {
        request(selected, SNAPSHOTS, emptyMap(), response -> snapshots = response);
    }

    private void recoveryChanged(JSONObject response) {
        snapshots = null;
        notice = "KiwiVM 已接受请求。完成后可刷新快照列表。";
    }

    private String snapshotTitle(JSONObject item) {
        String description = text(item, "description");
        return description.isEmpty() ? text(item, "fileName") : description;
    }

    private void snapshotMenu(JSONObject item) {
        String id = text(item, "fileName");
        boolean sticky = flag(item, "sticky");
        String title = snapshotTitle(item);
        String keep = sticky ? "取消保留" : "标记为保留";
        dialog(title).setItems(new String[]{"恢复快照", keep, "删除快照"}, (d, which) -> {
            if (which == 0) {
                confirm("恢复快照", "快照 " + id + " 将覆盖 VPS 当前磁盘上的全部数据。",
                        selected.veid(), SNAPSHOT_RESTORE, singletonMap("snapshot", id), this::recoveryChanged);
            } else if (which == 1) {
                Map<String, String> args = new HashMap<>();
                args.put("snapshot", id);
                args.put("sticky", sticky ? "0" : "1");
                confirm(keep, sticky ? "此快照将重新适用 KiwiVM 的自动清理规则。" : "保留快照不会被自动清理。",
                        null, SNAPSHOT_STICKY, args, this::recoveryChanged);
            } else {
                confirm("删除快照", "永久删除快照 " + id + "。", null, SNAPSHOT_DELETE,
                        singletonMap("snapshot", id), this::recoveryChanged);
            }
        }).setNegativeButton("取消", null).show();
    }

    private void newSnapshot() {
        LinearLayout fields = form();
        EditText description = field(fields, "快照备注（可选）", "例如：升级前", InputType.TYPE_CLASS_TEXT);
        dialog("创建快照").setView(fields)
                .setNegativeButton("取消", null)
                .setPositiveButton("继续", (d, w) -> {
                    String note = description.getText().toString().trim();
                    confirm("创建快照", note.isEmpty() ? "为当前主机创建快照。" : "快照备注 " + note,
                            null, SNAPSHOT_CREATE, note.isEmpty() ? emptyMap() : singletonMap("description", note),
                            this::recoveryChanged);
                }).show();
    }

    private void openSshTerminal() {
        if (selected == null) return;
        JSONObject data = overview == null ? new JSONObject() : overview;
        List<String> addresses = strings(data.optJSONArray("ip_addresses"));
        Intent terminal = new Intent(this, SshTerminalActivity.class);
        terminal.putExtra("hostName", selected.name());
        terminal.putExtra("hostStatus", status(data));
        terminal.putExtra("hostId", selected.veid());
        terminal.putExtra("address", addresses.isEmpty() ? "" : addresses.get(0).split("/", 2)[0]);
        terminal.putExtra("port", data.optInt("ssh_port", 22));
        startActivity(terminal);
    }

    private void power(String title, String message, KiwiApi.Endpoint endpoint) {
        confirm(title, message, null, endpoint, emptyMap(),
                response -> notice = "KiwiVM 已接受" + title + "请求。请刷新状态查看结果。");
    }

    private void chooseOs() {
        request(selected, OS_LIST, emptyMap(), response -> {
            List<String> options = strings(response.optJSONArray("templates"));
            pick("选择安装镜像", options, which -> {
                String os = options.get(which);
                confirm("重装系统", "安装 " + os + " 将擦除 VPS 当前磁盘上的全部数据。",
                        selected.veid(), REINSTALL, singletonMap("os", os),
                        result -> showPassword(result, "rootPassword", "KiwiVM 已接受重装请求"));
            });
        });
    }

    private void chooseLocation() {
        request(selected, LOCATIONS, emptyMap(), response -> {
            List<String> options = strings(response.optJSONArray("locations"));
            String current = text(response, "currentLocation");
            options.removeIf(current::equals);
            JSONObject names = response.optJSONObject("descriptions");
            JSONObject factors = response.optJSONObject("dataTransferMultipliers");
            List<String> titles = new ArrayList<>();
            for (String id : options) {
                String name = names == null ? "" : text(names, id);
                String factor = factors == null ? "" : text(factors, id);
                titles.add(join(id, name, factor.isEmpty() ? "" : "流量系数 ×" + factor));
            }
            pick(current.isEmpty() ? "选择机房" : "当前机房 " + current, titles, which ->
                    confirm("迁移机房", "目标 " + titles.get(which)
                                    + "。迁移会中断服务，更换 IPv4 地址，并释放现有 IPv6 地址。",
                            selected.veid(), MIGRATE, singletonMap("location", options.get(which)), result -> {
                                String addresses = String.join("、", strings(result.optJSONArray("newIps")));
                                notice = addresses.isEmpty() ? "KiwiVM 已接受迁移请求。"
                                        : "KiwiVM 已接受迁移请求。新 IP " + addresses;
                            }));
        });
    }

    private void pick(String title, List<String> options, Choice callback) {
        if (options.isEmpty()) {
            dialog(title).setMessage("KiwiVM 当前没有可选项。").setPositiveButton("关闭", null).show();
            return;
        }
        dialog(title).setItems(options.toArray(new CharSequence[0]), (d, which) -> callback.choose(which))
                .setNegativeButton("取消", null).show();
    }

    private void confirm(String title, String effect, String typed, KiwiApi.Endpoint endpoint,
                         Map<String, String> arguments, Result success) {
        Host host = selected;
        AlertDialog.Builder prompt = dialog(title)
                .setMessage(host.name() + "  ·  VEID " + host.veid() + "\n\n" + effect)
                .setNegativeButton("取消", null);
        if (typed == null) {
            prompt.setPositiveButton("确认" + title, (d, w) -> request(host, endpoint, arguments, success)).show();
            return;
        }
        LinearLayout fields = form();
        EditText veid = field(fields, "输入 VEID 以确认", host.veid(), InputType.TYPE_CLASS_NUMBER);
        AlertDialog confirmation = prompt.setView(fields).setPositiveButton("确认" + title, null).create();
        confirmation.show();
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!typed.equals(veid.getText().toString().trim())) {
                veid.setError("请输入目标主机的 VEID");
                return;
            }
            confirmation.dismiss();
            request(host, endpoint, arguments, success);
        });
    }

    private void showPassword(JSONObject result, String field, String title) {
        notice = title + "。";
        String password = text(result, field);
        if (password.isEmpty()) return;
        String port = text(result, "sshPort");
        AlertDialog secret = dialog(title).setMessage("新 root 密码\n" + password
                        + (port.isEmpty() ? "" : "\n\nSSH 端口 " + port))
                .setPositiveButton("关闭", null)
                .setNeutralButton("复制密码", (d, w) -> {
                    ClipData clip = ClipData.newPlainText("VPS root password", password);
                    PersistableBundle extras = new PersistableBundle();
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                    clip.getDescription().setExtras(extras);
                    getSystemService(ClipboardManager.class).setPrimaryClip(clip);
                    notice = "已复制 root 密码。";
                    render(true);
                }).create();
        if (secret.getWindow() != null) {
            secret.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        secret.show();
    }

    private Host findHost(String veid) {
        return hosts.stream().filter(host -> host.veid().equals(veid)).findFirst().orElse(null);
    }

    private void hostPicker() {
        CharSequence[] entries = hosts.stream()
                .map(host -> (host == selected ? "● " : "   ") + host.name() + "  ·  VEID " + host.veid())
                .toArray(CharSequence[]::new);
        dialog("切换主机").setItems(entries, (d, which) -> {
            Host host = hosts.get(which);
            if (host != selected) {
                store.select(host.veid());
                select(host);
                refreshOverview();
            }
        }).setPositiveButton("添加主机", (d, w) -> editHost(null))
                .setNegativeButton("取消", null).show();
    }

    private void editHost(Host original) {
        LinearLayout fields = form();
        EditText name = field(fields, "名称（可选）", "例如：洛杉矶 VPS", InputType.TYPE_CLASS_TEXT);
        EditText id = field(fields, "VEID", "KiwiVM 控制面板中的 VEID", InputType.TYPE_CLASS_NUMBER);
        EditText key = field(fields, "API Key", original == null ? "输入 API Key" : "留空保留现有密钥",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        TextView status = label("", 13, th.muted);
        status.setVisibility(View.GONE);
        fields.addView(status);
        if (original != null) {
            name.setText(original.name());
            id.setText(original.veid());
            id.setEnabled(false);
        }
        AlertDialog editor = dialog(original == null ? "添加主机" : "编辑主机")
                .setView(fields).setNegativeButton("取消", null).setPositiveButton("验证并保存", null).create();
        if (editor.getWindow() != null) {
            editor.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        editor.show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String veid = id.getText().toString().trim();
            String alias = name.getText().toString().trim();
            String secret = key.getText().toString().trim();
            if (!veid.matches("[1-9][0-9]{0,18}")) { id.setError("请输入正整数 VEID"); return; }
            if (original == null && findHost(veid) != null) { id.setError("这台主机已添加"); return; }
            if (secret.isEmpty() && original == null) { key.setError("请输入 API Key"); return; }
            if (secret.isEmpty()) secret = original.key();
            Host candidate = new Host(veid, alias, secret);
            editor.setCancelable(false);
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            editor.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            status.setVisibility(View.VISIBLE);
            status.setTextColor(th.muted);
            status.setText("正在验证主机…");
            Consumer<String> showError = message -> {
                status.setTextColor(th.err);
                status.setText(message);
                editor.setCancelable(true);
                editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                editor.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
            };
            request(candidate, SERVICE, emptyMap(), result -> {
                String hostname = text(result, "hostname");
                Host saved = new Host(veid, alias.isEmpty() ? (hostname.isEmpty() ? "VPS " + veid : hostname) : alias,
                        candidate.key());
                List<Host> next = new ArrayList<>(hosts);
                if (original == null) next.add(saved);
                else next.set(next.indexOf(original), saved);
                if (persist(next, saved)) {
                    editor.dismiss();
                    overview = result;
                    lastUpdated = System.currentTimeMillis() / 1000;
                    refreshOverview();
                } else {
                    showError.accept(notice);
                }
            }, showError);
        });
    }

    private void removeHost() {
        Host removing = selected;
        dialog("移除本机主机资料")
                .setMessage("移除 " + removing.name() + " 在这台 Android 设备上保存的资料。服务器继续运行。")
                .setPositiveButton("移除", (d, w) -> {
                    List<Host> next = new ArrayList<>(hosts);
                    next.remove(removing);
                    if (persist(next, next.isEmpty() ? null : next.get(0))) {
                        new SshPasswordStore(this).forget(removing.veid());
                        if (selected != null) refreshOverview();
                    }
                    render(false);
                })
                .setNegativeButton("取消", null).show();
    }

    private boolean persist(List<Host> next, Host host) {
        try {
            store.save(next, host == null ? "" : host.veid());
            hosts = next;
            select(host);
            return true;
        } catch (Exception e) {
            notice = "无法保存本机主机资料。";
            return false;
        }
    }

    private void select(Host host) {
        selected = host;
        page = 0;
        overview = null;
        history = null;
        snapshots = null;
        backups = null;
        lastUpdated = 0;
        notice = null;
        render(false);
    }

    private void request(Host host, KiwiApi.Endpoint endpoint, Map<String, String> args, Result success) {
        request(host, endpoint, args, success, null);
    }

    private void request(Host host, KiwiApi.Endpoint endpoint, Map<String, String> args, Result success,
                         Consumer<String> failed) {
        if (busy || host == null) return;
        busy = true;
        notice = null;
        render(true);
        worker.execute(() -> {
            try {
                JSONObject result = api.call(host, endpoint, args);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    busy = false;
                    success.accept(result);
                    render(true);
                });
            } catch (KiwiApi.Failure error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    busy = false;
                    String message = error.getMessage() + (error.uncertain
                            ? " 执行结果未知，请先在 KiwiVM 查看状态，再决定是否重试。" : "");
                    if (failed != null) failed.accept(message);
                    else notice = message;
                    render(true);
                });
            }
        });
    }

    // ==================== UI PRIMITIVES ====================

    private int dp(int n) { return th.dp(n); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row(ViewGroup parent) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        if (parent != null) parent.addView(r);
        return r;
    }

    private void spacer(ViewGroup parent, int h) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(1, dp(h)));
    }

    private void hSpacer(ViewGroup parent, int w) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(dp(w), 1));
    }

    private void divider(ViewGroup parent) {
        View rule = new View(this);
        rule.setBackgroundColor(th.border);
        parent.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
    }

    private TextView label(String s, int sizeSp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private TextView mediumLabel(String s, int sizeSp, int color) {
        TextView t = label(s, sizeSp, color);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private TextView boldLabel(String s, int sizeSp, int color) {
        TextView t = label(s, sizeSp, color);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return t;
    }

    private FrameLayout iconBadge(int res, int boxDp, int iconDp, int iconColor, int bgColor) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(th.rounded(bgColor, boxDp / 3));
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(iconColor);
        box.addView(iv, new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(boxDp), dp(boxDp)));
        return box;
    }

    private FrameLayout topIconBtn(int res, String desc, Runnable onClick) {
        FrameLayout btn = new FrameLayout(this);
        btn.setContentDescription(desc);
        btn.setBackground(th.rippleTonal(th.surfaceHigh, 19));
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(th.fg);
        btn.addView(iv, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        btn.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.setMarginStart(dp(8));
        btn.setLayoutParams(lp);
        return btn;
    }

    private LinearLayout card(ViewGroup parent) {
        LinearLayout c = column();
        c.setBackground(th.cardBg(22));
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        parent.addView(c, lp);
        return c;
    }

    private TextView pill(String text, int fgColor, int bgColor, int sizeSp) {
        TextView t = mediumLabel(text, sizeSp, fgColor);
        t.setBackground(th.rounded(bgColor, 10));
        t.setPadding(dp(8), dp(3), dp(8), dp(3));
        t.setSingleLine(true);
        return t;
    }

    private void segmentedControl(LinearLayout parent, String[] items, int selectedIdx,
                                  java.util.function.IntConsumer onPick) {
        LinearLayout bar = row(parent);
        bar.setBackground(th.rounded(th.surfaceHigh, 14));
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean sel = i == selectedIdx;
            TextView tab = mediumLabel(items[i], 12, sel ? th.onPrimaryContainer : th.muted);
            tab.setGravity(Gravity.CENTER);
            tab.setSingleLine(true);
            tab.setPadding(dp(6), dp(9), dp(6), dp(9));
            if (sel) tab.setBackground(th.rounded(th.primaryContainer, 11));
            tab.setOnClickListener(v -> onPick.accept(idx));
            bar.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    private void switchRow(LinearLayout parent, String title, String sub, boolean checked, Consumer<Boolean> changed) {
        LinearLayout r = row(parent);
        r.setPadding(0, dp(10), 0, dp(10));
        LinearLayout col = column();
        col.setPadding(0, 0, dp(12), 0);
        col.addView(mediumLabel(title, 14, th.fg));
        if (sub != null && !sub.isEmpty()) {
            spacer(col, 2);
            col.addView(label(sub, 11, th.muted));
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        ThemeTokens.M3Switch sw = new ThemeTokens.M3Switch(this, th, checked, changed);
        r.addView(sw);
        r.setOnClickListener(v -> sw.performClick());
    }

    private void navRow(LinearLayout parent, String title, String value, int titleColor, Runnable onClick) {
        LinearLayout r = row(parent);
        r.setBackground(th.ripple(new ColorDrawable(Color.TRANSPARENT), 12));
        r.setPadding(dp(2), dp(13), dp(2), dp(13));
        TextView titleView = mediumLabel(title, 14, titleColor);
        titleView.setSingleLine(true);
        r.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        if (value != null && !value.isEmpty()) {
            TextView val = label(value, 12, th.muted);
            val.setPadding(0, 0, dp(6), 0);
            r.addView(val);
        }
        r.addView(label("›", 18, th.muted));
        r.setOnClickListener(v -> onClick.run());
    }

    private void copyText(String label, String text) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(this, "已复制 " + text, Toast.LENGTH_SHORT).show();
        }
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(this).setTitle(title);
    }

    private LinearLayout form() {
        LinearLayout fields = column();
        fields.setPadding(dp(24), dp(6), dp(24), dp(10));
        return fields;
    }

    private EditText field(LinearLayout target, String name, String hint, int type) {
        TextView heading = mediumLabel(name, 14, th.fg);
        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        heading.setLabelFor(input.getId());
        input.setSingleLine(true);
        input.setInputType(type);
        input.setHint(hint);
        input.setTextSize(15);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setMinHeight(dp(48));
        spacer(target, 8);
        target.addView(heading);
        target.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    private static double peak(List<Sample> points, int index) {
        return points.stream().mapToDouble(point -> point.values()[index])
                .filter(Double::isFinite).max().orElse(Double.NaN);
    }

    private static double chartMax(List<Sample> points, int series, boolean pair) {
        double first = peak(points, series);
        double second = pair ? peak(points, series + 1) : Double.NaN;
        return Double.isFinite(first) && Double.isFinite(second) ? Math.max(first, second)
                : Double.isFinite(first) ? first : second;
    }

    private static String measure(double value, boolean percent) {
        if (percent && Double.isFinite(value)) return String.format(Locale.US, "%.1f%%", value);
        return bytes(value);
    }

    private static String resourceValue(double used, double total) {
        if (Double.isFinite(total)) {
            return Double.isFinite(used) && used >= 0 ? bytes(used) + " / " + bytes(total) : "额度 " + bytes(total);
        }
        return Double.isFinite(used) && used >= 0 ? bytes(used) : "";
    }

    private static boolean flag(JSONObject data, String field) {
        return data.optBoolean(field) || "1".equals(text(data, field));
    }

    private static String status(JSONObject data) {
        if (flag(data, "suspended")) return "服务已暂停";
        String state = text(data, "ve_status");
        return switch (state.toLowerCase(Locale.ROOT)) {
            case "running" -> "运行中";
            case "stopped" -> "已关机";
            case "starting" -> "启动中";
            case "" -> "状态未知";
            default -> state;
        };
    }

    private static String join(String... values) {
        List<String> present = new ArrayList<>();
        for (String value : values) {
            if (!value.trim().isEmpty()) present.add(value);
        }
        return String.join(" · ", present);
    }

    private interface Choice { void choose(int index); }
    private interface Result { void accept(JSONObject result); }
}
