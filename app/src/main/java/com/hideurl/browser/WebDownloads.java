package com.hideurl.browser;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class WebDownloads {
    static final String ENABLED = "web_downloads";
    private static final ExecutorService transfers = Executors.newFixedThreadPool(2);

    static void attach(Activity activity, WebView view) {
        Context app = activity.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences("browser", Context.MODE_PRIVATE);
        view.setDownloadListener((address, agent, disposition, type, length) -> {
            if (!view.isShown() || activity.isFinishing() || activity.isDestroyed()) return;
            if (!prefs.getBoolean(ENABLED, true)) {
                message(app, "เปิดการดาวน์โหลดไฟล์จากเว็บในการตั้งค่า VEIL");
                return;
            }
            URL url;
            try { url = httpUrl(null, address); }
            catch (IOException invalid) {
                message(app, "ดาวน์โหลดได้เฉพาะลิงก์ไฟล์ HTTP หรือ HTTPS");
                return;
            }
            String mime = type == null || type.trim().isEmpty() ? "application/octet-stream" : type.split(";", 2)[0].trim();
            String name = filename(address, disposition, mime);
            CookieManager profile = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                    ? WebViewCompat.getProfile(view).getCookieManager() : CookieManager.getInstance();
            String page = view.getUrl();
            Sheets sheet = new Sheets(activity, "ดาวน์โหลดไฟล์", true);
            sheet.row(sheet.label(name, 18, true));
            sheet.row(sheet.label(url.getAuthority() + " · โฟลเดอร์ Download", 15, false));
            sheet.row(sheet.action("ยกเลิก", sheet.dialog::dismiss));
            sheet.row(sheet.action("ดาวน์โหลด", () -> {
                sheet.dialog.dismiss();
                if (!prefs.getBoolean(ENABLED, true)) return;
                message(app, "กำลังดาวน์โหลด " + name);
                transfers.execute(() -> {
                    try {
                        save(app.getContentResolver(), url, agent, profile, page, name, mime);
                        message(app, "บันทึกในโฟลเดอร์ Download แล้ว");
                    } catch (IOException | RuntimeException failure) {
                        message(app, "ดาวน์โหลดไม่สำเร็จ · " + name);
                    }
                });
            }));
            sheet.dialog.show();
        });
    }

    static URL httpUrl(URL base, String value) throws IOException {
        if (value == null || value.isEmpty()) throw new MalformedURLException();
        URL url = new URL(base, value);
        if (!("https".equals(url.getProtocol()) || "http".equals(url.getProtocol()))
                || url.getHost().isEmpty() || url.getUserInfo() != null || value.indexOf('\\') >= 0)
            throw new MalformedURLException();
        return url;
    }

    static String filename(String url, String disposition, String mime) {
        String guess = URLUtil.guessFileName(url, disposition, mime);
        String name = guess.replaceAll("[\\p{Cntrl}\\p{Cf}/\\\\:]", "_").trim();
        return name.isEmpty() || name.equals(".") || name.equals("..") ? "download" : name;
    }

    private static boolean sameOrigin(URL a, URL b) {
        return a.getProtocol().equals(b.getProtocol()) && a.getHost().equalsIgnoreCase(b.getHost())
                && port(a) == port(b);
    }

    private static int port(URL url) { return url.getPort() == -1 ? url.getDefaultPort() : url.getPort(); }

    private static void save(ContentResolver resolver, URL first, String agent, CookieManager jar,
                             String page, String name, String mime) throws IOException {
        URL current = first;
        boolean authenticated = false;
        try { authenticated = sameOrigin(first, httpUrl(null, page)); }
        catch (IOException ignored) { /* A download without a page uses no session cookies. */ }
        for (int hops = 0; hops <= 8; hops++) {
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setUseCaches(false);
                if (agent != null) connection.setRequestProperty("User-Agent", agent);
                if (authenticated) {
                    String cookies = jar.getCookie(current.toExternalForm());
                    if (cookies != null) connection.setRequestProperty("Cookie", cookies);
                }
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    URL next = httpUrl(current, connection.getHeaderField("Location"));
                    if (current.getProtocol().equals("https") && !next.getProtocol().equals("https"))
                        throw new IOException("Insecure redirect");
                    authenticated &= sameOrigin(current, next);
                    current = next;
                    continue;
                }
                if (status != 200) throw new IOException("HTTP " + status);
                try (InputStream input = connection.getInputStream()) {
                    write(resolver, input, connection.getContentLengthLong(), name, mime);
                }
                return;
            } finally { connection.disconnect(); }
        }
        throw new IOException("Too many redirects");
    }

    static Uri write(ContentResolver resolver, InputStream input, long length,
                              String name, String mime) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        values.put(MediaStore.Downloads.MIME_TYPE, mime);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri file = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (file == null) throw new IOException("Cannot create download");
        boolean complete = false;
        try {
            try (OutputStream output = resolver.openOutputStream(file)) {
                if (output == null) throw new IOException("Cannot open download");
                byte[] buffer = new byte[32768];
                long total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                    total += count;
                }
                if (length >= 0 && length != total) throw new IOException("Incomplete file");
            }
            values.clear();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            if (resolver.update(file, values, null, null) != 1) throw new IOException("Cannot publish download");
            complete = true;
            return file;
        } finally {
            if (!complete) resolver.delete(file, null, null);
        }
    }

    private static void message(Context context, String text) {
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(context, text, Toast.LENGTH_LONG).show());
    }
}
