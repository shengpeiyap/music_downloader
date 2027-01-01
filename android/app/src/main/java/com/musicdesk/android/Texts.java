package com.musicdesk.android;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.AtomicFile;
import java.io.File;
import java.util.Locale;
import org.json.JSONObject;

/** The texts in the language chosen in the app, for notifications too; that of the phone must not decide. */
final class Texts {
    private static final String LANGUAGE = "musicdesk-language";
    private static String language = "";
    private static long readAt = -1;

    private Texts() { }

    static Resources in(Context context, String language) {
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale("en".equals(language) ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE);
        return context.createConfigurationContext(configuration).getResources();
    }

    static String say(Context context, int text, Object... values) {
        Resources texts = in(context, language(context));
        return values.length == 0 ? texts.getString(text) : texts.getString(text, values);
    }

    /** Read from the file: the player runs in a process of its own, where AppSettings would never see a change. */
    static synchronized String language(Context context) {
        File file = new File(context.getFilesDir(), "musicdesk-settings.json");
        long changed = file.lastModified();
        if (changed == readAt) return language;
        JSONObject saved = PlaybackStore.read(new AtomicFile(file));
        if (saved != null) language = saved.optString(LANGUAGE);
        readAt = changed;
        return language;
    }
}
