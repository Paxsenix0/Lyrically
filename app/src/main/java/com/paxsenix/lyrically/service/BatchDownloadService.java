package com.paxsenix.lyrically.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.ui.activity.MainActivity;
import com.paxsenix.lyrically.net.HttpClient;
import com.paxsenix.lyrically.providers.FallbackLyricsFetcher;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.translation.LyricsProcessor;
import com.paxsenix.lyrically.ui.sheet.BatchOptionsBottomSheet;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.util.LyricsFormatUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class BatchDownloadService extends Service {

	private static final String TAG = "BatchDownloadService";
	private static final String CHANNEL_ID = "batch_download";
	private static final int NOTIF_ID = 4101;
	private static final String ACTION_START = "com.paxsenix.lyrically.action.BATCH_START";
	private static final String ACTION_CANCEL = "com.paxsenix.lyrically.action.BATCH_CANCEL";
	private static final long REQUEST_PACING_MS = 250L;

	public static final class BatchOptions {
		public final String lyricsType;
		public final String format;
		public final boolean embed;
		public final boolean skipExisting;

		public BatchOptions(String lyricsType, String format, boolean embed, boolean skipExisting) {
			this.lyricsType = lyricsType;
			this.format = format;
			this.embed = embed;
			this.skipExisting = skipExisting;
		}
	}

	public static final class BatchState {
		public final boolean running;
		public final boolean finished;
		public final boolean cancelled;
		public final String currentSongTitle;
		public final int completed;
		public final int total;
		public final int success;
		public final int noLyrics;
		public final int failed;
		public final int skipped;
		public final List<HashMap<String, Object>> failedSongs;
		public final BatchOptions options;

		public BatchState(boolean running, boolean finished, boolean cancelled,
						  String currentSongTitle, int completed, int total,
						  int success, int noLyrics, int failed, int skipped,
						  List<HashMap<String, Object>> failedSongs, BatchOptions options) {
			this.running = running;
			this.finished = finished;
			this.cancelled = cancelled;
			this.currentSongTitle = currentSongTitle != null ? currentSongTitle : "";
			this.completed = completed;
			this.total = total;
			this.success = success;
			this.noLyrics = noLyrics;
			this.failed = failed;
			this.skipped = skipped;
			this.failedSongs = failedSongs != null ? Collections.unmodifiableList(new ArrayList<>(failedSongs)) : Collections.emptyList();
			this.options = options;
		}

		public int percent() {
			return total > 0 ? Math.min(100, Math.round((completed * 100f) / total)) : 0;
		}
	}

	private static final MutableLiveData<BatchState> STATE = new MutableLiveData<>();
	private static final Object QUEUE_LOCK = new Object();
	private static List<HashMap<String, Object>> pendingSongs;
	private static BatchOptions pendingOptions;

	private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final AtomicInteger runGeneration = new AtomicInteger(0);

	private final ArrayList<HashMap<String, Object>> items = new ArrayList<>();
	private final ArrayList<HashMap<String, Object>> failedSongs = new ArrayList<>();
	private BatchOptions activeOptions = new BatchOptions(
			LyricsFormatUtils.TYPE_SYNCED, BatchOptionsBottomSheet.FORMAT_LRC, false, false);

	private int currentIndex;
	private int successCount;
	private int noLyricsCount;
	private int failedCount;
	private int skippedCount;
	private volatile boolean cancelled;

	public static LiveData<BatchState> getState() {
		return STATE;
	}

	public static boolean isRunning() {
		BatchState s = STATE.getValue();
		return s != null && s.running;
	}

	public static void startBatch(Context context, List<HashMap<String, Object>> songs, BatchOptions options) {
		if (context == null || songs == null || songs.isEmpty() || options == null) return;
		synchronized (QUEUE_LOCK) {
			pendingSongs = new ArrayList<>(songs);
			pendingOptions = options;
		}
		// Reset sticky STATE immediately so a previous cancelled=true doesn't auto-dismiss
		// the newly opened BatchProgressBottomSheet before onStartCommand() runs.
		STATE.postValue(new BatchState(true, false, false, "", 0, songs.size(),
				0, 0, 0, 0, Collections.emptyList(), options));
		Intent intent = new Intent(context, BatchDownloadService.class).setAction(ACTION_START);
		try {
			ContextCompat.startForegroundService(context, intent);
		} catch (Exception e) {
			Log.e(TAG, "Unable to start foreground batch service", e);
			STATE.postValue(new BatchState(false, true, true, "", 0, songs.size(),
					0, 0, songs.size(), 0, songs, options));
		}
	}

	public static void cancelBatch(Context context) {
		HttpClient.cancelByTag("batch");
		if (context == null) return;
		Intent intent = new Intent(context, BatchDownloadService.class).setAction(ACTION_CANCEL);
		try {
			context.startService(intent);
		} catch (Exception e) {
			Log.w(TAG, "Cancel intent delivery failed; stopping service", e);
			context.stopService(new Intent(context, BatchDownloadService.class));
		}
	}

	@Nullable
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		String action = intent != null ? intent.getAction() : ACTION_START;

		if (ACTION_CANCEL.equals(action)) {
			cancelAndStop();
			return START_NOT_STICKY;
		}

		List<HashMap<String, Object>> songsToRun;
		BatchOptions optionsToRun;
		synchronized (QUEUE_LOCK) {
			songsToRun = pendingSongs;
			optionsToRun = pendingOptions;
			pendingSongs = null;
			pendingOptions = null;
		}

		Notification initialNotif = buildNotification(this, getString(R.string.downloading_lyrics_text), -1);
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				startForeground(NOTIF_ID, initialNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
			} else {
				startForeground(NOTIF_ID, initialNotif);
			}
		} catch (Exception e) {
			Log.e(TAG, "startForeground failed", e);
			stopSelf();
			return START_NOT_STICKY;
		}

		if (songsToRun == null || songsToRun.isEmpty() || optionsToRun == null) {
			stopSelf();
			return START_NOT_STICKY;
		}

		HttpClient.cancelByTag("batch");
		mainHandler.removeCallbacksAndMessages(null);
		int generation = runGeneration.incrementAndGet();

		items.clear();
		items.addAll(songsToRun);
		failedSongs.clear();
		activeOptions = optionsToRun;
		currentIndex = 0;
		successCount = 0;
		noLyricsCount = 0;
		failedCount = 0;
		skippedCount = 0;
		cancelled = false;

		publishState(true, false, false, "");
		processNext(generation);
		return START_NOT_STICKY;
	}

	@Override
	public void onTimeout(int startId, int fgsType) {
		Log.w(TAG, "DataSync foreground service timeout reached; cancelling batch cleanly");
		cancelAndStop();
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		cancelled = true;
		runGeneration.incrementAndGet();
		HttpClient.cancelByTag("batch");
		mainHandler.removeCallbacksAndMessages(null);
		ioExecutor.shutdownNow();
	}

	private void cancelAndStop() {
		cancelled = true;
		runGeneration.incrementAndGet();
		HttpClient.cancelByTag("batch");
		mainHandler.removeCallbacksAndMessages(null);
		publishState(false, true, true, "");
		stopForegroundCompat();
		stopSelf();
	}

	private void processNext(final int generation) {
		if (cancelled || generation != runGeneration.get()) return;

		if (currentIndex >= items.size()) {
			publishState(false, true, false, "");
			stopForegroundCompat();
			stopSelf();
			return;
		}

		final HashMap<String, Object> song = items.get(currentIndex);
		final String title = song != null && song.get("title") != null ? song.get("title").toString() : "";
		final String author = song != null && song.get("author") != null ? song.get("author").toString() : "";
		final String filePath = song != null && song.get("data") != null ? song.get("data").toString() : "";

		publishState(true, false, false, title);
		updateNotification(title, items.isEmpty() ? 0 : Math.round((currentIndex * 100f) / items.size()));

		if (activeOptions.skipExisting && !filePath.isEmpty()) {
			ioExecutor.execute(() -> {
				if (cancelled || generation != runGeneration.get()) return;
				boolean alreadyHasLyrics = false;
				try {
					alreadyHasLyrics = LocalUtils.hasAnyLocalLyrics(getApplicationContext(), filePath);
				} catch (Throwable t) {
					Log.w(TAG, "Error checking existing local lyrics for " + title, t);
				}
				final boolean finalHasLyrics = alreadyHasLyrics;
				mainHandler.post(() -> {
					if (cancelled || generation != runGeneration.get()) return;
					if (finalHasLyrics) {
						skippedCount++;
						successCount++;
						currentIndex++;
						processNext(generation);
					} else {
						fetchSingleSong(generation, song, title, author, filePath);
					}
				});
			});
		} else {
			fetchSingleSong(generation, song, title, author, filePath);
		}
	}

	private void fetchSingleSong(final int generation, final HashMap<String, Object> song,
								 final String title, final String author, final String filePath) {
		if (cancelled || generation != runGeneration.get()) return;

		String encodedQuery = ProviderUtils.urlEncode((title + " " + author).trim());
		FallbackLyricsFetcher.fetch(getApplicationContext(), encodedQuery, "batch", title, author,
				new FallbackLyricsFetcher.Callback() {
					@Override
					public void onTrackResolved(String providerKey, String trackName, String authorName, String trackId) {
					}

					@Override
					public void onSuccess(String providerKey, String type, String lyrics, String ttmlLyrics, String appleJson) {
						if (cancelled || generation != runGeneration.get()) return;
						saveLyricsAsync(generation, song, title, author, filePath, type, lyrics, ttmlLyrics);
					}

					@Override
					public void onAllFailed(String lastError, boolean noLyricsOnly) {
						if (cancelled || generation != runGeneration.get()) return;
						if (noLyricsOnly) {
							noLyricsCount++;
						} else {
							failedCount++;
							if (song != null) failedSongs.add(song);
						}
						currentIndex++;
						scheduleNext(generation);
					}
				});
	}

	private void saveLyricsAsync(final int generation, final HashMap<String, Object> song,
								 final String title, final String author, final String filePath,
								 final String providerType, final String lyricsData, final String ttmlData) {
		final BatchOptions opts = activeOptions;
		final Context appCtx = getApplicationContext();

		ioExecutor.execute(() -> {
			if (cancelled || generation != runGeneration.get()) return;

			boolean ok;
			try {
				String effectiveType = providerType;
				String effectiveLyrics = lyricsData;
				String effectiveTtml = ttmlData;
				if (LyricsProcessor.isAnyFeatureEnabled(appCtx)) {
					LyricsProcessor.ProcessedResult processed =
							LyricsProcessor.process(appCtx, providerType, lyricsData, ttmlData);
					effectiveType = processed.type;
					effectiveLyrics = processed.lrc;
					effectiveTtml = processed.ttml;
				} else if (!AppPreferences.isRomanizationEnabled(appCtx) && effectiveTtml != null) {
					effectiveTtml = LyricsProcessor.stripTransliterations(effectiveTtml);
				}

				boolean wantTtml = BatchOptionsBottomSheet.FORMAT_TTML.equals(opts.format);
				String resolvedTtml = effectiveTtml;
				if (wantTtml && (resolvedTtml == null || resolvedTtml.trim().isEmpty())
						&& effectiveLyrics != null && !effectiveLyrics.trim().isEmpty()) {
					resolvedTtml = LyricsSerializer.buildTtmlFromLrc(effectiveLyrics, effectiveType);
				}
				boolean useTtml = wantTtml && resolvedTtml != null && !resolvedTtml.trim().isEmpty();
				boolean wantTxt = !opts.embed && !useTtml && LyricsFormatUtils.TYPE_UNSYNCED.equals(opts.lyricsType);
				String content = useTtml ? resolvedTtml : LyricsFormatUtils.convert(effectiveLyrics, effectiveType, opts.lyricsType);
				if (!useTtml && !wantTxt && !AppPreferences.isIncludeSpeakerLabels(appCtx)) {
					content = LyricsFormatUtils.stripSpeakerPrefixes(content);
				}
				String localPath = LocalUtils.isLocalAudioFilePath(filePath) ? filePath : null;

				if (content == null || content.trim().isEmpty()) {
					ok = false;
				} else if (opts.embed) {
					ok = localPath != null && LocalUtils.embedLyricsInFile(appCtx, localPath, content);
				} else if (useTtml) {
					ok = LocalUtils.writeTtmlToFile(appCtx, title, author, content, "Lyrically", localPath);
				} else if (wantTxt) {
					ok = LocalUtils.writeTxtToFile(appCtx, title, author, content, "Lyrically", localPath);
				} else {
					ok = LocalUtils.writeLrcToFile(appCtx, title, author, content, "Lyrically", localPath);
				}
			} catch (Throwable t) {
				Log.w(TAG, "Batch save failed for " + title, t);
				ok = false;
			}

			final boolean finalOk = ok;
			mainHandler.post(() -> {
				if (cancelled || generation != runGeneration.get()) return;
				if (finalOk) {
					successCount++;
				} else {
					failedCount++;
					if (song != null) failedSongs.add(song);
				}
				currentIndex++;
				scheduleNext(generation);
			});
		});
	}

	private void scheduleNext(final int generation) {
		if (cancelled || generation != runGeneration.get()) return;
		if (currentIndex >= items.size()) {
			processNext(generation);
		} else {
			mainHandler.postDelayed(() -> processNext(generation), REQUEST_PACING_MS);
		}
	}

	private void publishState(boolean running, boolean finished, boolean isCancelled, String title) {
		STATE.postValue(new BatchState(
				running,
				finished,
				isCancelled,
				title,
				currentIndex,
				items.size(),
				successCount,
				noLyricsCount,
				failedCount,
				skippedCount,
				failedSongs,
				activeOptions
		));
	}

	private void updateNotification(String text, int progress) {
		if (cancelled) return;
		ensureChannel(this);
		try {
			NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification(this, text, progress));
		} catch (SecurityException ignored) {
		}
	}

	private void stopForegroundCompat() {
		try {
			ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
		} catch (Exception ignored) {
		}
		NotificationManagerCompat.from(this).cancel(NOTIF_ID);
	}

	private static Notification buildNotification(Context context, String text, int progress) {
		ensureChannel(context);
		int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
				| (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);

		Intent openIntent = new Intent(context, MainActivity.class)
				.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
		PendingIntent contentPi = PendingIntent.getActivity(context, 4101, openIntent, piFlags);

		Intent cancelIntent = new Intent(context, BatchDownloadService.class).setAction(ACTION_CANCEL);
		PendingIntent cancelPi = PendingIntent.getService(context, 4102, cancelIntent, piFlags);

		NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
				.setSmallIcon(R.drawable.ic_download)
				.setContentTitle(context.getString(R.string.downloading_lyrics_text))
				.setContentText(text)
				.setContentIntent(contentPi)
				.addAction(R.drawable.ic_close, context.getString(R.string.cancel_text), cancelPi)
				.setOngoing(true)
				.setSilent(true)
				.setOnlyAlertOnce(true)
				.setPriority(NotificationCompat.PRIORITY_LOW);

		if (progress < 0) {
			builder.setProgress(0, 0, true);
		} else {
			builder.setProgress(100, progress, false);
		}
		return builder.build();
	}

	private static void ensureChannel(Context context) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			NotificationManager nm = context.getSystemService(NotificationManager.class);
			if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
				nm.createNotificationChannel(new NotificationChannel(
						CHANNEL_ID,
						context.getString(R.string.downloading_lyrics_text),
						NotificationManager.IMPORTANCE_LOW
				));
			}
		}
	}
}
