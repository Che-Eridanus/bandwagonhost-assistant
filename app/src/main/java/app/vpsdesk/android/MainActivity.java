package app.vpsdesk.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static app.vpsdesk.android.KiwiApi.Endpoint.*;
import static app.vpsdesk.android.KiwiData.*;
import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;

public final class MainActivity extends Activity {
    private static final String[] PAGES = {"概览", "用量", "快照与备份", "维护"};
    private static final int[] TABS = {0, 1, 3};
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private KiwiApi api = new KiwiApi();
    private HostStore store;
    private List<Host> hosts = new ArrayList<>();
    private Host selected;
    private JSONObject overview, history, snapshots, backups;
    private Host previewHost;
    private long lastUpdated;
    private String storageError, notice;
    private boolean busy;
    private int page;
    private LinearLayout root, column;
    private ScrollView scroll;
    private DeskTheme theme;
    private int background, surface, ink, muted, line, accent, onAccent, tint, danger;

    @Override
    public void onCreate(Bundle state) {
        applyTheme(DeskTheme.load(this));
        super.onCreate(state);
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
        render(false);
        theme.colorSystemBars(this);
        if (selected != null) {
            refreshOverview();
        }
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    private void applyTheme(DeskTheme choice) {
        theme = choice;
        setTheme(theme.style);
        background = theme.background;
        surface = theme.surface;
        ink = theme.ink;
        muted = theme.muted;
        line = theme.line;
        accent = theme.accent;
        onAccent = theme.onAccent;
        tint = theme.tint;
        danger = theme.danger;
    }

    private void render(boolean preserveScroll) {
        int savedY = preserveScroll && scroll != null ? scroll.getScrollY() : 0;
        if (root == null) {
            root = stack(0);
            DeskTheme.installContent(this, root);
        } else {
            root.removeAllViews();
        }
        root.setBackgroundColor(background);
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), 0, dp(8), 0);
        TextView title = label(getString(R.string.app_name), 19, ink, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        title.setGravity(Gravity.CENTER_VERTICAL);
        if (selected != null) {
            for (int index : TABS) {
                boolean active = index == page || index == 3 && page == 2;
                LinearLayout slot = stack(0);
                Button tab = quietButton(PAGES[index], active ? accent : muted,
                        Color.TRANSPARENT, () -> openPage(index));
                tab.setTextSize(13);
                tab.setSingleLine(true);
                tab.setPadding(dp(5), 0, dp(5), 0);
                tab.setSelected(active);
                slot.addView(tab, new LinearLayout.LayoutParams(-1, -2));
                View underline = new View(this);
                underline.setBackgroundColor(active ? accent : Color.TRANSPARENT);
                LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(34), dp(2));
                mark.gravity = Gravity.CENTER_HORIZONTAL;
                slot.addView(underline, mark);
                header.addView(slot, new LinearLayout.LayoutParams(dp(50), -2));
            }
        }
        Button menu = quietButton("⋮", ink, Color.TRANSPARENT, () -> showMenu(header));
        menu.setTextSize(24);
        menu.setPadding(0, 0, 0, 0);
        menu.setContentDescription("更多选项");
        menu.setEnabled(true);
        menu.setAlpha(1);
        header.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(accent));
        progress.setContentDescription("正在请求 KiwiVM");
        progress.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        scroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        scroll.setPadding(dp(12), dp(8), dp(12), dp(20));
        column = stack(0);
        scroll.addView(column, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (notice != null) {
            TextView message = label(notice, 14, ink, false);
            message.setPadding(dp(14), dp(12), dp(14), dp(12));
            message.setBackground(shape(tint, 10, 0));
            message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            column.addView(message);
            space(column, 12);
        }

        if (storageError != null) {
            section("主机资料");
            column.addView(label(storageError, 15, danger, false));
        } else if (selected == null) {
            empty();
        } else {
            switch (page) {
                case 1 -> usagePage();
                case 2 -> recoveryPage();
                case 3 -> maintenancePage();
                default -> {
                    overviewPage();
                    Button terminal = styledButton("SSH 终端", accent, Color.TRANSPARENT, accent,
                            this::openSshTerminal);
                    LinearLayout.LayoutParams shortcut = new LinearLayout.LayoutParams(-1, -2);
                    shortcut.setMargins(dp(12), dp(6), dp(12), dp(10));
                    root.addView(terminal, shortcut);
                }
            }
        }
        if (savedY > 0) {
            ScrollView current = scroll;
            current.post(() -> current.scrollTo(0, savedY));
        }
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor, Gravity.END);
        if (selected != null) {
            menu.getMenu().add("主机列表").setEnabled(!busy)
                    .setOnMenuItemClickListener(item -> { hostPicker(); return true; });
        }
        menu.getMenu().add("外观").setOnMenuItemClickListener(item -> {
            dialog("外观").setSingleChoiceItems(new String[]{"浅色", "深色"}, theme.ordinal(), (picker, index) -> {
                picker.dismiss();
                DeskTheme choice = DeskTheme.values()[index];
                if (theme != choice) {
                    choice.save(this);
                    applyTheme(choice);
                    render(true);
                    theme.colorSystemBars(this);
                }
            }).setNegativeButton("取消", null).show();
            return true;
        });
        menu.getMenu().add("检查更新").setOnMenuItemClickListener(item -> {
            startActivity(new Intent(this, UpdateActivity.class));
            return true;
        });
        menu.show();
    }

    private void empty() {
        LinearLayout welcome = panel(surface, 8);
        welcome.addView(label("添加第一台主机", 25, ink, true));
        space(welcome, 9);
        welcome.addView(label("在 KiwiVM 控制面板的 API 页面找到 VEID 和 API Key。", 15, muted, false));
        space(welcome, 22);
        welcome.addView(button("添加主机", true, false, () -> editHost(null)));
        column.addView(welcome);
    }

    private void openPage(int next) {
        page = next;
        notice = null;
        render(false);
        if (page == 0 && overview == null) {
            refreshOverview();
        } else if (page == 1 && history == null && previewHost != selected) {
            refreshUsage();
        } else if (page == 2 && snapshots == null && backups == null) {
            fetchRecovery();
        }
    }

    private void overviewPage() {
        JSONObject data = overview == null ? new JSONObject() : overview;
        LinearLayout hero = panel(surface, 8);
        hero.setPadding(dp(14), dp(4), dp(14), dp(12));
        LinearLayout hostBar = row();
        hostBar.setGravity(Gravity.CENTER_VERTICAL);
        hostBar.addView(label(selected.name(), 23, ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        hostBar.addView(quietButton("刷新", accent, Color.TRANSPARENT, this::refreshOverview));
        hero.addView(hostBar);
        String state = status(data);
        List<String> addresses = strings(data.optJSONArray("ip_addresses"));
        String address = addresses.isEmpty() ? "" : addresses.get(0);
        LinearLayout hostState = row();
        hostState.addView(label("●  " + state, 14, "运行中".equals(state) ? accent : muted, true));
        if (!address.isEmpty()) {
            TextView ip = label("  ·  " + address, 14, muted, false);
            ip.setTypeface(Typeface.MONOSPACE);
            hostState.addView(ip, new LinearLayout.LayoutParams(0, -2, 1));
        }
        hero.addView(hostState);
        column.addView(hero);

        double used = number(data, "data_counter");
        double quota = number(data, "plan_monthly_data");
        double multiplier = number(data, "monthly_data_multiplier");
        if (multiplier > 0) {
            used *= multiplier;
            quota *= multiplier;
        }
        List<Sample> plot = history == null ? emptyList() : samples(history);
        plot = plot.subList(Math.max(0, plot.size() - 32), plot.size());
        double cpu = plot.isEmpty() ? Double.NaN : plot.get(plot.size() - 1).values()[0];
        double diskUsed = number(data, "ve_used_disk_space_b");
        LinearLayout metrics = overviewPanel();
        metric(metrics, "CPU", Double.isFinite(cpu) ? measure(cpu, true) : "—", "", plot, 0);
        metric(metrics, "网络", resourceValue(used, quota), "本周期流量 · 出入站 I/O", plot, 1);
        metric(metrics, "磁盘", Double.isFinite(diskUsed) ? bytes(diskUsed) : "—", "读写 I/O", plot, 3);

        if (overview != null) {
            overviewDetails(data, addresses, diskUsed);
        }
        if (lastUpdated > 0) {
            space(column, 7);
            column.addView(label("状态更新 " + date(lastUpdated), 12, muted, false));
        }
    }

    private void overviewDetails(JSONObject data, List<String> addresses, double diskUsed) {
        LinearLayout details = overviewPanel();
        details.addView(label("主机信息", 16, ink, true));
        ruledValue(details, "主机名", text(data, "hostname"));
        ruledValue(details, "机房", join(text(data, "node_location"), text(data, "node_location_id")));
        ruledValue(details, "宿主节点", text(data, "node_alias"));
        ruledValue(details, "方案", text(data, "plan"));
        ruledValue(details, "系统", text(data, "os"));
        ruledValue(details, "SSH 端口", text(data, "ssh_port"));
        ruledValue(details, "VEID", selected.veid());
        for (String ip : addresses) {
            ruledValue(details, "IP 地址", ip);
        }
        LinearLayout resources = overviewPanel();
        resources.addView(label("资源", 16, ink, true));
        double ram = number(data, "plan_ram");
        double swap = number(data, "swap_total_kb") * 1024;
        if (!Double.isFinite(swap)) {
            swap = number(data, "plan_swap");
        }
        double disk = number(data, "plan_disk");
        if (!Double.isFinite(disk)) {
            disk = number(data, "ve_disk_quota_gb") * 1024 * 1024 * 1024;
        }
        ruledValue(resources, "内存", resourceValue(ram - number(data, "mem_available_kb") * 1024, ram));
        ruledValue(resources, "交换空间", resourceValue(swap - number(data, "swap_available_kb") * 1024, swap));
        ruledValue(resources, "磁盘映射占用", resourceValue(diskUsed, disk));
        ruledValue(resources, "CPU 负载", text(data, "load_average"));
        ruledValue(resources, "流量重置", date(data.optLong("data_next_reset")));
        if (flag(data, "is_cpu_throttled")) {
            ruledValue(resources, "CPU 限速", "已启用");
        }
        if (flag(data, "is_disk_throttled")) {
            ruledValue(resources, "磁盘 I/O 限速", "已启用");
        }
    }

    private LinearLayout overviewPanel() {
        space(column, 9);
        LinearLayout panel = panel(surface, 8);
        panel.setPadding(dp(12), dp(8), dp(12), dp(8));
        column.addView(panel);
        return panel;
    }

    private void ruledValue(LinearLayout panel, String title, String info) {
        if (!info.isEmpty()) {
            divider(panel);
            value(panel, title, info);
        }
    }

    private void divider(LinearLayout panel) {
        View rule = new View(this);
        rule.setBackgroundColor(line);
        panel.addView(rule, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private void metric(LinearLayout panel, String title, String reading, String caption,
                        List<Sample> points, int series) {
        if (panel.getChildCount() > 0) {
            divider(panel);
        }
        LinearLayout strip = row();
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(0, dp(5), 0, dp(5));
        LinearLayout values = stack(0);
        values.addView(label(title, 14, ink, true));
        TextView number = label(reading.isEmpty() ? "—" : reading, 17, ink, true);
        number.setTypeface(Typeface.create("monospace", Typeface.BOLD));
        values.addView(number);
        strip.addView(values, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout chart = stack(0);
        chart.setPadding(dp(10), 0, 0, 0);
        boolean pair = series != 0;
        double max = chartMax(points, series, pair);
        if (Double.isFinite(max)) {
            chart.addView(new UsageChart(this, points, series, pair, Math.max(1, max), accent, muted, line, true),
                    new LinearLayout.LayoutParams(-1, dp(34)));
            if (!caption.isEmpty()) {
                chart.addView(label(caption, 11, muted, false));
            }
        } else {
            TextView emptyChart = label(previewHost == selected ? "正在读取采样…" : "暂无采样", 12, muted, false);
            emptyChart.setMinHeight(dp(34));
            emptyChart.setGravity(Gravity.CENTER_VERTICAL);
            chart.addView(emptyChart);
        }
        strip.addView(chart, new LinearLayout.LayoutParams(0, -2, 1.7f));
        panel.addView(strip);
    }

    private void refreshOverview() {
        request(selected, LIVE, emptyMap(), response -> {
            overview = response;
            lastUpdated = System.currentTimeMillis() / 1000;
            if (page == 0) {
                refreshPreview(selected);
            }
        });
    }

    private void refreshPreview(Host host) {
        if (previewHost == host) {
            return;
        }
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
                if (isFinishing() || isDestroyed() || previewHost != host) {
                    return;
                }
                previewHost = null;
                if (selected == host) {
                    if (data != null) {
                        history = data;
                    } else if (page == 1 && history == null) {
                        notice = message;
                    }
                    if (page == 0 || page == 1) {
                        render(true);
                    }
                }
            });
        });
    }

    private void usagePage() {
        headingWithAction("资源用量", 22, ink, "刷新用量", this::refreshUsage);
        if (history == null) {
            return;
        }
        List<Sample> samples = samples(history);
        if (samples.isEmpty()) {
            column.addView(label("KiwiVM 当前没有可显示的采样。", 15, muted, false));
            return;
        }
        space(column, 3);
        String first = date(samples.get(0).time());
        String last = date(samples.get(samples.size() - 1).time());
        column.addView(label(first.equals(last) ? first : first + " 至 " + last, 13, muted, false));
        chart(samples, "CPU", "CPU 占用", "", 0);
        chart(samples, "网络 I/O", "入站", "出站", 1);
        chart(samples, "磁盘 I/O", "读取", "写入", 3);
    }

    private void chart(List<Sample> points, String title, String first, String second, int series) {
        space(column, 12);
        LinearLayout panel = panel(surface, 15);
        panel.addView(label(title, 18, ink, true));
        space(panel, 8);
        double firstMax = peak(points, series);
        boolean pair = !second.isEmpty();
        double secondMax = pair ? peak(points, series + 1) : Double.NaN;
        double max = Math.max(Double.isFinite(firstMax) ? firstMax : 0,
                Double.isFinite(secondMax) ? secondMax : 0);
        if (Double.isFinite(firstMax) || Double.isFinite(secondMax)) {
            panel.addView(label(first + "峰值  " + measure(firstMax, series == 0), 14, accent, true));
            if (pair) {
                panel.addView(label(second + "峰值  " + measure(secondMax, false), 14, muted, true));
            }
            space(panel, 8);
            panel.addView(new UsageChart(this, points, series, pair, Math.max(1, max), accent, muted, line, false),
                    new LinearLayout.LayoutParams(-1, dp(94)));
        } else {
            panel.addView(label("该指标暂无数据", 14, muted, false));
        }
        column.addView(panel);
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
        if (percent && Double.isFinite(value)) {
            return String.format(Locale.US, "%.1f%%", value);
        }
        return bytes(value);
    }

    private void refreshUsage() {
        if (previewHost != selected) {
            request(selected, USAGE, emptyMap(), response -> history = response);
        }
    }

    private void recoveryPage() {
        section("快照");
        buttons(column, button("创建快照", true, false, this::newSnapshot),
                button("刷新快照", false, false, this::fetchRecovery));
        if (snapshots != null) {
            JSONArray items = snapshots.optJSONArray("snapshots");
            if (items == null || items.length() == 0) {
                column.addView(label("暂无快照。", 14, muted, false));
            } else {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.optJSONObject(i);
                    if (item != null && !text(item, "fileName").isEmpty()) {
                        recoveryRow(snapshotTitle(item), join(text(item, "os"),
                                bytes(number(item, "size")), flag(item, "sticky") ? "已保留" : ""),
                                () -> snapshotMenu(item));
                    }
                }
            }
        }

        section("自动备份");
        column.addView(button("刷新备份", false, false,
                () -> request(selected, BACKUPS, emptyMap(), response -> backups = response)));
        if (backups != null) {
            List<Item> entries = backups(backups);
            if (entries.isEmpty()) {
                column.addView(label("此主机暂无自动备份。", 14, muted, false));
            }
            for (Item item : entries) {
                String at = date(item.data().optLong("timestamp"));
                String title = at.isEmpty() ? "自动备份" : at;
                String detail = join(text(item.data(), "os"), bytes(number(item.data(), "size")));
                recoveryRow(title, detail, item.id().isEmpty() ? null : () -> confirm("复制为快照",
                        "将 " + title + " 的备份复制为快照。", null, BACKUP_COPY,
                        singletonMap("backupToken", item.id()), this::recoveryChanged));
            }
        }
    }

    private void fetchRecovery() {
        request(selected, SNAPSHOTS, emptyMap(), response -> snapshots = response);
    }

    private void recoveryChanged(JSONObject response) {
        snapshots = null;
        notice = "KiwiVM 已接受请求。完成后可刷新快照列表。";
    }

    private void recoveryRow(String title, String info, Runnable action) {
        space(column, 9);
        LinearLayout card = panel(surface, 12);
        card.addView(label(title, 16, ink, true));
        card.addView(label(info, 13, muted, false));
        if (action != null) {
            space(card, 6);
            card.addView(button("操作", false, false, action));
        }
        column.addView(card);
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

    private void maintenancePage() {
        section(selected.name());
        column.addView(label("VEID " + selected.veid(), 14, muted, false));
        section("电源");
        buttons(column, button("开机", true, false, () -> power("开机", "启动 VPS。", START)),
                button("关机", false, false, () -> power("关机", "等待系统正常关机。", STOP)));
        space(column, 6);
        buttons(column, button("重启", false, false, () -> power("重启", "VPS 会短暂中断服务。", RESTART)),
                button("强制关机", false, true, () -> power("强制关机", "立即切断电源，未保存的数据可能丢失。", KILL)));
        section("系统维护");
        LinearLayout system = actionGroup();
        actionRow(system, "SSH 终端", accent, this::openSshTerminal);
        actionRow(system, "快照与备份", ink, () -> openPage(2));
        actionRow(system, "重置 root 密码", ink, () -> confirm("重置 root 密码", "KiwiVM 会生成新密码，原密码将失效。",
                null, RESET_PASSWORD, emptyMap(), result -> showPassword(result, "password", "root 密码已更新")));
        actionRow(system, "重装系统", ink, this::chooseOs);
        actionRow(system, "迁移机房", ink, this::chooseLocation);
        section("本机资料");
        LinearLayout profile = actionGroup();
        actionRow(profile, "编辑主机", ink, () -> editHost(selected));
        actionRow(profile, "移除本机主机资料", danger, this::removeHost);
    }

    private void openSshTerminal() {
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
        if (password.isEmpty()) {
            return;
        }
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
                .map(host -> host.name() + "  ·  VEID " + host.veid())
                .toArray(CharSequence[]::new);
        dialog("主机列表").setItems(entries, (d, which) -> {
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
        TextView status = label("", 14, muted, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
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
            if (!veid.matches("[1-9][0-9]{0,18}")) {
                id.setError("请输入正整数 VEID");
                return;
            }
            if (original == null && findHost(veid) != null) {
                id.setError("这台主机已添加");
                return;
            }
            if (secret.isEmpty() && original == null) {
                key.setError("请输入 API Key");
                return;
            }
            if (secret.isEmpty()) {
                secret = original.key();
            }
            Host candidate = new Host(veid, alias, secret);
            editor.setCancelable(false);
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            editor.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            status.setVisibility(View.VISIBLE);
            status.setTextColor(muted);
            status.setText("正在验证主机…");
            Consumer<String> showError = message -> {
                status.setTextColor(danger);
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
                if (original == null) {
                    next.add(saved);
                } else {
                    next.set(next.indexOf(original), saved);
                }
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
                        if (selected != null) {
                            refreshOverview();
                        }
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
        if (busy || host == null) {
            return;
        }
        busy = true;
        notice = null;
        render(true);
        worker.execute(() -> {
            try {
                JSONObject result = api.call(host, endpoint, args);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    busy = false;
                    success.accept(result);
                    render(true);
                });
            } catch (KiwiApi.Failure error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    busy = false;
                    String message = error.getMessage() + (error.uncertain
                            ? " 执行结果未知，请先在 KiwiVM 查看状态，再决定是否重试。" : "");
                    if (failed != null) {
                        failed.accept(message);
                    } else {
                        notice = message;
                    }
                    render(true);
                });
            }
        });
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(this).setTitle(title);
    }

    private LinearLayout form() {
        LinearLayout fields = stack(0);
        fields.setPadding(dp(24), dp(6), dp(24), dp(10));
        return fields;
    }

    private EditText field(LinearLayout target, String name, String hint, int type) {
        TextView heading = label(name, 14, ink, true);
        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        heading.setLabelFor(input.getId());
        input.setSingleLine(true);
        input.setInputType(type);
        input.setHint(hint);
        input.setTextSize(16);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setMinHeight(dp(48));
        space(target, 8);
        target.addView(heading);
        target.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    private void headingWithAction(String heading, int size, int color, String action, Runnable callback) {
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(label(heading, size, color, size >= 20), new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(quietButton(action, accent, Color.TRANSPARENT, callback));
        column.addView(bar);
    }

    private LinearLayout actionGroup() {
        LinearLayout group = panel(surface, 15);
        group.setPadding(dp(6), dp(4), dp(6), dp(4));
        column.addView(group);
        return group;
    }

    private void actionRow(LinearLayout group, String title, int color, Runnable callback) {
        if (group.getChildCount() > 0) {
            View divider = new View(this);
            divider.setBackgroundColor(line);
            LinearLayout.LayoutParams inset = new LinearLayout.LayoutParams(-1, dp(1));
            inset.setMargins(dp(12), 0, dp(12), 0);
            group.addView(divider, inset);
        }
        Button action = quietButton(title, color, Color.TRANSPARENT, callback);
        action.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        group.addView(action, new LinearLayout.LayoutParams(-1, -2));
    }

    private void section(String title) {
        space(column, 17);
        column.addView(label(title, 19, ink, true));
        space(column, 8);
    }

    private void value(LinearLayout container, String name, String info) {
        if (info.isEmpty()) {
            return;
        }
        LinearLayout pair = row();
        pair.setPadding(0, dp(3), 0, dp(3));
        pair.addView(label(name, 13, muted, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView detail = label(info, 14, ink, false);
        detail.setTextIsSelectable(true);
        detail.setGravity(Gravity.END);
        pair.addView(detail, new LinearLayout.LayoutParams(0, -2, 1.65f));
        container.addView(pair);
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
        if (flag(data, "suspended")) {
            return "服务已暂停";
        }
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
            if (!value.trim().isEmpty()) {
                present.add(value);
            }
        }
        return String.join("  ·  ", present);
    }

    private void buttons(LinearLayout parent, Button first, Button second) {
        LinearLayout line = row();
        LinearLayout.LayoutParams start = new LinearLayout.LayoutParams(0, -2, 1);
        start.setMarginEnd(dp(8));
        line.addView(first, start);
        line.addView(second, new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(line);
    }

    private Button button(String title, boolean primary, boolean warning, Runnable action) {
        return styledButton(title, primary ? onAccent : warning ? danger : accent,
                primary ? accent : surface, primary ? 0 : line, action);
    }

    private Button quietButton(String title, int color, int fill, Runnable action) {
        return styledButton(title, color, fill, 0, action);
    }

    private Button styledButton(String title, int color, int fill, int border, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextSize(14);
        button.setMinWidth(0);
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), dp(4), dp(12), dp(4));
        button.setStateListAnimator(null);
        button.setTextColor(color);
        StateListDrawable shape = new StateListDrawable();
        shape.addState(new int[]{android.R.attr.state_focused}, shape(fill, 8, color));
        shape.addState(new int[0], shape(fill, 8, border));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.ripple), shape, shape(Color.WHITE, 8, 0)));
        button.setEnabled(!busy);
        button.setAlpha(busy ? 0.55f : 1f);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private LinearLayout panel(int color, int radius) {
        LinearLayout panel = stack(0);
        panel.setBackground(shape(color, radius, line));
        panel.setPadding(dp(16), dp(16), dp(16), dp(16));
        return panel;
    }

    private GradientDrawable shape(int color, int radius, int border) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (border != 0) {
            drawable.setStroke(dp(1), border);
        }
        return drawable;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) {
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return label;
    }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.HORIZONTAL);
        return view;
    }

    private LinearLayout stack(int padding) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        return view;
    }

    private void space(LinearLayout parent, int height) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(1, dp(height)));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private interface Choice {
        void choose(int index);
    }

    private interface Result {
        void accept(JSONObject result);
    }
}
