package com.hideurl.browser;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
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
        GeneratedDownload generated = new GeneratedDownload(activity, view);
        view.setDownloadListener((address, agent, disposition, type, length) -> {
            if (!view.isShown() || activity.isFinishing() || activity.isDestroyed()) return;
            if (!enabled(activity)) return;
            if (address != null && (address.startsWith("blob:") || address.startsWith("data:"))) {
                generated.offer(view, address, filename("https://file.invalid/download", disposition, mime(type)));
                return;
            }
            request(activity, view, address, agent, disposition, type);
        });
    }

    static boolean enabled(Activity activity) {
        boolean allowed = activity.getSharedPreferences("browser", Context.MODE_PRIVATE).getBoolean(ENABLED, true);
        if (!allowed) message(activity, "เปิดการดาวน์โหลดไฟล์จากเว็บในการตั้งค่า VEIL");
        return allowed;
    }

    static void request(Activity activity, WebView view, String address, String agent, String disposition, String type) {
        URL url;
        try { url = httpUrl(null, address); }
        catch (IOException invalid) { message(activity, "ลิงก์นี้ไม่รองรับการดาวน์โหลด"); return; }
        String contentType = mime(type);
        String name = filename(address, disposition, contentType);
        CookieManager jar = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                ? WebViewCompat.getProfile(view).getCookieManager() : CookieManager.getInstance();
        String page = view.getUrl();
        Context app = activity.getApplicationContext();
        confirm(activity, url.getAuthority(), name, () -> transfer(app, name,
                () -> save(app.getContentResolver(), url, agent, jar, page, name, contentType)), () -> {});
    }

    static void confirm(Activity activity, String source, String name, Runnable accept, Runnable dismissed) {
        if (!enabled(activity)) { dismissed.run(); return; }
        Sheets sheet = new Sheets(activity, "ดาวน์โหลดไฟล์", true);
        sheet.row(sheet.label(name, 18, true));
        sheet.row(sheet.label(source + " · Download/VEIL", 15, false));
        sheet.dialog.setOnDismissListener(dialog -> dismissed.run());
        sheet.row(sheet.action("ยกเลิก", sheet.dialog::dismiss));
        sheet.row(sheet.action("ดาวน์โหลด", () -> {
            if (enabled(activity)) accept.run();
            sheet.dialog.dismiss();
        }));
        sheet.dialog.show();
    }

    interface Job { void run() throws IOException; }

    static void transfer(Context app, String name, Job job) {
        message(app, "กำลังดาวน์โหลด " + name);
        transfers.execute(() -> {
            try {
                job.run();
                message(app, "บันทึกใน Download/VEIL แล้ว");
            } catch (IOException | RuntimeException failure) {
                message(app, failure instanceof PageResponse ? "เว็บส่งหน้าลงชื่อเข้าหรือหน้ายืนยัน กรุณาเปิดไฟล์บนเว็บแล้วกดดาวน์โหลดอีกครั้ง" : "ดาวน์โหลดไม่สำเร็จ · " + name);
            }
        });
    }

    private static class PageResponse extends IOException { }

    static String mime(String type) {
        String value = type == null ? "" : type.split(";", 2)[0].trim();
        return value.matches("[a-zA-Z0-9!#$&^_.+-]+/[a-zA-Z0-9!#$&^_.+-]+") ? value : "application/octet-stream";
    }

    static Uri driveDownload(Uri page) {
        if (!"https".equals(page.getScheme()) || !"drive.google.com".equalsIgnoreCase(page.getHost())
                || page.getUserInfo() != null || (page.getPort() != -1 && page.getPort() != 443)) return null;
        java.util.List<String> parts = page.getPathSegments();
        int index = parts.indexOf("d");
        String id = parts.contains("file") && index >= 0 && index + 1 < parts.size()
                ? parts.get(index + 1) : "/open".equals(page.getPath()) ? page.getQueryParameter("id") : null;
        if (id == null || !id.matches("[a-zA-Z0-9_-]+")) return null;
        Uri.Builder link = Uri.parse("https://drive.usercontent.google.com/download").buildUpon()
                .appendQueryParameter("id", id).appendQueryParameter("export", "download");
        for (String key : new String[]{"resourcekey","authuser"}) {
            String value = page.getQueryParameter(key);
            if (value != null) link.appendQueryParameter(key, value);
        }
        return link.build();
    }

    private static boolean drive(URL url) {
        return url.getProtocol().equals("https") && port(url) == 443
                && ("drive.google.com".equalsIgnoreCase(url.getHost()) || "drive.usercontent.google.com".equalsIgnoreCase(url.getHost()));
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
        return safeName(guess);
    }

    static String safeName(String guess) {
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
        try { URL source = httpUrl(null, page); authenticated = sameOrigin(first, source) || (drive(first) && drive(source)); }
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
                    authenticated &= sameOrigin(current, next) || (drive(current) && drive(next));
                    current = next;
                    continue;
                }
                if (status != 200) throw new IOException("HTTP " + status);
                try (InputStream input = connection.getInputStream()) {
                    String disposition = connection.getHeaderField("Content-Disposition");
                    String actualType = connection.getContentType() == null ? mime : mime(connection.getContentType());
                    if ("text/html".equalsIgnoreCase(actualType) && disposition == null && !"text/html".equalsIgnoreCase(mime))
                        throw new PageResponse();
                    String finalName = disposition == null ? name : filename(current.toExternalForm(), disposition, actualType);
                    write(resolver, input, connection.getContentLengthLong(), finalName, actualType);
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
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VEIL/");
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

    static void message(Context context, String text) {
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(context, text, Toast.LENGTH_LONG).show());
    }
}
