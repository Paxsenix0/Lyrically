package com.paxsenix.lyrically.ui.activity;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.paxsenix.lyrically.R;

public class DebugActivity extends AppCompatActivity {

	public static final String EXTRA_ERROR = "error";

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		EdgeToEdge.enable(this);
		super.onCreate(savedInstanceState);
		setTitle(R.string.app_name);

		final String stackTrace = getIntent() != null ? getIntent().getStringExtra(EXTRA_ERROR) : null;
		final String report = stackTrace != null && !stackTrace.isEmpty()
				? stackTrace
				: getString(R.string.debug_no_error_details);

		final int padding = dp(16);

		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(padding, padding, padding, padding);

		ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
			v.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + bars.bottom);
			return insets;
		});

		TextView heading = new TextView(this);
		heading.setText(R.string.debug_stopped_unexpectedly);
		heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
		heading.setTypeface(Typeface.DEFAULT_BOLD);
		heading.setPadding(0, 0, 0, dp(12));
		root.addView(heading);

		ScrollView scrollView = new ScrollView(this);
		LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
		scrollView.setLayoutParams(scrollParams);

		TextView errorView = new TextView(this);
		errorView.setText(report);
		errorView.setTypeface(Typeface.MONOSPACE);
		errorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
		errorView.setTextIsSelectable(true);
		scrollView.addView(errorView);
		root.addView(scrollView);

		LinearLayout buttonBar = new LinearLayout(this);
		buttonBar.setOrientation(LinearLayout.HORIZONTAL);
		buttonBar.setGravity(Gravity.END);
		buttonBar.setPadding(0, dp(12), 0, 0);

		MaterialButton copyButton = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
		copyButton.setText(android.R.string.copy);
		copyButton.setOnClickListener(v -> copyToClipboard(report));
		LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		copyLp.setMarginEnd(dp(8));
		buttonBar.addView(copyButton, copyLp);

		MaterialButton restartButton = new MaterialButton(this);
		restartButton.setText(R.string.debug_restart);
		restartButton.setOnClickListener(v -> restartApp());
		buttonBar.addView(restartButton);

		root.addView(buttonBar);
		setContentView(root);
	}

	private void copyToClipboard(String text) {
		ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
		if (clipboard != null) {
			clipboard.setPrimaryClip(ClipData.newPlainText("Lyrically crash report", text));
			Toast.makeText(this, R.string.copied_message, Toast.LENGTH_SHORT).show();
		}
	}

	private void restartApp() {
		Intent launchIntent = getPackageManager().getLaunchIntentForPackage(getPackageName());
		if (launchIntent != null) {
			launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
			startActivity(launchIntent);
		}
		finishAffinity();
	}

	private int dp(int value) {
		float density = getResources().getDisplayMetrics().density;
		return Math.round(value * density);
	}
}
