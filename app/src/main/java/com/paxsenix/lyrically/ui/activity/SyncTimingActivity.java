package com.paxsenix.lyrically.ui.activity;

import android.content.Intent;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.ActivitySyncTimingBinding;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.ThemeManager;

import java.util.Locale;
import com.paxsenix.lyrically.editor.view.LySyAdapter;
import com.paxsenix.lyrically.editor.model.SyllableData;
import com.paxsenix.lyrically.editor.model.TtmlGenerator;

public final class SyncTimingActivity extends AppCompatActivity {

    private static final long TICK_MS = 16L;
    private static final int SEEK_STEP_MS = 3_000;
    private static final long BACK_LEAD_IN_MS = 1_500L;
    private static final float[] SPEED_STEPS = {1.0f, 0.75f, 0.5f, 1.25f};

    static SyllableData pendingData;
    static String pendingAudioPath;
    static Uri pendingAudioUri;
    static String pendingTrackName;
    static String pendingAuthorName;

    private static final String STATE_LINE_IDX = "state_line_idx";
    private static final String STATE_WORD_IDX = "state_word_idx";
    private static final String STATE_SPEED_IDX = "state_speed_idx";
    private static final String STATE_AUDIO_POS = "state_audio_pos";

    private SyllableData data;
    private MediaPlayer player;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int speedIdx = 0;
    private int currentLineIndex = 0;
    private int currentWordIndex = -1;
    private int pendingRestoreAudioPos = 0;
    private boolean userIsScrubbing = false;
    private int appliedDynamicColorVersion;

    private ActivitySyncTimingBinding binding;
    private LinearLayoutManager layoutManager;
    private LySyAdapter adapter;

    private final OnBackPressedCallback leaveSyncCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            pauseAudio();
            new MaterialAlertDialogBuilder(SyncTimingActivity.this)
                    .setTitle(R.string.dialog_leave_sync_title)
                    .setMessage(R.string.dialog_leave_sync_message)
                    .setPositiveButton(R.string.action_leave, (d, w) -> finish())
                    .setNegativeButton(R.string.cancel_text, null)
                    .show();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (player == null) return;
            try {
                if (!userIsScrubbing && player.isPlaying()) {
                    int pos = player.getCurrentPosition();
                    float clamped = Math.max(binding.audioSlider.getValueFrom(),
                            Math.min(binding.audioSlider.getValueTo(), pos));
                    binding.audioSlider.setValue(clamped);
                    binding.tvCurrentTime.setText(TtmlGenerator.formatTimeShort(pos));
                    adapter.updateVisiblePlayhead(binding.rvLines, pos);
                }
            } catch (IllegalStateException ignored) {
                return;
            }
            if (player != null && player.isPlaying()) {
                handler.postDelayed(this, TICK_MS);
            }
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        appliedDynamicColorVersion = ThemeManager.getDynamicColorVersion();
        super.onCreate(savedInstanceState);
        binding = ActivitySyncTimingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        if (pendingData == null || (pendingAudioPath == null && pendingAudioUri == null) || pendingData.lines.isEmpty()) {
            Toast.makeText(this, R.string.editor_no_data, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        if (savedInstanceState != null) {
            currentLineIndex = savedInstanceState.getInt(STATE_LINE_IDX, 0);
            currentWordIndex = savedInstanceState.getInt(STATE_WORD_IDX, -1);
            speedIdx = savedInstanceState.getInt(STATE_SPEED_IDX, 0) % SPEED_STEPS.length;
            pendingRestoreAudioPos = Math.max(0, savedInstanceState.getInt(STATE_AUDIO_POS, 0));
        }

        data = pendingData;

        binding.toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        getOnBackPressedDispatcher().addCallback(this, leaveSyncCallback);

        int baseDockBottom = Math.round(14f * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            binding.toolbar.setPadding(bars.left, bars.top, bars.right, 0);
            binding.dockInner.setPadding(binding.dockInner.getPaddingLeft(), binding.dockInner.getPaddingTop(),
                    binding.dockInner.getPaddingRight(), baseDockBottom + bars.bottom);
            return insets;
        });

        ExpressiveMotion.attachSpringPress(binding.btnNextTap);
        ExpressiveMotion.attachSpringPress(binding.btnWordEnd);
        ExpressiveMotion.attachSpringPress(binding.btnBack);

        setupList();
        setupPlayer();
        setupControls();

        if (data.duetMode) {
            binding.btnVocalist.setVisibility(View.VISIBLE);
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            binding.btnSpeed.setVisibility(View.GONE);
        } else {
            binding.btnSpeed.setText(String.format(Locale.US, "%.2g×", SPEED_STEPS[speedIdx]));
        }

        if (pendingRestoreAudioPos > 0) {
            seekAudioTo(pendingRestoreAudioPos);
            pendingRestoreAudioPos = 0;
        }
        if (currentLineIndex > 0 && currentLineIndex < data.lines.size()) {
            scrollToLine(currentLineIndex);
        }

        refreshHeaderAndButtons();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_LINE_IDX, currentLineIndex);
        outState.putInt(STATE_WORD_IDX, currentWordIndex);
        outState.putInt(STATE_SPEED_IDX, speedIdx);
        outState.putInt(STATE_AUDIO_POS, (int) safeCurrentPosition());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedDynamicColorVersion != ThemeManager.getDynamicColorVersion()) {
            recreate();
        }
    }

    private void setupList() {
        layoutManager = new LinearLayoutManager(this);
        binding.rvLines.setLayoutManager(layoutManager);
        binding.rvLines.setItemAnimator(null);

        adapter = new LySyAdapter(data, new LySyAdapter.Callbacks() {
            @Override
            public void onLineClicked(int position, @NonNull SyllableData.Line line) {
                long start = line.startMs();
                if (start >= 0 && player != null) {
                    seekAudioTo(start);
                    if (!isAudioPlaying()) {
                        playAudio();
                    }
                } else {
                    currentLineIndex = position;
                    currentWordIndex = -1;
                    adapter.setCursor(currentLineIndex, currentWordIndex);
                    refreshHeaderAndButtons();
                }
            }

            @Override
            public void onEditClicked(int position, @NonNull SyllableData.Line line) {
                showEditLineDialog(position, line);
            }
        });
        binding.rvLines.setAdapter(adapter);
        adapter.setCursor(currentLineIndex, currentWordIndex);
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
            binding.audioSlider.setValueFrom(0f);
            binding.audioSlider.setValueTo(dur > 0 ? dur : 1f);
            binding.audioSlider.setValue(0f);
            binding.tvTotalTime.setText(TtmlGenerator.formatTimeShort(dur));
            player.setOnCompletionListener(mp -> {
                binding.btnPlayPause.setIconResource(R.drawable.ic_play_24);
                handler.removeCallbacks(tick);
            });
        } catch (Throwable t) {
            Toast.makeText(this, "Audio error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void setupControls() {
        binding.audioSlider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
                userIsScrubbing = true;
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                userIsScrubbing = false;
                seekAudioTo((long) slider.getValue());
            }
        });
        binding.audioSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                long ms = (long) value;
                binding.tvCurrentTime.setText(TtmlGenerator.formatTimeShort(ms));
                adapter.updateVisiblePlayhead(binding.rvLines, ms);
            }
        });

        binding.btnRewind.setOnClickListener(v -> seekRelative(-SEEK_STEP_MS));
        binding.btnForward.setOnClickListener(v -> seekRelative(SEEK_STEP_MS));
        binding.btnPlayPause.setOnClickListener(v -> togglePlayPause());
        binding.btnSpeed.setOnClickListener(v -> cycleSpeed());
        binding.btnBgToggle.setOnClickListener(v -> toggleCurrentLineBackground());
        binding.btnVocalist.setOnClickListener(v -> toggleVocalistFromCurrent());

        binding.btnNextTap.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            onNextTap();
        });
        binding.btnWordEnd.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            onWordEndTap();
        });
        binding.btnBack.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            onBackTap();
        });

        binding.btnPreview.setOnClickListener(v -> finishAndPreview());
    }

    private void onNextTap() {
        if (player == null || data.lines.isEmpty()) return;

        if (!isAudioPlaying()) {
            playAudio();
        }

        long now = safeCurrentPosition();

        if (currentLineIndex >= data.lines.size()) {
            finishAndPreview();
            return;
        }
        if (currentLineIndex < 0) {
            currentLineIndex = 0;
            currentWordIndex = -1;
        }

        SyllableData.Line curLine = data.lines.get(currentLineIndex);

        if (currentWordIndex >= 0 && currentWordIndex < curLine.syllables.size()) {
            SyllableData.Syllable prev = curLine.syllables.get(currentWordIndex);
            if (prev.endMs < 0) {
                prev.endMs = Math.max(prev.startMs, now);
            }
        }

        currentWordIndex++;

        if (currentWordIndex >= curLine.syllables.size()) {
            curLine.lineEndMs = Math.max(curLine.startMs(), now);
            currentLineIndex++;
            if (currentLineIndex >= data.lines.size()) {
                currentWordIndex = -1;
                adapter.setCursor(currentLineIndex, currentWordIndex);
                refreshHeaderAndButtons();
                return;
            }
            currentWordIndex = 0;
            scrollToLine(currentLineIndex);
        }

        SyllableData.Line activeLine = data.lines.get(currentLineIndex);
        if (currentWordIndex < activeLine.syllables.size()) {
            SyllableData.Syllable word = activeLine.syllables.get(currentWordIndex);
            word.startMs = now;
            word.endMs = -1;
            if (currentWordIndex == 0) {
                activeLine.lineStartMs = now;
                scrollToLine(currentLineIndex);
            }
        }

        adapter.updateVisiblePlayhead(binding.rvLines, now);
        adapter.setCursor(currentLineIndex, currentWordIndex);
        refreshHeaderAndButtons();
    }

    private void onWordEndTap() {
        if (player == null || currentLineIndex < 0 || currentLineIndex >= data.lines.size()) return;
        SyllableData.Line curLine = data.lines.get(currentLineIndex);
        if (currentWordIndex < 0 || currentWordIndex >= curLine.syllables.size()) return;

        SyllableData.Syllable word = curLine.syllables.get(currentWordIndex);
        if (word.startMs < 0) return;

        long now = Math.max(word.startMs, safeCurrentPosition());
        word.endMs = now;

        if (currentWordIndex + 1 >= curLine.syllables.size()) {
            curLine.lineEndMs = now;
            currentWordIndex = -1;
            currentLineIndex++;
            if (currentLineIndex < data.lines.size()) {
                scrollToLine(currentLineIndex);
            }
        }

        adapter.updateVisiblePlayhead(binding.rvLines, now);
        adapter.setCursor(currentLineIndex, currentWordIndex);
        refreshHeaderAndButtons();
    }

    private void onBackTap() {
        if (data.lines.isEmpty()) return;

        if (currentLineIndex >= data.lines.size()) {
            currentLineIndex = data.lines.size() - 1;
            SyllableData.Line last = data.lines.get(currentLineIndex);
            long targetSeek = last.startMs();
            last.clearTimings();
            currentWordIndex = -1;
            if (targetSeek >= 0) seekAudioTo(Math.max(0L, targetSeek - BACK_LEAD_IN_MS));
            scrollToLine(currentLineIndex);
        } else if (currentWordIndex == -1 && currentLineIndex > 0) {
            currentLineIndex--;
            SyllableData.Line prev = data.lines.get(currentLineIndex);
            long targetSeek = prev.startMs();
            prev.clearTimings();
            if (targetSeek >= 0) seekAudioTo(Math.max(0L, targetSeek - BACK_LEAD_IN_MS));
            scrollToLine(currentLineIndex);
        } else if (currentLineIndex >= 0) {
            SyllableData.Line cur = data.lines.get(currentLineIndex);
            long targetSeek = cur.startMs();
            cur.clearTimings();
            currentWordIndex = -1;
            if (targetSeek >= 0) seekAudioTo(Math.max(0L, targetSeek - BACK_LEAD_IN_MS));
        }

        adapter.setCursor(currentLineIndex, currentWordIndex);
        refreshHeaderAndButtons();
    }

    private void toggleCurrentLineBackground() {
        if (data.lines.isEmpty()) return;
        int idx = Math.max(0, Math.min(currentLineIndex, data.lines.size() - 1));
        SyllableData.Line line = data.lines.get(idx);
        line.isBackground = !line.isBackground;
        adapter.notifyItemChanged(idx);
        refreshHeaderAndButtons();
    }

    private void toggleVocalistFromCurrent() {
        if (data.lines.isEmpty()) return;
        int start = Math.max(0, Math.min(currentLineIndex, data.lines.size() - 1));
        for (int i = start; i < data.lines.size(); i++) {
            SyllableData.Line l = data.lines.get(i);
            l.vocalist = (l.vocalist == 1) ? 2 : 1;
        }
        adapter.notifyItemRangeChanged(start, data.lines.size() - start);
        int activeV = data.lines.get(start).vocalist;
        binding.btnVocalist.setText("v" + activeV);
    }

    private void showEditLineDialog(int position, @NonNull SyllableData.Line line) {
        pauseAudio();

        EditText editText = new EditText(this);
        editText.setText(line.toEditableText());
        editText.setHint(R.string.editor_edit_line_hint);
        editText.setSelection(editText.getText().length());

        CheckBox cbBg = new CheckBox(this);
        cbBg.setText(R.string.editor_edit_line_bg);
        cbBg.setChecked(line.isBackground);

        TextView tvPartLabel = new TextView(this);
        tvPartLabel.setText(R.string.editor_edit_line_part);

        Spinner spPart = new Spinner(this);
        String[] partLabels = new String[SyllableData.SONG_PARTS.length];
        int selectedPart = 0;
        for (int i = 0; i < SyllableData.SONG_PARTS.length; i++) {
            String p = SyllableData.SONG_PARTS[i];
            partLabels[i] = p.isEmpty() ? getString(R.string.editor_part_none) : p;
            if (p.equals(line.songPart)) selectedPart = i;
        }
        ArrayAdapter<String> partAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, partLabels);
        spPart.setAdapter(partAdapter);
        spPart.setSelection(selectedPart);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20f * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(editText);
        container.addView(cbBg);
        tvPartLabel.setPadding(0, pad / 2, 0, pad / 4);
        container.addView(tvPartLabel);
        container.addView(spPart);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.editor_edit_line_title)
                .setView(container)
                .setPositiveButton(R.string.save_text, (d, w) -> {
                    String updated = editText.getText() == null ? "" : editText.getText().toString().trim();
                    String strippedTokens = updated.replace("|", "").replace("<>", "").trim();
                    boolean textChanged = !strippedTokens.isEmpty() && !updated.equals(line.toEditableText());
                    if (textChanged) {
                        line.resplit(updated, data.charByChar);
                        if (position == currentLineIndex) {
                            currentWordIndex = -1;
                        }
                    }
                    line.isBackground = cbBg.isChecked();
                    int chosen = spPart.getSelectedItemPosition();
                    if (chosen >= 0 && chosen < SyllableData.SONG_PARTS.length) {
                        line.songPart = SyllableData.SONG_PARTS[chosen];
                    }
                    adapter.notifyDataSetChanged();
                    refreshHeaderAndButtons();
                })
                .setNeutralButton(R.string.editor_clear_line, (d, w) -> {
                    line.clearTimings();
                    if (position == currentLineIndex) {
                        currentWordIndex = -1;
                    }
                    adapter.notifyItemChanged(position);
                    refreshHeaderAndButtons();
                })
                .setNegativeButton(R.string.editor_delete_line, (d, w) -> {
                    if (data.lines.size() <= 1) return;
                    data.lines.remove(position);
                    if (currentLineIndex > position) {
                        currentLineIndex--;
                    } else if (currentLineIndex == position) {
                        currentLineIndex = Math.min(position, data.lines.size() - 1);
                        currentWordIndex = -1;
                    }
                    adapter.notifyDataSetChanged();
                    adapter.setCursor(currentLineIndex, currentWordIndex);
                    refreshHeaderAndButtons();
                })
                .show();
    }

    private void scrollToLine(int idx) {
        if (idx < 0 || idx >= data.lines.size()) return;
        binding.rvLines.post(() -> {
            int offset = Math.max(0, binding.rvLines.getHeight() / 5);
            layoutManager.scrollToPositionWithOffset(idx, offset);
        });
    }

    private void refreshHeaderAndButtons() {
        int total = data.lines.size();
        int done = data.timedLinesCount();
        binding.toolbar.setSubtitle(getString(R.string.editor_sync_progress, done, total));

        boolean hasAnyProgress = done > 0 || currentWordIndex >= 0 || currentLineIndex > 0;
        leaveSyncCallback.setEnabled(hasAnyProgress);

        boolean canEndWord = currentLineIndex >= 0
                && currentLineIndex < total
                && currentWordIndex >= 0
                && currentWordIndex < data.lines.get(currentLineIndex).syllables.size()
                && data.lines.get(currentLineIndex).syllables.get(currentWordIndex).startMs >= 0;
        binding.btnWordEnd.setEnabled(canEndWord);

        boolean canGoBack = currentLineIndex > 0 || currentWordIndex >= 0;
        binding.btnBack.setEnabled(canGoBack);

        String nextToken = peekNextToken();
        if (nextToken == null) {
            binding.btnNextTap.setText(R.string.editor_next_tap_preview_done);
            binding.btnNextTap.setIconResource(R.drawable.ic_check_circle_24);
        } else {
            String trimmed = nextToken.trim();
            if (trimmed.length() > 14) trimmed = trimmed.substring(0, 14) + "…";
            binding.btnNextTap.setText(getString(R.string.editor_next_tap_preview, trimmed));
            binding.btnNextTap.setIconResource(R.drawable.ic_arrow_forward_24);
        }

        if (currentLineIndex >= 0 && currentLineIndex < total) {
            SyllableData.Line activeLine = data.lines.get(currentLineIndex);
            binding.btnBgToggle.setAlpha(activeLine.isBackground ? 1.0f : 0.65f);
            binding.btnBgToggle.setText(activeLine.isBackground ? "BG ✓" : getString(R.string.editor_bg_badge));
            if (data.duetMode) {
                binding.btnVocalist.setText("v" + activeLine.vocalist);
            }
        }
    }

    @Nullable
    private String peekNextToken() {
        if (data.lines.isEmpty() || currentLineIndex >= data.lines.size()) return null;
        int lineIdx = Math.max(0, currentLineIndex);
        int nextWordIdx = currentWordIndex + 1;
        SyllableData.Line line = data.lines.get(lineIdx);
        if (nextWordIdx < line.syllables.size()) {
            return line.syllables.get(nextWordIdx).text;
        }
        if (lineIdx + 1 < data.lines.size() && !data.lines.get(lineIdx + 1).syllables.isEmpty()) {
            return data.lines.get(lineIdx + 1).syllables.get(0).text;
        }
        return null;
    }

    private boolean isAudioPlaying() {
        try {
            return player != null && player.isPlaying();
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    private long safeCurrentPosition() {
        try {
            return player == null ? 0L : Math.max(0L, player.getCurrentPosition());
        } catch (IllegalStateException ignored) {
            return 0L;
        }
    }

    private void togglePlayPause() {
        if (player == null) return;
        if (isAudioPlaying()) pauseAudio();
        else playAudio();
    }

    private void playAudio() {
        if (player == null) return;
        try {
            applySpeed(SPEED_STEPS[speedIdx]);
            player.start();
            binding.btnPlayPause.setIconResource(R.drawable.ic_pause_24);
            handler.removeCallbacks(tick);
            handler.post(tick);
        } catch (IllegalStateException ignored) {}
    }

    private void pauseAudio() {
        if (player == null) return;
        try {
            if (player.isPlaying()) player.pause();
        } catch (IllegalStateException ignored) {}
        binding.btnPlayPause.setIconResource(R.drawable.ic_play_24);
        handler.removeCallbacks(tick);
    }

    private void seekRelative(int deltaMs) {
        if (player == null) return;
        try {
            long target = Math.max(0L, Math.min(player.getDuration(), safeCurrentPosition() + deltaMs));
            seekAudioTo(target);
        } catch (IllegalStateException ignored) {}
    }

    private void seekAudioTo(long ms) {
        if (player == null) return;
        try {
            int clamped = (int) Math.max(0L, Math.min(player.getDuration(), ms));
            player.seekTo(clamped);
            binding.audioSlider.setValue(Math.max(binding.audioSlider.getValueFrom(),
                    Math.min(binding.audioSlider.getValueTo(), clamped)));
            binding.tvCurrentTime.setText(TtmlGenerator.formatTimeShort(clamped));
            adapter.updateVisiblePlayhead(binding.rvLines, clamped);
        } catch (IllegalStateException ignored) {}
    }

    private void cycleSpeed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        speedIdx = (speedIdx + 1) % SPEED_STEPS.length;
        float speed = SPEED_STEPS[speedIdx];
        binding.btnSpeed.setText(String.format(Locale.US, "%.2g×", speed));
        // Only apply PlaybackParams immediately while playing; calling setPlaybackParams()
        // on a paused MediaPlayer auto-starts playback on API 23+.
        if (isAudioPlaying()) {
            applySpeed(speed);
        }
    }

    private void applySpeed(float speed) {
        if (player == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        try {
            PlaybackParams p = player.getPlaybackParams();
            p.setSpeed(speed);
            p.setPitch(speed);
            player.setPlaybackParams(p);
        } catch (Throwable ignored) {}
    }

    private void finishAndPreview() {
        if (data == null) return;
        pauseAudio();

        EditorPreviewActivity.pendingData = data;
        EditorPreviewActivity.pendingAudioPath = pendingAudioPath;
        EditorPreviewActivity.pendingAudioUri = pendingAudioUri;
        EditorPreviewActivity.pendingTrackName = pendingTrackName;
        EditorPreviewActivity.pendingAuthorName = pendingAuthorName;
        startActivity(new Intent(this, EditorPreviewActivity.class));
    }

    @Override
    protected void onPause() {
        super.onPause();
        pauseAudio();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(tick);
        if (player != null) {
            try { player.release(); } catch (Throwable ignored) {}
            player = null;
        }
    }
}
