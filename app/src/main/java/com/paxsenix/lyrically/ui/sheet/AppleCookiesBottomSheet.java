package com.paxsenix.lyrically.ui.sheet;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.textfield.TextInputEditText;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ThemeManager;

import java.util.List;

public class AppleCookiesBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "AppleCookiesBottomSheet";
	public static final String RESULT_KEY = "apple_cookies_changed";

	@Override
	public int getTheme() {
		return ThemeManager.getInputBottomSheetDialogTheme(getContext());
	}

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
		dialog.setOnShowListener(d -> {
			BottomSheetDialog bsd = (BottomSheetDialog) d;
			Window window = bsd.getWindow();
			if (window != null) {
				WindowCompat.setDecorFitsSystemWindows(window, false);
				View container = window.findViewById(com.google.android.material.R.id.container);
				if (container != null) container.setFitsSystemWindows(false);
				View coordinator = window.findViewById(com.google.android.material.R.id.coordinator);
				if (coordinator != null) coordinator.setFitsSystemWindows(false);
			}
			BottomSheetBehavior<?> behavior = bsd.getBehavior();
			behavior.setSkipCollapsed(true);
			behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		});
		return dialog;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.bottom_sheet_apple_cookies, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		final int baseLeft = view.getPaddingLeft();
		final int baseTop = view.getPaddingTop();
		final int baseRight = view.getPaddingRight();
		final int baseBottom = view.getPaddingBottom();

		ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
			Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
			Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
			int bottom = Math.max(bars.bottom, ime.bottom);
			v.setPadding(baseLeft + bars.left, baseTop, baseRight + bars.right, baseBottom + bottom);
			return WindowInsetsCompat.CONSUMED;
		});

		ViewCompat.setWindowInsetsAnimationCallback(view,
				new WindowInsetsAnimationCompat.Callback(WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
					@NonNull
					@Override
					public WindowInsetsCompat onProgress(@NonNull WindowInsetsCompat insets,
														 @NonNull List<WindowInsetsAnimationCompat> runningAnimations) {
						Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
						Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
						int bottom = Math.max(bars.bottom, ime.bottom);
						view.setPadding(baseLeft + bars.left, baseTop, baseRight + bars.right, baseBottom + bottom);
						return insets;
					}
				});

		TextInputEditText input = view.findViewById(R.id.cookies_input);
		String current = AppPreferences.getAppleCookies(requireContext());
		input.setText(current);
		if (input.getText() != null) {
			input.setSelection(input.getText().length());
		}

		view.findViewById(R.id.clear_button).setOnClickListener(v -> {
			AppPreferences.setAppleCookies(requireContext(), "");
			getParentFragmentManager().setFragmentResult(RESULT_KEY, new Bundle());
			dismiss();
		});

		view.findViewById(R.id.cancel_button).setOnClickListener(v -> dismiss());

		view.findViewById(R.id.save_button).setOnClickListener(v -> {
			String val = input.getText() != null ? input.getText().toString() : "";
			AppPreferences.setAppleCookies(requireContext(), val);
			getParentFragmentManager().setFragmentResult(RESULT_KEY, new Bundle());
			dismiss();
		});
	}
}
