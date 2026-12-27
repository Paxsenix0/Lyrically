package com.paxsenix.lyrically.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.paxsenix.lyrically.R;

public class CountHeaderAdapter extends RecyclerView.Adapter<CountHeaderAdapter.VH> {

	private String text = "";

	public void setText(String text) {
		this.text = text;
		notifyItemChanged(0);
	}

	@NonNull
	@Override
	public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.header_count, parent, false);
		return new VH(v);
	}

	@Override
	public void onBindViewHolder(@NonNull VH holder, int position) {
		holder.text.setText(text);
	}

	@Override
	public int getItemCount() {
		return 1;
	}

	static class VH extends RecyclerView.ViewHolder {
		final TextView text;

		VH(@NonNull View itemView) {
			super(itemView);
			text = itemView.findViewById(R.id.count_text);
		}
	}
}
