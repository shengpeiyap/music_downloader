package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The lyrics of one song, split into lines by the rules of web/player.js (parseLRC, groupLyricTranslations,
 * renderPlainLyrics). Both must pass tests/lyrics_samples.txt. Free of Android classes, for JUnit.
 */
final class Lyrics {
    static final class Line {
        /** In seconds; -1 in lyrics without times. */
        final double time;
        final String text;
        final List<String> translations = new ArrayList<>();
        Line(double time, String text) { this.time = time; this.text = text; }
    }

    // [0-9], because \d is every digit of Unicode on Android.
    private static final String TIME = "([0-9]{1,3}):([0-9]{2})(?:[.:]([0-9]{1,3}))?";
    private static final Pattern LINE_TAG = Pattern.compile("\\[" + TIME + "\\]"), WORD_TAG = Pattern.compile("<" + TIME + ">");
    static final Lyrics NONE = new Lyrics("");  // needs the patterns above

    final List<Line> lines;
    final boolean timed;

    Lyrics(String text) {
        List<Line> found = new ArrayList<>();
        for (String line : text.split("\n")) addTimed(found, line);
        Collections.sort(found, (one, other) -> Double.compare(one.time, other.time));  // keeps equal times in order
        timed = !found.isEmpty();
        lines = timed ? grouped(found) : plain(text);
    }

    private static void addTimed(List<Line> found, String line) {
        List<Double> times = new ArrayList<>();
        int end = 0;
        for (Matcher tag = LINE_TAG.matcher(line); tag.find(); end = tag.end()) times.add(seconds(tag));
        String content = line.substring(end);
        Matcher word = WORD_TAG.matcher(content);
        if (!word.find()) {
            String text = trim(content);
            if (!text.isEmpty()) for (double time : times) found.add(new Line(time, text));
            return;
        }
        for (boolean more = true; more; ) {
            double time = seconds(word);
            int from = word.end();
            more = word.find();
            String text = trim(content.substring(from, more ? word.start() : content.length()));
            if (!text.isEmpty()) found.add(new Line(time, text));
        }
    }

    private static double seconds(Matcher tag) {
        String part = tag.group(3) == null ? "0" : tag.group(3);
        return Integer.parseInt(tag.group(1)) * 60 + Integer.parseInt(tag.group(2)) + Integer.parseInt((part + "00").substring(0, 3)) / 1000.0;
    }

    /** Lines with the same time are the original and its translations. */
    private static List<Line> grouped(List<Line> found) {
        List<Line> lines = new ArrayList<>();
        for (Line line : found) {
            Line last = lines.isEmpty() ? null : lines.get(lines.size() - 1);
            if (last != null && Math.abs(last.time - line.time) < 0.005) last.translations.add(line.text);
            else lines.add(line);
        }
        return lines;
    }

    private static List<Line> plain(String text) {
        List<Line> lines = new ArrayList<>();
        for (String line : text.split("\n")) if (!trim(line).isEmpty()) lines.add(new Line(-1, trim(line)));
        return lines;
    }

    /** As in JavaScript: also without the spaces that String.trim() leaves, such as the wide Chinese one. */
    private static String trim(String text) {
        int from = 0, to = text.length();
        while (from < to && isSpace(text.charAt(from))) from++;
        while (to > from && isSpace(text.charAt(to - 1))) to--;
        return text.substring(from, to);
    }

    private static boolean isSpace(char each) { return Character.isWhitespace(each) || Character.isSpaceChar(each) || each == '\uFEFF'; }

    /** The line being sung, or -1 before the first one and in lyrics without times. */
    int at(double seconds) {
        int line = -1;
        if (timed) while (line + 1 < lines.size() && lines.get(line + 1).time <= seconds) line++;
        return line;
    }

    /** Seconds until the next line begins, or -1 after the last one. */
    double untilNext(double seconds) {
        int next = at(seconds) + 1;
        return timed && next < lines.size() ? lines.get(next).time - seconds : -1;
    }

    boolean translated() {
        for (Line line : lines) if (!line.translations.isEmpty()) return true;
        return false;
    }
}
