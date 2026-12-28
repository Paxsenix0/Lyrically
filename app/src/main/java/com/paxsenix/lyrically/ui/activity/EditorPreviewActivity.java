package com.paxsenix.lyrically.ui.activity;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.Slider;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.ActivityEditorPreviewBinding;
import com.paxsenix.lyrically.databinding.BottomSheetEditorExportBinding;
import com.paxsenix.lyrically.databinding.ItemPreviewLineBinding;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.util.ThemeManager;

import android.view.Gravity;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.paxsenix.lyrically.editor.view.LyricCanvasView;
import com.paxsenix.lyrically.editor.model.SyllableData;
import com.paxsenix.lyrically.editor.model.TtmlGenerator;

public final class EditorPreviewActivity extends AppCompatActivity {

    private static final long TICK_MS = 16L;

    static SyllableData pendingData;
    static String pendingAudioPath;
    static Uri pendingAudioUri;
    static String pendingTrackName;
    static String pendingAuthorName;

    private static final String STATE_OFFSET_MS = "state_offset_ms";
    private static final String STATE_AUDIO_POS = "state_audio_pos";

    private SyllableData data;
    private MediaPlayer player;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    @Nullable private BottomSheetDialog activeExportSheet;
    private int pendingRestoreAudioPos = 0;

    private boolean userIsScrubbing = false;
    private boolean playing = false;
    private int appliedDynamicColorVersion;

    private ActivityEditorPreviewBinding binding;
    private LinearLayoutManager layoutManager;
    private PreviewAdapter adapter;

    private int currentLineIdx = Integer.MIN_VALUE;
    private long appliedOffsetMs = 0L;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (player == null || !playing) return;
            try {
                if (!userIsScrubbing) {
                    int pos = player.getCurrentPosition();
                    binding.seekBar.setValue(Math.max(binding.seekBar.getValueFrom(),
                            Math.min(binding.seekBar.getValueTo(), pos)));
                    binding.tvTimeCurrent.setText(TtmlGenerator.formatTimeShort(pos));
                    updatePlaybackPosition(pos, true);
                }
            } catch (IllegalStateException ignored) {
                playing = false;
                return;
            }
            if (playing) {
                handler.postDelayed(this, TICK_MS);
            }
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        appliedDynamicColorVersion = ThemeManager.getDynamicColorVersion();
        super.onCreate(savedInstanceState);
        binding = ActivityEditorPreviewBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        if (pendingData == null || (pendingAudioPath == null && pendingAudioUri == null) || pendingData.lines.isEmpty()) {
            Toast.makeText(this, R.string.editor_no_data, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (savedInstanceState != null) {
            appliedOffsetMs = savedInstanceState.getLong(STATE_OFFSET_MS, 0L);
            pendingRestoreAudioPos = Math.max(0, savedInstanceState.getInt(STATE_AUDIO_POS, 0));
        }
        data = pendingData;

        binding.toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        int baseDockBottom = Math.round(16f * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            binding.toolbar.setPadding(bars.left, bars.top, bars.right, 0);
            binding.previewDockInner.setPadding(binding.previewDockInner.getPaddingLeft(),
                    binding.previewDockInner.getPaddingTop(),
                    binding.previewDockInner.getPaddingRight(), baseDockBottom + bars.bottom);
            return insets;
        });

        binding.btnOffsetMinus.setOnClickListener(v -> nudgeTimingOffset(-50L));
        binding.btnOffsetPlus.setOnClickListener(v -> nudgeTimingOffset(50L));
        binding.btnOffsetReset.setOnClickListener(v -> {
            if (appliedOffsetMs != 0L) {
                nudgeTimingOffset(-appliedOffsetMs);
            }
        });

        layoutManager = new LinearLayoutManager(this);
        binding.rvPreviewLines.setLayoutManager(layoutManager);
        binding.rvPreviewLines.setItemAnimator(null);

        adapter = new PreviewAdapter(data, (position, line) -> {
            long start = line.startMs();
            if (start >= 0 && player != null) {
                seekToMs(start);
                if (!playing) {
                    startPlayback();
                }
            }
        });
        binding.rvPreviewLines.setAdapter(adapter);

        setupPlayer();

        ExpressiveMotion.attachSpringPress(binding.btnPlayPause);
        ExpressiveMotion.attachSpringPress(binding.btnSave);
        binding.btnPlayPause.setOnClickListener(v -> togglePlayPause());
        binding.btnSave.setOnClickListener(v -> showSaveOptionsDialog());

        binding.seekBar.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider s) {
                userIsScrubbing = true;
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider s) {
                userIsScrubbing = false;
                seekToMs((long) s.getValue());
            }
        });
        binding.seekBar.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                long pos = (long) value;
                binding.tvTimeCurrent.setText(TtmlGenerator.formatTimeShort(pos));
                updatePlaybackPosition(pos, false);
            }
        });

        updateOffsetLabel();
        if (pendingRestoreAudioPos > 0) {
            seekToMs(pendingRestoreAudioPos);
            pendingRestoreAudioPos = 0;
        } else {
            updatePlaybackPosition(0L, false);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong(STATE_OFFSET_MS, appliedOffsetMs);
        int pos = 0;
        if (player != null) {
            try { pos = Math.max(0, player.getCurrentPosition()); } catch (IllegalStateException ignored) {}
        }
        outState.putInt(STATE_AUDIO_POS, pos);
    }

    private void updateOffsetLabel() {
        if (appliedOffsetMs == 0L) {
            binding.tvOffset.setText(R.string.editor_offset_zero);
            binding.btnOffsetReset.setVisibility(View.GONE);
        } else {
            String sign = appliedOffsetMs > 0 ? "+" : "";
            binding.tvOffset.setText(getString(R.string.editor_offset_value, sign + appliedOffsetMs));
            binding.btnOffsetReset.setVisibility(View.VISIBLE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedDynamicColorVersion != ThemeManager.getDynamicColorVersion()) {
            recreate();
        }
    }

    private void setupPlayer() {
        try {
            player = new MediaPlayer();
            if (pendingAudioPath != null && !pendingAudioPath.isEmpty()) {
                player.setDataSource(pendingAudioPath);
            } else {
                player.setDataSource(this, pendingAudioUri);
            }
            player.prepare();
            int dur = player.getDuration();
            binding.seekBar.setValueFrom(0f);
            binding.seekBar.setValueTo(dur > 0 ? dur : 1f);
            binding.seekBar.setValue(0f);
            binding.tvTimeTotal.setText(TtmlGenerator.formatTimeShort(dur));
            player.setOnCompletionListener(mp -> {
                playing = false;
                handler.removeCallbacks(tick);
                binding.btnPlayPause.setText(R.string.editor_play);
                binding.btnPlayPause.setIconResource(R.drawable.ic_play_24);
            });
        } catch (Throwable t) {
            Toast.makeText(this, "Audio error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void togglePlayPause() {
        if (player == null) return;
        if (playing) pausePlayback();
        else startPlayback();
    }

    private void startPlayback() {
        if (player == null) return;
        try {
            player.start();
            playing = true;
            binding.btnPlayPause.setText(R.string.editor_pause);
            binding.btnPlayPause.setIconResource(R.drawable.ic_pause_24);
            handler.removeCallbacks(tick);
            handler.post(tick);
        } catch (IllegalStateException ignored) {
            playing = false;
        }
    }

    private void pausePlayback() {
        playing = false;
        handler.removeCallbacks(tick);
        if (player != null) {
            try {
                if (player.isPlaying()) player.pause();
            } catch (IllegalStateException ignored) {}
        }
        binding.btnPlayPause.setText(R.string.editor_play);
        binding.btnPlayPause.setIconResource(R.drawable.ic_play_24);
    }

    private void seekToMs(long ms) {
        if (player == null) return;
        try {
            int clamped = (int) Math.max(0L, Math.min(player.getDuration(), ms));
            player.seekTo(clamped);
            binding.seekBar.setValue(Math.max(binding.seekBar.getValueFrom(),
                    Math.min(binding.seekBar.getValueTo(), clamped)));
            binding.tvTimeCurrent.setText(TtmlGenerator.formatTimeShort(clamped));
            updatePlaybackPosition(clamped, true);
        } catch (IllegalStateException ignored) {}
    }

    private void updatePlaybackPosition(long audioMs, boolean autoScroll) {
        if (data == null) return;

        int idx = findActiveLineIndex(audioMs);
        adapter.updatePlayhead(binding.rvPreviewLines, audioMs, idx);

        if (idx != currentLineIdx) {
            int prev = currentLineIdx;
            currentLineIdx = idx;

            if (idx >= 0 && idx < data.lines.size()) {
                binding.tvLine.setText(getString(R.string.editor_preview_line_label,
                        idx + 1, data.lines.size()));
                if (autoScroll) {
                    scrollToLine(idx);
                }
            } else {
                int synced = countAnyTimedLines();
                binding.tvLine.setText(getString(R.string.editor_preview_ready,
                        synced, data.lines.size()));
            }

            if (prev >= 0 && prev < data.lines.size()) {
                adapter.notifyItemChanged(prev);
            }
            if (idx >= 0 && idx < data.lines.size()) {
                adapter.notifyItemChanged(idx);
            }
        }
    }

    private int findActiveLineIndex(long audioMs) {
        int idx = -1;
        for (int i = 0; i < data.lines.size(); i++) {
            SyllableData.Line l = data.lines.get(i);
            long start = l.startMs();
            long end = l.endMs();
            if (start < 0) continue;
            if (audioMs >= start && (end < 0 || audioMs < end)) {
                return i;
            }
            if (audioMs >= start) {
                idx = i;
            }
        }
        return idx;
    }

    private int countAnyTimedLines() {
        int count = 0;
        for (SyllableData.Line l : data.lines) {
            if (l.isAnyTimed()) count++;
        }
        return count;
    }

    private void scrollToLine(int idx) {
        binding.rvPreviewLines.post(() -> {
            int offset = Math.max(0, binding.rvPreviewLines.getHeight() / 3);
            layoutManager.scrollToPositionWithOffset(idx, offset);
        });
    }

    private void nudgeTimingOffset(long deltaMs) {
        if (data == null || deltaMs == 0L) return;
        data.shiftAllTimings(deltaMs);
        appliedOffsetMs += deltaMs;
        updateOffsetLabel();
        long pos = 0L;
        if (player != null) {
            try { pos = player.getCurrentPosition(); } catch (IllegalStateException ignored) {}
        }
        currentLineIdx = Integer.MIN_VALUE;
        adapter.notifyDataSetChanged();
        updatePlaybackPosition(pos, false);
    }

    private void showSaveOptionsDialog() {
        pausePlayback();
        final boolean hasLocalAudio = LocalUtils.isLocalAudioFilePath(pendingAudioPath);

        List<String> labels = new ArrayList<>();
        List<Integer> actions = new ArrayList<>();

        labels.add(getString(R.string.editor_export_download_elrc));
        actions.add(1);
        labels.add(getString(R.string.editor_export_download_lrc));
        actions.add(2);
        labels.add(getString(R.string.editor_export_download_ttml));
        actions.add(3);
        if (hasLocalAudio) {
            labels.add(getString(R.string.editor_export_embed_elrc));
            actions.add(4);
            labels.add(getString(R.string.editor_export_embed_ttml));
            actions.add(5);
        }
        labels.add(getString(R.string.editor_export_copy_elrc));
        actions.add(6);
        labels.add(getString(R.string.editor_export_copy_ttml));
        actions.add(7);

        if (activeExportSheet != null && activeExportSheet.isShowing()) {
            activeExportSheet.dismiss();
        }
        BottomSheetDialog sheet = new BottomSheetDialog(this, ThemeManager.getBottomSheetDialogTheme(this));
        activeExportSheet = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeExportSheet == sheet) activeExportSheet = null;
        });
        BottomSheetEditorExportBinding sheetBinding = BottomSheetEditorExportBinding.inflate(getLayoutInflater());
        float density = getResources().getDisplayMetrics().density;
        int colorOnSurface = MaterialColors.getColor(sheetBinding.getRoot(), com.google.android.material.R.attr.colorOnSurface, -1);

        for (int i = 0; i < labels.size(); i++) {
            final int act = actions.get(i);
            TextView row = new TextView(this);
            row.setText(labels.get(i));
            row.setTextSize(15f);
            row.setTextColor(colorOnSurface);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClickable(true);
            row.setFocusable(true);
            int bgRes = (i == 0) ? R.drawable.rv_ripple_top
                    : (i == labels.size() - 1) ? R.drawable.rv_ripple_bottom
                    : R.drawable.rv_ripple;
            row.setBackgroundResource(bgRes);
            int padH = Math.round(18f * density);
            int padV = Math.round(15f * density);
            row.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = Math.round(2f * density);
            row.setLayoutParams(lp);
            ExpressiveMotion.attachSpringPress(row);
            row.setOnClickListener(v -> {
                sheet.dismiss();
                executeExport(act);
            });
            sheetBinding.exportOptionsContainer.addView(row);
        }

        sheet.setContentView(sheetBinding.getRoot());
        sheet.show();
    }

    private void navigateBackToHome() {
        pendingData = null;
        pendingAudioPath = null;
        pendingAudioUri = null;
        pendingTrackName = null;
        pendingAuthorName = null;
        SyncTimingActivity.pendingData = null;
        SyncTimingActivity.pendingAudioPath = null;
        SyncTimingActivity.pendingAudioUri = null;
        SyncTimingActivity.pendingTrackName = null;
        SyncTimingActivity.pendingAuthorName = null;

        Intent home = new Intent(this, MainActivity.class);
        home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(home);
        finish();
    }

    private void executeExport(int action) {
        boolean needsStorage = (action >= 1 && action <= 5);
        if (needsStorage && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getApplicationContext().getPackageName()));
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (ActivityNotFoundException ignored) {
                    Toast.makeText(this, R.string.storage_permission_unavailable, Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }

        long duration = 0L;
        if (player != null) {
            try { duration = player.getDuration(); } catch (IllegalStateException ignored) {}
        }
        SyllableData exportData = data.copyWithFallbackTimings(duration);
        boolean includeSpeakers = AppPreferences.isIncludeSpeakerLabels(this);

        if (action == 6 || action == 7) {
            String text = (action == 7)
                    ? TtmlGenerator.generate(exportData, null)
                    : TtmlGenerator.generateElrc(exportData, includeSpeakers);
            ClipboardManager clip = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clip != null) {
                clip.setPrimaryClip(ClipData.newPlainText(action == 7 ? "TTML" : "LRC", text));
            }
            Toast.makeText(this, R.string.copied_message, Toast.LENGTH_SHORT).show();
            navigateBackToHome();
            return;
        }

        final Context appCtx = getApplicationContext();
        final String localPath = LocalUtils.isLocalAudioFilePath(pendingAudioPath) ? pendingAudioPath : null;
        final String title = pendingTrackName != null && !pendingTrackName.isEmpty() ? pendingTrackName : "Lyrics";
        final String author = pendingAuthorName != null ? pendingAuthorName : "";

        ioExecutor.execute(() -> {
            boolean ok;
            if (action == 1) {
                String elrc = TtmlGenerator.generateElrc(exportData, includeSpeakers);
                ok = LocalUtils.writeLrcToFile(appCtx, title, author, elrc, "Lyrically", localPath);
            } else if (action == 2) {
                String lrc = TtmlGenerator.generateSyncedLrc(exportData);
                ok = LocalUtils.writeLrcToFile(appCtx, title, author, lrc, "Lyrically", localPath);
            } else if (action == 3) {
                String ttml = TtmlGenerator.generate(exportData, null);
                ok = LocalUtils.writeTtmlToFile(appCtx, title, author, ttml, "Lyrically", localPath);
            } else if (action == 4) {
                String elrc = TtmlGenerator.generateElrc(exportData, includeSpeakers);
                ok = localPath != null && LocalUtils.embedLyricsInFile(appCtx, localPath, elrc);
            } else {
                String ttml = TtmlGenerator.generate(exportData, null);
                ok = localPath != null && LocalUtils.embedLyricsInFile(appCtx, localPath, ttml);
            }
            handler.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    Toast.makeText(this,
                            ok ? R.string.lyrics_saved_message : R.string.lyrics_save_failed_message,
                            Toast.LENGTH_SHORT).show();
                    if (ok) {
                        navigateBackToHome();
                    }
                }
            });
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        pausePlayback();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        playing = false;
        handler.removeCallbacks(tick);
        if (activeExportSheet != null && activeExportSheet.isShowing()) {
            activeExportSheet.dismiss();
        }
        activeExportSheet = null;
        ioExecutor.shutdown();
        if (player != null) {
            try { player.release(); } catch (Throwable ignored) {}
            player = null;
        }
    }

    private interface OnLineTapListener {
        void onLineTapped(int position, @NonNull SyllableData.Line line);
    }

    private static final class PreviewAdapter extends RecyclerView.Adapter<PreviewAdapter.VH> {

        private final SyllableData data;
        private final OnLineTapListener listener;
        private long playheadMs = -1L;
        private int activeIndex = -1;

        PreviewAdapter(@NonNull SyllableData data, @NonNull OnLineTapListener listener) {
            this.data = data;
            this.listener = listener;
        }

        void updatePlayhead(@NonNull RecyclerView rv, long ms, int activeIdx) {
            this.playheadMs = ms;
            this.activeIndex = activeIdx;
            for (int i = 0; i < rv.getChildCount(); i++) {
                RecyclerView.ViewHolder holder = rv.getChildViewHolder(rv.getChildAt(i));
                if (holder instanceof VH) {
                    ((VH) holder).canvas.setPlayheadMs(ms);
                }
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemPreviewLineBinding itemBinding = ItemPreviewLineBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false);
            return new VH(itemBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            SyllableData.Line line = data.lines.get(position);
            boolean isActive = (position == activeIndex);
            boolean hasTiming = line.isAnyTimed();

            float density = h.itemView.getResources().getDisplayMetrics().density;
            h.binding.previewLineCanvas.setBackgroundVocal(line.isBackground);
            h.binding.previewLineCanvas.setTextSizeSp(line.isBackground
                    ? (isActive ? 18f : 15.5f)
                    : (isActive ? 22f : 19f));
            h.binding.previewLineCanvas.setPadding(
                    line.isBackground ? Math.round(14f * density) : 0, 0, 0, 0);
            h.binding.previewLineCanvas.setAlignRight(data.duetMode && line.vocalist == 2);
            h.binding.previewLineCanvas.setNextTapIndex(-1);
            h.binding.previewLineCanvas.setLine(line);
            h.binding.previewLineCanvas.setPlayheadMs(playheadMs);

            float targetAlpha = isActive ? 1.0f : (hasTiming ? 0.52f : 0.30f);
            h.itemView.setAlpha(targetAlpha);

            h.itemView.setOnClickListener(v -> {
                int pos = h.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    listener.onLineTapped(pos, data.lines.get(pos));
                }
            });
        }

        @Override
        public int getItemCount() {
            return data.lines.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final ItemPreviewLineBinding binding;
            final LyricCanvasView canvas;

            VH(@NonNull ItemPreviewLineBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
                this.canvas = binding.previewLineCanvas;
            }
        }
    }
}
