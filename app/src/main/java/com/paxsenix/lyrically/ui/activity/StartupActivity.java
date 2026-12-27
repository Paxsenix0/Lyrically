package com.paxsenix.lyrically.ui.activity;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.StartupBinding;

public class StartupActivity extends AppCompatActivity {

	private StartupBinding binding;
	private SharedPreferences startup;

	private final ActivityResultLauncher<String[]> mediaPermissionLauncher =
			registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
				boolean granted = hasMediaPermission();
				if (binding != null) {
					binding.switch1.setChecked(granted);
					binding.getStartedButton.setEnabled(granted);
					if (!granted) {
						Snackbar.make(binding.relativeLayout, R.string.permission_denied_message, Snackbar.LENGTH_SHORT).show();
					}
				}
			});

	private final ActivityResultLauncher<Intent> allFilesLauncher =
			registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
				if (binding != null) {
					updatePermissionStates();
				}
			});

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		EdgeToEdge.enable(this);
		super.onCreate(savedInstanceState);

		startup = getSharedPreferences("startup", MODE_PRIVATE);
		if (startup.contains("isDone")) {
			startActivity(new Intent(this, MainActivity.class));
			finish();
			return;
		}

		binding = StartupBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());

		ViewCompat.setOnApplyWindowInsetsListener(binding.body, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
			v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
			return insets;
		});

		setupClickHandlers();
		setupLogic();
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (binding != null) {
			updatePermissionStates();
		}
	}

	private void setupClickHandlers() {
		binding.nextButton.setOnClickListener(v -> showPermissionsStep());
		binding.musicAndAudioBody.setOnClickListener(v -> requestMediaPermission());
		binding.allFilesBody.setOnClickListener(v -> openManageAllFilesAccessPermission());

		binding.getStartedButton.setOnClickListener(v -> {
			startup.edit().putString("isDone", "true").apply();
			startActivity(new Intent(this, MainActivity.class));
			finish();
		});
	}

	private void showPermissionsStep() {
		binding.backgroundImage.transitionToStep(1);
		binding.layout1.animate()
				.alpha(0f)
				.setDuration(180)
				.withEndAction(() -> {
					binding.layout1.setVisibility(View.GONE);
					binding.layout2.setAlpha(0f);
					binding.layout2.setVisibility(View.VISIBLE);
					binding.layout2.animate().alpha(1f).setDuration(220).start();
				})
				.start();
	}

	private void requestMediaPermission() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			if (!hasMediaPermission()) {
				mediaPermissionLauncher.launch(new String[]{android.Manifest.permission.READ_MEDIA_AUDIO});
			}
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			if (!hasMediaPermission()) {
				mediaPermissionLauncher.launch(new String[]{
						android.Manifest.permission.READ_EXTERNAL_STORAGE,
						android.Manifest.permission.WRITE_EXTERNAL_STORAGE
				});
			}
		}
	}

	public void openManageAllFilesAccessPermission() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			try {
				Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
						Uri.parse("package:" + getApplicationContext().getPackageName()));
				allFilesLauncher.launch(intent);
			} catch (ActivityNotFoundException e) {
				try {
					allFilesLauncher.launch(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
				} catch (ActivityNotFoundException ignored) {
					Snackbar.make(binding.relativeLayout, R.string.storage_permission_unavailable, Snackbar.LENGTH_SHORT).show();
				}
			}
		} else {
			requestMediaPermission();
		}
	}

	private boolean hasMediaPermission() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			return checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
		}
		return true;
	}

	private boolean hasAllFilesPermission() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			return Environment.isExternalStorageManager();
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			return checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
		}
		return true;
	}

	private void updatePermissionStates() {
		boolean mediaGranted = hasMediaPermission();
		binding.switch1.setChecked(mediaGranted);
		binding.switch2.setChecked(hasAllFilesPermission());
		binding.getStartedButton.setEnabled(mediaGranted);
	}

	private void setupLogic() {
		int colorPrimary = MaterialColors.getColor(this, android.R.attr.colorPrimary, -1);
		colorSpecificWord(binding.title, getString(R.string.introduction_app_title), getString(R.string.app_name), colorPrimary);
		colorSpecificWord(binding.titlePermissions, getString(R.string.introduction_permission_title), getString(R.string.introduction_permission_title_half), colorPrimary);
		updatePermissionStates();
	}

	private void colorSpecificWord(TextView textView, String fullText, String wordToColor, int color) {
		SpannableString spannable = new SpannableString(fullText);
		int start = fullText.indexOf(wordToColor);
		if (start >= 0) {
			spannable.setSpan(new ForegroundColorSpan(color), start, start + wordToColor.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		textView.setText(spannable);
	}
}
