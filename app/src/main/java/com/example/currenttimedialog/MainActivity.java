package com.example.currenttimedialog;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class MainActivity extends Activity {
    private final List<ServerCredential> servers = new ArrayList<>();
    private final Map<String, ServerInfo> cache = new HashMap<>();
    private final List<String> activityLog = new ArrayList<>();
    private KiwiApiClient api;
    private CredentialStore store;
    private ActivityLogStore logStore;
    private SharedPreferences settings;
    private LinearLayout content;
    private TextView title;
    private ProgressBar loading;
    private Button actionButton;
    private Button backButton;
    private View bottomNav;
    private ScrollView pageScroll;
    private Runnable currentBack;
    private Runnable currentRefresh;
    private boolean refreshRunning;
    private boolean pullTracking;
    private float pullStartX, pullStartY;
    private boolean lockPromptActive;
    private long authenticatedAt;
    private PageMotion pendingPageMotion = PageMotion.AUTO;
    private boolean pageRendered;
    private int pageAnimationGeneration;
    private boolean serverHomeContext;
    private final Map<String, List<UsagePoint>> usageCache = new HashMap<>();
    private final Map<String, Integer> usageWindowSelection = new HashMap<>();

    private enum PageMotion { AUTO, FORWARD, BACK, FADE }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setContentView(R.layout.activity_native_console);
        api = new KiwiApiClient(); store = new CredentialStore(this); logStore = new ActivityLogStore(this);
        settings = getSharedPreferences("app_settings", MODE_PRIVATE);
        servers.addAll(store.load()); activityLog.addAll(logStore.load());
        content = findViewById(R.id.content); title = findViewById(R.id.pageTitle); loading = findViewById(R.id.loading);
        actionButton = findViewById(R.id.actionButton); backButton = findViewById(R.id.backButton); bottomNav = findViewById(R.id.bottomNav); pageScroll = findViewById(R.id.pageScroll);
        findViewById(R.id.serversTab).setOnClickListener(v -> showTopTab(this::showServers));
        findViewById(R.id.activityTab).setOnClickListener(v -> showTopTab(this::showActivity));
        findViewById(R.id.settingsTab).setOnClickListener(v -> showTopTab(this::showSettings));
        setSafeClickListener(actionButton, v -> showAddPage()); setSafeClickListener(backButton, v -> navigateBack());
        pageScroll.setOnTouchListener(this::handlePullToRefresh);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleSystemBack);
        showServers();
    }

    @Override protected void onStart() {
        super.onStart();
        if (settings != null && settings.getBoolean("app_lock", false) && !lockPromptActive && System.currentTimeMillis() - authenticatedAt > 30_000) {
            KeyguardManager manager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            Intent intent = manager.createConfirmDeviceCredentialIntent("解锁 KiwiVM 控制台", "验证设备凭据以查看服务器");
            if (intent != null) { lockPromptActive = true; startActivityForResult(intent, 702); }
        }
    }

    private void topPage(String pageTitle, boolean showAction) {
        title.setText(pageTitle); content.removeAllViews(); loading.setVisibility(View.GONE); backButton.setVisibility(View.GONE);
        actionButton.setVisibility(showAction ? View.VISIBLE : View.GONE); bottomNav.setVisibility(View.VISIBLE); currentBack = null;
        currentRefresh = null; refreshRunning = false; actionButton.setEnabled(true);
        updateBottomNav(pageTitle);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        schedulePageAnimation(PageMotion.FADE);
    }

    private void updateBottomNav(String pageTitle) {
        styleBottomTab(findViewById(R.id.serversTab), pageTitle.equals(getString(R.string.servers)));
        styleBottomTab(findViewById(R.id.activityTab), pageTitle.equals(getString(R.string.activity)));
        styleBottomTab(findViewById(R.id.settingsTab), pageTitle.equals(getString(R.string.mine)));
    }

    private void styleBottomTab(Button button, boolean selected) {
        int color = getColor(selected ? R.color.fresh_primary_dark : R.color.text_secondary);
        button.setTextColor(color); button.setCompoundDrawableTintList(ColorStateList.valueOf(color));
    }

    private void subPage(String pageTitle, Runnable back) {
        title.setText(pageTitle); content.removeAllViews(); loading.setVisibility(View.GONE); backButton.setVisibility(View.VISIBLE);
        actionButton.setVisibility(View.GONE); bottomNav.setVisibility(View.GONE); currentBack = back;
        currentRefresh = null; refreshRunning = false; actionButton.setEnabled(true);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        schedulePageAnimation(PageMotion.FORWARD);
    }

    private void showTopTab(Runnable page) { pendingPageMotion = PageMotion.FADE; page.run(); }

    private void schedulePageAnimation(PageMotion fallback) {
        content.animate().cancel(); title.animate().cancel(); backButton.animate().cancel(); actionButton.animate().cancel();
        PageMotion motion = pendingPageMotion == PageMotion.AUTO ? fallback : pendingPageMotion; pendingPageMotion = PageMotion.AUTO;
        int generation = ++pageAnimationGeneration;
        if (!pageRendered) { pageRendered = true; resetPageAnimationState(); return; }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !android.animation.ValueAnimator.areAnimatorsEnabled()) { resetPageAnimationState(); return; }
        float startX = motion == PageMotion.FORWARD ? dp(28) : motion == PageMotion.BACK ? -dp(28) : 0;
        float startY = motion == PageMotion.FADE ? dp(8) : 0;
        content.setAlpha(0f); content.setTranslationX(startX); content.setTranslationY(startY);
        title.setAlpha(0f); title.setTranslationX(startX * 0.45f);
        View headerAction = backButton.getVisibility() == View.VISIBLE ? backButton : actionButton;
        if (headerAction.getVisibility() == View.VISIBLE) headerAction.setAlpha(0f);
        content.post(() -> {
            if (generation != pageAnimationGeneration) return;
            DecelerateInterpolator easing = new DecelerateInterpolator(1.6f); long duration = motion == PageMotion.FADE ? 170L : 220L;
            content.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(duration).setInterpolator(easing).start();
            title.animate().alpha(1f).translationX(0f).setDuration(duration).setInterpolator(easing).start();
            if (headerAction.getVisibility() == View.VISIBLE) headerAction.animate().alpha(1f).setDuration(150L).setInterpolator(easing).start();
        });
    }

    private void resetPageAnimationState() { content.setAlpha(1f); content.setTranslationX(0f); content.setTranslationY(0f); title.setAlpha(1f); title.setTranslationX(0f); backButton.setAlpha(1f); actionButton.setAlpha(1f); }

    private void navigateBack() { pendingPageMotion = PageMotion.BACK; if (currentBack != null) currentBack.run(); else showServers(); }
    @Override public void onBackPressed() { if (currentBack != null) navigateBack(); else super.onBackPressed(); }
    private void handleSystemBack() { if (currentBack != null) navigateBack(); else finishAfterTransition(); }

    private void configureRefresh(Runnable refresh) {
        currentRefresh = refresh; actionButton.setVisibility(View.VISIBLE); actionButton.setContentDescription("刷新");
        actionButton.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_refresh, 0, 0, 0);
        actionButton.setCompoundDrawableTintList(ColorStateList.valueOf(getColor(R.color.fresh_primary_dark)));
        setSafeClickListener(actionButton, v -> runCurrentRefresh());
    }

    private void runCurrentRefresh() {
        if (currentRefresh == null || refreshRunning) return;
        refreshRunning = true; loading.setVisibility(View.VISIBLE); actionButton.setEnabled(false); currentRefresh.run();
    }

    private void finishRefresh() { refreshRunning = false; loading.setVisibility(View.GONE); actionButton.setEnabled(true); }

    private boolean handlePullToRefresh(View view, MotionEvent event) {
        if (currentRefresh == null || refreshRunning) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { pullTracking = pageScroll.getScrollY() == 0; pullStartX = event.getX(); pullStartY = event.getY(); }
            case MotionEvent.ACTION_MOVE -> { if (pageScroll.getScrollY() > 0) pullTracking = false; }
            case MotionEvent.ACTION_UP -> {
                float dx = Math.abs(event.getX() - pullStartX), dy = event.getY() - pullStartY;
                if (pullTracking && dy >= dp(72) && dy > dx) { pageScroll.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); runCurrentRefresh(); }
                pullTracking = false;
            }
            case MotionEvent.ACTION_CANCEL -> pullTracking = false;
        }
        return false;
    }

    // 一级：服务器（直接展示第一台服务器详情）
    private void showServers() {
        serverHomeContext = true;
        topPage(getString(R.string.servers), false);
        if (servers.isEmpty()) {
            LinearLayout empty = settingsCard(); TextView icon = text("＋", 34, R.color.fresh_primary); icon.setGravity(Gravity.CENTER); empty.addView(icon);
            TextView message = text("暂无可展示的服务器\n请前往“我的”添加服务器", 15, R.color.text_secondary); message.setGravity(Gravity.CENTER); message.setPadding(0, dp(10), 0, dp(12)); empty.addView(message);
            Button manage = primaryButton("前往我的"); manage.setOnClickListener(v -> showTopTab(this::showSettings)); empty.addView(manage); content.addView(empty); return;
        }
        ServerCredential first = servers.get(0);
        configureRefresh(() -> refreshServerHome(first));
        if (cache.get(first.id) == null) renderServerSkeleton(); else renderServerDetails(first, true);
        refreshServerHome(first);
    }

    // 我的：服务器列表
    private void showServerListPage() {
        serverHomeContext = false;
        subPage("服务器列表", this::showSettings);
        if (servers.isEmpty()) {
            LinearLayout empty = settingsCard(); TextView icon = text("＋", 34, R.color.fresh_primary); icon.setGravity(Gravity.CENTER); empty.addView(icon);
            TextView message = text(getString(R.string.empty_servers), 15, R.color.text_secondary); message.setGravity(Gravity.CENTER); message.setPadding(0, dp(10), 0, dp(12)); empty.addView(message);
            Button add = primaryButton(getString(R.string.add_server)); add.setOnClickListener(v -> showAddPage(this::showServerListPage)); empty.addView(add); content.addView(empty); return;
        }
        int online = 0; for (ServerInfo info : cache.values()) if (info.state == ServerInfo.State.ONLINE) online++;
        LinearLayout summary = settingsCard(); summary.addView(text("共 " + servers.size() + " 台服务器  ·  " + online + " 台在线", 14, R.color.text_secondary)); content.addView(summary);
        for (ServerCredential server : servers) addServerCard(server);
        Button add = pageButton("添加服务器", true); add.setOnClickListener(v -> showAddPage(this::showServerListPage)); content.addView(add);
        configureRefresh(this::refreshAll);
        refreshAll();
    }

    private void addServerCard(ServerCredential server) {
        LinearLayout card = card(); ServerInfo info = cache.get(server.id);
        TextView name = text(displayName(server, info), 18, R.color.text_primary); name.setTypeface(null, 1);
        card.addView(name); card.addView(text(stateLine(info), 14, stateColor(info))); card.addView(text(detailLine(info), 13, R.color.text_secondary));
        card.setContentDescription(name.getText() + "，" + stateLine(info)); card.setOnClickListener(v -> openServerFromList(server)); card.setTag(server.id); content.addView(card);
    }

    private void refreshAll() {
        refreshRunning = true; loading.setVisibility(View.VISIBLE); actionButton.setEnabled(false); final int[] remaining = {servers.size()};
        for (ServerCredential server : new ArrayList<>(servers)) api.getServiceInfo(server, new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(ServerInfo value) { runOnUiThread(() -> { cache.put(server.id, value); updateCard(server); if (--remaining[0] == 0) finishRefresh(); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { log(server, "刷新失败：" + error.getMessage()); if (--remaining[0] == 0) finishRefresh(); }); }
        });
    }

    private void updateCard(ServerCredential server) {
        View old = content.findViewWithTag(server.id); if (old == null) return; int index = content.indexOfChild(old); content.removeViewAt(index);
        LinearLayout card = card(); ServerInfo info = cache.get(server.id); TextView name = text(displayName(server, info), 18, R.color.text_primary); name.setTypeface(null, 1);
        card.addView(name); card.addView(text(stateLine(info), 14, stateColor(info))); card.addView(text(detailLine(info), 13, R.color.text_secondary)); card.setTag(server.id); card.setOnClickListener(v -> openServerFromList(server)); content.addView(card, index);
    }

    private void openServerFromList(ServerCredential server) { serverHomeContext = false; showDetailsPage(server); }

    private void refreshServerHome(ServerCredential server) {
        refreshRunning = true; loading.setVisibility(View.VISIBLE); actionButton.setEnabled(false);
        api.getServiceInfo(server, new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(ServerInfo value) { runOnUiThread(() -> { cache.put(server.id, value); if (!isServerHomeVisible(server)) return; finishRefresh(); content.removeAllViews(); renderServerDetails(server, true); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { log(server, "刷新失败：" + error.getMessage()); if (!isServerHomeVisible(server)) return; finishRefresh(); if (cache.get(server.id) == null) { content.removeAllViews(); content.addView(errorCard("无法刷新服务器", error.getMessage(), this::retry)); } else Toast.makeText(MainActivity.this, "刷新失败，继续显示上次数据", Toast.LENGTH_SHORT).show(); }); }
            private void retry() { showServers(); }
        });
    }

    private boolean isServerHomeVisible(ServerCredential server) {
        return serverHomeContext && !servers.isEmpty() && servers.get(0).id.equals(server.id) && currentBack == null && getString(R.string.servers).contentEquals(title.getText());
    }

    // 独立页：添加服务器
    private void showAddPage() { showAddPage(this::showSettings); }

    private void showAddPage(Runnable back) {
        subPage("添加服务器", back);
        content.addView(infoCard("安全保存", "VEID 和 API Key 使用 Android Keystore 加密，只保存在本机。", R.color.success));
        LinearLayout form = settingsCard(); EditText name = field("自定义名称（可选）", false), veid = field("VEID", false), key = field("API Key", true); veid.setInputType(InputType.TYPE_CLASS_NUMBER);
        form.addView(fieldLabel("服务器名称")); form.addView(name); form.addView(fieldLabel("VEID")); form.addView(veid); form.addView(fieldLabel("API Key")); form.addView(key);
        TextView error = text("", 12, R.color.error); error.setPadding(0, dp(8), 0, 0); form.addView(error); content.addView(form);
        content.addView(infoCard("如何获取凭据", "进入 KiwiVM 控制面板的 API 页面，复制对应服务器的 VEID 与 API Key。", R.color.primary));
        Button submit = pageButton("验证并添加", true); content.addView(submit);
        submit.setOnClickListener(v -> {
            String message = ServerCredential.validationError(name.getText().toString(), veid.getText().toString(), key.getText().toString());
            if (message != null) { error.setText(message); return; }
            error.setText(""); setButtonBusy(submit, true, "正在验证");
            ServerCredential candidate = new ServerCredential(UUID.randomUUID().toString(), name.getText().toString(), veid.getText().toString(), key.getText().toString());
            api.getServiceInfo(candidate, new KiwiApiClient.Callback<>() {
                @Override public void onSuccess(ServerInfo value) { runOnUiThread(() -> { servers.add(candidate); cache.put(candidate.id, value); persist(); log(candidate, "服务器已添加"); serverHomeContext = false; showDetailsPage(candidate); }); }
                @Override public void onError(KiwiApiClient.ApiError apiError) { runOnUiThread(() -> { setButtonBusy(submit, false, "验证并添加"); error.setText(apiError.getMessage()); }); }
            });
        });
    }

    // 独立页：服务器详情
    private void showDetailsPage(ServerCredential server) {
        if (serverHomeContext && !servers.isEmpty() && servers.get(0).id.equals(server.id)) { showServers(); return; }
        ServerInfo info = cache.get(server.id); subPage(displayName(server, info), this::showServerListPage);
        int generation = pageAnimationGeneration; configureRefresh(() -> refreshDetailsPage(server, generation));
        renderServerDetails(server, false);
    }

    private void refreshDetailsPage(ServerCredential server, int generation) {
        api.getServiceInfo(server, new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(ServerInfo value) { runOnUiThread(() -> { if (generation != pageAnimationGeneration) return; cache.put(server.id, value); finishRefresh(); content.removeAllViews(); renderServerDetails(server, false); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { if (generation != pageAnimationGeneration) return; finishRefresh(); Toast.makeText(MainActivity.this, "刷新失败，继续显示上次数据", Toast.LENGTH_SHORT).show(); }); }
        });
    }

    private void renderServerDetails(ServerCredential server, boolean showName) {
        ServerInfo info = cache.get(server.id);
        LinearLayout hero = heroCard(); LinearLayout identity = new LinearLayout(this); identity.setOrientation(LinearLayout.HORIZONTAL); identity.setGravity(Gravity.CENTER_VERTICAL);
        if (showName) { TextView name = text(displayName(server, info), 22, R.color.white); name.setTypeface(null, 1); name.setSingleLine(true); name.setMaxWidth(dp(145)); identity.addView(name); }
        TextView state = text(stateLine(info), 15, R.color.white); state.setTypeface(null, 1); LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(-2, -2); stateParams.setMargins(showName ? dp(10) : 0, 0, 0, 0); state.setLayoutParams(stateParams); identity.addView(state);
        TextView location = text("·  " + dash(info == null ? "" : info.location) + "  ·  " + dash(info == null ? "" : info.ipAddress), 12, R.color.hero_text); location.setSingleLine(true); location.setEllipsize(android.text.TextUtils.TruncateAt.END); LinearLayout.LayoutParams locationParams = new LinearLayout.LayoutParams(0, -2, 1); locationParams.setMargins(dp(8), 0, 0, 0); location.setLayoutParams(locationParams); identity.addView(location); hero.addView(identity);
        LinearLayout metrics = new LinearLayout(this); metrics.setOrientation(LinearLayout.HORIZONTAL); metrics.addView(heroMetric("流量", heroTrafficUsage(info))); metrics.addView(heroMetric("内存", heroMemoryUsage(info))); metrics.addView(heroMetric("磁盘", heroDiskUsage(info))); hero.addView(metrics);
        LinearLayout runtimeMetrics = new LinearLayout(this); runtimeMetrics.setOrientation(LinearLayout.HORIZONTAL); runtimeMetrics.addView(heroMetric("Swap", heroSwapUsage(info))); runtimeMetrics.addView(heroMetric("负载", info == null ? "—" : dash(info.loadAverage))); hero.addView(runtimeMetrics);
        View heroLine = new View(this); heroLine.setBackgroundColor(0x45ffffff); LinearLayout.LayoutParams heroLineParams = new LinearLayout.LayoutParams(-1, dp(1)); heroLineParams.setMargins(0, dp(10), 0, dp(10)); heroLine.setLayoutParams(heroLineParams); hero.addView(heroLine);
        TextView os = text("操作系统  ·  " + (info == null ? "—" : dash(info.operatingSystem)), 12, R.color.hero_text); os.setSingleLine(true); hero.addView(os); content.addView(hero);

        content.addView(sectionLabel("快速操作")); LinearLayout power = settingsCard(); LinearLayout powerButtons = new LinearLayout(this); powerButtons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout start = powerButton("开机", R.drawable.ic_play, R.color.fresh_primary_dark, R.drawable.fresh_secondary_button), restart = powerButton("重启", R.drawable.ic_refresh, R.color.primary, R.drawable.primary_secondary_button), stop = powerButton("关机", R.drawable.ic_power, R.color.error, R.drawable.settings_danger_button); powerButtons.addView(start); powerButtons.addView(restart); powerButtons.addView(stop); power.addView(powerButtons); content.addView(power);
        setSafeClickListener(start, v -> confirmPower(server, "start", "开机")); setSafeClickListener(restart, v -> confirmPower(server, "restart", "重启")); setSafeClickListener(stop, v -> confirmPower(server, "stop", "关机"));

        content.addView(sectionLabel("管理")); LinearLayout menu = settingsCard();
        menu.addView(navRow(R.drawable.ic_monitoring, "流量监控", "查看入站与出站趋势", R.color.fresh_primary, () -> showMonitoringPage(server))); menu.addView(settingsDivider());
        menu.addView(navRow(R.drawable.ic_security, "运行与合规", "Swap、负载、限速与滥用状态", complianceColor(info), () -> showRuntimeCompliancePage(server))); menu.addView(settingsDivider());
        menu.addView(navRow(R.drawable.ic_backup, "快照与备份", "创建、恢复与自动备份", R.color.primary, () -> showSnapshotHubPage(server))); menu.addView(settingsDivider());
        menu.addView(navRow(R.drawable.ic_lan, "网络管理", "IP、PTR 与机房迁移", R.color.primary, () -> showNetworkPage(server))); menu.addView(settingsDivider());
        menu.addView(navRow(R.drawable.ic_settings, "系统管理", "hostname、重装与密码", R.color.warning, () -> showSystemPage(server))); menu.addView(settingsDivider());
        menu.addView(navRow(R.drawable.ic_fact_check, "审计日志", "查看 API 与控制操作记录", R.color.primary, () -> showAuditLogPage(server))); menu.addView(settingsDivider());
        menu.addView(navRow(R.drawable.ic_terminal, "基础终端", "通过 basicShell 执行单条命令", R.color.error, () -> showBasicShellPage(server))); menu.addView(settingsDivider());
        menu.addView(navRow(R.drawable.ic_key, "本机凭据", "名称、VEID 与 API Key", R.color.text_secondary, () -> showCredentialPage(server))); content.addView(menu);
    }

    private void confirmPower(ServerCredential server, String action, String label) {
        new AlertDialog.Builder(this).setTitle("确认" + label).setMessage("将对“" + displayName(server, cache.get(server.id)) + "”执行" + label + "操作。")
                .setNegativeButton(R.string.cancel, null).setPositiveButton("确认" + label, (d, w) -> executeAction(server, action, Map.of(), label, false, () -> showDetailsPage(server))).show();
    }

    // 独立页：监控
    private void showMonitoringPage(ServerCredential server) {
        subPage("流量监控", () -> showDetailsPage(server));
        LinearLayout dashboard = new LinearLayout(this); dashboard.setOrientation(LinearLayout.VERTICAL); content.addView(dashboard);
        List<UsagePoint> cached = usageCache.get(server.id);
        if (cached == null) renderMonitoringSkeleton(dashboard); else renderUsageDashboard(dashboard, server, cached);
        int generation = pageAnimationGeneration;
        Runnable refresh = () -> loadMonitoring(server, dashboard, generation);
        configureRefresh(refresh); refreshRunning = true; loading.setVisibility(View.VISIBLE); actionButton.setEnabled(false); refresh.run();
    }

    private void loadMonitoring(ServerCredential server, LinearLayout dashboard, int generation) {
        api.request(server, KiwiActions.USAGE, Map.of(), new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { if (generation != pageAnimationGeneration) return; List<UsagePoint> points = UsagePoint.parse(value); usageCache.put(server.id, points); finishRefresh(); renderUsageDashboard(dashboard, server, points); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { if (generation != pageAnimationGeneration) return; finishRefresh(); if (usageCache.get(server.id) == null) { dashboard.removeAllViews(); dashboard.addView(errorCard("无法加载流量数据", error.getMessage(), () -> showMonitoringPage(server))); } else Toast.makeText(MainActivity.this, "刷新失败，继续显示上次监控数据", Toast.LENGTH_SHORT).show(); }); }
        });
    }

    private void renderUsageDashboard(LinearLayout host, ServerCredential server, List<UsagePoint> allPoints) {
        host.removeAllViews(); host.addView(usageSummaryCard(cache.get(server.id))); host.addView(sectionLabel("流量趋势"));
        int selected = Math.max(0, Math.min(2, usageWindowSelection.getOrDefault(server.id, 0)));
        LinearLayout tabsCard = settingsCard(); tabsCard.setPadding(dp(8), dp(8), dp(8), dp(8)); LinearLayout tabs = new LinearLayout(this); tabs.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"当天", "7 天", "30 天"};
        for (int i = 0; i < labels.length; i++) { int index = i; Button tab = segmentButton(labels[i], i == selected); tab.setOnClickListener(v -> { usageWindowSelection.put(server.id, index); renderUsageDashboard(host, server, allPoints); }); tabs.addView(tab); }
        tabsCard.addView(tabs); host.addView(tabsCard);
        List<UsagePoint> points = selected == 0 ? UsageWindow.today(allPoints) : UsageWindow.trailingDays(allPoints, selected == 1 ? 7 : 30);
        String heading = labels[selected], description = selected == 0 ? "本地时间 00:00 至最新采样" : selected == 1 ? "最近 7 × 24 小时" : "最近 30 × 24 小时";
        renderUsageWindow(host, heading, description, points);
    }

    private LinearLayout usageSummaryCard(ServerInfo info) {
        LinearLayout card = settingsCard(); TextView title = text("当前账期", 16, R.color.text_primary); title.setTypeface(null, 1); card.addView(title);
        long used = info == null ? 0 : Math.max(0, info.usedBytes), total = info == null ? 0 : Math.max(0, info.planBytes), remaining = Math.max(0, total - used);
        String percent = total <= 0 ? "—" : String.format(Locale.US, "%.1f%%", Math.min(100d, used * 100d / total));
        LinearLayout first = new LinearLayout(this); first.setOrientation(LinearLayout.HORIZONTAL); first.setPadding(0, dp(12), 0, dp(8)); first.addView(usageSummaryMetric("已用", total <= 0 ? "—" : bytesIncludingZero(used), R.color.warning)); first.addView(usageSummaryMetric("剩余", total <= 0 ? "—" : bytesIncludingZero(remaining), R.color.fresh_primary)); card.addView(first);
        LinearLayout second = new LinearLayout(this); second.setOrientation(LinearLayout.HORIZONTAL); second.addView(usageSummaryMetric("使用比例", percent, R.color.primary)); second.addView(usageSummaryMetric("下次重置", resetTime(info), R.color.text_secondary)); card.addView(second); return card;
    }

    private LinearLayout usageSummaryMetric(String label, String value, int color) { LinearLayout metric = new LinearLayout(this); metric.setOrientation(LinearLayout.VERTICAL); metric.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1)); TextView caption = text(label, 11, R.color.text_secondary); metric.addView(caption); TextView number = text(value, 15, color); number.setTypeface(null, 1); number.setPadding(0, dp(2), 0, 0); metric.addView(number); return metric; }

    private void renderUsageWindow(LinearLayout host, String heading, String description, List<UsagePoint> points) {
        LinearLayout chart = settingsCard(); TextView title = text(heading, 16, R.color.text_primary); title.setTypeface(null, 1); chart.addView(title);
        chart.addView(text(description + " · " + usageRange(points), 12, R.color.text_secondary));
        UsageChartView chartView = new UsageChartView(this, points); boolean[] visible = {true, true};
        LinearLayout totals = new LinearLayout(this); totals.setOrientation(LinearLayout.HORIZONTAL); totals.setPadding(0, dp(12), 0, dp(2)); TextView inbound = seriesToggle("● 入站  " + bytesIncludingZero(UsageWindow.inboundTotal(points)), R.color.fresh_primary); TextView outbound = seriesToggle("● 出站  " + bytesIncludingZero(UsageWindow.outboundTotal(points)), R.color.primary); totals.addView(inbound); totals.addView(outbound); chart.addView(totals);
        setSafeClickListener(inbound, v -> { if (!visible[0] && !visible[1]) return; visible[0] = !visible[0]; if (!visible[0] && !visible[1]) visible[1] = true; styleSeriesToggle(inbound, visible[0], R.color.fresh_primary); styleSeriesToggle(outbound, visible[1], R.color.primary); chartView.setSeriesVisible(visible[0], visible[1]); });
        setSafeClickListener(outbound, v -> { visible[1] = !visible[1]; if (!visible[0] && !visible[1]) visible[0] = true; styleSeriesToggle(inbound, visible[0], R.color.fresh_primary); styleSeriesToggle(outbound, visible[1], R.color.primary); chartView.setSeriesVisible(visible[0], visible[1]); });
        chart.addView(chartView); chart.addView(text(points.isEmpty() ? "该时间段暂无流量采样" : "在图表上左右拖动，查看具体时间的入站与出站流量", 12, R.color.text_secondary)); host.addView(chart);
    }

    private TextView seriesToggle(String label, int color) { TextView toggle = text(label, 12, color); toggle.setTypeface(null, 1); toggle.setGravity(Gravity.CENTER); toggle.setBackgroundResource(R.drawable.settings_badge); toggle.setPadding(dp(8), dp(9), dp(8), dp(9)); toggle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1)); toggle.setClickable(true); toggle.setFocusable(true); return toggle; }
    private void styleSeriesToggle(TextView view, boolean selected, int color) { view.setTextColor(getColor(selected ? color : R.color.text_secondary)); view.setAlpha(selected ? 1f : 0.45f); }

    // 独立页：运行状态、限速与合规记录
    private void showRuntimeCompliancePage(ServerCredential server) {
        subPage("运行与合规", () -> showDetailsPage(server));
        ServerInfo info = cache.get(server.id);
        content.addView(sectionLabel("运行状态")); LinearLayout runtime = settingsCard();
        runtime.addView(settingsRow(R.drawable.ic_monitoring, "Swap", heroSwapUsage(info), R.color.fresh_primary)); runtime.addView(settingsDivider());
        runtime.addView(settingsRow(R.drawable.ic_schedule, "系统负载", info == null ? "—" : dash(info.loadAverage), R.color.primary)); runtime.addView(settingsDivider());
        runtime.addView(settingsRow(R.drawable.ic_settings, "CPU 限速", throttleStateLabel(info == null ? -1 : info.cpuThrottleState), throttleColor(info == null ? -1 : info.cpuThrottleState))); runtime.addView(settingsDivider());
        runtime.addView(settingsRow(R.drawable.ic_settings, "磁盘限速", throttleStateLabel(info == null ? -1 : info.diskThrottleState), throttleColor(info == null ? -1 : info.diskThrottleState))); content.addView(runtime);

        content.addView(sectionLabel("合规状态")); LinearLayout compliance = settingsCard();
        compliance.addView(settingsRow(R.drawable.ic_fact_check, "滥用分数", abuseUsage(info), abuseColor(info))); compliance.addView(settingsDivider());
        compliance.addView(settingsRow(R.drawable.ic_security, "策略违规", info == null ? "—" : info.policyViolation ? "存在待处理违规" : "未发现待处理违规", info != null && info.policyViolation ? R.color.error : R.color.success)); compliance.addView(settingsDivider());
        compliance.addView(settingsRow(R.drawable.ic_block, "封禁状态", info == null ? "—" : info.suspended ? "当前已封禁" : "当前未封禁", info != null && info.suspended ? R.color.error : R.color.success)); compliance.addView(settingsDivider());
        compliance.addView(settingsRow(R.drawable.ic_history, "本年封禁次数", info == null ? "—" : info.suspensionCount + " 次", info != null && info.suspensionCount > 0 ? R.color.warning : R.color.text_secondary)); content.addView(compliance);
        if (info != null && info.policyViolation) content.addView(infoCard("需要处理策略违规", "请查看下方违规详情，并根据 KiwiVM 提示完成处置。", R.color.error));
        if (info != null && info.suspended) content.addView(infoCard("服务器当前已封禁", "查看下方封禁详情确认原因和后续操作，不要重复提交高风险请求。", R.color.error));

        content.addView(sectionLabel("详细记录"));
        TextView policyStatus = loadingBlock("正在获取策略违规详情…"); content.addView(policyStatus);
        TextView suspensionStatus = loadingBlock("正在获取封禁详情…"); content.addView(suspensionStatus);
        int generation = pageAnimationGeneration;
        loadComplianceDetails(server, KiwiActions.POLICY_VIOLATIONS, "策略违规详情", "当前没有策略违规记录。", policyStatus, generation);
        loadComplianceDetails(server, KiwiActions.SUSPENSION_DETAILS, "封禁详情", "当前没有可显示的封禁记录。", suspensionStatus, generation);
    }

    private void loadComplianceDetails(ServerCredential server, String action, String heading, String emptyMessage, TextView status, int generation) {
        api.request(server, action, Map.of(), new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { if (generation != pageAnimationGeneration) return; content.removeView(status); renderComplianceResponse(value, heading, emptyMessage); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { if (generation != pageAnimationGeneration) return; content.removeView(status); String message = error.getMessage() == null ? "" : error.getMessage(); if (message.toLowerCase(Locale.US).contains("invalid request")) content.addView(infoCard(heading, emptyMessage, R.color.success)); else content.addView(errorCard("无法获取" + heading, message, () -> showRuntimeCompliancePage(server))); }); }
        });
    }

    private void renderComplianceResponse(JSONObject response, String heading, String emptyMessage) {
        LinearLayout card = settingsCard(); TextView title = text(heading, 16, R.color.text_primary); title.setTypeface(null, 1); card.addView(title);
        int count = appendComplianceFields(card, response, "");
        if (count == 0) card.addView(text(emptyMessage, 13, R.color.text_secondary));
        content.addView(card);
    }

    private int appendComplianceFields(LinearLayout card, Object raw, String path) {
        if (raw == null || raw == JSONObject.NULL) return 0;
        if (raw instanceof JSONObject object) {
            List<String> keys = new ArrayList<>(); object.keys().forEachRemaining(keys::add); keys.sort(String::compareTo);
            int count = 0; for (String key : keys) { if (key.equals("error")) continue; count += appendComplianceFields(card, object.opt(key), path.isEmpty() ? key : path + "." + key); } return count;
        }
        if (raw instanceof JSONArray array) {
            int count = 0; for (int i = 0; i < array.length(); i++) count += appendComplianceFields(card, array.opt(i), path + "." + i); return count;
        }
        addStorageField(card, complianceFieldLabel(path), complianceFieldValue(path, raw), true); return 1;
    }

    private static String complianceFieldLabel(String path) {
        String[] parts = path.split("\\."); String key = parts.length == 0 ? path : parts[parts.length - 1]; String record = "";
        for (String part : parts) try { record = "记录 " + (Integer.parseInt(part) + 1) + " · "; } catch (NumberFormatException ignored) {}
        String label = switch (key) { case "total_abuse_points" -> "当前滥用分数"; case "max_abuse_points" -> "最大允许分数"; case "suspension_count" -> "封禁次数"; case "policy_violation" -> "策略违规"; case "record_id" -> "记录 ID"; case "reason" -> "原因"; case "description", "detail" -> "详情"; case "status" -> "状态"; case "resolved" -> "是否已解决"; case "timestamp", "time", "date" -> "时间"; case "ip", "ip_address" -> "相关 IP"; case "message" -> "说明"; default -> key.replace('_', ' '); };
        return record + label;
    }

    private static String complianceFieldValue(String path, Object raw) {
        String key = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.US);
        if (raw instanceof Boolean value) return value ? "是" : "否";
        if ((key.contains("timestamp") || key.equals("time")) && raw instanceof Number value) return formatTimestamp(value.longValue());
        if ((key.contains("resolved") || key.contains("suspended") || key.contains("violation")) && raw instanceof Number value) return value.longValue() == 0 ? "否" : "是";
        return KiwiApiClient.sanitize(String.valueOf(raw));
    }

    // 独立页：审计日志
    private void showAuditLogPage(ServerCredential server) {
        subPage("审计日志", () -> showDetailsPage(server));
        content.addView(infoCard("只读安全记录", "展示 KiwiVM 返回的 API 与控制操作记录，不包含本机 API Key。", R.color.success));
        TextView status = loadingBlock("正在获取审计日志…"); content.addView(status);
        api.request(server, KiwiActions.AUDIT_LOG, Map.of(), new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { content.removeView(status); List<AuditEntry> entries = AuditEntry.parse(value); renderAuditEntries(entries); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> replaceWithPageError(status, "无法加载审计日志", error.getMessage(), () -> showAuditLogPage(server))); }
        });
    }

    private void renderAuditEntries(List<AuditEntry> entries) {
        if (entries.isEmpty()) { content.addView(infoCard("暂无审计记录", "API 没有返回可显示的操作记录。", R.color.text_secondary)); return; }
        content.addView(sectionLabel("最近记录 · " + entries.size() + " 项"));
        appendAuditEntries(entries, 0);
    }

    private void appendAuditEntries(List<AuditEntry> entries, int offset) {
        int end = Math.min(offset + 50, entries.size());
        for (int i = offset; i < end; i++) {
            AuditEntry entry = entries.get(i);
            LinearLayout card = settingsCard(); LinearLayout header = new LinearLayout(this); header.setOrientation(LinearLayout.HORIZONTAL); header.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout copy = new LinearLayout(this); copy.setOrientation(LinearLayout.VERTICAL); copy.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1)); TextView action = text(auditActionLabel(entry.action), 15, R.color.text_primary); action.setTypeface(null, 1); copy.addView(action); copy.addView(text(formatTimestamp(entry.timestampSeconds), 12, R.color.text_secondary)); header.addView(copy);
            if (!entry.status.isBlank()) { TextView badge = text(entry.status, 11, auditStatusColor(entry.status)); badge.setBackgroundResource(R.drawable.settings_badge); badge.setPadding(dp(9), dp(5), dp(9), dp(5)); header.addView(badge); } card.addView(header); card.addView(storageDivider());
            if (!entry.ipAddress.isBlank()) addStorageField(card, "来源 IP", entry.ipAddress, true);
            if (!entry.detail.isBlank()) addStorageField(card, "详情", KiwiApiClient.sanitize(entry.detail), true);
            content.addView(card);
        }
        if (end < entries.size()) {
            Button more = pageButton("加载更多（剩余 " + (entries.size() - end) + " 项）", false);
            more.setOnClickListener(v -> { content.removeView(more); appendAuditEntries(entries, end); });
            content.addView(more);
        }
    }

    private String auditActionLabel(String action) {
        if (action == null || action.isBlank()) return "操作记录";
        return switch (action.toLowerCase(Locale.US)) { case "start" -> "服务器开机"; case "stop" -> "服务器关机"; case "restart" -> "服务器重启"; case "kill" -> "强制停止"; case "login" -> "控制台登录"; default -> action; };
    }

    private int auditStatusColor(String status) { String value = status.toLowerCase(Locale.US); if (value.contains("success") || value.equals("ok")) return R.color.success; if (value.contains("fail") || value.contains("error")) return R.color.error; return R.color.text_secondary; }

    // 独立页：basicShell 单命令终端
    private void showBasicShellPage(ServerCredential server) {
        subPage("基础终端", () -> showDetailsPage(server)); getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        content.addView(infoCard("高权限功能", "命令将在 VPS 上执行，权限接近 root。App 不保存命令历史，也不会把命令写入操作日志。", R.color.error));
        LinearLayout examples = settingsCard(); examples.addView(text("常用只读命令", 13, R.color.text_secondary)); LinearLayout shortcuts = new LinearLayout(this); shortcuts.setOrientation(LinearLayout.HORIZONTAL);
        Button uptime = smallButton("uptime"), disk = smallButton("df -h"), memory = smallButton("free -m"); shortcuts.addView(uptime); shortcuts.addView(disk); shortcuts.addView(memory); examples.addView(shortcuts); content.addView(examples);
        LinearLayout form = settingsCard(); EditText command = new EditText(this); command.setHint("输入一条 Shell 命令"); command.setTextSize(15); command.setTypeface(Typeface.MONOSPACE); command.setGravity(Gravity.TOP); command.setMinLines(5); command.setMaxLines(10); command.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); form.addView(fieldLabel("命令")); form.addView(command); TextView error = text("", 12, R.color.error); form.addView(error); content.addView(form);
        uptime.setOnClickListener(v -> command.setText("uptime")); disk.setOnClickListener(v -> command.setText("df -h")); memory.setOnClickListener(v -> command.setText("free -m"));
        Button execute = pageButton("检查并执行", false); execute.setOnClickListener(v -> { String value = command.getText().toString().trim(); String message = KiwiActions.validate(KiwiActions.BASIC_SHELL_EXEC, Map.of("command", value)); if (message != null) { error.setText(message); return; } confirmShellExecution(server, value); }); content.addView(execute);
    }

    private void confirmShellExecution(ServerCredential server, String command) {
        LinearLayout body = form(); body.addView(text("将在“" + displayName(server, cache.get(server.id)) + "”上执行以下命令：", 13, R.color.text_secondary)); TextView preview = text(command, 14, R.color.text_primary); preview.setTypeface(Typeface.MONOSPACE); preview.setTextIsSelectable(true); preview.setPadding(0, dp(12), 0, dp(12)); body.addView(preview); body.addView(text("命令可能修改系统或删除数据，请确认内容准确。", 13, R.color.error));
        new AlertDialog.Builder(this).setTitle("确认执行命令").setView(body).setNegativeButton(R.string.cancel, null).setPositiveButton("执行", (d, w) -> executeShellCommand(server, command)).show();
    }

    private void executeShellCommand(ServerCredential server, String command) {
        showShellResultPage(server, null, null);
        api.basicShellExec(server, command, new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { int exitCode = value.optInt("error", -1); String output = value.optString("message", ""); log(server, "Shell 命令执行完成（退出码 " + exitCode + "）"); showShellResultPage(server, exitCode, output); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { log(server, "Shell 命令请求失败：" + error.getMessage()); showShellResultPage(server, -1, error.getMessage()); }); }
        });
    }

    private void showShellResultPage(ServerCredential server, Integer exitCode, String output) {
        subPage("命令结果", () -> showBasicShellPage(server)); getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (exitCode == null) { content.addView(loadingBlock("正在远端执行命令…")); return; }
        content.addView(infoCard(exitCode == 0 ? "执行成功" : "执行完成 · 退出码 " + exitCode, exitCode == 0 ? "远端命令正常结束。" : "非零退出码通常表示命令或程序报告了错误。", exitCode == 0 ? R.color.success : R.color.warning));
        LinearLayout outputCard = settingsCard(); TextView heading = text("控制台输出", 14, R.color.text_secondary); outputCard.addView(heading); TextView terminal = text(output == null || output.isEmpty() ? "（没有输出）" : output, 13, R.color.text_primary); terminal.setTypeface(Typeface.MONOSPACE); terminal.setTextIsSelectable(true); terminal.setPadding(0, dp(10), 0, dp(10)); outputCard.addView(terminal); content.addView(outputCard);
        Button again = pageButton("执行另一条命令", true); again.setOnClickListener(v -> showBasicShellPage(server)); content.addView(again);
    }

    // 独立页：快照与备份
    private void showSnapshotHubPage(ServerCredential server) {
        subPage("快照与备份", () -> showDetailsPage(server));
        content.addView(infoCard("数据保护", "执行高风险变更前建议创建快照。恢复快照会覆盖当前磁盘数据。", R.color.warning));
        LinearLayout menu = settingsCard(); menu.addView(navRow(R.drawable.ic_history, "快照", "查看、创建、删除和恢复", R.color.fresh_primary, () -> showStorageListPage(server, false))); menu.addView(settingsDivider()); menu.addView(navRow(R.drawable.ic_backup, "自动备份", "查看备份并复制为快照", R.color.primary, () -> showStorageListPage(server, true))); content.addView(menu);
    }

    private void showStorageListPage(ServerCredential server, boolean backups) {
        String pageTitle = backups ? "自动备份" : "快照"; subPage(pageTitle, () -> showSnapshotHubPage(server));
        if (!backups) { Button create = pageButton("创建新快照", true); create.setOnClickListener(v -> confirmSimpleAction(server, KiwiActions.SNAPSHOT_CREATE, Map.of(), "创建快照", "将为当前磁盘创建新快照。", false, () -> showStorageListPage(server, false))); content.addView(create); }
        TextView status = loadingBlock("正在获取" + pageTitle + "…"); content.addView(status); String action = backups ? KiwiActions.BACKUP_LIST : KiwiActions.SNAPSHOT_LIST;
        api.request(server, action, Map.of(), new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { content.removeView(status); renderStorageCollection(value, backups);
                content.addView(sectionLabel(backups ? "备份操作" : "快照操作")); LinearLayout actions = settingsCard();
                if (backups) actions.addView(navRow(R.drawable.ic_copy, "复制为快照", "输入备份 token 后复制", R.color.fresh_primary, () -> showValuePage(server, KiwiActions.BACKUP_COPY, "备份复制为快照", "backup_token", "备份 token", false, () -> showStorageListPage(server, true))));
                else { actions.addView(navRow(R.drawable.ic_delete, "删除快照", "输入快照 token", R.color.error, () -> showValuePage(server, KiwiActions.SNAPSHOT_DELETE, "删除快照", "snapshot", "快照 token", false, () -> showStorageListPage(server, false)))); actions.addView(settingsDivider()); actions.addView(navRow(R.drawable.ic_history, "恢复快照", "覆盖当前磁盘数据", R.color.error, () -> showValuePage(server, KiwiActions.SNAPSHOT_RESTORE, "恢复快照", "snapshot", "快照 token", true, () -> showStorageListPage(server, false)))); } content.addView(actions);
            }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> replaceWithPageError(status, "无法加载" + pageTitle, error.getMessage(), () -> showStorageListPage(server, backups))); }
        });
    }

    // 独立页：网络
    private void showNetworkPage(ServerCredential server) {
        ServerInfo info = cache.get(server.id); subPage("网络管理", () -> showDetailsPage(server));
        LinearLayout current = settingsCard(); current.addView(settingsRow(R.drawable.ic_public, "主 IP", info == null ? "—" : dash(info.ipAddress), R.color.primary)); current.addView(settingsDivider()); current.addView(settingsRow(R.drawable.ic_location, "当前机房", info == null ? "—" : dash(info.location), R.color.fresh_primary)); content.addView(current);
        content.addView(sectionLabel("网络设置")); LinearLayout menu = settingsCard(); menu.addView(navRow(R.drawable.ic_dns, "PTR / rDNS", "修改 IP 的反向解析记录", R.color.primary, () -> showPtrPage(server))); menu.addView(settingsDivider()); menu.addView(navRow(R.drawable.ic_location, "机房迁移", "查看当前实例可迁移位置", R.color.warning, () -> showLocationsPage(server))); content.addView(menu);
    }

    private void showPtrPage(ServerCredential server) {
        subPage("修改 PTR / rDNS", () -> showNetworkPage(server)); LinearLayout form = settingsCard(); EditText ip = field("IP 地址", false), ptr = field("PTR，例如 host.example.com", false); ServerInfo info = cache.get(server.id); if (info != null) ip.setText(info.ipAddress);
        form.addView(fieldLabel("IP 地址")); form.addView(ip); form.addView(fieldLabel("新的 PTR")); form.addView(ptr); TextView error = text("", 12, R.color.error); form.addView(error); content.addView(form); content.addView(infoCard("生效说明", "PTR 更新后，DNS 缓存可能需要一段时间才能刷新。", R.color.primary));
        Button save = pageButton("保存 PTR", true); save.setOnClickListener(v -> { Map<String, String> params = Map.of("ip", ip.getText().toString().trim(), "ptr", ptr.getText().toString().trim()); String message = KiwiActions.validate(KiwiActions.SET_PTR, params); if (message != null) { error.setText(message); return; } confirmSimpleAction(server, KiwiActions.SET_PTR, params, "修改 PTR", "DNS 生效可能需要一段时间。", false, () -> showNetworkPage(server)); }); content.addView(save);
    }

    private void showLocationsPage(ServerCredential server) {
        subPage("机房迁移", () -> showNetworkPage(server)); content.addView(infoCard("迁移影响", "迁移期间服务器将停机，主 IP 可能变化。", R.color.warning)); TextView status = loadingBlock("正在获取可迁移机房…"); content.addView(status);
        api.request(server, KiwiActions.AVAILABLE_LOCATIONS, Map.of(), new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { content.removeView(status); renderJsonSummary(value, "可迁移位置"); showLocationInput(server); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { content.removeView(status); if (error.getMessage() != null && error.getMessage().toLowerCase(Locale.US).contains("invalid request")) content.addView(infoCard("当前不可迁移", "当前实例、套餐或所在机房没有可用的迁移位置。服务器其他功能不受影响。", R.color.warning)); else content.addView(errorCard("无法获取迁移位置", error.getMessage(), () -> showLocationsPage(server))); }); }
        });
    }

    private void showLocationInput(ServerCredential server) {
        LinearLayout form = settingsCard(); EditText location = field("从上方列表输入 location 标识", false); form.addView(fieldLabel("目标机房标识")); form.addView(location); content.addView(form); Button submit = pageButton("继续迁移", true); submit.setOnClickListener(v -> { Map<String, String> params = Map.of("location", location.getText().toString().trim()); String error = KiwiActions.validate(KiwiActions.MIGRATE, params); if (error != null) { location.setError(error); return; } confirmNamedAction(server, KiwiActions.MIGRATE, params, "迁移机房", "迁移期间服务器将停机，IP 可能变化。", true, () -> showDetailsPage(server)); }); content.addView(submit);
    }

    // 独立页：系统
    private void showSystemPage(ServerCredential server) {
        ServerInfo info = cache.get(server.id); subPage("系统管理", () -> showDetailsPage(server));
        LinearLayout current = settingsCard(); current.addView(settingsRow(R.drawable.ic_settings, "操作系统", info == null ? "—" : dash(info.operatingSystem), R.color.primary)); current.addView(settingsDivider()); current.addView(settingsRow(R.drawable.ic_dns, "hostname", info == null ? displayName(server, null) : dash(info.hostname), R.color.fresh_primary)); content.addView(current);
        content.addView(sectionLabel("系统操作")); LinearLayout menu = settingsCard(); menu.addView(navRow(R.drawable.ic_edit, "修改 hostname", "更新服务器主机名", R.color.primary, () -> showHostnamePage(server))); menu.addView(settingsDivider()); menu.addView(navRow(R.drawable.ic_key, "重置 root 密码", "新密码只展示一次", R.color.warning, () -> confirmNamedAction(server, KiwiActions.RESET_ROOT_PASSWORD, Map.of(), "重置 root 密码", "root 密码将立即改变。", true, () -> showSystemPage(server)))); menu.addView(settingsDivider()); menu.addView(navRow(R.drawable.ic_refresh, "重装系统", "清除磁盘并安装新系统", R.color.error, () -> showOsPage(server))); content.addView(menu);
        content.addView(sectionLabel("危险操作")); LinearLayout danger = settingsCard(); danger.addView(navRow(R.drawable.ic_stop, "强制停止", "可能导致未写入的数据损坏", R.color.error, () -> confirmNamedAction(server, "kill", Map.of(), "强制停止", "可能导致未写入的数据损坏。", true, () -> showDetailsPage(server)))); content.addView(danger);
    }

    private void showHostnamePage(ServerCredential server) {
        subPage("修改 hostname", () -> showSystemPage(server)); LinearLayout form = settingsCard(); EditText hostname = field("例如 vps.example.com", false); ServerInfo info = cache.get(server.id); if (info != null) hostname.setText(info.hostname); form.addView(fieldLabel("新的 hostname")); form.addView(hostname); TextView error = text("", 12, R.color.error); form.addView(error); content.addView(form); content.addView(infoCard("格式建议", "使用字母、数字、连字符和点号，不包含空格。", R.color.primary)); Button save = pageButton("保存 hostname", true); save.setOnClickListener(v -> { Map<String, String> params = Map.of("newHostname", hostname.getText().toString().trim()); String message = KiwiActions.validate(KiwiActions.SET_HOSTNAME, params); if (message != null) { error.setText(message); return; } confirmSimpleAction(server, KiwiActions.SET_HOSTNAME, params, "修改 hostname", "确认提交新的主机名。", false, () -> showSystemPage(server)); }); content.addView(save);
    }

    private void showOsPage(ServerCredential server) {
        subPage("重装系统", () -> showSystemPage(server)); content.addView(infoCard("数据将被清除", "重装会永久删除当前磁盘数据。请先确认重要数据已备份。", R.color.error)); TextView status = loadingBlock("正在获取可安装系统…"); content.addView(status);
        api.request(server, KiwiActions.AVAILABLE_OS, Map.of(), new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { content.removeView(status); renderJsonSummary(value, "可安装系统"); LinearLayout form = settingsCard(); EditText os = field("从上方列表输入系统标识", false); form.addView(fieldLabel("目标系统标识")); form.addView(os); content.addView(form); Button reinstall = pageButton("继续重装", false); reinstall.setOnClickListener(v -> { Map<String, String> params = Map.of("os", os.getText().toString().trim()); String error = KiwiActions.validate(KiwiActions.REINSTALL_OS, params); if (error != null) { os.setError(error); return; } confirmNamedAction(server, KiwiActions.REINSTALL_OS, params, "重装系统", "当前磁盘数据将被永久清除。", true, () -> showDetailsPage(server)); }); content.addView(reinstall); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> replaceWithPageError(status, "无法获取系统列表", error.getMessage(), () -> showOsPage(server))); }
        });
    }

    // 独立页：通用参数表单
    private void showValuePage(ServerCredential server, String action, String pageTitle, String parameter, String hint, boolean highRisk, Runnable back) {
        subPage(pageTitle, back); LinearLayout form = settingsCard(); EditText input = field(hint, false); form.addView(fieldLabel(hint)); form.addView(input); TextView error = text("", 12, R.color.error); form.addView(error); content.addView(form);
        if (highRisk) content.addView(infoCard("高风险操作", "该操作可能覆盖或破坏当前服务器数据。", R.color.error));
        Button submit = pageButton("继续", !highRisk); submit.setOnClickListener(v -> { Map<String, String> params = Map.of(parameter, input.getText().toString().trim()); String message = KiwiActions.validate(action, params); if (message != null) { error.setText(message); return; } if (highRisk) confirmNamedAction(server, action, params, pageTitle, "该操作可能覆盖当前数据。", true, back); else confirmSimpleAction(server, action, params, pageTitle, "确认提交此操作。", false, back); }); content.addView(submit);
    }

    // 独立页：本机凭据
    private void showCredentialPage(ServerCredential old) {
        subPage("本机凭据", () -> showDetailsPage(old)); content.addView(infoCard("本机加密存储", "更新后的凭据会先连接 KiwiVM 验证，成功后才保存。", R.color.success));
        LinearLayout form = settingsCard(); EditText name = field("自定义名称", false), veid = field("VEID", false), key = field("新 API Key（留空则不变）", true); name.setText(old.name); veid.setText(old.veid); veid.setInputType(InputType.TYPE_CLASS_NUMBER); form.addView(fieldLabel("服务器名称")); form.addView(name); form.addView(fieldLabel("VEID")); form.addView(veid); form.addView(fieldLabel("更新 API Key")); form.addView(key); TextView error = text("", 12, R.color.error); form.addView(error); content.addView(form);
        Button save = pageButton("验证并保存", true); save.setOnClickListener(v -> { String apiKey = key.getText().toString().isEmpty() ? old.apiKey : key.getText().toString(); String message = ServerCredential.validationError(name.getText().toString(), veid.getText().toString(), apiKey); if (message != null) { error.setText(message); return; } setButtonBusy(save, true, "正在验证"); ServerCredential updated = new ServerCredential(old.id, name.getText().toString(), veid.getText().toString(), apiKey); api.getServiceInfo(updated, new KiwiApiClient.Callback<>() { @Override public void onSuccess(ServerInfo value) { runOnUiThread(() -> { servers.set(servers.indexOf(old), updated); cache.put(updated.id, value); persist(); log(updated, "凭据已更新"); showDetailsPage(updated); }); } @Override public void onError(KiwiApiClient.ApiError apiError) { runOnUiThread(() -> { setButtonBusy(save, false, "验证并保存"); error.setText(apiError.getMessage()); }); } }); }); content.addView(save);
        content.addView(sectionLabel("危险操作")); Button remove = pageButton("从本机移除服务器", false); remove.setOnClickListener(v -> confirmDelete(old)); content.addView(remove);
    }

    // 确认与独立任务结果页
    private void confirmSimpleAction(ServerCredential server, String action, Map<String, String> params, String operation, String message, boolean secure, Runnable done) {
        new AlertDialog.Builder(this).setTitle(operation).setMessage(message + "\n\n目标：" + displayName(server, cache.get(server.id))).setNegativeButton(R.string.cancel, null).setPositiveButton("确认", (d, w) -> executeAction(server, action, params, operation, secure, done)).show();
    }

    private void confirmNamedAction(ServerCredential server, String action, Map<String, String> params, String operation, String warning, boolean secure, Runnable done) {
        EditText confirmation = field("输入服务器名称以确认", false); LinearLayout body = form(); body.addView(text(warning, 14, R.color.error)); body.addView(confirmation);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(operation).setView(body).setNegativeButton(R.string.cancel, null).setPositiveButton("执行", null).create();
        dialog.setOnShowListener(x -> { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(getColor(R.color.error)); dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> { String expected = displayName(server, cache.get(server.id)); if (!expected.equals(confirmation.getText().toString().trim())) { confirmation.setError("服务器名称不匹配"); return; } dialog.dismiss(); executeAction(server, action, params, operation, secure, done); }); }); dialog.show();
    }

    private void executeAction(ServerCredential server, String action, Map<String, String> params, String operation, boolean secure, Runnable done) {
        showTaskPage(server, operation, "正在提交操作…", null, done, secure);
        api.request(server, action, params, new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { runOnUiThread(() -> { log(server, operation + "成功"); scheduleRefresh(server); showTaskPage(server, operation, "操作已提交", friendlyResult(value), done, secure); }); }
            @Override public void onError(KiwiApiClient.ApiError error) { runOnUiThread(() -> { log(server, operation + "失败：" + error.getMessage()); showTaskPage(server, operation, "操作未完成", error.getMessage(), done, secure); }); }
        });
    }

    private void showTaskPage(ServerCredential server, String operation, String status, String detail, Runnable done, boolean secure) {
        subPage(operation, done); if (secure) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout hero = heroCard(); TextView state = text(status, 20, R.color.white); state.setTypeface(null, 1); hero.addView(state); hero.addView(text(displayName(server, cache.get(server.id)), 13, R.color.hero_text)); content.addView(hero);
        LinearLayout result = settingsCard(); result.addView(value("状态", status)); if (detail != null && !detail.isBlank()) result.addView(value("结果", detail)); result.addView(value("时间", DateFormat.getDateTimeInstance().format(new Date()))); content.addView(result);
        if (status.contains("正在")) content.addView(loadingBlock("请稍候，不要重复提交。")); else { Button finish = pageButton("返回", true); finish.setOnClickListener(v -> { pendingPageMotion = PageMotion.BACK; done.run(); }); content.addView(finish); }
    }

    private void confirmDelete(ServerCredential server) {
        new AlertDialog.Builder(this).setTitle("移除服务器").setMessage("只会删除本机保存的凭据，不会删除或关闭远端 VPS。")
                .setNegativeButton(R.string.cancel, null).setPositiveButton("从本机移除", (d, w) -> { boolean returnHome = serverHomeContext; servers.remove(server); cache.remove(server.id); persist(); log(server, "本机凭据已删除"); if (returnHome) showServers(); else showServerListPage(); }).show();
    }

    // 一级：动态与详情
    private void showActivity() {
        topPage(getString(R.string.activity), false);
        if (activityLog.isEmpty()) { TextView empty = loadingBlock("暂无操作记录"); empty.setPadding(dp(20), dp(80), dp(20), dp(80)); content.addView(empty); return; }
        for (String item : activityLog) { LinearLayout row = card(); row.addView(text(item, 14, R.color.text_primary)); row.addView(text("查看详情  ›", 12, R.color.fresh_primary)); row.setOnClickListener(v -> showActivityDetail(item)); content.addView(row); }
    }

    private void showActivityDetail(String item) {
        subPage("操作详情", this::showActivity); LinearLayout card = settingsCard(); card.addView(text(item, 16, R.color.text_primary)); content.addView(card); content.addView(infoCard("记录范围", "操作记录仅保存在本机，不包含 API Key、root 密码或完整请求。", R.color.success));
    }

    // 一级：我的与下属页面
    private void showSettings() {
        topPage(getString(R.string.mine), false); int online = 0; for (ServerInfo info : cache.values()) if (info.state == ServerInfo.State.ONLINE) online++;
        LinearLayout hero = heroCard(); TextView heroTitle = text("KiwiVM 移动控制台", 21, R.color.white); heroTitle.setTypeface(null, 1); hero.addView(heroTitle); TextView sub = text("安全、轻量地管理你的 BandwagonHost VPS", 13, R.color.hero_text); sub.setPadding(0, dp(4), 0, dp(16)); hero.addView(sub); LinearLayout stats = new LinearLayout(this); stats.setOrientation(LinearLayout.HORIZONTAL); stats.addView(heroMetric("服务器", servers.size() + " 台")); stats.addView(heroMetric("在线", online + " 台")); stats.addView(heroMetric("连接", "HTTPS")); hero.addView(stats); content.addView(hero);
        content.addView(sectionLabel("服务器管理")); LinearLayout serverManagement = settingsCard(); serverManagement.addView(navRow(R.drawable.ic_dns, "服务器列表", servers.isEmpty() ? "尚未添加服务器" : "管理 " + servers.size() + " 台服务器", R.color.fresh_primary, this::showServerListPage)); serverManagement.addView(settingsDivider()); serverManagement.addView(navRow(R.drawable.ic_add, "添加服务器", "使用 VEID 与 API Key 添加", R.color.primary, this::showAddPage)); content.addView(serverManagement);
        content.addView(sectionLabel("安全与隐私")); LinearLayout security = settingsCard(); boolean lock = settings.getBoolean("app_lock", false); security.addView(navRow(R.drawable.ic_lock, "应用锁", lock ? "已开启 · 使用设备凭据解锁" : "未开启 · 建议开启", lock ? R.color.success : R.color.warning, this::showAppLockPage)); security.addView(settingsDivider()); security.addView(navRow(R.drawable.ic_security, "安全与隐私", "本地加密与数据保护", R.color.success, this::showSecurityPage)); content.addView(security);
        content.addView(sectionLabel("连接与能力")); LinearLayout connection = settingsCard(); connection.addView(navRow(R.drawable.ic_check, "功能范围", "纯原生 API 能力说明", R.color.success, this::showCapabilitiesPage)); connection.addView(settingsDivider()); connection.addView(navRow(R.drawable.ic_help, "帮助", "凭据、错误与安全建议", R.color.primary, this::showHelpPage)); content.addView(connection);
        content.addView(sectionLabel("关于")); LinearLayout about = settingsCard(); about.addView(navRow(R.drawable.ic_info, "KiwiVM 移动控制台", "版本 1.0 · 原生 Android", R.color.fresh_primary, this::showAboutPage)); content.addView(about);
    }

    private void showAppLockPage() {
        subPage("应用锁", this::showSettings); boolean enabled = settings.getBoolean("app_lock", false); content.addView(infoCard(enabled ? "应用锁已开启" : "应用锁未开启", enabled ? "离开应用一段时间后需要设备凭据解锁。" : "开启后可保护服务器信息与管理入口。", enabled ? R.color.success : R.color.warning));
        LinearLayout options = settingsCard(); options.addView(settingsRow(R.drawable.ic_lock, "解锁方式", "设备密码、图案或生物识别", R.color.primary)); options.addView(settingsDivider()); options.addView(settingsRow(R.drawable.ic_schedule, "自动锁定", "离开应用 30 秒后", R.color.text_secondary)); content.addView(options); Button toggle = pageButton(enabled ? "关闭应用锁" : "开启应用锁", !enabled); toggle.setOnClickListener(v -> toggleAppLock()); content.addView(toggle);
    }

    private void showSecurityPage() {
        subPage("安全与隐私", this::showSettings); content.addView(infoCard("本地优先", "服务器凭据和操作记录仅保存在当前设备。", R.color.success)); LinearLayout card = settingsCard(); card.addView(settingsRow(R.drawable.ic_security, "凭据加密", "Android Keystore · AES-GCM", R.color.success)); card.addView(settingsDivider()); card.addView(settingsRow(R.drawable.ic_block, "不采集", "VEID、IP、hostname、API Key 与密码", R.color.primary)); card.addView(settingsDivider()); card.addView(settingsRow(R.drawable.ic_lock, "敏感页面", "一次性密码与高风险结果禁止截图", R.color.warning)); content.addView(card);
        Button clear = pageButton("清除本机操作记录", false); clear.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("清除操作记录").setMessage("将永久删除本机保存的全部操作记录。").setNegativeButton(R.string.cancel, null).setPositiveButton("清除", (d, w) -> { activityLog.clear(); logStore.save(activityLog); Toast.makeText(this, "操作记录已清除", Toast.LENGTH_SHORT).show(); showSecurityPage(); }).show()); content.addView(clear);
    }

    private void showCapabilitiesPage() {
        subPage("功能范围", this::showSettings); LinearLayout supported = settingsCard(); supported.addView(settingsRow(R.drawable.ic_check, "原生支持", "状态、监控、电源、快照、备份、网络与系统", R.color.success)); supported.addView(settingsDivider()); supported.addView(settingsRow(R.drawable.ic_link, "API 连接", "api.64clouds.com · 仅 HTTPS POST", R.color.primary)); supported.addView(settingsDivider()); supported.addView(settingsRow(R.drawable.ic_block, "不包含网页", "无 WebView、Cookie 或网页登录", R.color.success)); content.addView(supported); content.addView(infoCard("不支持的商业服务", "购买、续费、付款、账户资料和工单不属于 KiwiVM API 能力。", R.color.warning));
    }

    private void showHelpPage() {
        subPage("帮助", this::showSettings); content.addView(infoCard("获取 VEID 与 API Key", "进入 KiwiVM 控制面板的 API 页面，复制对应服务器的两项凭据。", R.color.primary)); LinearLayout faq = settingsCard(); faq.addView(value("凭据无效", "在服务器详情进入“本机凭据”，更新后重新验证。")); faq.addView(settingsDivider()); faq.addView(value("迁移不可用", "当前实例、套餐或机房可能没有可迁移位置。")); faq.addView(settingsDivider()); faq.addView(value("操作结果未知", "不要重复提交，返回服务器详情刷新远端状态。")); content.addView(faq);
    }

    private void showAboutPage() {
        subPage("关于", this::showSettings); LinearLayout hero = heroCard(); TextView logo = text("K", 38, R.color.white); logo.setGravity(Gravity.CENTER); hero.addView(logo); TextView app = text("KiwiVM 移动控制台", 20, R.color.white); app.setTypeface(null, 1); app.setGravity(Gravity.CENTER); hero.addView(app); TextView version = text("版本 1.0 · 原生 Android", 13, R.color.hero_text); version.setGravity(Gravity.CENTER); hero.addView(version); content.addView(hero); content.addView(infoCard("产品说明", "通过 BandwagonHost KiwiVM API 安全管理 VPS，不包含网页登录或网页组件。", R.color.success));
    }

    private void toggleAppLock() {
        boolean enabled = settings.getBoolean("app_lock", false);
        if (enabled) { new AlertDialog.Builder(this).setTitle("关闭应用锁").setMessage("关闭后，进入 App 将不再验证设备凭据。").setNegativeButton(R.string.cancel, null).setPositiveButton("关闭", (d, w) -> { settings.edit().putBoolean("app_lock", false).apply(); showAppLockPage(); }).show(); return; }
        KeyguardManager manager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE); if (!manager.isDeviceSecure()) { Toast.makeText(this, "请先设置设备锁屏密码或生物识别", Toast.LENGTH_LONG).show(); return; }
        Intent intent = manager.createConfirmDeviceCredentialIntent("开启应用锁", "验证设备凭据后开启"); if (intent != null) startActivityForResult(intent, 701);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 701 && resultCode == RESULT_OK) { settings.edit().putBoolean("app_lock", true).apply(); showAppLockPage(); }
        if (requestCode == 702) { lockPromptActive = false; if (resultCode == RESULT_OK) authenticatedAt = System.currentTimeMillis(); else finish(); }
    }

    // 快照与备份字段展开为移动端信息卡，不直接展示 JSON。
    private void renderStorageCollection(JSONObject response, boolean backups) {
        List<StorageRecord> records = StorageRecord.parse(response, backups);
        if (records.isEmpty()) { content.addView(infoCard(backups ? "暂无自动备份" : "暂无快照", backups ? "当前服务器没有可显示的自动备份。" : "创建快照后会在此处显示详细信息。", R.color.text_secondary)); return; }
        content.addView(sectionLabel((backups ? "备份记录" : "快照记录") + " · " + records.size() + " 项"));
        for (int i = 0; i < records.size(); i++) addStorageCard(records.get(i), i + 1);
    }

    private void addStorageCard(StorageRecord record, int position) {
        LinearLayout card = settingsCard();
        LinearLayout header = new LinearLayout(this); header.setOrientation(LinearLayout.HORIZONTAL); header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout copy = new LinearLayout(this); copy.setOrientation(LinearLayout.VERTICAL); copy.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        TextView name = text(record.displayName(position), 16, R.color.text_primary); name.setTypeface(null, 1); copy.addView(name);
        copy.addView(text(record.backup ? "自动生成的只读备份" : "手动快照", 12, R.color.text_secondary)); header.addView(copy);
        TextView badge = text(record.retentionLabel(), 11, record.backup || record.sticky || record.purgesInSeconds < 0 ? R.color.success : R.color.warning); badge.setBackgroundResource(R.drawable.settings_badge); badge.setGravity(Gravity.CENTER); badge.setPadding(dp(9), dp(5), dp(9), dp(5)); header.addView(badge); card.addView(header);
        card.addView(storageDivider());
        addStorageField(card, "创建时间", formatTimestamp(record.timestampSeconds), false);
        addStorageField(card, "操作系统", dash(record.operatingSystem), false);
        addStorageField(card, "文件大小", bytes(record.sizeBytes), false);
        if (record.uncompressedBytes > 0) addStorageField(card, "原始大小", bytes(record.uncompressedBytes), false);
        addStorageField(card, "MD5 校验", dash(record.md5), true);
        if (record.backup) addStorageField(card, "备份 token", dash(record.token), true);
        else addStorageField(card, "快照文件", dash(record.fileName), true);
        if (!record.downloadLink.isBlank()) addStorageField(card, "安全下载地址", record.downloadLink, true);
        content.addView(card);
    }

    private void addStorageField(LinearLayout card, String label, String value, boolean selectable) {
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.VERTICAL); row.setPadding(0, dp(7), 0, dp(7));
        TextView heading = text(label, 11, R.color.text_secondary); TextView detail = text(value, 13, R.color.text_primary); detail.setPadding(0, dp(2), 0, 0); detail.setTextIsSelectable(selectable); row.addView(heading); row.addView(detail); card.addView(row);
    }

    private View storageDivider() { View line = new View(this); line.setBackgroundColor(getColor(R.color.card_border)); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(1)); p.setMargins(0, dp(12), 0, dp(6)); line.setLayoutParams(p); return line; }
    private static String formatTimestamp(long seconds) { if (seconds <= 0) return "时间未知"; return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(seconds * 1000)); }
    private static String usageRange(List<UsagePoint> points) { if (points.isEmpty()) return "暂无时间范围"; long first = points.get(0).timestamp, last = points.get(points.size() - 1).timestamp; if (first > 10_000_000_000L) { first /= 1000; last /= 1000; } String pattern = last - first > 365L * 86400 ? "yyyy-MM-dd HH:mm" : "MM-dd HH:mm"; SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.getDefault()); return format.format(new Date(first * 1000)) + " — " + format.format(new Date(last * 1000)) + " · " + points.size() + " 个采样点"; }
    private static String resetTime(ServerInfo info) { if (info == null || info.nextDataResetAt <= 0) return "—"; long seconds = info.nextDataResetAt > 10_000_000_000L ? info.nextDataResetAt / 1000L : info.nextDataResetAt; return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(seconds * 1000L)); }
    private void renderJsonSummary(JSONObject value, String heading) { LinearLayout card = settingsCard(); TextView title = text(heading, 16, R.color.text_primary); title.setTypeface(null, 1); card.addView(title); card.addView(text(friendlyValue(value), 12, R.color.text_secondary)); content.addView(card); }

    private static String friendlyResult(JSONObject value) { String message = value.optString("message", ""); if (!message.isBlank()) return KiwiApiClient.sanitize(message); String password = value.optString("password", ""); if (!password.isBlank()) return "新密码：" + password; return "服务器已接受请求。"; }
    private static String friendlyValue(Object value) { if (value == null || value == JSONObject.NULL) return "—"; try { if (value instanceof JSONObject o) return o.toString(2); if (value instanceof JSONArray a) return a.toString(2); } catch (Exception ignored) {} return String.valueOf(value); }

    // 视觉组件
    private void renderServerSkeleton() { content.addView(skeletonCard(new int[]{150, 300, 0, 0}, new int[]{28, 18, 72, 60})); content.addView(skeletonCard(new int[]{120, 0}, new int[]{18, 150})); content.addView(skeletonCard(new int[]{110, 0, 0, 0}, new int[]{18, 54, 54, 54})); }
    private void renderMonitoringSkeleton(LinearLayout host) { host.removeAllViews(); host.addView(skeletonCard(new int[]{120, 0, 0}, new int[]{20, 46, 46})); host.addView(skeletonCard(new int[]{0, 0, 0}, new int[]{44, 26, 260})); }
    private LinearLayout skeletonCard(int[] widths, int[] heights) { LinearLayout card = settingsCard(); for (int i = 0; i < heights.length; i++) { View block = new View(this); block.setBackgroundResource(R.drawable.skeleton_block); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(widths[i] <= 0 ? -1 : dp(widths[i]), dp(heights[i])); p.setMargins(0, i == 0 ? 0 : dp(10), 0, 0); block.setLayoutParams(p); card.addView(block); block.setAlpha(0.72f); block.animate().alpha(0.38f).setDuration(700).setStartDelay(i * 90L).start(); } return card; }
    private LinearLayout heroCard() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); v.setPadding(dp(20), dp(20), dp(20), dp(18)); v.setBackgroundResource(R.drawable.settings_hero); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(dp(12), dp(8), dp(12), dp(12)); v.setLayoutParams(p); return v; }
    private LinearLayout card() { LinearLayout v = settingsCard(); v.setClickable(true); v.setFocusable(true); return v; }
    private LinearLayout settingsCard() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); v.setPadding(dp(18), dp(14), dp(18), dp(14)); v.setBackgroundResource(R.drawable.native_card); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(dp(12), dp(4), dp(12), dp(8)); v.setLayoutParams(p); return v; }
    private LinearLayout form() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); v.setPadding(dp(24), dp(8), dp(24), dp(8)); return v; }
    private LinearLayout infoCard(String heading, String detail, int color) { LinearLayout card = settingsCard(); TextView h = text(heading, 15, color); h.setTypeface(null, 1); card.addView(h); TextView d = text(detail, 13, R.color.text_secondary); d.setPadding(0, dp(5), 0, 0); card.addView(d); return card; }
    private LinearLayout errorCard(String heading, String detail, Runnable retry) { LinearLayout card = infoCard(heading, detail, R.color.error); Button button = secondaryButton("重试"); button.setOnClickListener(v -> retry.run()); card.addView(button); return card; }
    private void replaceWithPageError(View old, String heading, String detail, Runnable retry) { content.removeView(old); content.addView(errorCard(heading, detail, retry)); }
    private TextView loadingBlock(String message) { TextView v = text(message, 14, R.color.text_secondary); v.setGravity(Gravity.CENTER); v.setPadding(dp(20), dp(50), dp(20), dp(50)); return v; }
    private TextView fieldLabel(String label) { TextView v = text(label, 12, R.color.text_secondary); v.setTypeface(null, 1); v.setPadding(0, dp(12), 0, 0); return v; }
    private EditText field(String hint, boolean password) { EditText e = new EditText(this); e.setHint(hint); e.setSingleLine(true); e.setTextSize(16); e.setPadding(0, dp(10), 0, dp(10)); if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD); return e; }
    private TextView value(String label, String value) { TextView v = text(label + "\n" + value, 15, R.color.text_primary); v.setPadding(0, dp(9), 0, dp(9)); return v; }
    private TextView sectionLabel(String label) { TextView v = text(label, 13, R.color.text_secondary); v.setTypeface(null, 1); v.setPadding(dp(18), dp(12), dp(18), dp(5)); return v; }
    private View settingsDivider() { View line = new View(this); line.setBackgroundColor(getColor(R.color.card_border)); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(1)); p.setMargins(dp(48), dp(10), 0, dp(10)); line.setLayoutParams(p); return line; }
    private LinearLayout settingsRow(int icon, String label, String detail, int accent) { LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL); ImageView badge = new ImageView(this); badge.setImageResource(icon); badge.setColorFilter(getColor(accent)); badge.setScaleType(ImageView.ScaleType.CENTER_INSIDE); badge.setPadding(dp(8), dp(8), dp(8), dp(8)); badge.setBackgroundResource(R.drawable.settings_badge); LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(38), dp(38)); bp.setMargins(0, 0, dp(12), 0); badge.setLayoutParams(bp); row.addView(badge); LinearLayout copy = new LinearLayout(this); copy.setOrientation(LinearLayout.VERTICAL); copy.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1)); TextView h = text(label, 15, R.color.text_primary); h.setTypeface(null, 1); copy.addView(h); copy.addView(text(detail, 12, R.color.text_secondary)); row.addView(copy); return row; }
    private LinearLayout navRow(int icon, String label, String detail, int accent, Runnable action) { LinearLayout row = settingsRow(icon, label, detail, accent); ImageView arrow = new ImageView(this); arrow.setImageResource(R.drawable.ic_chevron_right); arrow.setColorFilter(getColor(R.color.text_secondary)); arrow.setPadding(dp(5), dp(5), 0, dp(5)); arrow.setLayoutParams(new LinearLayout.LayoutParams(dp(24), dp(32))); row.addView(arrow); row.setPadding(0, dp(3), 0, dp(3)); row.setClickable(true); row.setFocusable(true); setSafeClickListener(row, v -> action.run()); return row; }
    private LinearLayout heroMetric(String label, String value) { LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setGravity(Gravity.CENTER); box.setLayoutParams(new LinearLayout.LayoutParams(0, dp(56), 1)); TextView number = text(value, 13, R.color.white); applyUsedAmountColor(number, value); number.setTypeface(null, 1); number.setGravity(Gravity.CENTER); number.setSingleLine(true); TextView caption = text(label, 11, R.color.hero_text); caption.setGravity(Gravity.CENTER); box.addView(number); box.addView(caption); return box; }
    private void applyUsedAmountColor(TextView view, String value) { int slash = value.indexOf('/'); if (slash <= 0) return; int end = slash; while (end > 0 && Character.isWhitespace(value.charAt(end - 1))) end--; SpannableString styled = new SpannableString(value); styled.setSpan(new ForegroundColorSpan(getColor(R.color.usage_highlight)), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); view.setText(styled); }
    private TextView text(String value, int sp, int color) { TextView v = new TextView(this); v.setText(value); v.setTextSize(sp); v.setTextColor(getColor(color)); v.setLineSpacing(0, 1.15f); return v; }
    private Button primaryButton(String label) { Button b = new SafeButton(this); b.setText(label); b.setAllCaps(false); b.setTextColor(Color.WHITE); b.setBackgroundResource(R.drawable.fresh_primary_button); b.setMinHeight(dp(48)); return b; }
    private Button secondaryButton(String label) { Button b = new SafeButton(this); b.setText(label); b.setAllCaps(false); b.setTextColor(getColor(R.color.fresh_primary_dark)); b.setBackgroundResource(R.drawable.fresh_secondary_button); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(46)); p.setMargins(0, dp(12), 0, 0); b.setLayoutParams(p); return b; }
    private Button pageButton(String label, boolean primary) { Button b = new SafeButton(this); b.setText(label); b.setAllCaps(false); b.setTextColor(primary ? Color.WHITE : getColor(R.color.error)); b.setBackgroundResource(primary ? R.drawable.fresh_primary_button : R.drawable.settings_danger_button); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(52)); p.setMargins(dp(16), dp(10), dp(16), dp(18)); b.setLayoutParams(p); return b; }
    private Button smallButton(String label) { Button b = new SafeButton(this); b.setText(label); b.setAllCaps(false); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1); p.setMargins(dp(3), dp(2), dp(3), dp(2)); b.setLayoutParams(p); return b; }
    private Button segmentButton(String label, boolean selected) { Button b = new SafeButton(this); b.setText(label); b.setAllCaps(false); b.setTextSize(13); b.setTextColor(selected ? Color.WHITE : getColor(R.color.fresh_primary_dark)); b.setBackgroundResource(selected ? R.drawable.fresh_primary_button : R.drawable.fresh_secondary_button); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1); p.setMargins(dp(3), 0, dp(3), 0); b.setLayoutParams(p); return b; }
    private void setSafeClickListener(View view, View.OnClickListener listener) { final long[] last = {0}; view.setOnClickListener(v -> { long now = SystemClock.elapsedRealtime(); if (now - last[0] < 550) return; last[0] = now; v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); listener.onClick(v); }); }
    private void setButtonBusy(Button button, boolean busy, String label) { button.setEnabled(!busy); button.setAlpha(busy ? 0.72f : 1f); button.setText(busy ? label + "…" : label); if (busy) { Drawable spinner = new ProgressBar(this).getIndeterminateDrawable().mutate(); spinner.setTint(button.getCurrentTextColor()); spinner.setBounds(0, 0, dp(18), dp(18)); button.setCompoundDrawablePadding(dp(8)); button.setCompoundDrawables(spinner, null, null, null); } else button.setCompoundDrawables(null, null, null, null); }

    private static final class SafeButton extends Button {
        private long lastClickAt;
        SafeButton(Context context) { super(context); }
        @Override public boolean performClick() { long now = SystemClock.elapsedRealtime(); if (now - lastClickAt < 550) return false; lastClickAt = now; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); return super.performClick(); }
    }
    private LinearLayout powerButton(String label, int icon, int color, int background) { LinearLayout button = new LinearLayout(this); button.setOrientation(LinearLayout.HORIZONTAL); button.setGravity(Gravity.CENTER); button.setBackgroundResource(background); button.setClickable(true); button.setFocusable(true); button.setContentDescription(label); LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(0, dp(48), 1); outer.setMargins(dp(3), dp(2), dp(3), dp(2)); button.setLayoutParams(outer); ImageView image = new ImageView(this); image.setImageResource(icon); image.setColorFilter(getColor(color)); image.setScaleType(ImageView.ScaleType.CENTER_INSIDE); image.setLayoutParams(new LinearLayout.LayoutParams(dp(21), dp(21))); button.addView(image); TextView caption = text(label, 15, color); caption.setTypeface(null, Typeface.BOLD); LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-2, -2); textParams.setMargins(dp(7), 0, 0, 0); caption.setLayoutParams(textParams); button.addView(caption); return button; }

    private void scheduleRefresh(ServerCredential server) { content.postDelayed(() -> refreshOne(server), 2500); content.postDelayed(() -> refreshOne(server), 7000); }
    private void refreshOne(ServerCredential server) { api.getServiceInfo(server, new KiwiApiClient.Callback<>() { @Override public void onSuccess(ServerInfo value) { runOnUiThread(() -> cache.put(server.id, value)); } @Override public void onError(KiwiApiClient.ApiError error) {} }); }
    private void persist() { try { store.save(servers); } catch (Exception e) { Toast.makeText(this, "安全存储失败，未保存更改", Toast.LENGTH_LONG).show(); } }
    private void log(ServerCredential server, String message) { activityLog.add(0, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date()) + "  " + displayName(server, cache.get(server.id)) + " · " + KiwiApiClient.sanitize(message)); logStore.save(activityLog); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String dash(String value) { return value == null || value.isBlank() ? "—" : value; }
    private static String displayName(ServerCredential c, ServerInfo i) { if (!c.name.isBlank()) return c.name; if (i != null && !i.hostname.isBlank()) return i.hostname; return "VPS " + c.veid; }
    private static String stateLine(ServerInfo info) { if (info == null) return "状态未知 · 等待刷新"; return switch (info.state) { case ONLINE -> "● 在线"; case OFFLINE -> "○ 离线"; case SUSPENDED -> "! 已暂停"; case UNKNOWN -> "? 状态未知"; }; }
    private int stateColor(ServerInfo info) { if (info == null) return R.color.text_secondary; return switch (info.state) { case ONLINE -> R.color.success; case SUSPENDED -> R.color.warning; case OFFLINE, UNKNOWN -> R.color.text_secondary; }; }
    private static String detailLine(ServerInfo info) { if (info == null) return "尚无缓存数据"; String line = dash(info.ipAddress) + "  ·  " + dash(info.location); if (info.planBytes > 0) line += "\n流量 " + bytes(info.usedBytes) + " / " + bytes(info.planBytes); return line; }
    private static String heroTrafficUsage(ServerInfo info) { return info == null || info.planBytes <= 0 ? "—" : bytes(info.usedBytes) + " / " + bytes(info.planBytes); }
    private static String heroMemoryUsage(ServerInfo info) { if (info == null || info.memoryBytes <= 0) return "—"; long used = info.usedMemoryBytes(); return (used < 0 ? "—" : bytesIncludingZero(used)) + " / " + bytes(info.memoryBytes); }
    private static String heroDiskUsage(ServerInfo info) { if (info == null || info.diskBytes <= 0) return "—"; return info.usedDiskBytes > 0 ? bytes(info.usedDiskBytes) + " / " + bytes(info.diskBytes) : bytes(info.diskBytes); }
    private static String heroSwapUsage(ServerInfo info) { if (info == null || info.swapBytes < 0) return "—"; if (info.swapBytes == 0) return "未配置"; long used = info.usedSwapBytes(); return (used < 0 ? "—" : bytesIncludingZero(used)) + " / " + bytes(info.swapBytes); }
    private static String throttleStateLabel(int state) { return state < 0 ? "未知" : state == 1 ? "正在限速" : "正常"; }
    private int throttleColor(int state) { return state == 1 ? R.color.error : state == 0 ? R.color.success : R.color.text_secondary; }
    private int complianceColor(ServerInfo info) { return info != null && (info.policyViolation || info.suspended) ? R.color.error : R.color.success; }
    private static String abuseUsage(ServerInfo info) { if (info == null) return "—"; return info.maxAbusePoints > 0 ? info.totalAbusePoints + " / " + info.maxAbusePoints + " 分" : info.totalAbusePoints + " 分"; }
    private int abuseColor(ServerInfo info) { if (info == null) return R.color.text_secondary; if (info.maxAbusePoints > 0 && info.totalAbusePoints >= info.maxAbusePoints) return R.color.error; return info.totalAbusePoints > 0 ? R.color.warning : R.color.success; }
    private static String usage(ServerInfo info) { return info == null || info.planBytes <= 0 ? "—" : bytes(info.usedBytes) + " / " + bytes(info.planBytes) + String.format(Locale.US, "（%.0f%%）", Math.min(100d, info.usedBytes * 100d / info.planBytes)); }
    private static String bytes(long value) { if (value <= 0) return "—"; String[] units = {"B", "KB", "MB", "GB", "TB"}; double amount = value; int i = 0; while (amount >= 1024 && i < units.length - 1) { amount /= 1024; i++; } return String.format(Locale.US, amount >= 10 ? "%.0f %s" : "%.1f %s", amount, units[i]); }
    private static String bytesIncludingZero(long value) { return value == 0 ? "0 MB" : bytes(value); }

    @Override protected void onDestroy() { api.shutdown(); super.onDestroy(); }
}
