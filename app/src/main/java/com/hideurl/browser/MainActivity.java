package com.hideurl.browser;

import android.animation.AnimatorInflater;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.Editable;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.WebResourceResponse;
import android.widget.Switch;
import android.widget.SeekBar;
import java.util.Locale;
import java.util.function.IntConsumer;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONException;

public class MainActivity extends Activity {
    private LinearLayout controls;
    private Appearance palette;
    private final ArrayList<View> themedButtons = new ArrayList<>();
    private LinearLayout arrows;
    private View divider;
    private static final String[] FONT_NAMES = {"ค่าเริ่มต้น", "Serif", "Monospace"};
    private static final String[] FONT_FAMILIES = {"sans-serif", "serif", "monospace"};
    private static final int WALLPAPER_REQUEST = 1;
    private static final int THEME_PHOTO_REQUEST = 2;

    private UpdateChecker updates;
    private WebUpload uploads;
    private LinkShortcut shortcuts;
    private MusicPanel music;
    private GoogleAccountPanel account;
    private View musicHeart;
    private RequestFilter filter;
    private ReadingPosition reading;
    private static final int EXPORT_LINKS = 30, IMPORT_LINKS = 31;
    private SharedPreferences settings;
    private FrameLayout root;
    private FrameLayout home;
    private FrameLayout browser;
    private ImageView wallpaper;
    private View shade;
    private LinearLayout browserBar;
    private EditText urlInput;
    private TextView saveButton, tabButton;
    private int tab = 1;
    private final java.util.Map<Integer, WebView> pages = new java.util.LinkedHashMap<>(8, .75f, true);
    private final java.util.Map<Integer, Bundle> suspendedPages = new java.util.HashMap<>();
    private final java.util.Map<Integer, ReadingPosition> positions = new java.util.HashMap<>();
    private boolean multipleProfiles;

    private String latestKey(int number) { return number == 1 ? "latest" : "latest_tab_" + number; }
    private WebView web;
    private View back;
    private View forward;
    private boolean choosingWallpaper;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        TapSound.prepare(this);
        getSplashScreen().setOnExitAnimationListener(splash -> {
            if (!ValueAnimator.areAnimatorsEnabled()) {
                splash.remove();
                return;
            }
            View cloud = splash.getIconView();
            if (cloud != null) {
                cloud.animate().scaleX(1.12f).scaleY(1.12f).translationY(-dp(8))
                        .setDuration(200).start();
            }
            splash.animate().alpha(0f).setDuration(220).withEndAction(splash::remove).start();
        });
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        updates = new UpdateChecker(this, screen);
        settings = getSharedPreferences("browser", MODE_PRIVATE);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        screen.addView(root, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(screen);
        getWindow().getInsetsController().setSystemBarsBehavior(
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());

        choosingWallpaper = state != null && state.getBoolean("choosingWallpaper");
        uploads = new WebUpload(this);
        shortcuts = new LinkShortcut(this);
        if (state != null) {
            shortcuts.pendingUrl = state.getString("shortcutPhoto");
            shortcuts.pendingName = state.getString("shortcutName");
        }
        filter = new RequestFilter(settings, getResources());
        account = new GoogleAccountPanel(this, (list, video) -> music.openPlaylist(list, video));
        music = new MusicPanel(this, root, filter, uploads, this::updateMusicHeart, account::connectYoutube);
        multipleProfiles = androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE);
        removeRetiredProfiles();
        int requestedTab = state == null ? settings.getInt("active_tab", 1) : state.getInt("active_tab", 1);
        int launchTab = state == null ? shortcutTab(getIntent()) : 0;
        if (launchTab != 0) requestedTab = launchTab;
        if (multipleProfiles && tabNumbers().contains(requestedTab)) tab = requestedTab;
        if (launchTab == tab) settings.edit().putInt("active_tab", tab).apply();
        buildHome();
        ServiceWorkerController.getInstance().setServiceWorkerClient(new WorkerFilter(filter));
        buildBrowser();
        String latest = settings.getString(latestKey(tab), "");
        Bundle webState = state == null || requestedTab != tab ? null : state.getBundle("web");
        String shortcut = state == null ? shortcutUrl(getIntent()) : null;
        if (launchTab != 0 && !tabNumbers().contains(launchTab)) {
            showPage(false);
            Toast.makeText(this, "แท็บนี้ถูกลบแล้ว", Toast.LENGTH_SHORT).show();
        } else if (launchTab > 1 && !multipleProfiles) {
            showPage(false);
            Toast.makeText(this, "กรุณาอัปเดต Android System WebView เพื่อเปิดแท็บนี้", Toast.LENGTH_LONG).show();
        } else if (shortcut != null) open(shortcut);
        else if (webState != null && web.restoreState(webState) != null) {
            showPage(state.getBoolean("browsing"));
        } else if (!latest.isEmpty()) {
            open(latest);
        } else {
            showPage(false);
        }
        if (state != null) music.restore(state);
        account.welcome(!latest.isEmpty() || settings.contains("saved"));
    }

    private int shortcutTab(Intent intent) {
        return LinkShortcut.OPEN_TAB.equals(intent.getAction()) ? LinkShortcut.tabNumber(intent.getDataString()) : 0;
    }

    private String shortcutUrl(Intent intent) {
        Uri uri = intent.getData();
        return LinkShortcut.OPEN.equals(intent.getAction()) && uri != null && isWebUrl(uri) &&
                !TextUtils.isEmpty(uri.getHost()) ? uri.toString() : null;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int target = shortcutTab(intent);
        if (target != 0) {
            if (!tabNumbers().contains(target)) {
                Toast.makeText(this, "แท็บนี้ถูกลบแล้ว", Toast.LENGTH_SHORT).show();
                return;
            }
            if (target > 1 && !multipleProfiles) {
                Toast.makeText(this, "กรุณาอัปเดต Android System WebView เพื่อเปิดแท็บนี้", Toast.LENGTH_LONG).show();
                return;
            }
            if (music.visible()) music.minimize();
            if (target != tab) switchTab(target);
            else showPage(web.getUrl() != null);
            return;
        }
        String url = shortcutUrl(intent);
        if (url != null) {
            if (music.visible()) music.minimize();
            open(url);
        }
    }

    private void buildHome() {
        home = new FrameLayout(this);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));

        wallpaper = new ImageView(this);
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        home.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));
        shade = new View(this);
        home.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        applyWallpaper();

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        applyHomeTheme();
        controls.setElevation(dp(4));
        controls.setPadding(dp(14), dp(14), dp(14), dp(14));
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(dp(264), -2, Gravity.CENTER);
        home.addView(controls, placement);
        controls.setTranslationY(dp(38));

        urlInput = new EditText(this);
        urlInput.setSingleLine();
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlInput.setTextSize(22);
        urlInput.setHint("Url..");
        styleInput();
        urlInput.setPadding(dp(18), 0, dp(18), 0);
        controls.addView(urlInput, new LinearLayout.LayoutParams(-1, dp(66)));
        urlInput.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_GO) return false;
            openInput();
            return true;
        });

        LinearLayout buttons = new LinearLayout(this);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.topMargin = dp(6);
        controls.addView(buttons, row);

        saveButton = new TextView(this);
        saveButton.setText("SAVE");
        saveButton.setTextColor(palette.accent);
        saveButton.setTextSize(18);
        saveButton.setGravity(Gravity.CENTER);
        styleButton(saveButton);
        TapSound.bind(saveButton, this::saveUrl);
        buttons.addView(saveButton, new LinearLayout.LayoutParams(dp(72), dp(48)));
        addIcon(buttons, "cloud", "เว็บไซต์ที่บันทึกไว้", 48, 8, () -> showSaved());
        addIcon(buttons, "settings", "ตั้งค่า", 48, 8, () -> showSettings());

        LinearLayout launch = new LinearLayout(this);
        LinearLayout.LayoutParams launchRow = new LinearLayout.LayoutParams(-1, -2);
        launchRow.topMargin = dp(4);
        controls.addView(launch, launchRow);
        addIcon(launch, "play", "เปิดเว็บไซต์", 56, 0, () -> openInput());
        addIcon(launch, "music", "เพลงพื้นหลัง", 48, 8, music::choose);
        tabButton = new TextView(this);
        tabButton.setText(shortcuts.tabName(tab));
        tabButton.setTextColor(palette.accent);
        tabButton.setSingleLine();
        tabButton.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tabButton.setGravity(Gravity.CENTER);
        styleButton(tabButton);
        TapSound.bind(tabButton, this::chooseTab);
        LinearLayout.LayoutParams tabSize = new LinearLayout.LayoutParams(dp(68), dp(48));
        tabSize.leftMargin = dp(8);
        launch.addView(tabButton, tabSize);
        applyFont();
        home.setFocusableInTouchMode(true);
        home.requestFocus();
    }

    private void buildBrowser() {
        browser = new FrameLayout(this);
        browser.setBackground(rounded(Color.WHITE, 14));
        browser.setClipToOutline(true);
        FrameLayout.LayoutParams panel = new FrameLayout.LayoutParams(-1, -1);
        panel.setMargins(dp(8), dp(8), dp(8), dp(8));
        browser.setVisibility(View.GONE);
        root.addView(browser, panel);

        createTab(tab);

        browserBar = new LinearLayout(this);
        browserBar.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams toolbar = new FrameLayout.LayoutParams(-2, dp(56),
                Gravity.BOTTOM | Gravity.LEFT);
        toolbar.leftMargin = dp(6);
        browser.addView(browserBar, toolbar);
        View cloud = addIcon(browserBar, "cloud", "เมฆ · แตะเพื่อซ่อนหรือแสดงลูกศร แตะสองครั้งกลับหน้าหลัก กดค้างแล้วลากเพื่อย้าย", 48, 0, this::toggleArrows);
        cloud.setOnLongClickListener(v -> { showPageMenu(); return true; });
        bindCloudGestures(cloud);
        arrows = new LinearLayout(this);
        arrowsShown = settings.getBoolean("showArrows", true);
        arrows.setVisibility(arrowsShown ? View.VISIBLE : View.GONE);
        arrows.setAlpha(arrowsShown ? 1f : 0f);
        arrows.setGravity(Gravity.CENTER_VERTICAL);
        arrows.setBackground(rounded(palette.surface, 24));
        LinearLayout.LayoutParams arrowsPlacement = new LinearLayout.LayoutParams(-2, dp(48));
        arrowsPlacement.leftMargin = dp(4);
        browserBar.addView(arrows, arrowsPlacement);
        back = addIcon(arrows, "back", "ย้อนกลับ", 48, 0, () -> {
            if (web.canGoBack()) {
                nudge(back, -1);
                web.goBack();
            }
        });
        divider = new View(this);
        divider.setBackground(rounded(palette.line, 1));
        arrows.addView(divider, new LinearLayout.LayoutParams(dp(2), dp(23)));
        forward = addIcon(arrows, "forward", "ไปข้างหน้า", 48, 0, () -> {
            if (web.canGoForward()) {
                nudge(forward, 1);
                web.goForward();
            }
        });
        LinearLayout musicDock = new LinearLayout(this);
        FrameLayout.LayoutParams dock = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        dock.setMargins(0, 0, dp(6), dp(4));
        browser.addView(musicDock, dock);
        musicHeart = addIcon(musicDock, "heart", "เปิดพรีวิวเพลง", 48, 0, music::preview);
        updateMusicHeart();
    }

    private boolean arrowsShown;

    private void toggleArrows() { setArrowsShown(!arrowsShown); }

    private void setArrowsShown(boolean show) {
        arrowsShown = show;
        settings.edit().putBoolean("showArrows", show).apply();
        arrows.animate().cancel();
        arrows.setImportantForAccessibility(show ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        updateNavigation();
        float target = show ? 1f : 0f;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            arrows.setAlpha(target);
            arrows.setVisibility(show ? View.VISIBLE : View.GONE);
            return;
        }
        arrows.setVisibility(View.VISIBLE);
        long duration = Math.max(1, Math.round(420 * Math.abs(target - arrows.getAlpha())));
        arrows.animate().alpha(target).setStartDelay(0).setDuration(duration)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> { if (!arrowsShown) arrows.setVisibility(View.GONE); }).start();
    }

    private void createTab(int number) {
        web = new WebView(this);
        if (number > 1) androidx.webkit.WebViewCompat.setProfile(web, "veil_tab_" + number);
        WebDownloads.attach(this, web);
        pages.put(number, web);
        ReadingPosition reading = new ReadingPosition(web, getSharedPreferences(
                number == 1 ? "reading_positions" : "reading_positions_" + number, MODE_PRIVATE));
        positions.put(number, reading);
        this.reading = reading;
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        applyZoom();
        filter.configure(web);
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, android.webkit.ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (view != web) { callback.onReceiveValue(null); return true; }
                return uploads.choose(view, callback, params);
            }
        });
        if (number > 1) {
            androidx.webkit.WebViewCompat.getProfile(web).getServiceWorkerController()
                    .setServiceWorkerClient(new WorkerFilter(filter));
        }
        web.setWebViewClient(filter.new Client() {

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                super.onPageStarted(view, url, icon);
                reading.start(url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isWebUrl(request.getUrl());
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
                reading.navigate(url);
                remember(number, url);
                updateNavigation();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url.equals(view.getUrl())) { reading.navigate(url); reading.restore(); }
                updateNavigation();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) updateNavigation();
            }
        });
        FrameLayout.LayoutParams viewport = new FrameLayout.LayoutParams(-1, -1);
        browser.addView(web, 0, viewport);

    }

    private void chooseTab() {
        Sheets sheet = new Sheets(this, "เลือกแท็บ");
        if (!multipleProfiles) sheet.row(sheet.label("อัปเดต Android System WebView เพื่อใช้แท็บแยกบัญชีเพิ่มเติม", 15, false));
        if (multipleProfiles) sheet.row(sheet.action("เพิ่มแท็บ", () -> {
            int added = addTab();
            if (added == 0) return;
            sheet.dialog.dismiss();
            switchTab(added);
        }));
        for (int i : tabNumbers()) {
            final int number = i;
            String name = shortcuts.tabName(i);
            String title = name.equals("แท็บ " + i) ? name : i + " · " + name;
            TextView choice = sheet.action(title + (i == tab ? " · กำลังใช้งาน" : ""), () -> {
                sheet.dialog.dismiss();
                if (number != tab) switchTab(number);
            });
            choice.setEnabled(i == 1 || multipleProfiles);
            LinearLayout row = new LinearLayout(this);
            row.addView(choice, new LinearLayout.LayoutParams(0, -2, 1));
            TextView options = sheet.action("⋮", () -> {
                sheet.dialog.dismiss();
                editTab(number);
            });
            options.setContentDescription("จัดการแท็บ " + i);
            options.setEnabled(choice.isEnabled());
            row.addView(options);
            sheet.row(row);
        }
        sheet.dialog.show();
    }

    private void editTab(int number) {
        Sheets sheet = new Sheets(this, "จัดการแท็บ " + number, true);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setContentDescription("ชื่อแท็บ");
        input.setTextColor(sheet.theme.ink);
        input.setText(shortcuts.tabName(number));
        input.setSelectAllOnFocus(true);
        sheet.row(sheet.label("ชื่อแท็บ", 15, true));
        sheet.row(input);
        sheet.row(sheet.action("บันทึกชื่อแท็บ", () -> {
            if (!saveTabName(number, input)) return;
            sheet.dialog.dismiss();
            chooseTab();
        }));
        sheet.row(sheet.action("สร้างหรือแก้ไขทางลัดบนหน้าจอหลัก", () -> {
            if (!saveTabName(number, input)) return;
            sheet.dialog.dismiss();
            shortcuts.menu("veil-tab:" + number);
        }));
        if (number != 1) sheet.row(sheet.action("ลบแท็บ", () -> {
            sheet.dialog.dismiss();
            Sheets confirm = new Sheets(this, "ลบ " + shortcuts.tabName(number) + "?", true);
            confirm.row(confirm.label("ข้อมูลเว็บและการเข้าสู่ระบบของแท็บนี้จะถูกลบ ทางลัดเดิมจะหยุดทำงาน", 15, false));
            confirm.row(confirm.action("ยกเลิก", confirm.dialog::dismiss));
            confirm.row(confirm.action("ยืนยันลบแท็บ", () -> {
                confirm.dialog.dismiss();
                deleteTab(number);
                chooseTab();
            }));
            confirm.dialog.show();
        }));
        sheet.dialog.show();
    }

    private java.util.SortedSet<Integer> tabNumbers() {
        java.util.SortedSet<Integer> numbers = new java.util.TreeSet<>();
        for (String id : settings.getString("tab_ids", "1,2,3,4,5,6,7,8,9").split(",")) {
            numbers.add(Integer.parseInt(id));
        }
        return numbers;
    }

    private int addTab() {
        java.util.SortedSet<Integer> numbers = tabNumbers();
        int last = Math.max(numbers.last(), settings.getInt("last_tab_id", 9));
        if (last == Integer.MAX_VALUE) return 0;
        int added = last + 1;
        numbers.add(added);
        settings.edit().putString("tab_ids", android.text.TextUtils.join(",", numbers))
                .putInt("last_tab_id", added).apply();
        return added;
    }

    private void deleteTab(int number) {
        java.util.SortedSet<Integer> numbers = tabNumbers();
        if (number == 1 || !numbers.remove(number)) return;
        if (tab == number) switchTab(1);
        disposeTab(number);
        suspendedPages.remove(number);
        java.util.Set<String> retired = new java.util.HashSet<>(settings.getStringSet("retired_profiles", java.util.Collections.emptySet()));
        retired.add("veil_tab_" + number);
        settings.edit().putString("tab_ids", android.text.TextUtils.join(",", numbers))
                .putStringSet("retired_profiles", retired).remove(latestKey(number)).remove("tab_name_" + number).apply();
        deleteSharedPreferences("reading_positions_" + number);
        getSystemService(android.content.pm.ShortcutManager.class).disableShortcuts(
                java.util.Collections.singletonList("tab-" + number), "แท็บนี้ถูกลบแล้ว");
        removeRetiredProfiles();
    }

    private void removeRetiredProfiles() {
        if (!multipleProfiles) return;
        java.util.Set<String> pending = new java.util.HashSet<>(settings.getStringSet("retired_profiles", java.util.Collections.emptySet()));
        if (pending.isEmpty()) return;
        androidx.webkit.ProfileStore store = androidx.webkit.ProfileStore.getInstance();
        pending.removeIf(name -> {
            try {
                store.deleteProfile(name);
                return true;
            } catch (IllegalStateException loadedInThisProcess) {
                return false; // Retry on the next cold start, before opening any tab.
            }
        });
        settings.edit().putStringSet("retired_profiles", pending).apply();
    }

    private void disposeTab(int number) {
        WebView page = pages.remove(number);
        if (page == null) return;
        positions.remove(number).close();
        uploads.detach(page);
        page.setWebViewClient(new android.webkit.WebViewClient());
        browser.removeView(page);
        page.destroy();
    }

    private boolean saveTabName(int number, EditText input) {
        String name = input.getText().toString().trim();
        if (name.isEmpty()) {
            input.setError("กรุณาใส่ชื่อแท็บ");
            return false;
        }
        settings.edit().putString("tab_name_" + number, name).apply();
        if (tab == number) tabButton.setText(name);
        return true;
    }

    private void switchTab(int number) {
        reading.flush();
        uploads.detach(web);
        web.onPause();
        web.setVisibility(View.GONE);
        tab = number;
        settings.edit().putInt("active_tab", tab).apply();
        tabButton.setText(shortcuts.tabName(tab));
        urlInput.setText("");
        if (pages.get(tab) == null) {
            // Keep inactive account storage on disk without retaining a renderer for every tab.
            if (pages.size() >= 6) {
                int oldest = pages.keySet().iterator().next();
                Bundle history = new Bundle();
                if (pages.get(oldest).saveState(history) != null) suspendedPages.put(oldest, history);
                disposeTab(oldest);
            }
            createTab(tab);
            Bundle history = suspendedPages.remove(tab);
            if (history != null && web.restoreState(history) != null) {
                showPage(web.getUrl() != null);
                return;
            }
            String latest = settings.getString(latestKey(tab), "");
            if (latest.isEmpty()) showPage(false);
            else open(latest);
        } else {
            web = pages.get(tab);
            reading = positions.get(tab);
            web.setVisibility(View.VISIBLE);
            web.onResume();
            filter.configure(web);
            applyZoom();
            showPage(web.getUrl() != null);
        }
    }

    private void showPageMenu() {
        String url = web.getUrl();
        if (url == null || !isWebUrl(Uri.parse(url))) return;
        String title = web.getTitle();
        Sheets sheet = new Sheets(this, "หน้านี้");
        sheet.row(sheet.action("สลับแท็บ · " + shortcuts.tabName(tab), () -> { sheet.dialog.dismiss(); chooseTab(); }));
        sheet.row(sheet.action("กลับหน้าหลัก", () -> { sheet.dialog.dismiss(); showPage(false); }));
        sheet.row(sheet.action("บันทึกหน้านี้", () -> {
            sheet.dialog.dismiss();
            bookmark(url, title);
        }));
        Uri driveLink = WebDownloads.driveDownload(Uri.parse(url));
        sheet.row(sheet.action(driveLink == null ? "ดาวน์โหลดไฟล์จากลิงก์นี้" : "ดาวน์โหลดไฟล์จาก Google Drive", () -> {
            sheet.dialog.dismiss();
            if (!WebDownloads.enabled(this)) return;
            if (driveLink != null) web.loadUrl(driveLink.toString());
            else WebDownloads.request(this, web, url, web.getSettings().getUserAgentString(), null, null);
        }));
        sheet.row(sheet.action("การป้องกันรายเว็บ", () -> {
            sheet.dialog.dismiss();
            filter.panel(this, RequestFilter.host(url), () -> {
                filter.configure(web);
                music.applyProtection();
                web.reload();
            });
        }));
        sheet.dialog.show();
    }

    private void bindCloudGestures(View cloud) {
        class CloudTouch extends android.view.GestureDetector.SimpleOnGestureListener implements View.OnTouchListener {
            final android.view.GestureDetector detector = new android.view.GestureDetector(MainActivity.this, this);
            final int slop = android.view.ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
            float fraction = settings.getFloat("browserBarHeight", 0f);
            float downY, start;
            boolean held, moved, beforeTap;
            long previousUp = -1;
            float tapX, tapY;
            final int tapSlop = android.view.ViewConfiguration.get(MainActivity.this).getScaledDoubleTapSlop();

            CloudTouch() { detector.setOnDoubleTapListener(null); }

            int travel() { return Math.max(0, browser.getHeight() - browserBar.getHeight()); }

            void position() { browserBar.setTranslationY(-fraction * travel()); }

            @Override public boolean onDown(android.view.MotionEvent e) {
                downY = e.getRawY();
                start = fraction;
                held = moved = false;
                return true;
            }

            @Override public boolean onSingleTapUp(android.view.MotionEvent e) {
                long gap = e.getDownTime() - previousUp;
                boolean second = previousUp >= 0 && gap >= 0
                        && gap <= android.view.ViewConfiguration.getDoubleTapTimeout()
                        && Math.hypot(e.getRawX() - tapX, e.getRawY() - tapY) <= tapSlop;
                if (second) {
                    previousUp = -1;
                    setArrowsShown(beforeTap);
                    TapSound.play(MainActivity.this);
                    showPage(false);
                } else {
                    previousUp = e.getEventTime();
                    tapX = e.getRawX();
                    tapY = e.getRawY();
                    beforeTap = arrowsShown;
                    cloud.performClick();
                }
                return true;
            }

            @Override public void onLongPress(android.view.MotionEvent e) {
                previousUp = -1;
                held = true;
                cloud.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            }

            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                int action = e.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) cloud.setPressed(true);
                detector.onTouchEvent(e);
                if (action == android.view.MotionEvent.ACTION_MOVE && held && travel() > 0) {
                    float delta = downY - e.getRawY();
                    if (Math.abs(delta) > slop) moved = true;
                    if (moved) {
                        fraction = Math.max(0f, Math.min(1f, start + delta / travel()));
                        position();
                    }
                }
                if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                    cloud.setPressed(false);
                    if (action == android.view.MotionEvent.ACTION_CANCEL) {
                        if (moved) { fraction = start; position(); }
                    } else if (moved) {
                        settings.edit().putFloat("browserBarHeight", fraction).apply();
                    } else if (held) {
                        cloud.performLongClick();

                    }
                    held = moved = false;
                }
                return true;
            }
        }
        CloudTouch gestures = new CloudTouch();
        cloud.setOnTouchListener(gestures);
        browserBar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> gestures.position());
        browser.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> gestures.position());
    }

    private void updateMusicHeart() {
        musicHeart.setVisibility(music.enabled() ? View.VISIBLE : View.GONE);
    }

    private void showPage(boolean browsing) {
        if (browsing && browser.getVisibility() != View.VISIBLE && ValueAnimator.areAnimatorsEnabled()) {
            browserBar.setAlpha(0f);
            browserBar.animate().alpha(1f).setDuration(220).start();
        }
        if (browsing) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(urlInput.getWindowToken(), 0);
            urlInput.clearFocus();
        }
        if (!browsing && home.getVisibility() != View.VISIBLE && ValueAnimator.areAnimatorsEnabled()) {
            controls.setAlpha(0f);
            controls.animate().alpha(1f).setDuration(180).start();
        }
        home.setVisibility(browsing ? View.GONE : View.VISIBLE);
        browser.setVisibility(browsing ? View.VISIBLE : View.GONE);
        updateNavigation();
    }

    private void nudge(View arrow, int direction) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        arrow.setTranslationX(direction * dp(4));
        arrow.animate().translationX(0).setDuration(180).start();
    }

    private static final class WorkerFilter extends ServiceWorkerClient {
        private final RequestFilter filter;

        WorkerFilter(RequestFilter filter) { this.filter = filter; }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebResourceRequest request) {
            return filter.intercept(request);
        }
    }

    private void updateNavigation() {
        back.setEnabled(arrowsShown && web.canGoBack());
        forward.setEnabled(arrowsShown && web.canGoForward());
        back.setAlpha(web.canGoBack() ? 1f : 0.4f);
        forward.setAlpha(web.canGoForward() ? 1f : 0.4f);
    }

    private void openInput() {
        String url = readInput();
        if (url != null) open(url);
    }

    private void open(String url) {
        if (!isWebUrl(Uri.parse(url))) return;
        remember(tab, url);
        showPage(true);
        web.loadUrl(url);
    }

    private void remember(int number, String url) {
        if (url != null && isWebUrl(Uri.parse(url))) {
            settings.edit().putString(latestKey(number), url).apply();
        }
    }

    private static boolean isWebUrl(Uri uri) {
        String scheme = uri.getScheme();
        return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                && uri.getHost() != null && !uri.getHost().isEmpty();
    }

    private String readInput() {
        String input = urlInput.getText().toString().trim();
        String url = input.contains("://") ? input : "https://" + input;
        try {
            java.net.URI parsed = new java.net.URI(url);
            if (isWebUrl(Uri.parse(url)) && parsed.getRawUserInfo() == null
                    && Uri.parse(url).getUserInfo() == null) return url;
        } catch (java.net.URISyntaxException ignored) {
            // The field shows the same error for malformed input.
        }
        urlInput.setError("กรอก URL เว็บไซต์ให้ถูกต้อง");
        return null;
    }

    private ArrayList<String> savedUrls() {
        ArrayList<String> links = new ArrayList<>();
        try {
            JSONArray stored = new JSONArray(settings.getString("saved", "[]"));
            for (int i = 0; i < stored.length(); i++) links.add(stored.getString(i));
        } catch (JSONException ignored) {
            return links;
        }
        return links;
    }

    private void saveUrl() {
        String url = readInput();
        if (url != null) bookmark(url, null);
    }

    private void bookmark(String url, String title) {
        SharedPreferences.Editor edit = settings.edit();
        if (title != null && !title.trim().isEmpty()) edit.putString("title:" + url, title);
        ArrayList<String> links = savedUrls();
        if (!links.contains(url)) {
            links.add(0, url);
            edit.putString("saved", new JSONArray(links).toString());
        }
        edit.apply();
        Toast.makeText(this, "บันทึก URL แล้ว", Toast.LENGTH_SHORT).show();
    }

    private void showSaved() {
        Sheets sheet = new Sheets(this, "เว็บที่บันทึกไว้");
        EditText search = new EditText(this);
        search.setSingleLine();
        search.setHint("ค้นหาชื่อเว็บหรือ URL");
        search.setTextSize(16);
        search.setPadding(dp(14), 0, dp(14), 0);
        search.setMinHeight(dp(48));
        search.setBackground(sheet.surface(sheet.theme.surface, 16));
        search.setTextColor(sheet.theme.ink);
        search.setHintTextColor(sheet.theme.muted);
        sheet.row(search);
        LinearLayout transfer = new LinearLayout(this);
        for (int request : new int[]{EXPORT_LINKS, IMPORT_LINKS}) {
            transfer.addView(sheet.action(request == EXPORT_LINKS ? "ส่งออก" : "นำเข้า", () -> {
                sheet.dialog.dismiss();
                Intent picker = new Intent(request == EXPORT_LINKS ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
                picker.addCategory(Intent.CATEGORY_OPENABLE);
                picker.setType(request == EXPORT_LINKS ? "application/json" : "*/*");
                if (request == EXPORT_LINKS) picker.putExtra(Intent.EXTRA_TITLE, "VEIL-bookmarks.json");
                startActivityForResult(picker, request);
            }), new LinearLayout.LayoutParams(0, -2, 1));
        }
        sheet.row(transfer);
        LinearLayout results = sheet.column();
        sheet.body.addView(results);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { renderSaved(sheet, search, results); }
            public void afterTextChanged(Editable s) {}
        });
        renderSaved(sheet, search, results);
        sheet.dialog.show();
    }

    private void renderSaved(Sheets sheet, EditText search, LinearLayout results) {
        results.removeAllViews();
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (String link : savedUrls()) {
            String title = settings.getString("title:" + link, Uri.parse(link).getHost());
            if (!link.toLowerCase(Locale.ROOT).contains(query) && !title.toLowerCase(Locale.ROOT).contains(query)) continue;
            LinearLayout card = new LinearLayout(this);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(sheet.surface(sheet.theme.surface, 16));
            LinearLayout entry = sheet.column();
            entry.setPadding(dp(12), dp(10), dp(8), dp(10));
            entry.addView(sheet.label(title, 17, true));
            TextView address = sheet.label(link, 13, false);
            address.setTextColor(sheet.theme.muted);
            address.setSingleLine();
            address.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            entry.addView(address);
            sheet.clickable(entry, () -> {
                sheet.dialog.dismiss();
                urlInput.setText(link);
                open(link);
            });
            card.addView(entry, new LinearLayout.LayoutParams(0, -2, 1));
            TextView remove = sheet.action("ลบ", () ->
                new AlertDialog.Builder(this, sheet.theme.dialogTheme()).setTitle("ลบเว็บที่บันทึกไว้?")
                        .setMessage(link).setNegativeButton("ยกเลิก", null)
                        .setPositiveButton("ลบ", (d, which) -> {
                            ArrayList<String> links = savedUrls();
                            links.remove(link);
                            settings.edit().remove("title:" + link).putString("saved", new JSONArray(links).toString()).apply();
                            renderSaved(sheet, search, results);
                        }).show());
            remove.setContentDescription("ลบ " + link);
            card.addView(remove);
            TextView more = sheet.action("⋮", () -> shortcuts.menu(link));
            more.setContentDescription("สร้างทางลัดสำหรับ " + link);
            card.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
            gap.topMargin = dp(8);
            results.addView(card, gap);
        }
        if (results.getChildCount() == 0) {
            TextView empty = sheet.label(query.isEmpty()
                    ? "ยังไม่มีเว็บที่บันทึกไว้ · เพิ่ม URL ด้วยปุ่ม SAVE" : "ไม่พบเว็บที่ตรงกับคำค้น", 15, false);
            empty.setPadding(dp(6), dp(18), dp(6), dp(12));
            results.addView(empty);
        }
    }

    private void showSettings() {
        Sheets sheet = new Sheets(this, "ตั้งค่า");
        settingsLink(sheet, "บัญชี VEIL", account.email().isEmpty() ? "ผู้เยี่ยมชม" : account.email(), account::show);
        settingsLink(sheet, "รูปลักษณ์และเสียง", Appearance.MODES[sheet.theme.mode], this::showAppearance);
        settingsLink(sheet, "การป้องกัน", filter.adsEnabled() ? "AdGuard · เปิด" : "AdGuard · ปิด", this::showProtection);
        settingsLink(sheet, "การอ่านเว็บ", web.getSettings().getTextZoom() + "%", this::showReading);
        addSwitch(sheet, "อนุญาตให้ดาวน์โหลดไฟล์จากเว็บ", WebDownloads.ENABLED);
        settingsLink(sheet, "เวอร์ชันและการอัปเดต", updates.installedName(), this::showVersion);
        sheet.dialog.show();
    }

    private void settingsLink(Sheets sheet, String title, String value, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(14), dp(12));
        row.setMinimumHeight(dp(58));
        row.addView(sheet.label(title, 16, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView detail = sheet.label(value + "   ›", 14, false);
        detail.setTextColor(sheet.theme.muted);
        row.addView(detail);
        sheet.clickable(row, () -> {
            sheet.dialog.dismiss();
            action.run();
        });
        sheet.row(row);
    }

    private Sheets settingsPage(String title) {
        Sheets sheet = new Sheets(this, title);
        sheet.header.addView(sheet.action("‹", () -> {
            sheet.dialog.dismiss();
            showSettings();
        }), 0);
        sheet.header.getChildAt(0).setContentDescription("กลับการตั้งค่า");
        sheet.dialog.setOnCancelListener(dialog -> showSettings());
        return sheet;
    }

    private void showVersion() {
        Sheets sheet = settingsPage("VEIL " + updates.installedName());
        sheet.section("มีอะไรใหม่ในรุ่นนี้");
        sheet.row(sheet.label(getString(R.string.installed_release_notes), 16, false));
        sheet.row(sheet.action("ตรวจสอบอัปเดต", () -> {
            sheet.dialog.dismiss();
            updates.check(true);
        }));
        sheet.dialog.show();
    }

    private void showProtection() {
        Sheets sheet = settingsPage("การป้องกัน");
        addSwitch(sheet, "บล็อกโฆษณา · AdGuard", "blockAds");
        addSwitch(sheet, "บล็อกโดเมนติดตาม", "blockTrackers");
        addSwitch(sheet, "บล็อกป๊อปอัปและหน้าต่างใหม่", "blockPopups");
        addSwitch(sheet, "บล็อกคุกกี้จากบุคคลที่สาม", "blockThirdPartyCookies");
        addSwitch(sheet, "บล็อกเว็บอันตราย (Safe Browsing)", "safeBrowsing");
        sheet.dialog.show();
    }

    private void showReading() {
        Sheets sheet = settingsPage("การอ่านเว็บ");
        choice(sheet, "ขนาดข้อความบนเว็บ", new String[]{"85%", "100%", "115%", "130%", "150%"},
                settings.getInt("zoomStep", 1), i -> {
                    settings.edit().putInt("zoomStep", i).apply();
                    applyZoom();
                });
        sheet.dialog.show();
    }

    private void showAppearance() {
        Sheets sheet = settingsPage("รูปลักษณ์และเสียง");
        sheet.section("ธีม");
        for (int start = 0; start < Appearance.MODES.length; start += 2) {
            LinearLayout pair = new LinearLayout(this);
            for (int col = 0; col < 2; col++) {
                final int mode = start + col;
                boolean selected = mode == sheet.theme.mode;
                TextView tile = sheet.action((selected ? "✓  " : "") + Appearance.MODES[mode], () -> {
                    if (mode == Appearance.WALLPAPER && !settings.contains("wallpaper")) {
                        sheet.dialog.dismiss();
                        pickWallpaper(THEME_PHOTO_REQUEST);
                        return;
                    }
                    settings.edit().putInt("themeMode", mode).apply();
                    applyHomeTheme();
                    sheet.dialog.dismiss();
                    showAppearance();
                });
                tile.setSelected(selected);
                if (selected) {
                    tile.setBackground(sheet.surface(sheet.theme.ink, 14));
                    tile.setTextColor(sheet.theme.paper);
                }
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(52), 1);
                if (col > 0) cell.leftMargin = dp(6);
                pair.addView(tile, cell);
            }
            sheet.row(pair);
        }
        sheet.section("หน้าหลัก");
        choice(sheet, "ฟอนต์", FONT_NAMES, settings.getInt("font", 0), i -> {
            settings.edit().putInt("font", i).apply();
            applyFont();
        });
        String[] backgrounds = {"ไล่เฉดนุ่ม", "ไล่เฉดตัดกัน", "เงาเข้ม", "เลือกรูปจากเครื่อง"};
        int preset = settings.getInt("palette", 0);
        choice(sheet, "พื้นหลัง", backgrounds, settings.contains("wallpaper") ? 3 : preset, i -> {
            if (i == 3) {
                sheet.dialog.dismiss();
                pickWallpaper(WALLPAPER_REQUEST);
            } else {
                releaseWallpaper(settings.getString("wallpaper", ""));
                settings.edit().remove("wallpaper").putInt("palette", i).apply();
                applyWallpaper();
                sheet.dialog.dismiss();
                showAppearance();
            }
        });
        slider(sheet, "ความเบลอของรูป", "blur", 9, 24, " dp");
        slider(sheet, "ลดความสว่างพื้นหลัง", "dim", 0, 65, "%");
        sheet.section("เสียง");
        addSwitch(sheet, "เสียงตอบสนองเมื่อกด", "tapSound");
        sheet.dialog.show();
    }

    private void addSwitch(Sheets sheet, String title, String key) {
        Switch toggle = new Switch(this);
        toggle.setText(title);
        toggle.setTextColor(sheet.theme.ink);
        toggle.setPadding(dp(14), 0, dp(14), 0);
        toggle.setMinHeight(dp(50));
        toggle.setBackground(sheet.surface(sheet.theme.surface, 14));
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(states, new int[]{sheet.theme.accent, sheet.theme.muted}));
        toggle.setTrackTintList(new ColorStateList(states, new int[]{sheet.theme.line, sheet.theme.paper}));
        toggle.setSoundEffectsEnabled(false);
        toggle.setChecked(settings.getBoolean(key, true));
        toggle.setOnCheckedChangeListener((view, value) -> {
            settings.edit().putBoolean(key, value).apply();
            TapSound.play(this);
            if (key.equals("tapSound") || key.equals(WebDownloads.ENABLED)) return;
            for (WebView page : pages.values()) {
                if (page == null) continue;
                filter.configure(page);
                filter.stylePage(page);
            }
            music.applyProtection();
        });
        sheet.row(toggle);
    }

    private void choice(Sheets sheet, String title, String[] options, int selected, IntConsumer apply) {
        TextView row = sheet.label(title + "  ·  " + options[selected], 16, false);
        row.setPadding(dp(14), dp(12), dp(8), dp(12));
        row.setMinHeight(dp(48));
        sheet.clickable(row, () -> new AlertDialog.Builder(this, sheet.theme.dialogTheme()).setTitle(title)
                .setSingleChoiceItems(options, java.util.Arrays.asList(options).indexOf(row.getTag()),
                        (dialog, i) -> {
                            dialog.dismiss();
                            TapSound.play(this);
                            apply.accept(i);
                            row.setTag(options[i]);
                            row.setText(title + "  ·  " + options[i]);
                        }).setNegativeButton("ยกเลิก", null).show());
        row.setTag(options[selected]);
        sheet.row(row);
    }

    private void slider(Sheets sheet, String title, String key, int initial, int max, String unit) {
        LinearLayout group = sheet.column();
        group.setBackground(sheet.surface(sheet.theme.surface, 14));
        group.setPadding(dp(12), dp(10), dp(12), dp(4));
        int current = settings.getInt(key, initial);
        TextView caption = sheet.label(title + "  ·  " + current + unit, 15, false);
        group.addView(caption);
        SeekBar slider = new SeekBar(this);
        slider.setProgressTintList(ColorStateList.valueOf(sheet.theme.accent));
        slider.setThumbTintList(ColorStateList.valueOf(sheet.theme.accent));
        slider.setContentDescription(title);
        slider.setMax(max);
        slider.setProgress(current);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (!user) return;
                caption.setText(title + "  ·  " + value + unit);
                settings.edit().putInt(key, value).apply();
                applyWallpaperEffects();
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) { TapSound.play(MainActivity.this); }
        });
        group.addView(slider, new LinearLayout.LayoutParams(-1, dp(40)));
        sheet.row(group);
    }

    private void pickWallpaper(int request) {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("image/*");
        choosingWallpaper = true;
        startActivityForResult(picker, request);
    }

    private void applyZoom() {
        int[] sizes = {85, 100, 115, 130, 150};
        web.getSettings().setTextZoom(sizes[settings.getInt("zoomStep", 1)]);
    }

    private void applyWallpaperEffects() {
        int blur = dp(settings.getInt("blur", 9));
        wallpaper.setRenderEffect(blur == 0 ? null : RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
        shade.setBackgroundColor(Color.argb(settings.getInt("dim", 0) * 255 / 100, 0, 0, 0));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == WebUpload.PICK) { uploads.finish(result, data); return; }
        if (request == LinkShortcut.PHOTO) {
            shortcuts.photo(result == RESULT_OK && data != null ? data.getData() : null);
            return;
        }
        if (request == GoogleAccountPanel.CONSENT) { account.result(result, data); return; }
        if (updates.handleResult(request, result)) return;
        if (request == IMPORT_LINKS || request == EXPORT_LINKS) {
            if (result == RESULT_OK && data != null && data.getData() != null) transferBookmarks(request, data.getData());
            return;
        }
        if (request != WALLPAPER_REQUEST && request != THEME_PHOTO_REQUEST) return;
        choosingWallpaper = false;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri image = data.getData();
        String previous = settings.getString("wallpaper", "");
        try {
            getContentResolver().takePersistableUriPermission(image, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            android.graphics.drawable.Drawable drawable = decodeWallpaper(image);
            int color = android.app.WallpaperColors.fromDrawable(drawable).getPrimaryColor().toArgb();
            wallpaper.setImageDrawable(drawable);
            SharedPreferences.Editor edit = settings.edit().putString("wallpaper", image.toString()).putInt("wallColor", color);
            if (request == THEME_PHOTO_REQUEST) edit.putInt("themeMode", Appearance.WALLPAPER);
            edit.apply();
            applyHomeTheme();
            if (!previous.equals(image.toString())) releaseWallpaper(previous);
        } catch (java.io.IOException | SecurityException | IllegalArgumentException error) {
            if (!previous.equals(image.toString())) releaseWallpaper(image.toString());
            Toast.makeText(this, "เปิดรูปพื้นหลังไม่ได้", Toast.LENGTH_SHORT).show();
        }
    }

    private void transferBookmarks(int request, Uri file) {
        new Thread(() -> {
            try {
                if (request == EXPORT_LINKS) {
                    BookmarkBackup.write(getContentResolver(), file, BookmarkBackup.export(settings, savedUrls()));
                    runOnUiThread(() -> transferResult("ส่งออกรายการแล้ว"));
                } else {
                    JSONArray entries = BookmarkBackup.read(getContentResolver(), file);
                    runOnUiThread(() -> {
                        try {
                            int count = BookmarkBackup.merge(settings, savedUrls(), entries);
                            transferResult("เพิ่มเว็บ " + count + " รายการ");
                        } catch (JSONException invalid) {
                            transferResult("ไฟล์รายการเว็บไม่ถูกต้อง");
                        }
                    });
                }
            } catch (java.io.IOException | JSONException | SecurityException error) {
                runOnUiThread(() -> transferResult("อ่านหรือเขียนไฟล์รายการเว็บไม่ได้"));
            }
        }, "veil-bookmarks").start();
    }

    private void transferResult(String message) {
        Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT).show();
        if (!isFinishing() && !isDestroyed() && hasWindowFocus()) showSaved();
    }

    private void releaseWallpaper(String file) {
        if (file.isEmpty()) return;
        try {
            getContentResolver().releasePersistableUriPermission(Uri.parse(file), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // The document provider may already have revoked access.
        }
    }

    private android.graphics.drawable.Drawable decodeWallpaper(Uri uri) throws java.io.IOException {
        return ImageDecoder.decodeDrawable(ImageDecoder.createSource(getContentResolver(), uri),
                (decoder, info, source) -> {
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int size = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    decoder.setTargetSampleSize(Math.max(1, (size + 1599) / 1600));
                });
    }

    private void applyWallpaper() {
        applyHomeTheme();
        applyWallpaperEffects();
        String file = settings.getString("wallpaper", "");
        wallpaper.setImageDrawable(null);
        if (file.isEmpty()) return;
        try {
            android.graphics.drawable.Drawable drawable = decodeWallpaper(Uri.parse(file));
            wallpaper.setImageDrawable(drawable);
            if (!settings.contains("wallColor")) {
                settings.edit().putInt("wallColor", android.app.WallpaperColors.fromDrawable(drawable).getPrimaryColor().toArgb()).apply();
                applyHomeTheme();
            }
        } catch (java.io.IOException | SecurityException | IllegalArgumentException ignored) {
            settings.edit().remove("wallpaper").remove("wallColor").apply();
            applyHomeTheme();
        }
    }

    private void applyHomeTheme() {
        Appearance theme = new Appearance(this);
        palette = theme;
        for (View button : themedButtons) {
            button.setBackground(theme.buttonFace(getResources().getDisplayMetrics().density));
            button.invalidate();
        }
        if (arrows != null) arrows.setBackground(rounded(theme.surface, 24));
        if (divider != null) divider.setBackground(rounded(theme.line, 1));
        if (urlInput != null) styleInput();
        if (saveButton != null) saveButton.setTextColor(theme.accent);
        if (tabButton != null) tabButton.setTextColor(theme.accent);
        music.applyAppearance(theme);
        int preset = settings.getInt("palette", 0);
        float contrast = new float[]{.13f, .28f, .42f}[preset];
        int shadow = Appearance.tint(theme.paper, theme.accent, contrast);
        home.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{theme.surface, theme.paper, shadow}));
        android.graphics.ColorMatrix mono = new android.graphics.ColorMatrix();
        mono.setSaturation(0f);
        wallpaper.setColorFilter(theme.mode == Appearance.WALLPAPER ? null
                : new android.graphics.ColorMatrixColorFilter(mono));
        if (controls != null) {
            GradientDrawable glass = rounded((theme.surface & 0xffffff) | 0xb8000000, 30);
            glass.setStroke(dp(1), theme.line);
            controls.setBackground(glass);
        }
    }

    private void styleInput() {
        urlInput.setTextColor(palette.ink);
        urlInput.setHintTextColor(palette.muted);
        urlInput.setBackground(rounded(palette.surface, 23));
    }

    private void applyFont() {
        String family = FONT_FAMILIES[settings.getInt("font", 0)];
        urlInput.setTypeface(Typeface.create(family, Typeface.NORMAL));
        saveButton.setTypeface(Typeface.create(family, Typeface.BOLD));
    }

    @Override
    protected void onStart() {
        super.onStart();
        updates.onStart();
    }

    @Override
    protected void onStop() {
        reading.flush();
        updates.onStop();
        super.onStop();
        // A launcher return may resume this Activity without calling onCreate again.
        if (!isChangingConfigurations() && !choosingWallpaper && shortcuts.pendingUrl == null && !music.visible() && settings.contains(latestKey(tab))) {
            showPage(true);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        Bundle webState = new Bundle();
        web.saveState(webState);
        state.putString("shortcutPhoto", shortcuts.pendingUrl);
        state.putString("shortcutName", shortcuts.pendingName);
        music.save(state);
        state.putBoolean("choosingWallpaper", choosingWallpaper);
        state.putBundle("web", webState);
        state.putInt("active_tab", tab);
        state.putBoolean("browsing", browser.getVisibility() == View.VISIBLE);
    }

    @Override
    public void onBackPressed() {
        if (music.handleBack()) return;
        if (browser.getVisibility() == View.VISIBLE && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        account.close();
        music.close();
        updates.close();
        for (int number : new java.util.ArrayList<>(pages.keySet())) disposeTab(number);
        super.onDestroy();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private void styleButton(View button) {
        themedButtons.add(button);
        button.setBackground(palette.buttonFace(getResources().getDisplayMetrics().density));
        button.setStateListAnimator(AnimatorInflater.loadStateListAnimator(this, R.animator.button_press));
    }

    private View addIcon(LinearLayout row, String shape, String description, int width,
                         int margin, Runnable action) {
        Icon icon = new Icon(shape);
        icon.setContentDescription(description);
        icon.setFocusable(true);
        styleButton(icon);
        TapSound.bind(icon, action);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(dp(width), dp(48));
        layout.leftMargin = dp(margin);
        row.addView(icon, layout);
        return icon;
    }

    private final class Icon extends View {
        private final String shape;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(String shape) {
            super(MainActivity.this);
            this.shape = shape;
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return "android.widget.Button";
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = dp(30);
            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(size / 32f, size / 32f);
            paint.setColor(palette.accent);
            switch (shape) {
                case "heart":
                    android.graphics.drawable.Drawable heart = getDrawable(R.drawable.ic_music_heart);
                    heart.mutate().setTint(palette.accent);
                    heart.setBounds(0, 0, 32, 32);
                    heart.draw(canvas);
                    break;
                case "cloud":
                    canvas.drawRoundRect(1, 13, 31, 25, 6, 6, paint);
                    canvas.drawCircle(10, 15, 6, paint);
                    canvas.drawCircle(17, 14, 8, paint);
                    canvas.drawCircle(24, 17, 6, paint);
                    break;
                case "settings":
                    polygon(canvas, 16, 2, 28, 9, 28, 23, 16, 30, 4, 23, 4, 9);
                    paint.setColor(palette.surface);
                    polygon(canvas, 16, 12, 20, 14, 20, 18, 16, 20, 12, 18, 12, 14);
                    break;
                case "music":
                    canvas.drawCircle(7, 17, 4, paint);
                    canvas.drawRoundRect(12, 2, 17, 30, 2.5f, 2.5f, paint);
                    canvas.drawRoundRect(20, 7, 25, 25, 2.5f, 2.5f, paint);
                    break;
                case "play":
                    polygon(canvas, 8, 2, 30, 16, 8, 30);
                    break;
                case "forward":
                    canvas.translate(32, 0);
                    canvas.scale(-1, 1);
                    // Both arrows use the same outline.
                case "back":
                    paint.setStrokeWidth(7);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    canvas.drawLine(10, 10, 25, 25, paint);
                    polygon(canvas, 3, 3, 20, 3, 3, 20);
                    break;
                default:
                    break;
            }
            canvas.restore();
        }

        private void polygon(Canvas canvas, float... points) {
            Path path = new Path();
            path.moveTo(points[0], points[1]);
            for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
            path.close();
            canvas.drawPath(path, paint);
        }
    }
}
