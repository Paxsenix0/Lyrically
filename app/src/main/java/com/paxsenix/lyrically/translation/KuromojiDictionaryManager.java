package com.paxsenix.lyrically.translation;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atilika.kuromoji.dict.CharacterDefinitions;
import com.atilika.kuromoji.dict.ConnectionCosts;
import com.atilika.kuromoji.dict.InsertedDictionary;
import com.atilika.kuromoji.dict.TokenInfoDictionary;
import com.atilika.kuromoji.dict.UnknownDictionary;
import com.atilika.kuromoji.ipadic.Tokenizer;
import com.atilika.kuromoji.trie.DoubleArrayTrie;
import com.atilika.kuromoji.util.ResourceResolver;
import com.paxsenix.lyrically.net.ApiClient;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Manages the optional on-demand Kuromoji IPADIC Japanese dictionary.
 *
 * At runtime, Kuromoji streams the dictionary entries directly from the downloaded resource via a custom
 * {@link ResourceResolver}.
 */
public final class KuromojiDictionaryManager {

    private static final String TAG = "Lyrically-KuromojiDict";
    private static final String DICT_FILE_NAME = "kuromoji_ipadic_0.9.0.zip";
    private static final String DICT_TMP_NAME = "kuromoji_ipadic_0.9.0.zip.tmp";
    private static final String ENTRY_PREFIX = "com/atilika/kuromoji/ipadic/";
    public static final String DOWNLOAD_URL = "https://repo1.maven.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar";

    private static final String[] REQUIRED_ENTRIES = {
            ENTRY_PREFIX + "characterDefinitions.bin",
            ENTRY_PREFIX + "connectionCosts.bin",
            ENTRY_PREFIX + "doubleArrayTrie.bin",
            ENTRY_PREFIX + "tokenInfoDictionary.bin",
            ENTRY_PREFIX + "tokenInfoFeaturesMap.bin",
            ENTRY_PREFIX + "tokenInfoPartOfSpeechMap.bin",
            ENTRY_PREFIX + "tokenInfoTargetMap.bin",
            ENTRY_PREFIX + "unknownDictionary.bin"
    };

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService DOWNLOAD_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicReference<Call> ACTIVE_CALL = new AtomicReference<>();
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean(false);
    private static final AtomicInteger DOWNLOAD_GEN = new AtomicInteger(0);
    private static final Object FILE_LOCK = new Object();
    private static final CopyOnWriteArraySet<DownloadCallback> LISTENERS = new CopyOnWriteArraySet<>();

    public interface DownloadCallback {
        void onProgress(long downloadedBytes, long totalBytes);
        void onSuccess();
        void onError(@NonNull String message);
    }

    private KuromojiDictionaryManager() {}

    public static void addListener(@NonNull DownloadCallback listener) {
        LISTENERS.add(listener);
    }

    public static void removeListener(@NonNull DownloadCallback listener) {
        LISTENERS.remove(listener);
    }

    @NonNull
    public static File getDictionaryFile(@NonNull Context ctx) {
        return new File(ctx.getApplicationContext().getFilesDir(), DICT_FILE_NAME);
    }

    public static boolean isDownloaded(@Nullable Context ctx) {
        if (ctx == null) return false;
        synchronized (FILE_LOCK) {
            File f = getDictionaryFile(ctx);
            return f.isFile() && f.length() > 1_000_000L;
        }
    }

    public static long getInstalledSizeBytes(@Nullable Context ctx) {
        if (ctx == null) return 0L;
        synchronized (FILE_LOCK) {
            File f = getDictionaryFile(ctx);
            return f.isFile() ? f.length() : 0L;
        }
    }

    public static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    public static void cancelDownload() {
        DOWNLOAD_GEN.incrementAndGet();
        DOWNLOADING.set(false);
        Call c = ACTIVE_CALL.getAndSet(null);
        if (c != null) {
            c.cancel();
        }
    }

    public static boolean delete(@Nullable Context ctx) {
        if (ctx == null) return false;
        cancelDownload();
        synchronized (FILE_LOCK) {
            File f = getDictionaryFile(ctx);
            boolean deleted = !f.exists() || f.delete();
            File tmp = new File(ctx.getApplicationContext().getFilesDir(), DICT_TMP_NAME);
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            OfflineRomanizer.resetKuromoji();
            return deleted;
        }
    }

    /**
     * Loads a {@link Tokenizer} backed by the downloaded dictionary resource (or returns {@code null}
     * if not downloaded / corrupted).
     */
    @Nullable
    public static Tokenizer createTokenizer(@Nullable Context ctx) {
        if (!isDownloaded(ctx)) return null;
        File file = getDictionaryFile(ctx);
        try (ZipFile zip = new ZipFile(file)) {
            if (!hasAllRequiredEntries(zip)) {
                Log.w(TAG, "Kuromoji dictionary ZIP is incomplete; ignoring");
                return null;
            }
            ResourceResolver zipResolver = resourceName -> {
                String clean = resourceName == null ? "" : resourceName;
                while (clean.startsWith("/")) clean = clean.substring(1);
                ZipEntry entry = zip.getEntry(clean);
                if (entry == null) {
                    entry = zip.getEntry(ENTRY_PREFIX + clean);
                }
                if (entry == null) {
                    throw new IOException("Missing Kuromoji dictionary resource: " + resourceName);
                }
                return new BufferedInputStream(zip.getInputStream(entry), 32 * 1024);
            };
            ZipBackedBuilder builder = new ZipBackedBuilder(zipResolver);
            return builder.build();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to load downloaded Kuromoji dictionary", t);
            return null;
        }
    }

    public static void downloadAsync(@NonNull Context ctx, @Nullable DownloadCallback callback) {
        if (callback != null) {
            LISTENERS.add(callback);
        }
        if (!DOWNLOADING.compareAndSet(false, true)) {
            return;
        }
        final int gen = DOWNLOAD_GEN.incrementAndGet();
        final Context appCtx = ctx.getApplicationContext();
        DOWNLOAD_EXECUTOR.execute(() -> {
            File tmp = new File(appCtx.getFilesDir(), DICT_TMP_NAME);
            File target = getDictionaryFile(appCtx);
            try {
                if (gen != DOWNLOAD_GEN.get()) {
                    postErrorToListeners("Cancelled");
                    return;
                }
                OkHttpClient client = ApiClient.getClient().newBuilder()
                        .connectTimeout(20, TimeUnit.SECONDS)
                        .readTimeout(60, TimeUnit.SECONDS)
                        .callTimeout(5, TimeUnit.MINUTES)
                        .build();
                Request req = new Request.Builder()
                        .url(DOWNLOAD_URL)
                        .get()
                        .build();
                Call call = client.newCall(req);
                ACTIVE_CALL.set(call);
                if (gen != DOWNLOAD_GEN.get()) {
                    call.cancel();
                    ACTIVE_CALL.compareAndSet(call, null);
                    postErrorToListeners("Cancelled");
                    return;
                }
                try (Response resp = call.execute()) {
                    if (!resp.isSuccessful()) {
                        postErrorToListeners("HTTP " + resp.code());
                        return;
                    }
                    ResponseBody body = resp.body();
                    if (body == null) {
                        postErrorToListeners("Empty response");
                        return;
                    }
                    long total = body.contentLength();
                    long downloaded = 0L;
                    long lastEmitMs = 0L;
                    try (InputStream in = body.byteStream();
                         FileOutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[16 * 1024];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            if (call.isCanceled() || gen != DOWNLOAD_GEN.get()) {
                                //noinspection ResultOfMethodCallIgnored
                                tmp.delete();
                                postErrorToListeners("Cancelled");
                                return;
                            }
                            out.write(buf, 0, n);
                            downloaded += n;
                            long now = System.currentTimeMillis();
                            if (now - lastEmitMs >= 100L || (total > 0 && downloaded >= total)) {
                                lastEmitMs = now;
                                long d = downloaded;
                                MAIN.post(() -> {
                                    for (DownloadCallback l : LISTENERS) l.onProgress(d, total);
                                });
                            }
                        }
                        out.flush();
                    }
                } finally {
                    ACTIVE_CALL.compareAndSet(call, null);
                }

                if (gen != DOWNLOAD_GEN.get()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    postErrorToListeners("Cancelled");
                    return;
                }

                // Verify ZIP integrity before committing
                try (ZipFile zip = new ZipFile(tmp)) {
                    if (!hasAllRequiredEntries(zip)) {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                        postErrorToListeners("Downloaded archive is incomplete");
                        return;
                    }
                }

                synchronized (FILE_LOCK) {
                    if (gen != DOWNLOAD_GEN.get()) {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                        postErrorToListeners("Cancelled");
                        return;
                    }
                    if (!tmp.renameTo(target)) {
                        if (target.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            target.delete();
                        }
                        if (!tmp.renameTo(target)) {
                            //noinspection ResultOfMethodCallIgnored
                            tmp.delete();
                            postErrorToListeners("Failed to save dictionary file");
                            return;
                        }
                    }
                    OfflineRomanizer.resetKuromoji();
                }

                DOWNLOADING.set(false);
                MAIN.post(() -> {
                    for (DownloadCallback l : LISTENERS) l.onSuccess();
                });
            } catch (Throwable t) {
                if (tmp.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
                DOWNLOADING.set(false);
                if (gen != DOWNLOAD_GEN.get()) {
                    postErrorToListeners("Cancelled");
                } else {
                    String msg = t.getMessage();
                    postErrorToListeners((msg != null && !msg.trim().isEmpty()) ? msg : "Download failed");
                }
            } finally {
                if (gen == DOWNLOAD_GEN.get()) {
                    DOWNLOADING.set(false);
                }
            }
        });
    }

    private static boolean hasAllRequiredEntries(@NonNull ZipFile zip) {
        for (String name : REQUIRED_ENTRIES) {
            if (zip.getEntry(name) == null) return false;
        }
        return true;
    }

    private static void postErrorToListeners(@NonNull String message) {
        DOWNLOADING.set(false);
        MAIN.post(() -> {
            for (DownloadCallback l : LISTENERS) l.onError(message);
        });
    }

    /**
     * Exact override of {@link Tokenizer.Builder#loadDictionaries()} substituting our
     * {@link ZipFile}-backed {@link ResourceResolver} so no bundled classpath {@code .bin}
     * resources are required.
     */
    @SuppressWarnings("unchecked")
    private static final class ZipBackedBuilder extends Tokenizer.Builder {
        private final ResourceResolver zipResolver;

        ZipBackedBuilder(@NonNull ResourceResolver zipResolver) {
            super();
            this.zipResolver = zipResolver;
        }

        @Override
        protected void loadDictionaries() {
            this.penalties = new ArrayList<>();
            this.penalties.add(2);
            this.penalties.add(3000);
            this.penalties.add(7);
            this.penalties.add(1700);
            this.resolver = this.zipResolver;
            try {
                this.doubleArrayTrie = DoubleArrayTrie.newInstance(this.resolver);
                this.connectionCosts = ConnectionCosts.newInstance(this.resolver);
                this.tokenInfoDictionary = TokenInfoDictionary.newInstance(this.resolver);
                this.characterDefinitions = CharacterDefinitions.newInstance(this.resolver);
                this.unknownDictionary = UnknownDictionary.newInstance(
                        this.resolver, this.characterDefinitions, this.totalFeatures);
                this.insertedDictionary = new InsertedDictionary(this.totalFeatures);
            } catch (Exception e) {
                throw new RuntimeException("Could not load Kuromoji IPADIC dictionaries from storage", e);
            }
        }
    }
}
