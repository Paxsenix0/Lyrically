package com.paxsenix.lyrically.ui.adapter;

import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.CusBinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class SearchResultsAdapter extends RecyclerView.Adapter<SearchResultsAdapter.ViewHolder> {

	public interface Listener {
		void onResultClicked(HashMap<String, Object> result);
	}

	private final List<HashMap<String, Object>> data;
	private final Listener listener;
	private int coverSizePx = 0;

	public SearchResultsAdapter(List<HashMap<String, Object>> rawData, Listener listener, boolean hideExplicit) {
		this.listener = listener;
		this.data = new ArrayList<>();
		if (rawData != null) {
			for (HashMap<String, Object> item : rawData) {
				if (item == null) continue;
				if (hideExplicit && isExplicitResult(item)) continue;
				this.data.add(item);
			}
		}
	}

	public int getFilteredCount() {
		return data.size();
	}

	@NonNull
	@Override
	public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		if (coverSizePx == 0) {
			coverSizePx = Math.round(parent.getResources().getDisplayMetrics().density * 48f);
		}
		CusBinding row = CusBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
		RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		lp.bottomMargin = parent.getResources().getDimensionPixelSize(R.dimen.list_item_gap);
		row.getRoot().setLayoutParams(lp);
		final ViewHolder holder = new ViewHolder(row);

		row.linear1.setOnClickListener(v -> {
			int pos = holder.getBindingAdapterPosition();
			if (pos == RecyclerView.NO_POSITION || pos >= data.size()) return;
			listener.onResultClicked(data.get(pos));
		});
		return holder;
	}

	@Override
	public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
		final CusBinding row = holder.row;
		final HashMap<String, Object> result = data.get(position);

		row.linear1.setBackgroundResource(groupedBackground(position, data.size()));
		row.linear1.setVisibility(View.VISIBLE);
		row.plusMinusIcon.setVisibility(View.GONE);
		row.imageview2.setVisibility(isExplicitResult(result) ? View.VISIBLE : View.GONE);
		row.cardview1.setVisibility(View.VISIBLE);
		row.title.setSelected(true);
		row.artist.setSelected(true);

		bindResult(row, result);
	}

	@Override
	public int getItemCount() {
		return data.size();
	}

	private void bindResult(CusBinding row, HashMap<String, Object> r) {
		if (r.containsKey("songName")) {
			row.title.setText(string(r, "songName"));
			row.artist.setText(string(r, "artistName"));
			loadCover(row.imageview1, string(r, "artwork").replace("{w}x{h}bb.{f}", "300x300bb.jpg"));
		} else if (r.containsKey("trackId")) {
			row.title.setText(string(r, "name"));
			row.artist.setText(string(r, "artistName"));
			loadCover(row.imageview1, string(r, "albumCover"));
		} else if (r.containsKey("md5_image")) {
			row.title.setText(string(r, "title"));
			row.artist.setText(string(r, "artist"));
			loadCover(row.imageview1, "https://e-cdns-images.dzcdn.net/images/cover/" + string(r, "md5_image") + "/250x250-000000-80-0-0.jpg");
		} else if (r.containsKey("header_image_thumbnail_url")) {
			row.title.setText(string(r, "title"));
			row.artist.setText(string(r, "artist"));
			loadCover(row.imageview1, string(r, "header_image_thumbnail_url"));
		} else if (r.containsKey("picUrl")) {
			row.title.setText(string(r, "title"));
			row.artist.setText(string(r, "artist"));
			loadCover(row.imageview1, string(r, "picUrl"));
		} else if (r.containsKey("videoId")) {
			row.title.setText(string(r, "title"));
			row.artist.setText(string(r, "author"));
			loadCover(row.imageview1, string(r, "thumbnail"));
		} else if (r.containsKey("plainLyrics") || r.containsKey("syncedLyrics") || r.containsKey("lyricsfile")) {
			row.title.setText(string(r, "trackName"));
			row.artist.setText(string(r, "artistName"));
			row.cardview1.setVisibility(View.GONE);
		} else if (r.containsKey("songmid")) {
			row.title.setText(string(r, "title"));
			row.artist.setText(string(r, "artist"));
			loadCover(row.imageview1, string(r, "imgUrl"));
		} else if (r.containsKey("hash")) {
			row.title.setText(string(r, "title"));
			row.artist.setText(string(r, "artist"));
			loadCover(row.imageview1, string(r, "cover"));
		} else if (r.containsKey("isrc")) {
			row.title.setText(string(r, "title"));
			row.artist.setText(string(r, "artist"));
			loadCover(row.imageview1, string(r, "cover"));
		}
	}

	private static boolean isExplicitResult(HashMap<String, Object> r) {
		if ("explicit".equalsIgnoreCase(string(r, "contentRating"))) return true;
		if ("true".equalsIgnoreCase(string(r, "explicit_lyrics"))) return true;
		return "true".equalsIgnoreCase(string(r, "isExplicit"));
	}

	private static String string(HashMap<String, Object> map, String key) {
		Object v = map.get(key);
		return v != null ? v.toString() : "";
	}

	private void loadCover(ImageView target, String url) {
		if (url == null || url.isEmpty()) {
			Glide.with(target).clear(target);
			target.setImageResource(R.drawable.placeholder_small);
			return;
		}
		Glide.with(target)
				.load(Uri.parse(url))
				.diskCacheStrategy(DiskCacheStrategy.ALL)
				.override(coverSizePx)
				.centerCrop()
				.placeholder(R.drawable.placeholder_small)
				.error(R.drawable.placeholder_small)
				.into(target);
	}

	private static int groupedBackground(int position, int total) {
		if (total <= 1) return R.drawable.rv_ripple_single;
		if (position == 0) return R.drawable.rv_ripple_top;
		if (position == total - 1) return R.drawable.rv_ripple_bottom;
		return R.drawable.rv_ripple;
	}

	static class ViewHolder extends RecyclerView.ViewHolder {
		final CusBinding row;

		ViewHolder(CusBinding row) {
			super(row.getRoot());
			this.row = row;
		}
	}
}
