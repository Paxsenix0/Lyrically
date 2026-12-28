package com.paxsenix.lyrically.data.cache;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Simple disk cache for processed translation/romanization outputs.
 */
public final class TranslationCache {

    private static final String TAG = "Lyrically-TransCache";
    private static final String CACHE_DIR = "translation_cache";
    private static final Object LOCK = new Object();

    private TranslationCache() {}

    @Nullable
    public static String read(@Nullable Context ctx, @NonNull String key) {
        if (ctx == null) return null;
        synchronized (LOCK) {
            File f = fileFor(ctx, key);
            if (!f.exists()) return null;
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[(int) f.length()];
                int off = 0, n;
                while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) {
                    off += n;
                }
                return new String(buf, 0, off, StandardCharsets.UTF_8);
            } catch (Throwable t) {
                Log.w(TAG, "read failed", t);
                return null;
            }
        }
    }

    public static void write(@Nullable Context ctx, @NonNull String key, @Nullable String value) {
        if (ctx == null || value == null) return;
        synchronized (LOCK) {
            File f = fileFor(ctx, key);
            File tmp = new File(f.getParentFile(), f.getName() + "." + System.nanoTime() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(value.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (Throwable t) {
                Log.w(TAG, "write failed", t);
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return;
            }
            if (!tmp.renameTo(f)) {
                if (f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
                if (!tmp.renameTo(f)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
            }
        }
    }

    public static void clear(@Nullable Context ctx) {
        if (ctx == null) return;
        synchronized (LOCK) {
            File dir = new File(ctx.getCacheDir(), CACHE_DIR);
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    @NonNull
    private static File fileFor(@NonNull Context ctx, @NonNull String key) {
        File dir = new File(ctx.getCacheDir(), CACHE_DIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, sha1(key));
    }

    @NonNull
    private static String sha1(@NonNull String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(h.length * 2);
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
