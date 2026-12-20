package org.telegram.luckgram.cicy;

import android.content.Context;

import org.telegram.luckgram.LuckgramSettings;
import org.telegram.messenger.browser.Browser;

/**
 * Luckgram spec 34: 「CiCy」 on the Discover tab opens the CiCy web app (the web build of cicy-mobile)
 * in the in-app browser: sign in to CiCy, see your machines, chat with their agents. Nothing from
 * Telegram is passed to the page; it keeps its own sign-in in the browser's storage.
 * Keep the key and the address in sync with iOS ({@code LuckgramCicy}) and desktop ({@code Luckgram::Cicy}).
 */
public final class LuckgramCicy {

    public static final String FEATURE_KEY = "cicy";
    public static final String URL = "https://m.cicy-ai.com/";

    private LuckgramCicy() {
    }

    public static boolean isEnabled() {
        return LuckgramSettings.isEnabled(FEATURE_KEY);
    }

    public static String title() {
        return "CiCy";
    }

    /** Opens the web app in the in-app browser, whatever the user's "open links in" setting is. */
    public static void open(Context context) {
        if (!Browser.openInTelegramBrowser(context, URL, null)) {
            Browser.openUrl(context, URL);
        }
    }
}
