package com.hideurl.browser;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.test.core.app.ApplicationProvider;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class WebDownloadsTest {
    @Test public void completedDownloadIsVisibleAndContainsOriginalBytes() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        ContentResolver resolver = context.getContentResolver();
        byte[] data = {4, 2, 1};
        String name = "veil-test-" + UUID.randomUUID() + ".bin";
        Uri uri = WebDownloads.write(resolver, new ByteArrayInputStream(data), data.length, name, "application/octet-stream");
        try (Cursor row = resolver.query(uri, new String[]{MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.IS_PENDING, MediaStore.Downloads.RELATIVE_PATH}, null, null, null);
             InputStream file = resolver.openInputStream(uri)) {
            assertNotNull(row);
            assertTrue(row.moveToFirst());
            assertEquals(name, row.getString(0));
            assertEquals(0, row.getInt(1));
            assertEquals("Download/VEIL/", row.getString(2));
            assertNotNull(file);
            for (byte expected : data) assertEquals(expected, file.read());
            assertEquals(-1, file.read());
        } finally {
            resolver.delete(uri, null, null);
        }
    }
}
