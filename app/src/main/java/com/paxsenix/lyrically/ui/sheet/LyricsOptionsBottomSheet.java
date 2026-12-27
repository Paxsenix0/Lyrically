package com.paxsenix.lyrically.ui.sheet;

import android.app.Dialog;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.ui.widget.CubicBezierCurveView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

public class LyricsOptionsBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "LyricsOptionsBottomSheet";
	public static final String RESULT_KEY = "lyrics_options_action";
	public static final String EXTRA_ACTION = "action";
	public static final String EXTRA_REBIND_LAYOUT = "rebind_layout";

	public static final String ACTION_REFRESH = "refresh";
	public static final String ACTION_LOAD_LOCAL = "load_local";
	public static final String ACTION_PROVIDERS = "providers";
	public static final String ACTION_CUSTOMIZATION_CHANGED = "customization_changed";
	public static final String ACTION_OFFSET_CHANGED = "offset_changed";

	private static final String ARG_HAS_LOCAL_FILE = "has_local_file";
	private static final String ARG_TRACK_TITLE = "track_title";
	private static final String ARG_TRACK_ARTIST = "track_artist";
	private static final String ARG_IS_TIMED = "is_timed";

	private String trackTitle = "";
	private String trackArtist = "";
	private boolean isTimedTrack = true;
	private int currentOffsetMs = 0;

	private View cardLyricsOffset;
	private TextView tvLyricsOffsetValue;
	private MaterialButton btnResetOffset;
	private Slider sliderLyricsOffset;

	private TextView tvCustomFontName;
	private MaterialButton btnClearFont;
	private MaterialButtonToggleGroup toggleFontWeight;
	private TextView tvTextSizeValue;
	private Slider sliderTextSize;
	private TextView tvLetterSpacingValue;
	private Slider sliderLetterSpacing;
	private TextView tvLineSpacingValue;
	private Slider sliderLineSpacing;
	private TextView tvInactiveScaleValue;
	private Slider sliderInactiveScale;
	private TextView tvAnchorPositionValue;
	private Slider sliderAnchorPosition;

	private TextView tvLiftHeightValue;
	private Slider sliderLiftHeight;
	private TextView tvLiftStiffnessValue;
	private Slider sliderLiftStiffness;
	private TextView tvPopScaleValue;
	private Slider sliderPopScale;
	private TextView tvSweepFeatherValue;
	private Slider sliderSweepFeather;
	private TextView tvGlowIntensityValue;
	private Slider sliderGlowIntensity;
	private TextView tvGlowThresholdValue;
	private Slider sliderGlowThreshold;
	private TextView tvInactiveOpacityValue;
	private Slider sliderInactiveOpacity;

	private TextView tvAnimDurationValue;
	private Slider sliderAnimDuration;
	private TextView tvWaveStaggerValue;
	private Slider sliderWaveStagger;
	private TextView tvCurveCoords;
	private CubicBezierCurveView curveEditor;

	private View lyricsBlurSection;
	private MaterialSwitch switchLyricsBlur;
	private View lyricsBlurStrengthContainer;
	private TextView tvBlurStrengthValue;
	private Slider sliderBlurStrength;
	private MaterialSwitch switchBgAnimated;
	private TextView tvBgSaturationValue;
	private Slider sliderBgSaturation;
	private MaterialSwitch switchKeepScreenOn;
	private MaterialSwitch switchShowCredits;

	private boolean bindingState = false;

	private final ActivityResultLauncher<String[]> fontPickerLauncher =
			registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onFontUriPicked);

	public static LyricsOptionsBottomSheet newInstance(boolean hasLocalFile,
													   @Nullable String trackTitle,
													   @Nullable String trackArtist,
													   boolean isTimed) {
		LyricsOptionsBottomSheet sheet = new LyricsOptionsBottomSheet();
		Bundle args = new Bundle();
		args.putBoolean(ARG_HAS_LOCAL_FILE, hasLocalFile);
		args.putString(ARG_TRACK_TITLE, trackTitle != null ? trackTitle : "");
		args.putString(ARG_TRACK_ARTIST, trackArtist != null ? trackArtist : "");
		args.putBoolean(ARG_IS_TIMED, isTimed);
		sheet.setArguments(args);
		return sheet;
	}

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		Dialog dialog = super.onCreateDialog(savedInstanceState);
		if (dialog instanceof BottomSheetDialog) {
			BottomSheetBehavior<?> behavior = ((BottomSheetDialog) dialog).getBehavior();
			behavior.setSkipCollapsed(true);
			behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		}
		return dialog;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
							 @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.bottom_sheet_lyrics_options, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		boolean hasLocal = getArguments() != null && getArguments().getBoolean(ARG_HAS_LOCAL_FILE, false);
		trackTitle = getArguments() != null ? getArguments().getString(ARG_TRACK_TITLE, "") : "";
		trackArtist = getArguments() != null ? getArguments().getString(ARG_TRACK_ARTIST, "") : "";
		isTimedTrack = getArguments() == null || getArguments().getBoolean(ARG_IS_TIMED, true);

		MaterialButton btnRefresh = view.findViewById(R.id.btn_action_refresh);
		MaterialButton btnProviders = view.findViewById(R.id.btn_action_providers);
		MaterialButton btnLocal = view.findViewById(R.id.btn_action_local);
		MaterialButton btnReset = view.findViewById(R.id.btn_reset_defaults);
		MaterialButton btnPickFont = view.findViewById(R.id.btn_pick_font);

		cardLyricsOffset = view.findViewById(R.id.card_lyrics_offset);
		tvLyricsOffsetValue = view.findViewById(R.id.tv_lyrics_offset_value);
		btnResetOffset = view.findViewById(R.id.btn_reset_offset);
		sliderLyricsOffset = view.findViewById(R.id.slider_lyrics_offset);
		MaterialButton btnOffsetMinus500 = view.findViewById(R.id.btn_offset_minus_500);
		MaterialButton btnOffsetMinus100 = view.findViewById(R.id.btn_offset_minus_100);
		MaterialButton btnOffsetPlus100 = view.findViewById(R.id.btn_offset_plus_100);
		MaterialButton btnOffsetPlus500 = view.findViewById(R.id.btn_offset_plus_500);

		tvCustomFontName = view.findViewById(R.id.tv_custom_font_name);
		btnClearFont = view.findViewById(R.id.btn_clear_font);
		toggleFontWeight = view.findViewById(R.id.toggle_font_weight);
		tvTextSizeValue = view.findViewById(R.id.tv_text_size_value);
		sliderTextSize = view.findViewById(R.id.slider_text_size);
		tvLetterSpacingValue = view.findViewById(R.id.tv_letter_spacing_value);
		sliderLetterSpacing = view.findViewById(R.id.slider_letter_spacing);
		tvLineSpacingValue = view.findViewById(R.id.tv_line_spacing_value);
		sliderLineSpacing = view.findViewById(R.id.slider_line_spacing);
		tvInactiveScaleValue = view.findViewById(R.id.tv_inactive_scale_value);
		sliderInactiveScale = view.findViewById(R.id.slider_inactive_scale);
		tvAnchorPositionValue = view.findViewById(R.id.tv_anchor_position_value);
		sliderAnchorPosition = view.findViewById(R.id.slider_anchor_position);

		tvLiftHeightValue = view.findViewById(R.id.tv_lift_height_value);
		sliderLiftHeight = view.findViewById(R.id.slider_lift_height);
		tvLiftStiffnessValue = view.findViewById(R.id.tv_lift_stiffness_value);
		sliderLiftStiffness = view.findViewById(R.id.slider_lift_stiffness);
		tvPopScaleValue = view.findViewById(R.id.tv_pop_scale_value);
		sliderPopScale = view.findViewById(R.id.slider_pop_scale);
		tvSweepFeatherValue = view.findViewById(R.id.tv_sweep_feather_value);
		sliderSweepFeather = view.findViewById(R.id.slider_sweep_feather);
		tvGlowIntensityValue = view.findViewById(R.id.tv_glow_intensity_value);
		sliderGlowIntensity = view.findViewById(R.id.slider_glow_intensity);
		tvGlowThresholdValue = view.findViewById(R.id.tv_glow_threshold_value);
		sliderGlowThreshold = view.findViewById(R.id.slider_glow_threshold);
		tvInactiveOpacityValue = view.findViewById(R.id.tv_inactive_opacity_value);
		sliderInactiveOpacity = view.findViewById(R.id.slider_inactive_opacity);

		tvAnimDurationValue = view.findViewById(R.id.tv_anim_duration_value);
		sliderAnimDuration = view.findViewById(R.id.slider_anim_duration);
		tvWaveStaggerValue = view.findViewById(R.id.tv_wave_stagger_value);
		sliderWaveStagger = view.findViewById(R.id.slider_wave_stagger);
		tvCurveCoords = view.findViewById(R.id.tv_curve_coords);
		curveEditor = view.findViewById(R.id.curve_editor);

		lyricsBlurSection = view.findViewById(R.id.lyrics_blur_section);
		switchLyricsBlur = view.findViewById(R.id.switch_lyrics_blur);
		lyricsBlurStrengthContainer = view.findViewById(R.id.lyrics_blur_strength_container);
		tvBlurStrengthValue = view.findViewById(R.id.tv_blur_strength_value);
		sliderBlurStrength = view.findViewById(R.id.slider_blur_strength);
		switchBgAnimated = view.findViewById(R.id.switch_bg_animated);
		tvBgSaturationValue = view.findViewById(R.id.tv_bg_saturation_value);
		sliderBgSaturation = view.findViewById(R.id.slider_bg_saturation);
		switchKeepScreenOn = view.findViewById(R.id.switch_keep_screen_on);
		switchShowCredits = view.findViewById(R.id.switch_show_credits);

		btnLocal.setVisibility(hasLocal ? View.VISIBLE : View.GONE);

		boolean showOffsetCard = isTimedTrack && (!trackTitle.trim().isEmpty() || !trackArtist.trim().isEmpty());
		cardLyricsOffset.setVisibility(showOffsetCard ? View.VISIBLE : View.GONE);
		sliderLyricsOffset.setLabelFormatter(v -> String.format(Locale.US, "%+d ms", Math.round(v)));
		sliderLyricsOffset.addOnChangeListener((slider, value, fromUser) -> {
			if (!bindingState && fromUser) {
				applyTrackOffset(Math.round(value));
			}
		});
		btnOffsetMinus500.setOnClickListener(v -> applyTrackOffset(currentOffsetMs - 500));
		btnOffsetMinus100.setOnClickListener(v -> applyTrackOffset(currentOffsetMs - 100));
		btnOffsetPlus100.setOnClickListener(v -> applyTrackOffset(currentOffsetMs + 100));
		btnOffsetPlus500.setOnClickListener(v -> applyTrackOffset(currentOffsetMs + 500));
		btnResetOffset.setOnClickListener(v -> applyTrackOffset(0));

		btnRefresh.setOnClickListener(v -> {
			emitAction(ACTION_REFRESH, false);
			dismiss();
		});
		btnProviders.setOnClickListener(v -> {
			emitAction(ACTION_PROVIDERS, false);
			dismiss();
		});
		btnLocal.setOnClickListener(v -> {
			emitAction(ACTION_LOAD_LOCAL, false);
			dismiss();
		});

		btnPickFont.setOnClickListener(v -> fontPickerLauncher.launch(new String[]{
				"font/*",
				"application/x-font-ttf",
				"application/x-font-otf",
				"application/font-sfnt",
				"application/octet-stream",
				"*/*"
		}));

		btnClearFont.setOnClickListener(v -> {
			AppPreferences.clearLyricsCustomFont(requireContext());
			bindCurrentValues();
			emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
		});

		btnReset.setOnClickListener(v -> {
			AppPreferences.resetLyricsCustomization(requireContext());
			bindCurrentValues();
			curveEditor.playPreview();
			emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			Toast.makeText(requireContext(), R.string.lyrics_reset_done, Toast.LENGTH_SHORT).show();
		});

		toggleFontWeight.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
			if (bindingState || !isChecked) return;
			String weight = AppPreferences.FONT_WEIGHT_BOLD;
			if (checkedId == R.id.btn_weight_regular) {
				weight = AppPreferences.FONT_WEIGHT_REGULAR;
			} else if (checkedId == R.id.btn_weight_medium) {
				weight = AppPreferences.FONT_WEIGHT_MEDIUM;
			}
			AppPreferences.setLyricsFontWeight(requireContext(), weight);
			emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
		});

		sliderLetterSpacing.setLabelFormatter(v -> String.format(Locale.US, "%+.2f", v / 100f));
		sliderInactiveScale.setLabelFormatter(v -> String.format(Locale.US, "%.2fx", v / 100f));
		sliderPopScale.setLabelFormatter(v -> String.format(Locale.US, "%.2fx", v / 100f));
		sliderBgSaturation.setLabelFormatter(v -> String.format(Locale.US, "%.1fx", v / 100f));

		sliderTextSize.addOnChangeListener((slider, value, fromUser) -> {
			tvTextSizeValue.setText(String.format(Locale.US, "%.0f sp", value));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsTextSizeSp(requireContext(), value);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		sliderLetterSpacing.addOnChangeListener((slider, value, fromUser) -> {
			float em = value / 100f;
			tvLetterSpacingValue.setText(String.format(Locale.US, "%+.2f em", em));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsLetterSpacing(requireContext(), em);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		sliderLineSpacing.addOnChangeListener((slider, value, fromUser) -> {
			int dp = Math.round(value);
			tvLineSpacingValue.setText(String.format(Locale.US, "%d dp", dp));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsLineSpacingDp(requireContext(), dp);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		sliderInactiveScale.addOnChangeListener((slider, value, fromUser) -> {
			float scale = value / 100f;
			tvInactiveScaleValue.setText(String.format(Locale.US, "%.2fx", scale));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsInactiveScale(requireContext(), scale);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		sliderAnchorPosition.addOnChangeListener((slider, value, fromUser) -> {
			int pct = Math.round(value);
			tvAnchorPositionValue.setText(String.format(Locale.US, "%d%%", pct));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsAnchorPercent(requireContext(), pct);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		sliderLiftHeight.addOnChangeListener((slider, value, fromUser) -> {
			tvLiftHeightValue.setText(String.format(Locale.US, "%.1f dp", value));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsLiftDp(requireContext(), value);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		sliderLiftStiffness.addOnChangeListener((slider, value, fromUser) -> {
			tvLiftStiffnessValue.setText(String.format(Locale.US, "%.0f", value));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsLiftStiffness(requireContext(), value);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		sliderPopScale.addOnChangeListener((slider, value, fromUser) -> {
			float scale = value / 100f;
			tvPopScaleValue.setText(String.format(Locale.US, "%.2fx", scale));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsPopScale(requireContext(), scale);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		sliderSweepFeather.addOnChangeListener((slider, value, fromUser) -> {
			tvSweepFeatherValue.setText(String.format(Locale.US, "%.0f dp", value));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsSweepFeatherDp(requireContext(), value);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		sliderGlowIntensity.addOnChangeListener((slider, value, fromUser) -> {
			tvGlowIntensityValue.setText(String.format(Locale.US, "%.0f%%", value));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsGlowIntensity(requireContext(), value / 100f);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		sliderGlowThreshold.addOnChangeListener((slider, value, fromUser) -> {
			int ms = Math.round(value);
			tvGlowThresholdValue.setText(String.format(Locale.US, "%d ms", ms));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsGlowThresholdMs(requireContext(), ms);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		sliderInactiveOpacity.addOnChangeListener((slider, value, fromUser) -> {
			int pct = Math.round(value);
			tvInactiveOpacityValue.setText(String.format(Locale.US, "%d%%", pct));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsInactiveOpacity(requireContext(), pct);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		sliderAnimDuration.addOnChangeListener((slider, value, fromUser) -> {
			int ms = Math.round(value);
			tvAnimDurationValue.setText(String.format(Locale.US, "%d ms", ms));
			curveEditor.setPreviewDurationMs(ms);
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsAnimDurationMs(requireContext(), ms);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		sliderWaveStagger.addOnChangeListener((slider, value, fromUser) -> {
			int ms = Math.round(value);
			tvWaveStaggerValue.setText(String.format(Locale.US, "%d ms", ms));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsWaveStaggerMs(requireContext(), ms);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		curveEditor.setOnCurveChangedListener(new CubicBezierCurveView.OnCurveChangedListener() {
			@Override
			public void onCurveChanged(float x1, float y1, float x2, float y2, boolean fromUser) {
				updateCurveLabel(x1, y1, x2, y2);
			}

			@Override
			public void onCurveChangeFinished(float x1, float y1, float x2, float y2) {
				updateCurveLabel(x1, y1, x2, y2);
				AppPreferences.setLyricsAnimCurve(requireContext(), x1, y1, x2, y2);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		view.findViewById(R.id.chip_preset_apple).setOnClickListener(v ->
				applyCurvePreset(0.40f, 0.10f, 0.00f, 1.00f));
		view.findViewById(R.id.chip_preset_snappy).setOnClickListener(v ->
				applyCurvePreset(0.20f, 0.00f, 0.00f, 1.00f));
		view.findViewById(R.id.chip_preset_smooth).setOnClickListener(v ->
				applyCurvePreset(0.25f, 0.10f, 0.25f, 1.00f));
		view.findViewById(R.id.chip_preset_expressive).setOnClickListener(v ->
				applyCurvePreset(0.30f, 0.00f, 0.15f, 1.18f));

		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
			lyricsBlurSection.setVisibility(View.GONE);
		} else {
			lyricsBlurSection.setVisibility(View.VISIBLE);
			sliderBlurStrength.setLabelFormatter(v -> String.format(Locale.US, "%.0f%%", v));
			switchLyricsBlur.setOnCheckedChangeListener((buttonView, isChecked) -> {
				lyricsBlurStrengthContainer.setAlpha(isChecked ? 1f : 0.45f);
				sliderBlurStrength.setEnabled(isChecked);
				if (!bindingState) {
					AppPreferences.setLyricsBlurEnabled(requireContext(), isChecked);
					emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
				}
			});
			sliderBlurStrength.addOnChangeListener((slider, value, fromUser) -> {
				tvBlurStrengthValue.setText(String.format(Locale.US, "%.0f%%", value));
				if (!bindingState && fromUser) {
					AppPreferences.setLyricsBlurStrength(requireContext(), value / 100f);
					emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
				}
			});
		}

		switchBgAnimated.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (!bindingState) {
				AppPreferences.setLyricsBgAnimated(requireContext(), isChecked);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		sliderBgSaturation.addOnChangeListener((slider, value, fromUser) -> {
			float sat = value / 100f;
			tvBgSaturationValue.setText(String.format(Locale.US, "%.1fx", sat));
			if (!bindingState && fromUser) {
				AppPreferences.setLyricsBgSaturation(requireContext(), sat);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		switchKeepScreenOn.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (!bindingState) {
				AppPreferences.setLyricsKeepScreenOn(requireContext(), isChecked);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
			}
		});

		switchShowCredits.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (!bindingState) {
				AppPreferences.setLyricsShowCredits(requireContext(), isChecked);
				emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
			}
		});

		bindCurrentValues();
	}

	private void applyCurvePreset(float x1, float y1, float x2, float y2) {
		curveEditor.setCurve(x1, y1, x2, y2, true);
		updateCurveLabel(x1, y1, x2, y2);
		AppPreferences.setLyricsAnimCurve(requireContext(), x1, y1, x2, y2);
		emitAction(ACTION_CUSTOMIZATION_CHANGED, false);
	}

	private void bindCurrentValues() {
		Context ctx = requireContext();
		bindingState = true;
		try {
			String fontName = AppPreferences.getLyricsCustomFontName(ctx);
			boolean hasCustomFont = !AppPreferences.getLyricsCustomFontPath(ctx).isEmpty()
					&& AppPreferences.loadLyricsCustomTypeface(ctx) != null;
			if (hasCustomFont) {
				tvCustomFontName.setText(!fontName.isEmpty() ? fontName : "custom_font");
				btnClearFont.setVisibility(View.VISIBLE);
			} else {
				tvCustomFontName.setText(R.string.lyrics_custom_font_default);
				btnClearFont.setVisibility(View.GONE);
			}

			String weight = AppPreferences.getLyricsFontWeight(ctx);
			if (AppPreferences.FONT_WEIGHT_REGULAR.equals(weight)) {
				toggleFontWeight.check(R.id.btn_weight_regular);
			} else if (AppPreferences.FONT_WEIGHT_MEDIUM.equals(weight)) {
				toggleFontWeight.check(R.id.btn_weight_medium);
			} else {
				toggleFontWeight.check(R.id.btn_weight_bold);
			}

			float textSize = snapStep(AppPreferences.getLyricsTextSizeSp(ctx), 24f, 44f, 1f);
			sliderTextSize.setValue(textSize);
			tvTextSizeValue.setText(String.format(Locale.US, "%.0f sp", textSize));

			float letterSpacingSteps = snapStep(Math.round(AppPreferences.getLyricsLetterSpacing(ctx) * 100f), -5f, 10f, 1f);
			sliderLetterSpacing.setValue(letterSpacingSteps);
			tvLetterSpacingValue.setText(String.format(Locale.US, "%+.2f em", letterSpacingSteps / 100f));

			float lineSpacing = snapStep(AppPreferences.getLyricsLineSpacingDp(ctx), 8f, 56f, 2f);
			sliderLineSpacing.setValue(lineSpacing);
			tvLineSpacingValue.setText(String.format(Locale.US, "%d dp", Math.round(lineSpacing)));

			float inactiveScalePct = snapStep(AppPreferences.getLyricsInactiveScale(ctx) * 100f, 85f, 100f, 1f);
			sliderInactiveScale.setValue(inactiveScalePct);
			tvInactiveScaleValue.setText(String.format(Locale.US, "%.2fx", inactiveScalePct / 100f));

			float anchorPct = snapStep(AppPreferences.getLyricsAnchorPercent(ctx), 5f, 40f, 1f);
			sliderAnchorPosition.setValue(anchorPct);
			tvAnchorPositionValue.setText(String.format(Locale.US, "%d%%", Math.round(anchorPct)));

			float liftDp = snapStep(AppPreferences.getLyricsLiftDp(ctx), 0f, 6f, 0.5f);
			sliderLiftHeight.setValue(liftDp);
			tvLiftHeightValue.setText(String.format(Locale.US, "%.1f dp", liftDp));

			float stiffness = snapStep(AppPreferences.getLyricsLiftStiffness(ctx), 10f, 120f, 5f);
			sliderLiftStiffness.setValue(stiffness);
			tvLiftStiffnessValue.setText(String.format(Locale.US, "%.0f", stiffness));

			float popScalePct = snapStep(AppPreferences.getLyricsPopScale(ctx) * 100f, 100f, 130f, 2f);
			sliderPopScale.setValue(popScalePct);
			tvPopScaleValue.setText(String.format(Locale.US, "%.2fx", popScalePct / 100f));

			float featherDp = snapStep(AppPreferences.getLyricsSweepFeatherDp(ctx), 4f, 60f, 2f);
			sliderSweepFeather.setValue(featherDp);
			tvSweepFeatherValue.setText(String.format(Locale.US, "%.0f dp", featherDp));

			float glowPct = snapStep(AppPreferences.getLyricsGlowIntensity(ctx) * 100f, 0f, 200f, 10f);
			sliderGlowIntensity.setValue(glowPct);
			tvGlowIntensityValue.setText(String.format(Locale.US, "%.0f%%", glowPct));

			float thresholdMs = snapStep(AppPreferences.getLyricsGlowThresholdMs(ctx), 300f, 2500f, 50f);
			sliderGlowThreshold.setValue(thresholdMs);
			tvGlowThresholdValue.setText(String.format(Locale.US, "%d ms", Math.round(thresholdMs)));

			float inactiveOpacity = snapStep(AppPreferences.getLyricsInactiveOpacity(ctx), 8f, 60f, 2f);
			sliderInactiveOpacity.setValue(inactiveOpacity);
			tvInactiveOpacityValue.setText(String.format(Locale.US, "%d%%", Math.round(inactiveOpacity)));

			float animMs = snapStep(AppPreferences.getLyricsAnimDurationMs(ctx), 300f, 1200f, 25f);
			sliderAnimDuration.setValue(animMs);
			tvAnimDurationValue.setText(String.format(Locale.US, "%d ms", Math.round(animMs)));
			curveEditor.setPreviewDurationMs(Math.round(animMs));

			float staggerMs = snapStep(AppPreferences.getLyricsWaveStaggerMs(ctx), 0f, 60f, 5f);
			sliderWaveStagger.setValue(staggerMs);
			tvWaveStaggerValue.setText(String.format(Locale.US, "%d ms", Math.round(staggerMs)));

			float[] curve = AppPreferences.getLyricsAnimCurve(ctx);
			curveEditor.setCurve(curve[0], curve[1], curve[2], curve[3], false);
			updateCurveLabel(curve[0], curve[1], curve[2], curve[3]);

			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				boolean blurOn = AppPreferences.isLyricsBlurEnabled(ctx);
				switchLyricsBlur.setChecked(blurOn);
				lyricsBlurStrengthContainer.setAlpha(blurOn ? 1f : 0.45f);
				sliderBlurStrength.setEnabled(blurOn);
				float blurPct = snapStep(Math.round(AppPreferences.getLyricsBlurStrength(ctx) * 100f), 50f, 250f, 10f);
				sliderBlurStrength.setValue(blurPct);
				tvBlurStrengthValue.setText(String.format(Locale.US, "%.0f%%", blurPct));
			}

			switchBgAnimated.setChecked(AppPreferences.isLyricsBgAnimated(ctx));

			float bgSatPct = snapStep(Math.round(AppPreferences.getLyricsBgSaturation(ctx) * 100f), 50f, 350f, 10f);
			sliderBgSaturation.setValue(bgSatPct);
			tvBgSaturationValue.setText(String.format(Locale.US, "%.1fx", bgSatPct / 100f));

			switchKeepScreenOn.setChecked(AppPreferences.isLyricsKeepScreenOn(ctx));
			switchShowCredits.setChecked(AppPreferences.isLyricsShowCredits(ctx));

			currentOffsetMs = AppPreferences.getTrackLyricsOffsetMs(ctx, trackTitle, trackArtist);
			updateOffsetControlsUi();
		} finally {
			bindingState = false;
		}
	}

	private void applyTrackOffset(int newOffsetMs) {
		Context ctx = getContext();
		if (ctx == null) return;
		int clamped = Math.max(-AppPreferences.MAX_TRACK_LYRICS_OFFSET_MS,
				Math.min(AppPreferences.MAX_TRACK_LYRICS_OFFSET_MS, newOffsetMs));
		currentOffsetMs = clamped;
		AppPreferences.setTrackLyricsOffsetMs(ctx, trackTitle, trackArtist, clamped);
		bindingState = true;
		try {
			updateOffsetControlsUi();
		} finally {
			bindingState = false;
		}
		emitAction(ACTION_OFFSET_CHANGED, false);
	}

	private void updateOffsetControlsUi() {
		if (tvLyricsOffsetValue == null || sliderLyricsOffset == null || btnResetOffset == null) return;
		if (currentOffsetMs == 0) {
			tvLyricsOffsetValue.setText(R.string.lyrics_offset_zero);
			btnResetOffset.setVisibility(View.GONE);
		} else if (currentOffsetMs > 0) {
			tvLyricsOffsetValue.setText(getString(R.string.lyrics_offset_earlier, currentOffsetMs));
			btnResetOffset.setVisibility(View.VISIBLE);
		} else {
			tvLyricsOffsetValue.setText(getString(R.string.lyrics_offset_later, currentOffsetMs));
			btnResetOffset.setVisibility(View.VISIBLE);
		}
		float sliderVal = snapStep(currentOffsetMs, -5000f, 5000f, 50f);
		sliderLyricsOffset.setValue(sliderVal);
	}

	private void updateCurveLabel(float x1, float y1, float x2, float y2) {
		tvCurveCoords.setText(String.format(Locale.US, "(%.2f, %.2f, %.2f, %.2f)", x1, y1, x2, y2));
	}

	private void onFontUriPicked(@Nullable Uri uri) {
		if (uri == null || !isAdded()) return;
		Context ctx = requireContext();
		String displayName = queryDisplayName(ctx, uri);
		File tempFile = new File(ctx.getFilesDir(), "lyrics_custom_font_tmp");
		File finalFile = new File(ctx.getFilesDir(), "lyrics_custom_font.ttf");

		try (InputStream in = ctx.getContentResolver().openInputStream(uri);
			 FileOutputStream out = new FileOutputStream(tempFile)) {
			if (in == null) {
				Toast.makeText(ctx, R.string.lyrics_custom_font_invalid, Toast.LENGTH_SHORT).show();
				return;
			}
			byte[] buf = new byte[8192];
			int read;
			long total = 0;
			while ((read = in.read(buf)) != -1) {
				total += read;
				if (total > 25L * 1024L * 1024L) {
					throw new IllegalArgumentException("Font file too large");
				}
				out.write(buf, 0, read);
			}
			out.flush();
		} catch (Exception e) {
			//noinspection ResultOfMethodCallIgnored
			tempFile.delete();
			Toast.makeText(ctx, R.string.lyrics_custom_font_invalid, Toast.LENGTH_SHORT).show();
			return;
		}

		try {
			if (!hasValidFontHeader(tempFile)) {
				throw new IllegalArgumentException("Not a TTF/OTF font");
			}
			Typeface test = Typeface.createFromFile(tempFile);
			if (test == null || test == Typeface.DEFAULT) {
				throw new IllegalArgumentException("Invalid typeface");
			}
		} catch (Exception e) {
			//noinspection ResultOfMethodCallIgnored
			tempFile.delete();
			Toast.makeText(ctx, R.string.lyrics_custom_font_invalid, Toast.LENGTH_SHORT).show();
			return;
		}

		if (finalFile.exists()) {
			//noinspection ResultOfMethodCallIgnored
			finalFile.delete();
		}
		if (!tempFile.renameTo(finalFile)) {
			//noinspection ResultOfMethodCallIgnored
			tempFile.delete();
			Toast.makeText(ctx, R.string.lyrics_custom_font_invalid, Toast.LENGTH_SHORT).show();
			return;
		}

		AppPreferences.setLyricsCustomFont(ctx, finalFile.getAbsolutePath(), displayName);
		bindCurrentValues();
		emitAction(ACTION_CUSTOMIZATION_CHANGED, true);
	}

	private static boolean hasValidFontHeader(File file) {
		if (file == null || !file.exists() || file.length() < 12) return false;
		byte[] header = new byte[4];
		try (FileInputStream fis = new FileInputStream(file)) {
			if (fis.read(header) != 4) return false;
		} catch (Exception e) {
			return false;
		}
		boolean isTtf = header[0] == 0x00 && header[1] == 0x01 && header[2] == 0x00 && header[3] == 0x00;
		boolean isOtf = header[0] == 'O' && header[1] == 'T' && header[2] == 'T' && header[3] == 'O';
		boolean isTrue = header[0] == 't' && header[1] == 'r' && header[2] == 'u' && header[3] == 'e';
		boolean isTtc = header[0] == 't' && header[1] == 't' && header[2] == 'c' && header[3] == 'f';
		return isTtf || isOtf || isTrue || isTtc;
	}

	private static String queryDisplayName(Context ctx, Uri uri) {
		String name = "";
		try (Cursor c = ctx.getContentResolver().query(uri,
				new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
			if (c != null && c.moveToFirst()) {
				int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
				if (idx >= 0) name = c.getString(idx);
			}
		} catch (Exception ignored) {
		}
		if (name == null || name.trim().isEmpty()) {
			String seg = uri.getLastPathSegment();
			name = seg != null ? seg : "Custom font";
		}
		return name.trim();
	}

	private static float snapStep(float value, float min, float max, float step) {
		float clamped = Math.max(min, Math.min(max, value));
		float snapped = min + Math.round((clamped - min) / step) * step;
		return Math.max(min, Math.min(max, snapped));
	}

	private void emitAction(String action, boolean rebindLayout) {
		if (!isAdded()) return;
		Bundle result = new Bundle();
		result.putString(EXTRA_ACTION, action);
		result.putBoolean(EXTRA_REBIND_LAYOUT, rebindLayout);
		getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
	}
}
