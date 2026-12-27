package com.paxsenix.lyrically.ui.sheet;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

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
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.translation.OpenAiClient;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ThemeManager;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AiTranslationConfigBottomSheet extends BottomSheetDialogFragment {

    public static final String TAG = "AiTranslationConfigBottomSheet";
    public static final String RESULT_KEY = "ai_translation_config_changed";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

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
        return inflater.cloneInContext(requireActivity())
                .inflate(R.layout.bottom_sheet_ai_config, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        final int baseLeft = view.getPaddingLeft();
        final int baseTop = view.getPaddingTop();
        final int baseRight = view.getPaddingRight();
        final int baseBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(baseLeft + bars.left, baseTop, baseRight + bars.right, baseBottom + Math.max(bars.bottom, ime.bottom));
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.setWindowInsetsAnimationCallback(view,
                new WindowInsetsAnimationCompat.Callback(WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                    @NonNull
                    @Override
                    public WindowInsetsCompat onProgress(@NonNull WindowInsetsCompat insets,
                                                         @NonNull List<WindowInsetsAnimationCompat> running) {
                        Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                        Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
                        view.setPadding(baseLeft + bars.left, baseTop, baseRight + bars.right, baseBottom + Math.max(bars.bottom, ime.bottom));
                        return insets;
                    }
                });

        TextInputEditText urlInput = view.findViewById(R.id.ai_base_url_input);
        TextInputEditText keyInput = view.findViewById(R.id.ai_api_key_input);
        TextInputEditText modelInput = view.findViewById(R.id.ai_model_input);
        TextInputEditText promptInput = view.findViewById(R.id.ai_prompt_input);
        TextView testStatus = view.findViewById(R.id.ai_test_status);
        MaterialButton testBtn = view.findViewById(R.id.test_model_btn);

        urlInput.setText(AppPreferences.getAiBaseUrl(requireContext()));
        keyInput.setText(AppPreferences.getAiApiKey(requireContext()));
        modelInput.setText(AppPreferences.getAiModel(requireContext()));
        promptInput.setText(AppPreferences.getAiSystemPrompt(requireContext()));

        testBtn.setOnClickListener(v -> {
            String baseUrl = textOf(urlInput);
            String apiKey = textOf(keyInput);
            String model = textOf(modelInput);
            if (baseUrl.isEmpty() || model.isEmpty()) {
                testStatus.setText(R.string.ai_test_needs_config);
                testStatus.setVisibility(View.VISIBLE);
                return;
            }
            testBtn.setEnabled(false);
            testStatus.setText(R.string.ai_testing_model);
            testStatus.setVisibility(View.VISIBLE);

            executor.execute(() -> {
                OpenAiClient client = new OpenAiClient(baseUrl, apiKey, model);
                OpenAiClient.Result res = client.chatFull("Reply with OK only.", "Hello");
                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    testBtn.setEnabled(true);
                    if (res.ok) {
                        testStatus.setText(getString(R.string.ai_test_ok, res.content != null ? res.content.trim() : "OK"));
                    } else {
                        testStatus.setText(getString(R.string.ai_test_fail, res.error != null ? res.error : "Error"));
                    }
                });
            });
        });

        view.findViewById(R.id.cancel_button).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.save_button).setOnClickListener(v -> {
            AppPreferences.setAiBaseUrl(requireContext(), textOf(urlInput));
            AppPreferences.setAiApiKey(requireContext(), textOf(keyInput));
            AppPreferences.setAiModel(requireContext(), textOf(modelInput));
            AppPreferences.setAiSystemPrompt(requireContext(), textOf(promptInput));
            getParentFragmentManager().setFragmentResult(RESULT_KEY, new Bundle());
            dismiss();
        });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
    }

    private static String textOf(TextInputEditText et) {
        return et.getText() == null ? "" : et.getText().toString().trim();
    }
}
