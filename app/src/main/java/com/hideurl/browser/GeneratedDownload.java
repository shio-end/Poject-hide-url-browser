package com.hideurl.browser;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.webkit.WebView;
import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Scanner;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.json.JSONException;
import org.json.JSONObject;

final class GeneratedDownload {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final String script;
    private String active;
    private JavaScriptReplyProxy owner;
    private ArrayBlockingQueue<byte[]> chunks;
    private static final byte[] FAILURE = new byte[0];

    GeneratedDownload(Activity activity, WebView view) {
        try (Scanner reader = new Scanner(activity.getResources().openRawResource(R.raw.generated_download), "UTF-8")) {
            script = reader.useDelimiter("\\A").next();
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
        java.util.Set<String> origins = java.util.Collections.singleton("*");
        WebViewCompat.addWebMessageListener(view, "VeilFilePort", origins, (v, message, origin, main, reply) -> {
            if (!main || !("https".equals(origin.getScheme()) || "http".equals(origin.getScheme()))) return;
            try {
                if (message.getType() != androidx.webkit.WebMessageCompat.TYPE_STRING) return;
                String data = message.getData();
                if (data == null || data.length() > 48000) return;
                JSONObject m = new JSONObject(data);
                String id = m.getString("id"), kind = m.getString("kind");
                if (id.length() > 80) return;
                if ("offer".equals(kind)) {
                    if (active != null || !view.isShown() || activity.isFinishing() || activity.isDestroyed()) {
                        send(reply,id,"close"); return;
                    }
                    long size = m.getLong("size");
                    if (size < 0) { send(reply,id,"close"); return; }
                    String type = WebDownloads.mime(m.optString("type"));
                    String label = m.optString("name");
                    String name = label.isEmpty() ? WebDownloads.filename("https://file.invalid/download", null, type)
                            : WebDownloads.safeName(label);
                    active = id;
                    owner = reply;
                    boolean[] started = {false};
                    WebDownloads.confirm(activity, origin.getAuthority(), name, () -> {
                        started[0] = true;
                        chunks = new ArrayBlockingQueue<>(1);
                        ArrayBlockingQueue<byte[]> queue = chunks;
                        Context app = activity.getApplicationContext();
                        WebDownloads.transfer(app, name, () -> {
                            try (InputStream input = stream(reply, id, size, queue)) {
                                WebDownloads.write(app.getContentResolver(), input, size, name, type);
                            } finally { ui.post(() -> finish(reply,id)); }
                        });
                    }, () -> { if (!started[0]) finish(reply,id); });
                } else if (reply == owner && id.equals(active) && chunks != null) {
                    if ("failed".equals(kind)) chunks.offer(FAILURE);
                    else if ("chunk".equals(kind)) chunks.offer(Base64.decode(m.getString("data"), Base64.DEFAULT));
                } else if ("failed".equals(kind) && view.isShown()) WebDownloads.message(activity,"เว็บสร้างไฟล์ดาวน์โหลดไม่สำเร็จ");
            } catch (JSONException | IllegalArgumentException | IllegalStateException ignored) { }
        });
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(view, script, origins);
    }

    void offer(WebView view, String url, String name) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebDownloads.message(view.getContext(),"กรุณาอัปเดต Android System WebView เพื่อดาวน์โหลดไฟล์ที่เว็บสร้าง"); return;
        }
        view.evaluateJavascript(script + "\nwindow.__veilOfferFile && window.__veilOfferFile("
                + JSONObject.quote(url) + "," + JSONObject.quote(name) + ")", null);
    }

    private InputStream stream(JavaScriptReplyProxy reply, String id, long size, ArrayBlockingQueue<byte[]> queue) {
        return new InputStream() {
            long remaining = size;
            ByteArrayInputStream buffer = new ByteArrayInputStream(FAILURE);
            @Override public int read(byte[] out, int off, int len) throws IOException {
                if (len == 0) return 0;
                if (buffer.available() == 0) {
                    if (remaining == 0) return -1;
                    ui.post(() -> send(reply,id,"read"));
                    byte[] next;
                    try { next = queue.poll(30, TimeUnit.SECONDS); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
                    if (next == null || next.length == 0 || next.length > remaining || next.length > 32768)
                        throw new IOException("Interrupted file transfer");
                    remaining -= next.length;
                    buffer = new ByteArrayInputStream(next);
                }
                return buffer.read(out,off,len);
            }
            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one,0,1) == -1 ? -1 : one[0] & 255;
            }
        };
    }

    private void finish(JavaScriptReplyProxy reply, String id) {
        send(reply,id,"close");
        if (id.equals(active)) { active = null; owner = null; chunks = null; }
    }

    private static void send(JavaScriptReplyProxy reply, String id, String kind) {
        try { reply.postMessage("{\"kind\":" + JSONObject.quote(kind) + ",\"id\":" + JSONObject.quote(id) + "}"); }
        catch (IllegalStateException detached) { /* The document has closed. */ }
    }
}
