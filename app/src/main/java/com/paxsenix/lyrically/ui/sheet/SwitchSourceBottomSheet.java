package com.paxsenix.lyrically.ui.sheet;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.providers.ProviderRouter;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ExpressiveMotion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SwitchSourceBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "SwitchSourceBottomSheet";
	public static final String RESULT_KEY = "provider_priority_changed";

	private static final Object PAYLOAD_REFRESH = new Object();

	private final List<String> providerOrder = new ArrayList<>();
	private final Set<String> disabledProviders = new HashSet<>();
	private RecyclerView recycler;
	private ItemTouchHelper touchHelper;
	private ProviderAdapter adapter;
	private boolean movedDuringDrag = false;

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.bottom_sheet_switch_source, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		Context context = requireContext();
		providerOrder.clear();
		providerOrder.addAll(AppPreferences.getProviderPriorityOrder(context));
		disabledProviders.clear();
		disabledProviders.addAll(AppPreferences.getDisabledProviders(context));

		recycler = view.findViewById(R.id.source_recycler);
		recycler.setLayoutManager(new LinearLayoutManager(context));

		ItemTouchHelper.SimpleCallback dragCallback = new ItemTouchHelper.SimpleCallback(
				ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
			@Override
			public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from, @NonNull RecyclerView.ViewHolder to) {
				int fromPos = from.getBindingAdapterPosition();
				int toPos = to.getBindingAdapterPosition();
				if (fromPos == RecyclerView.NO_POSITION || toPos == RecyclerView.NO_POSITION) return false;
				Collections.swap(providerOrder, fromPos, toPos);
				movedDuringDrag = true;
				adapter.notifyItemMoved(fromPos, toPos);
				return true;
			}

			@Override
			public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder viewHolder) {
				super.clearView(rv, viewHolder);
				viewHolder.itemView.setAlpha(1f);
				viewHolder.itemView.setScaleX(1f);
				viewHolder.itemView.setScaleY(1f);
				boolean didMove = movedDuringDrag;
				movedDuringDrag = false;
				if (didMove) {
					persistChanges();
				}
				// ItemTouchHelper can invoke clearView() synchronously during RecyclerView layout/measure
				// when canceling a recover animation; always defer adapter notifications out of layout.
				rv.post(() -> {
					if (isAdded() && recycler == rv && adapter != null && !rv.isComputingLayout()) {
						adapter.notifyItemRangeChanged(0, providerOrder.size(), PAYLOAD_REFRESH);
					}
				});
			}

			@Override
			public void onSelectedChanged(@Nullable RecyclerView.ViewHolder viewHolder, int actionState) {
				super.onSelectedChanged(viewHolder, actionState);
				if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
					viewHolder.itemView.setAlpha(0.92f);
					viewHolder.itemView.setScaleX(1.02f);
					viewHolder.itemView.setScaleY(1.02f);
				}
			}

			@Override
			public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
			}

			@Override
			public boolean isLongPressDragEnabled() {
				return true;
			}
		};

		touchHelper = new ItemTouchHelper(dragCallback);
		adapter = new ProviderAdapter();
		recycler.setAdapter(adapter);
		touchHelper.attachToRecyclerView(recycler);
	}

	@Override
	public void onDestroyView() {
		if (touchHelper != null) {
			touchHelper.attachToRecyclerView(null);
		}
		recycler = null;
		super.onDestroyView();
	}

	private void persistChanges() {
		if (!isAdded()) return;
		Context context = requireContext();
		AppPreferences.setProviderPriorityOrder(context, providerOrder);
		AppPreferences.setDisabledProviders(context, disabledProviders);
		getParentFragmentManager().setFragmentResult(RESULT_KEY, new Bundle());
	}

	private int enabledCount() {
		int count = 0;
		for (String key : providerOrder) {
			if (!disabledProviders.contains(key)) count++;
		}
		return count;
	}

	private class ProviderAdapter extends RecyclerView.Adapter<ProviderAdapter.Holder> {

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			View itemView = LayoutInflater.from(parent.getContext())
					.inflate(R.layout.item_provider_priority_row, parent, false);
			return new Holder(itemView);
		}

		@Override
		public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
			onBindViewHolder(holder, position);
		}

		@SuppressLint("ClickableViewAccessibility")
		@Override
		public void onBindViewHolder(@NonNull Holder holder, int position) {
			String key = providerOrder.get(position);
			boolean enabled = !disabledProviders.contains(key);

			holder.row.setBackgroundResource(groupedBackground(position, providerOrder.size()));
			holder.name.setText(ProviderRouter.getDisplayName(key));
			holder.badge.setText(String.valueOf(position + 1));
			holder.name.setAlpha(enabled ? 1f : 0.45f);
			holder.badge.setAlpha(enabled ? 1f : 0.45f);

			holder.toggle.setOnCheckedChangeListener(null);
			holder.toggle.setChecked(enabled);
			holder.toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
				int pos = holder.getBindingAdapterPosition();
				if (pos == RecyclerView.NO_POSITION || pos >= providerOrder.size()) return;
				String currentKey = providerOrder.get(pos);
				if (!isChecked && enabledCount() <= 1) {
					buttonView.setChecked(true);
					return;
				}
				if (isChecked) {
					disabledProviders.remove(currentKey);
				} else {
					disabledProviders.add(currentKey);
				}
				holder.name.setAlpha(isChecked ? 1f : 0.45f);
				holder.badge.setAlpha(isChecked ? 1f : 0.45f);
				persistChanges();
			});

			holder.row.setOnClickListener(v -> {
				if (recycler != null && recycler.isComputingLayout()) return;
				// Tapping row promotes this provider to #1 priority if enabled
				int currentPos = holder.getBindingAdapterPosition();
				if (currentPos > 0 && currentPos < providerOrder.size()) {
					String moved = providerOrder.remove(currentPos);
					disabledProviders.remove(moved);
					providerOrder.add(0, moved);
					persistChanges();
					notifyItemMoved(currentPos, 0);
					notifyItemRangeChanged(0, providerOrder.size(), PAYLOAD_REFRESH);
				}
			});

			holder.dragHandle.setOnTouchListener((v, event) -> {
				if (event.getActionMasked() == MotionEvent.ACTION_DOWN && touchHelper != null) {
					touchHelper.startDrag(holder);
					return true;
				}
				return false;
			});
		}

		@Override
		public int getItemCount() {
			return providerOrder.size();
		}

		class Holder extends RecyclerView.ViewHolder {
			final View row;
			final ImageView dragHandle;
			final TextView badge;
			final TextView name;
			final MaterialSwitch toggle;

			Holder(@NonNull View itemView) {
				super(itemView);
				row = itemView.findViewById(R.id.provider_row);
				dragHandle = itemView.findViewById(R.id.drag_handle);
				badge = itemView.findViewById(R.id.priority_badge);
				name = itemView.findViewById(R.id.provider_name);
				toggle = itemView.findViewById(R.id.provider_switch);
				ExpressiveMotion.attachSpringPress(row);
			}
		}
	}

	private static int groupedBackground(int position, int total) {
		if (total <= 1) return R.drawable.rv_ripple_single;
		if (position == 0) return R.drawable.rv_ripple_top;
		if (position == total - 1) return R.drawable.rv_ripple_bottom;
		return R.drawable.rv_ripple;
	}
}
