package com.hideurl.browser;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.drawable.GradientDrawable;
import android.widget.ImageButton;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.Toast;

final class MusicPanel {
    private enum Service {
        YOUTUBE("YouTube Music", "music.youtube.com"),
        SPOTIFY("Spotify", "open.spotify.com");

        final String title;
        final String host;

        Service(String title, String host) {
            this.title = title;
            this.host = host;
        }

        Uri homepage() { return Uri.parse("https://" + host + "/"); }
    }

    private final WebUpload uploads;
    private final Activity activity;
    private final FrameLayout root;
    private final RequestFilter filter;
    private final Runnable selectionChanged;
    private final Runnable connectYoutube;
    private String skipScript;
    private FrameLayout panel;
    private FrameLayout card;
    private Service selected;
    private WebView player;
    private Service current;
    private AlertDialog mediaPrompt;
    private PermissionRequest pendingMedia;

    MusicPanel(Activity activity, FrameLayout root, RequestFilter filter, WebUpload uploads, Runnable selectionChanged, Runnable connectYoutube) {
        this.connectYoutube = connectYoutube;
        this.activity = activity;
        this.root = root;
        this.filter = filter;
        this.uploads = uploads;
        this.selectionChanged = selectionChanged;
    }

    void choose() {
        Sheets sheet = new Sheets(activity, "เพลงพื้นหลัง");
        for (Service service : Service.values()) {
            sheet.row(sheet.action(service.title, () -> {
                sheet.dialog.dismiss();
                selected = service;
                selectionChanged.run();
                preview();
            }));
        }
        sheet.row(sheet.action("ค้นหาเพลงด้วย Google", () -> {
            sheet.dialog.dismiss();
            searchMusic();
        }));
        sheet.row(sheet.action("เชื่อมบัญชี YouTube · เพลย์ลิสต์ของฉัน", () -> {
            sheet.dialog.dismiss();
            connectYoutube.run();
        }));
        sheet.row(sheet.label("เลือกบริการเพื่อเปิดแท็บเพลงใน VEIL แตะหัวใจเพื่อกลับไปหน้าเดิม", 14, false));
        if (selected != null) {
            sheet.row(sheet.action("การป้องกัน · " + selected.title, () -> {
                sheet.dialog.dismiss();
                filter.panel(activity, selected.host, () -> { applyProtection(); if (player != null) player.reload(); });
            }));
            sheet.row(sheet.action("ปิดแท็บเพลง · " + selected.title, () -> {
                sheet.dialog.dismiss();
                close();
                selected = null;
                selectionChanged.run();
            }));
        }
        sheet.dialog.show();
    }

    private void searchMusic() {
        Sheets sheet = new Sheets(activity, "ค้นหาเพลงด้วย Google");
        android.widget.EditText query = new android.widget.EditText(activity);
        query.setSingleLine(true);
        query.setHint("ชื่อเพลงหรือศิลปิน");
        query.setTextColor(sheet.theme.ink);
        query.setHintTextColor(sheet.theme.muted);
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        sheet.row(query);
        Runnable search = () -> {
            String term = query.getText().toString().trim();
            if (term.isEmpty()) { query.setError("กรอกชื่อเพลงหรือศิลปิน"); return; }
            sheet.dialog.dismiss();
            selected = Service.YOUTUBE;
            selectionChanged.run();
            Uri results = Uri.parse("https://www.google.com/search").buildUpon()
                    .appendQueryParameter("q", "site:music.youtube.com " + term).build();
            showTab(null, results);
        };
        query.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            search.run();
            return true;
        });
        sheet.row(sheet.action("ค้นหา", search));
        sheet.dialog.show();
    }

    void openPlaylist(String id, String video) {
        selected = Service.YOUTUBE;
        selectionChanged.run();
        Uri.Builder url = Service.YOUTUBE.homepage().buildUpon().appendPath(video.isEmpty() ? "playlist" : "watch");
        if (!video.isEmpty()) url.appendQueryParameter("v", video);
        showTab(null, url.appendQueryParameter("list", id).build());
    }

    boolean enabled() { return selected != null; }

    boolean visible() { return panel != null && panel.getVisibility() == View.VISIBLE; }

    void save(Bundle state) {
        if (selected == null) return;
        state.putString("musicService", selected.name());
        state.putBoolean("musicVisible", visible());
        if (player != null) {
            Bundle history = new Bundle();
            if (player.saveState(history) != null) state.putBundle("musicHistory", history);
        }
    }

    void restore(Bundle state) {
        for (Service service : Service.values()) {
            if (service.name().equals(state.getString("musicService"))) selected = service;
        }
        selectionChanged.run();
        Bundle history = state.getBundle("musicHistory");
        if (history != null || state.getBoolean("musicVisible")) {
            showTab(history, null);
            if (!state.getBoolean("musicVisible") && panel != null) minimize();
        }
    }

    private void backdrop(boolean active) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child != panel) child.setImportantForAccessibility(active
                    ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
    }

    void minimize() {
        panel.setVisibility(View.GONE);
        backdrop(false);
    }

    private ImageButton previewHeart;

    void applyAppearance(Appearance theme) {
        if (previewHeart == null) return;
        previewHeart.setColorFilter(theme.accent);
        previewHeart.setBackground(theme.buttonFace(activity.getResources().getDisplayMetrics().density));
        ((GradientDrawable) card.getBackground()).setColor(theme.surface);
    }

    private void revealCard() {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        card.setAlpha(0f);
        card.setTranslationY(dp(10));
        card.animate().alpha(1f).translationY(0f).setDuration(180).start();
    }

    void preview() { showTab(null, null); }

    private void showTab(Bundle history, Uri destination) {
        Service service = selected;
        if (service == null) return;
        if (current == service) {
            panel.setVisibility(View.VISIBLE);
            panel.bringToFront();
            if (destination != null) player.loadUrl(destination.toString());
            revealCard();
            backdrop(true);
            return;
        }
        close();
        current = service;
        panel = new FrameLayout(activity);
        panel.setClickable(true);
        card = new FrameLayout(activity);
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(0xff393939);

        card.setBackground(surface);
        card.setClipToOutline(true);
        card.setClickable(true);
        FrameLayout.LayoutParams inset = new FrameLayout.LayoutParams(-1, -1);

        panel.addView(card, inset);

        player = new WebView(activity);
        WebDownloads.attach(activity, player);
        player.setContentDescription("แท็บเพลง " + service.title);
        player.getSettings().setJavaScriptEnabled(true);
        player.getSettings().setDomStorageEnabled(true);
        player.getSettings().setAllowFileAccess(false);
        player.getSettings().setAllowContentAccess(false);
        filter.configure(player);
        player.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, android.webkit.ValueCallback<Uri[]> callback, FileChooserParams params) {
                return uploads.choose(view, callback, params);
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                Uri origin = request.getOrigin();
                if (panel == null || !panel.isShown() || pendingMedia != null
                        || !"https".equalsIgnoreCase(origin.getScheme())
                        || !service.host.equalsIgnoreCase(origin.getHost())
                        || !java.util.Arrays.asList(request.getResources())
                                .contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) {
                    request.deny();
                    return;
                }
                pendingMedia = request;
                mediaPrompt = new AlertDialog.Builder(activity, new Appearance(activity).dialogTheme())
                        .setTitle("เล่นเนื้อหาที่มีการคุ้มครอง")
                        .setMessage("อนุญาตให้ " + service.title + " ใช้รหัสสื่อของอุปกรณ์สำหรับเล่นเพลงนี้ไหม?")
                        .setPositiveButton("อนุญาต", (dialog, which) -> finishMediaRequest(true))
                        .setNegativeButton("ยกเลิก", (dialog, which) -> finishMediaRequest(false))
                        .setOnCancelListener(dialog -> finishMediaRequest(false)).show();
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (request == pendingMedia) {
                    pendingMedia = null;
                    mediaPrompt.dismiss();
                    mediaPrompt = null;
                }
            }
        });
        player.setWebViewClient(filter.new Client() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (view == player) updateMusicAds();
            }


            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (!"https".equalsIgnoreCase(uri.getScheme())) return true;
                if (!request.isForMainFrame() || service.host.equalsIgnoreCase(uri.getHost())) return false;
                if (service == Service.YOUTUBE && ("consent.youtube.com".equalsIgnoreCase(uri.getHost())
                        || "consent.google.com".equalsIgnoreCase(uri.getHost()))) return false;
                if (service == Service.YOUTUBE && "www.google.com".equalsIgnoreCase(uri.getHost())) {
                    String path = uri.getPath();
                    if ("/search".equals(path) || "/url".equals(path) || "/sorry/index".equals(path)) return false;
                }
                if (service == Service.SPOTIFY && "accounts.spotify.com".equalsIgnoreCase(uri.getHost())) return false;
                if ("accounts.google.com".equalsIgnoreCase(uri.getHost())) {
                    if (service == Service.YOUTUBE && visible()) {
                        new AlertDialog.Builder(activity, new Appearance(activity).dialogTheme())
                                .setTitle("บัญชี YouTube ใน VEIL")
                                .setMessage("Google จำกัดการลงชื่อเข้าใช้ในหน้าเว็บฝังตัว คุณดูเพลย์ลิสต์ของบัญชีผ่าน VEIL ได้")
                                .setPositiveButton("เพลย์ลิสต์ของฉัน", (dialog, which) -> connectYoutube.run())
                                .setNeutralButton("ค้นหาเพลงด้วย Google", (dialog, which) -> searchMusic())
                                .setNegativeButton("ปิด", null).show();
                    } else Toast.makeText(activity, "Google จำกัดการเข้าสู่ระบบในแท็บฝังตัวนี้", Toast.LENGTH_LONG).show();
                }
                return true;
            }
        });
        card.addView(player, new FrameLayout.LayoutParams(-1, -1));
        ImageButton heart = new ImageButton(activity);
        previewHeart = heart;
        heart.setImageResource(R.drawable.ic_music_heart);
        applyAppearance(new Appearance(activity));
        heart.setStateListAnimator(android.animation.AnimatorInflater.loadStateListAnimator(activity, R.animator.button_press));
        heart.setPadding(dp(8), dp(8), dp(8), dp(8));
        heart.setContentDescription("ย่อพรีวิวเพลง");
        TapSound.bind(heart, this::minimize);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.RIGHT);
        corner.setMargins(0, 0, dp(8), dp(8));
        card.addView(heart, corner);
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        backdrop(true);
        revealCard();
        if (history == null || player.restoreState(history) == null)
            player.loadUrl((destination == null ? service.homepage() : destination).toString());
    }

    private void updateMusicAds() {
        if (current != Service.YOUTUBE || !Service.YOUTUBE.host.equals(RequestFilter.host(player.getUrl()))) return;
        if (skipScript == null) {
            try (java.util.Scanner input = new java.util.Scanner(
                    activity.getResources().openRawResource(R.raw.music_ads), "UTF-8")) {
                skipScript = input.useDelimiter("\\A").next();
            }
        }
        player.evaluateJavascript("(function(enabled){" + skipScript + "})(" + (filter.adsEnabled() && !filter.paused("music.youtube.com")) + ")", null);
    }

    void applyProtection() {
        if (player != null) {
            filter.configure(player);
            filter.stylePage(player);
            updateMusicAds();
        }
    }

    boolean handleBack() {
        if (panel == null || panel.getVisibility() != View.VISIBLE) return false;
        if (player.canGoBack()) player.goBack();
        else minimize();
        return true;
    }

    private void finishMediaRequest(boolean allow) {
        PermissionRequest request = pendingMedia;
        pendingMedia = null;
        mediaPrompt = null;
        if (request == null) return;
        if (allow) request.grant(new String[] {PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});
        else request.deny();
    }

    void close() {
        if (panel == null) return;
        if (mediaPrompt != null) {
            mediaPrompt.dismiss();
            finishMediaRequest(false);
        }
        player.stopLoading();
        backdrop(false);
        root.removeView(panel);
        card.removeView(player);
        previewHeart = null;
        card = null;
        uploads.detach(player);
        player.destroy();
        player = null;
        panel = null;
        current = null;
    }

    private int dp(int n) {
        return Math.round(n * activity.getResources().getDisplayMetrics().density);
    }
}
