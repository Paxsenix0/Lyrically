package com.paxsenix.lyrically.ui.activity;

import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;
import com.google.gson.reflect.TypeToken;
import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.CusBinding;
import com.paxsenix.lyrically.databinding.ExcludeFoldersBinding;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.util.ThemeManager;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ExcludeFoldersActivity extends AppCompatActivity {

	private static final Type FOLDER_LIST_TYPE = new TypeToken<ArrayList<HashMap<String, Object>>>() {}.getType();

	private ExcludeFoldersBinding binding;
	private SharedPreferences folders;
	private int appliedDynamicColorVersion;

	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	private final Handler mainHandler = new Handler(Looper.getMainLooper());

	private ArrayList<HashMap<String, Object>> localMusicFolders = new ArrayList<>();
	private ArrayList<HashMap<String, Object>> excludedFolders = new ArrayList<>();

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		EdgeToEdge.enable(this);
		appliedDynamicColorVersion = ThemeManager.getDynamicColorVersion();

		super.onCreate(savedInstanceState);
		binding = ExcludeFoldersBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());

		folders = getSharedPreferences("folders", MODE_PRIVATE);

		setupToolbar();
		setupInsets();
		setupLists();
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

	private void setupInsets() {
		final float density = getResources().getDisplayMetrics().density;
		final int baseHoriz = Math.round(16 * density);
		final int baseBottom = Math.round(32 * density);
		ViewCompat.setOnApplyWindowInsetsListener(binding.Coordinator, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
			binding.foldersRecycler.setPadding(
					baseHoriz + bars.left,
					binding.foldersRecycler.getPaddingTop(),
					baseHoriz + bars.right,
					baseBottom + bars.bottom);
			return insets;
		});
	}

	private void setupLists() {
		binding.foldersRecycler.setLayoutManager(new LinearLayoutManager(this));
		excludedFolders = loadExcludedFromPrefs();

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			if (checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_DENIED) {
				requestPermissions(new String[]{android.Manifest.permission.READ_MEDIA_AUDIO}, 1000);
			} else {
				loadFolders();
			}
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_DENIED) {
				requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1000);
			} else {
				loadFolders();
			}
		} else {
			loadFolders();
		}

		refreshLists();
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		if (requestCode == 1000 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
			loadFolders();
		}
	}

	private ArrayList<HashMap<String, Object>> loadExcludedFromPrefs() {
		try {
			ArrayList<HashMap<String, Object>> list = ProviderUtils.GSON.fromJson(
					folders.getString("excluded", "[]"), FOLDER_LIST_TYPE);
			return list != null ? list : new ArrayList<>();
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	private void loadFolders() {
		executor.execute(() -> {
			ArrayList<HashMap<String, Object>> loaded = LocalUtils.getSongFolders(getApplicationContext());
			mainHandler.post(() -> {
				if (isDestroyed() || isFinishing()) return;
				localMusicFolders = loaded != null ? loaded : new ArrayList<>();
				refreshLists();
			});
		});
	}

	private void refreshLists() {
		if (isDestroyed() || isFinishing()) return;
		ConcatAdapter concat = new ConcatAdapter();

		boolean hasExcluded = excludedFolders != null && !excludedFolders.isEmpty();
		if (hasExcluded) {
			concat.addAdapter(new SectionHeaderAdapter(getString(R.string.excluded_folders_text)));
			concat.addAdapter(new FolderAdapter(excludedFolders, true));
		}

		Set<String> excludedNames = new HashSet<>();
		if (hasExcluded) {
			for (HashMap<String, Object> m : excludedFolders) {
				if (m != null && m.get("folder") != null) {
					excludedNames.add(String.valueOf(m.get("folder")));
				}
			}
		}

		ArrayList<HashMap<String, Object>> available = new ArrayList<>();
		if (localMusicFolders != null) {
			for (HashMap<String, Object> folder : localMusicFolders) {
				if (folder != null && folder.get("folder") != null
						&& !excludedNames.contains(String.valueOf(folder.get("folder")))) {
					available.add(folder);
				}
			}
		}

		concat.addAdapter(new SectionHeaderAdapter(getString(R.string.folders_to_exclude_text)));
		concat.addAdapter(new FolderAdapter(available, false));

		binding.foldersRecycler.setAdapter(concat);
	}

	private void toggleFolder(HashMap<String, Object> folderData, boolean fromExcludedList) {
		ArrayList<HashMap<String, Object>> current = loadExcludedFromPrefs();
		String folder = String.valueOf(folderData.get("folder"));
		if (fromExcludedList) {
			current.removeIf(m -> m != null && folder.equals(String.valueOf(m.get("folder"))));
		} else {
			boolean exists = false;
			for (HashMap<String, Object> m : current) {
				if (m != null && folder.equals(String.valueOf(m.get("folder")))) {
					exists = true;
					break;
				}
			}
			if (!exists) current.add(folderData);
		}
		folders.edit().putString("excluded", ProviderUtils.GSON.toJson(current)).apply();
		App.blacklistedFolders = current;
		LocalUtils.invalidateLibraryCache();
		excludedFolders = current;
		refreshLists();
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		mainHandler.removeCallbacksAndMessages(null);
		executor.shutdownNow();
	}

	private static class SectionHeaderAdapter extends RecyclerView.Adapter<SectionHeaderAdapter.Holder> {
		private final String title;

		SectionHeaderAdapter(String title) {
			this.title = title;
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			TextView tv = new TextView(parent.getContext());
			androidx.core.widget.TextViewCompat.setTextAppearance(
					tv, com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
			tv.setTextColor(com.google.android.material.color.MaterialColors.getColor(
					parent, android.R.attr.colorPrimary, 0));
			float d = parent.getResources().getDisplayMetrics().density;
			tv.setPadding(Math.round(16 * d), Math.round(18 * d), Math.round(16 * d), Math.round(10 * d));
			tv.setLayoutParams(new RecyclerView.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			return new Holder(tv);
		}

		@Override
		public void onBindViewHolder(@NonNull Holder holder, int position) {
			holder.textView.setText(title);
		}

		@Override
		public int getItemCount() {
			return 1;
		}

		static class Holder extends RecyclerView.ViewHolder {
			final TextView textView;

			Holder(TextView tv) {
				super(tv);
				this.textView = tv;
			}
		}
	}

	private class FolderAdapter extends RecyclerView.Adapter<FolderAdapter.ViewHolder> {
		private final ArrayList<HashMap<String, Object>> data;
		private final boolean isExcludedList;

		FolderAdapter(ArrayList<HashMap<String, Object>> data, boolean isExcludedList) {
			this.data = data;
			this.isExcludedList = isExcludedList;
		}

		@NonNull
		@Override
		public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			CusBinding row = CusBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
			RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			lp.bottomMargin = parent.getResources().getDimensionPixelSize(R.dimen.list_item_gap);
			row.getRoot().setLayoutParams(lp);
			return new ViewHolder(row);
		}

		@Override
		public void onBindViewHolder(@NonNull ViewHolder holder, final int position) {
			final HashMap<String, Object> folderData = data.get(position);
			CusBinding row = holder.row;

			row.linear1.setBackgroundResource(groupedBackground(position, data.size()));
			row.title.setSelected(true);
			row.artist.setSelected(true);
			row.title.setText(String.valueOf(folderData.get("folder")));
			int count = parseSongCount(folderData.get("songCount"));
			row.artist.setText(getResources().getQuantityString(R.plurals.songs_count_plurals, count, count));
			row.cardview1.setVisibility(View.GONE);
			row.imageview2.setVisibility(View.GONE);
			row.plusMinusIcon.setVisibility(View.VISIBLE);
			row.plusMinusIcon.setImageResource(isExcludedList ? R.drawable.ic_remove : R.drawable.ic_add);

			View.OnClickListener toggleAction = v -> {
				try {
					toggleFolder(folderData, isExcludedList);
				} catch (Exception e) {
					Snackbar.make(binding.Coordinator,
							e.getMessage() != null ? e.getMessage() : getString(R.string.unavailable_text),
							Snackbar.LENGTH_SHORT).show();
				}
			};
			row.linear1.setOnClickListener(toggleAction);
			row.plusMinusIcon.setOnClickListener(toggleAction);
		}

		@Override
		public int getItemCount() {
			return data.size();
		}

		class ViewHolder extends RecyclerView.ViewHolder {
			final CusBinding row;

			ViewHolder(CusBinding row) {
				super(row.getRoot());
				this.row = row;
			}
		}
	}

	private static int parseSongCount(Object value) {
		if (value == null) return 0;
		if (value instanceof Number) return ((Number) value).intValue();
		try {
			return (int) Double.parseDouble(value.toString());
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static int groupedBackground(int position, int total) {
		if (total <= 1) return R.drawable.rv_ripple_single;
		if (position == 0) return R.drawable.rv_ripple_top;
		if (position == total - 1) return R.drawable.rv_ripple_bottom;
		return R.drawable.rv_ripple;
	}
}
