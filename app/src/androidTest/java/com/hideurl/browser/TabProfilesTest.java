package com.hideurl.browser;

import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import android.content.Context;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.UUID;
import org.junit.Test;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class TabProfilesTest {
    private static WebView activeWeb(View v) {
        if (v instanceof WebView && v.getVisibility() == View.VISIBLE) return (WebView) v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                WebView page = activeWeb(group.getChildAt(i));
                if (page != null) return page;
            }
        }
        return null;
    }

    private CookieManager cookies(MainActivity activity) {
        return WebViewCompat.getProfile(activeWeb(activity.getWindow().getDecorView())).getCookieManager();
    }

    private void switchFrom(int current, int next) {
        onView(withText("แท็บ " + current)).perform(click());
        onView(withText("แท็บ " + next)).perform(scrollTo(), click());
    }

    @Test public void addingAndDeletingTabsPreservesExistingIds() {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE));
        Context context = ApplicationProvider.getApplicationContext();
        context.getSharedPreferences("browser", 0).edit().clear().commit();
        context.getSharedPreferences("veil_account", 0).edit().putBoolean("introduced", true).commit();
        try (ActivityScenario<MainActivity> session = ActivityScenario.launch(MainActivity.class)) {
            onView(withText("แท็บ 1")).perform(click());
            onView(withText("เพิ่มแท็บ")).perform(click());
            onView(withText("แท็บ 10")).perform(click());
            onView(withContentDescription("จัดการแท็บ 10")).perform(scrollTo(), click());
            onView(withText("ลบแท็บ")).perform(scrollTo(), click());
            onView(withText("ยืนยันลบแท็บ")).perform(click());
            onView(withText("เพิ่มแท็บ")).perform(click());
            session.recreate();
            onView(withText("แท็บ 11")).perform(click());
            onView(withContentDescription("จัดการแท็บ 10")).check(androidx.test.espresso.assertion.ViewAssertions.doesNotExist());
        }
    }

    @Test public void sameSiteKeepsSeparateAccountsAcrossNineSlotsAndActivityRecreation() {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE));
        Context context = ApplicationProvider.getApplicationContext();
        context.getSharedPreferences("browser", 0).edit().clear().commit();
        context.getSharedPreferences("veil_account", 0).edit().putBoolean("introduced", true).commit();
        String site = "https://" + UUID.randomUUID() + ".example.test";
        try (ActivityScenario<MainActivity> session = ActivityScenario.launch(MainActivity.class)) {
            for (int i = 1; i <= 9; i++) {
                if (i > 1) switchFrom(i - 1, i);
                String cookie = "account=" + i;
                session.onActivity(a -> {
                    CookieManager jar = cookies(a);
                    assertNull(jar.getCookie(site));
                    jar.setCookie(site, cookie);
                    assertEquals(cookie, jar.getCookie(site));
                });
            }
            session.recreate();
            for (int i = 9; i >= 1; i--) {
                if (i < 9) switchFrom(i + 1, i);
                String cookie = "account=" + i;
                session.onActivity(a -> assertEquals(cookie, cookies(a).getCookie(site)));
            }
        }
    }
}
