package com.paxsenix.lyrically.ui.adapter;

import android.net.Uri;
import android.util.SparseBooleanArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.AsyncListDiffer;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.CusBinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

public class LocalSongAdapter extends RecyclerView.Adapter<LocalSongAdapter.ViewHolder> {

	public interface Listener {
		void onSongClicked(HashMap<String, Object> song);

		void onSelectionChanged(int selectedCount);

		default void onSongMoreAction(HashMap<String, Object> song) {
		}
	}

	private static final DiffUtil.ItemCallback<HashMap<String, Object>> DIFF_CALLBACK =
			new DiffUtil.ItemCallback<HashMap<String, Object>>() {
				@Override
				public boolean areItemsTheSame(@NonNull HashMap<String, Object> oldItem, @NonNull HashMap<String, Object> newItem) {
					return Objects.equals(identity(oldItem), identity(newItem));
				}

				@Override
				public boolean areContentsTheSame(@NonNull HashMap<String, Object> oldItem, @NonNull HashMap<String, Object> newItem) {
					return Objects.equals(oldItem.get("title"), newItem.get("title"))
							&& Objects.equals(oldItem.get("author"), newItem.get("author"))
							&& Objects.equals(oldItem.get("thumbnail"), newItem.get("thumbnail"));
				}

				private Object identity(HashMap<String, Object> song) {
					Object id = song.get("data");
					if (id != null) return id;
					return String.valueOf(song.get("title")) + '\u0000' + song.get("author");
				}
			};

	private final AsyncListDiffer<HashMap<String, Object>> differ = new AsyncListDiffer<>(this, DIFF_CALLBACK);
	private final Listener listener;
	private final SparseBooleanArray selected = new SparseBooleanArray();

	private boolean selectionMode = false;
	private int coverSizePx = 0;

	public LocalSongAdapter(List<HashMap<String, Object>> data, Listener listener) {
		this.listener = listener;
		differ.submitList(data != null ? new ArrayList<>(data) : new ArrayList<>());
	}

	public void updateData(List<HashMap<String, Object>> newData) {
		List<HashMap<String, Object>> next = newData != null ? new ArrayList<>(newData) : new ArrayList<>();
		boolean hadSelection = selectionMode || selected.size() > 0;
		if (hadSelection) {
			selected.clear();
			selectionMode = false;
			listener.onSelectionChanged(0);
		}
		differ.submitList(next, () -> {
			int count = getItemCount();
			if (hadSelection && count > 0) {
				notifyItemRangeChanged(0, count);
			} else if (count > 0) {
				// Refresh top/bottom rounded corner backgrounds when list boundaries change
				notifyItemChanged(0);
				if (count > 1) notifyItemChanged(count - 1);
			}
		});
	}

	public int getCount() {
		return differ.getCurrentList().size();
	}

	public String getTitleAt(int index) {
		List<HashMap<String, Object>> list = differ.getCurrentList();
		if (index < 0 || index >= list.size()) return null;
		Object t = list.get(index).get("title");
		return t == null ? null : t.toString();
	}

	public boolean isSelectionMode() {
		return selectionMode;
	}

	public boolean isAllSelected() {
		int total = getCount();
		return total > 0 && selected.size() >= total;
	}

	public void enterSelectionMode() {
		if (getCount() == 0) return;
		if (!selectionMode) {
			selectionMode = true;
			listener.onSelectionChanged(selected.size());
		}
	}

	public void selectAll() {
		int total = getCount();
		if (total == 0) return;
		selected.clear();
		for (int i = 0; i < total; i++) {
			selected.put(i, true);
		}
		selectionMode = true;
		notifyItemRangeChanged(0, total);
		listener.onSelectionChanged(selected.size());
	}

	public void toggleSelectAll() {
		if (isAllSelected()) {
			clearSelection();
		} else {
			selectAll();
		}
	}

	public void clearSelection() {
		boolean wasInSelectionMode = selectionMode;
		int previousCount = selected.size();
		selected.clear();
		selectionMode = false;
		if (wasInSelectionMode || previousCount > 0) {
			notifyItemRangeChanged(0, getCount());
			listener.onSelectionChanged(0);
		}
	}

	public ArrayList<HashMap<String, Object>> getSelectedSongs() {
		List<HashMap<String, Object>> current = differ.getCurrentList();
		ArrayList<HashMap<String, Object>> picked = new ArrayList<>();
		for (int i = 0; i < current.size(); i++) {
			if (selected.get(i, false)) picked.add(current.get(i));
		}
		return picked;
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
			List<HashMap<String, Object>> list = differ.getCurrentList();
			if (pos == RecyclerView.NO_POSITION || pos >= list.size()) return;
			if (selectionMode) {
				toggleSelection(pos);
			} else {
				listener.onSongClicked(list.get(pos));
			}
		});
		row.linear1.setOnLongClickListener(v -> {
			int pos = holder.getBindingAdapterPosition();
			List<HashMap<String, Object>> list = differ.getCurrentList();
			if (pos == RecyclerView.NO_POSITION || pos >= list.size()) return false;
			if (!selectionMode) selectionMode = true;
			toggleSelection(pos);
			return true;
		});
		row.plusMinusIcon.setOnClickListener(v -> {
			int pos = holder.getBindingAdapterPosition();
			List<HashMap<String, Object>> list = differ.getCurrentList();
			if (pos == RecyclerView.NO_POSITION || pos >= list.size()) return;
			listener.onSongMoreAction(list.get(pos));
		});
		return holder;
	}

	@Override
	public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
		List<HashMap<String, Object>> list = differ.getCurrentList();
		final HashMap<String, Object> song = list.get(position);
		final CusBinding row = holder.row;
		final boolean isSelected = selected.get(position, false);

		row.linear1.setBackgroundResource(groupedBackground(position, list.size()));
		row.linear1.setChecked(isSelected);

		row.plusMinusIcon.setVisibility(View.GONE);
		row.title.setSelected(true);
		row.artist.setSelected(true);
		row.title.setText(song.get("title") != null ? String.valueOf(song.get("title")) : "");
		row.artist.setText(song.get("author") != null ? String.valueOf(song.get("author")) : "");
		row.imageview2.setVisibility(View.GONE);

		Object thumbnail = song.get("thumbnail");
		if (thumbnail != null && !thumbnail.toString().isEmpty()) {
			Glide.with(holder.itemView)
					.load(Uri.parse(thumbnail.toString().replace("{w}x{h}bb.{f}", "300x300bb.jpg")))
					.diskCacheStrategy(DiskCacheStrategy.ALL)
					.override(coverSizePx)
					.centerCrop()
					.placeholder(R.drawable.placeholder_small)
					.error(R.drawable.placeholder_small)
					.into(row.imageview1);
		} else {
			Glide.with(holder.itemView).clear(row.imageview1);
			row.imageview1.setImageResource(R.drawable.placeholder_small);
		}
	}

	@Override
	public int getItemCount() {
		return differ.getCurrentList().size();
	}

	private void toggleSelection(int position) {
		if (selected.get(position, false)) {
			selected.delete(position);
		} else {
			selected.put(position, true);
		}
		notifyItemChanged(position);

		int count = selected.size();
		if (count == 0) {
			selectionMode = false;
		}
		listener.onSelectionChanged(count);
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
