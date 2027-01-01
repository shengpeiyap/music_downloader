package com.musicdesk.android;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.os.Build;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** The page's five-band equalizer, applied to the native player's audio session. */
final class NativeEqualizer {
    /** Same as EQ_PRESETS on the page, in the order they are shown. */
    static final Map<String, int[]> PRESETS = new LinkedHashMap<>();
    static {
        PRESETS.put("flat", new int[]{0, 0, 0, 0, 0});
        PRESETS.put("bass", new int[]{6, 4, 0, -1, 0});
        PRESETS.put("vocal", new int[]{-2, -1, 3, 3, 0});
        PRESETS.put("treble", new int[]{-1, 0, 0, 4, 6});
        PRESETS.put("soft", new int[]{2, 1, 0, -2, -4});
    }
    /** Same centres as EQ_BANDS on the page. */
    private static final float[] CENTRES = {60, 250, 1000, 4000, 12000};
    /** Android wants the upper edge of each band: halfway between two centres, as the ear hears it. */
    private static final float[] EDGES = {122, 500, 2000, 6928, 20000};
    private final int session;
    private AudioEffect effect;

    NativeEqualizer(int session) { this.session = session; }

    /** @param settings {enabled, gains: five values in dB}, or null for no equalizer */
    void apply(JSONObject settings) {
        release();
        JSONArray gains = settings == null || !settings.optBoolean("enabled") ? null : settings.optJSONArray("gains");
        if (gains == null || gains.length() != CENTRES.length) return;
        try {
            effect = Build.VERSION.SDK_INT >= 28 ? precise(gains) : simple(gains);
            effect.setEnabled(true);
        } catch (RuntimeException unsupported) {
            // Some phones lack the effect; music without it is better than no music.
            release();
        }
    }

    void release() {
        if (effect != null) effect.release();
        effect = null;
    }

    private AudioEffect precise(JSONArray gains) {
        int channels = 2;
        DynamicsProcessing.Config config = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, channels,
                true, CENTRES.length, false, 0, false, 0, true).build();
        DynamicsProcessing.Eq bands = new DynamicsProcessing.Eq(true, true, CENTRES.length);
        for (int i = 0; i < CENTRES.length; i++) {
            bands.setBand(i, new DynamicsProcessing.EqBand(true, EDGES[i], gain(gains, i)));
        }
        config.setPreEqAllChannelsTo(bands);
        // Raised bands push loud songs past full scale; the limiter keeps them from crackling.
        config.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1, 60, 10, -1, 0));
        return new DynamicsProcessing(0, session, config);
    }

    private AudioEffect simple(JSONArray gains) {
        Equalizer equalizer = new Equalizer(0, session);
        short[] range = equalizer.getBandLevelRange();
        for (short band = 0; band < equalizer.getNumberOfBands(); band++) {
            double centre = Math.log(equalizer.getCenterFreq(band) / 1000.0);
            int nearest = 0;
            for (int i = 1; i < CENTRES.length; i++) {
                if (Math.abs(Math.log(CENTRES[i]) - centre) < Math.abs(Math.log(CENTRES[nearest]) - centre)) nearest = i;
            }
            equalizer.setBandLevel(band, (short) Math.max(range[0], Math.min(range[1], gain(gains, nearest) * 100)));
        }
        return equalizer;
    }

    private static float gain(JSONArray gains, int band) {
        return (float) Math.max(-12, Math.min(12, gains.optDouble(band, 0)));
    }
}
