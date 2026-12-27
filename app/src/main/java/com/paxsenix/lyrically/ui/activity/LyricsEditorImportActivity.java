package com.paxsenix.lyrically.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.ActivityEditorImportBinding;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.ThemeManager;

import java.io.File;
import com.paxsenix.lyrically.editor.model.SyllableData;

public final class LyricsEditorImportActivity extends AppCompatActivity {

    public static final String EXTRA_LYRICS = "extra_lyrics";
    public static final String EXTRA_AUDIO_PATH = "extra_audio_path";
    public static final String EXTRA_TRACK_NAME = "extra_track_name";
    public static final String EXTRA_AUTHOR_NAME = "extra_author_name";

    @NonNull
    public static Intent newIntent(@NonNull Context ctx,
                                   @Nullable String lyrics,
                                   @Nullable String audioPath,
                                   @Nullable String trackName,
                                   @Nullable String authorName) {
        Intent i = new Intent(ctx, LyricsEditorImportActivity.class);
        if (lyrics != null) i.putExtra(EXTRA_LYRICS, lyrics);
        if (audioPath != null) i.putExtra(EXTRA_AUDIO_PATH, audioPath);
        if (trackName != null) i.putExtra(EXTRA_TRACK_NAME, trackName);
        if (authorName != null) i.putExtra(EXTRA_AUTHOR_NAME, authorName);
        return i;
    }

    private ActivityEditorImportBinding binding;

    @Nullable private String audioPath;
    private String trackName = "";
    private String authorName = "";
    private int appliedDynamicColorVersion;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        appliedDynamicColorVersion = ThemeManager.getDynamicColorVersion();
        super.onCreate(savedInstanceState);
        binding = ActivityEditorImportBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        float density = getResources().getDisplayMetrics().density;
        int baseScrollBottom = Math.round(96f * density);
        int baseFabMargin = Math.round(20f * density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottomInset = Math.max(bars.bottom, ime.bottom);
            binding.scrollContent.setPadding(bars.left, 0, bars.right, baseScrollBottom + bottomInset);
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) binding.btnNext.getLayoutParams();
            lp.bottomMargin = baseFabMargin + bottomInset;
            binding.btnNext.setLayoutParams(lp);
            return insets;
        });

        ExpressiveMotion.attachSpringPress(binding.rowOptChar);
        binding.rowOptChar.setOnClickListener(v -> binding.switchCharByChar.toggle());

        ExpressiveMotion.attachSpringPress(binding.rowOptDuet);
        binding.rowOptDuet.setOnClickListener(v -> binding.switchDuet.toggle());

        ExpressiveMotion.attachSpringPress(binding.btnNext);
        binding.btnNext.setOnClickListener(v -> proceed());

        Intent intent = getIntent();
        trackName = nonNull(intent.getStringExtra(EXTRA_TRACK_NAME)).trim();
        authorName = nonNull(intent.getStringExtra(EXTRA_AUTHOR_NAME)).trim();
        String preAudio = intent.getStringExtra(EXTRA_AUDIO_PATH);
        if (preAudio != null && !preAudio.trim().isEmpty() && new File(preAudio).exists()) {
            audioPath = preAudio;
        }

        if (!trackName.isEmpty()) {
            binding.toolbar.setTitle(trackName);
            if (!authorName.isEmpty()) {
                binding.toolbar.setSubtitle(authorName);
            }
        } else if (!authorName.isEmpty()) {
            binding.toolbar.setTitle(authorName);
        }

        if (savedInstanceState == null) {
            String preLyrics = intent.getStringExtra(EXTRA_LYRICS);
            if (preLyrics != null && !preLyrics.trim().isEmpty()) {
                binding.inputLyrics.setText(preLyrics);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedDynamicColorVersion != ThemeManager.getDynamicColorVersion()) {
            recreate();
        }
    }

    private void proceed() {
        String lyrics = binding.inputLyrics.getText() == null ? "" : binding.inputLyrics.getText().toString();
        if (TextUtils.isEmpty(lyrics.trim())) {
            binding.inputLyrics.setError(getString(R.string.editor_lyrics_required));
            return;
        }
        if (audioPath == null) {
            Toast.makeText(this, R.string.editor_audio_required, Toast.LENGTH_SHORT).show();
            return;
        }

        SyllableData data = SyllableData.parse(
                lyrics,
                binding.switchCharByChar.isChecked(),
                binding.switchDuet.isChecked());
        if (data.lines.isEmpty()) {
            binding.inputLyrics.setError(getString(R.string.editor_lrc_required));
            return;
        }

        SyncTimingActivity.pendingData = data;
        SyncTimingActivity.pendingAudioPath = audioPath;
        SyncTimingActivity.pendingAudioUri = null;
        SyncTimingActivity.pendingTrackName = trackName;
        SyncTimingActivity.pendingAuthorName = authorName;

        startActivity(new Intent(this, SyncTimingActivity.class));
    }

    private static String nonNull(@Nullable String s) {
        return s != null ? s : "";
    }
}
