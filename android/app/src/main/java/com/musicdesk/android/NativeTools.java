package com.musicdesk.android;

import android.content.Context;
import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.FFmpegSession;
import com.arthenica.ffmpegkit.ReturnCode;
import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;

/** Python and FFmpeg helpers shared by the page's bridge and the download service. */
final class NativeTools {
    private NativeTools() { }

    /** Synchronized: the bridge and the service may both be the first to need Python. */
    static synchronized PyObject downloader(Context context) {
        if (!Python.isStarted()) Python.start(new AndroidPlatform(context.getApplicationContext()));
        return Python.getInstance().getModule("musicdesk_downloader");
    }

    static void transcodeAudio(File input, File output, String format, double trimStart, double trimEnd) throws IOException {
        ArrayList<String> args = new ArrayList<>();
        args.add("-y");
        args.add("-i");
        args.add(input.getAbsolutePath());
        if (trimStart > 0.01) {
            args.add("-ss");
            args.add(String.format(java.util.Locale.US, "%.3f", trimStart));
        }
        if (trimEnd > trimStart + 0.05) {
            args.add("-t");
            args.add(String.format(java.util.Locale.US, "%.3f", trimEnd - trimStart));
        }
        args.add("-map"); args.add("0:a:0");
        args.add("-map_metadata"); args.add("0");
        args.add("-vn");
        if ("mp3".equalsIgnoreCase(format)) {
            args.add("-c:a"); args.add("libmp3lame"); args.add("-q:a"); args.add("2");
        } else if ("m4a".equalsIgnoreCase(format)) {
            args.add("-c:a"); args.add("aac"); args.add("-b:a"); args.add("192k");
        } else if ("flac".equalsIgnoreCase(format)) {
            args.add("-c:a"); args.add("flac");
        } else if ("wav".equalsIgnoreCase(format)) {
            args.add("-c:a"); args.add("pcm_s16le");
        } else if ("ogg".equalsIgnoreCase(format)) {
            args.add("-c:a"); args.add("libvorbis"); args.add("-q:a"); args.add("5");
        } else {
            throw new IOException("不支持的导出格式：" + format);
        }
        args.add(output.getAbsolutePath());
        FFmpegSession session = FFmpegKit.executeWithArguments(args.toArray(new String[0]));
        if (!ReturnCode.isSuccess(session.getReturnCode()) || !output.isFile() || output.length() == 0) {
            String details = session.getOutput();
            if (details != null && details.length() > 500) details = details.substring(details.length() - 500);
            throw new IOException("FFmpeg 转换失败。" + (details == null || details.trim().isEmpty() ? "" : "\n" + details));
        }
    }

    static void transcodeCoverToJpeg(File input, File output) throws IOException {
        String[] args = new String[]{"-y", "-i", input.getAbsolutePath(), "-frames:v", "1", "-q:v", "2", output.getAbsolutePath()};
        FFmpegSession session = FFmpegKit.executeWithArguments(args);
        if (!ReturnCode.isSuccess(session.getReturnCode()) || !output.isFile() || output.length() == 0) {
            String details = session.getOutput();
            if (details != null && details.length() > 300) details = details.substring(details.length() - 300);
            throw new IOException("封面转换失败。" + (details == null || details.trim().isEmpty() ? "" : "\n" + details));
        }
    }

    static String safeFilename(String filename) {
        String clean = filename == null ? "MusicDesk-download" : filename.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return clean.isEmpty() ? "MusicDesk-download" : clean;
    }

    static String extensionOf(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot);
    }

    static void deleteChildren(File directory) {
        File[] files = directory.listFiles();
        if (files != null) for (File file : files) {
            if (file.isDirectory()) deleteChildren(file);
            file.delete();
        }
    }
}
