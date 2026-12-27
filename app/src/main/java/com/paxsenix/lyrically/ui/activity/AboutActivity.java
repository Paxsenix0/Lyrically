package com.paxsenix.lyrically.ui.activity;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.snackbar.Snackbar;
import com.paxsenix.lyrically.BuildConfig;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.AboutBinding;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.ThemeManager;

public class AboutActivity extends AppCompatActivity {

	private AboutBinding binding;
	private int appliedDynamicColorVersion;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		EdgeToEdge.enable(this);
		appliedDynamicColorVersion = ThemeManager.getDynamicColorVersion();

		super.onCreate(savedInstanceState);
		binding = AboutBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());

		setupToolbar();
		setupLinks();
		setupInsets();

		binding.textview9.setText(getString(R.string.version_text) + " " + BuildConfig.VERSION_NAME);
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (appliedDynamicColorVersion != ThemeManager.getDynamicColorVersion()) {
			recreate();
		}
	}

	private void setupToolbar() {
		binding.Toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
	}

	private void setupLinks() {
		bindOpenUrl(binding.alex, "https://github.com/Paxsenix0");
		bindOpenUrl(binding.jereee, "https://t.me/Jerejbg");
		bindOpenUrl(binding.grimmjow, "https://github.com/grimmthejow");
		bindOpenUrl(binding.lambada10, "https://github.com/Lambada10");
		bindOpenUrl(binding.kyant0, "https://github.com/Kyant0");
		bindOpenUrl(binding.lysy, "https://github.com/pxeemo/LySy");
		bindOpenUrl(binding.lrcred, "https://lrc.red");
		bindOpenUrl(binding.geminiNeon, "https://gemini.google.com");
	}

	private void bindOpenUrl(View view, String url) {
		ExpressiveMotion.attachSpringPress(view);
		view.setOnClickListener(v -> {
			try {
				startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
			} catch (ActivityNotFoundException e) {
				Snackbar.make(binding.Coordinator, R.string.unavailable_text, Snackbar.LENGTH_SHORT).show();
			}
		});
	}

	private void setupInsets() {
		final int baseBottom = Math.round(32 * getResources().getDisplayMetrics().density);
		ViewCompat.setOnApplyWindowInsetsListener(binding.Coordinator, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
			binding.linear2.setPadding(bars.left, 0, bars.right, bars.bottom + baseBottom);
			return insets;
		});
	}
}
