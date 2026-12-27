package com.paxsenix.lyrically.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.paxsenix.lyrically.R;
import com.google.android.material.button.MaterialButton;

public class HeaderAdapter extends RecyclerView.Adapter<HeaderAdapter.VH> {

	public interface Listener {
		void onSortClicked();

		void onOrderToggled(boolean ascending);
	}

	private final Listener listener;
	private String countText = "";
	private boolean ascending = true;

	public HeaderAdapter(Listener listener) {
		this.listener = listener;
	}

	public void setCountText(String text) {
		this.countText = text;
		notifyItemChanged(0);
	}

	public void setAscending(boolean ascending) {
		if (this.ascending != ascending) {
			this.ascending = ascending;
			notifyItemChanged(0);
		}
	}

	@NonNull
	@Override
	public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.header_view, parent, false);
		return new VH(v);
	}

	@Override
	public void onBindViewHolder(@NonNull VH holder, int position) {
		holder.count.setText(countText);
		holder.orderButton.setChecked(!ascending);
		holder.sortButton.setOnClickListener(v -> listener.onSortClicked());
		holder.orderButton.setOnClickListener(v -> listener.onOrderToggled(!holder.orderButton.isChecked()));
	}

	@Override
	public int getItemCount() {
		return 1;
	}

	static class VH extends RecyclerView.ViewHolder {
		final TextView count;
		final MaterialButton sortButton;
		final MaterialButton orderButton;

		VH(@NonNull View itemView) {
			super(itemView);
			count = itemView.findViewById(R.id.songs_count);
			sortButton = itemView.findViewById(R.id.sort_filter_button);
			orderButton = itemView.findViewById(R.id.order_type_button);
		}
	}
}
