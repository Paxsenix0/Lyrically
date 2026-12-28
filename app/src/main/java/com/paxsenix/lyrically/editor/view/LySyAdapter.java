package com.paxsenix.lyrically.editor.view;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.shape.CornerFamily;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.paxsenix.lyrically.databinding.ItemLyricSyncLineBinding;
import com.paxsenix.lyrically.editor.model.SyllableData;
import com.paxsenix.lyrically.editor.model.TtmlGenerator;

public final class LySyAdapter extends RecyclerView.Adapter<LySyAdapter.VH> {

    public interface Callbacks {
        void onLineClicked(int position, @NonNull SyllableData.Line line);
        void onEditClicked(int position, @NonNull SyllableData.Line line);
    }

    private final SyllableData data;
    private final Callbacks callbacks;

    private int activeLineIndex = 0;
    private int activeWordIndex = -1;
    private long playheadMs = 0L;

    public LySyAdapter(@NonNull SyllableData data, @NonNull Callbacks callbacks) {
        this.data = data;
        this.callbacks = callbacks;
    }

    public void setCursor(int lineIdx, int wordIdx) {
        int prevLine = this.activeLineIndex;
        this.activeLineIndex = lineIdx;
        this.activeWordIndex = wordIdx;

        if (prevLine == lineIdx) {
            if (lineIdx >= 0 && lineIdx < data.lines.size()) {
                notifyItemChanged(lineIdx);
            }
        } else {
            if (prevLine >= 0 && prevLine < data.lines.size()) {
                notifyItemChanged(prevLine);
            }
            if (lineIdx >= 0 && lineIdx < data.lines.size()) {
                notifyItemChanged(lineIdx);
            }
        }
    }

    public void updateVisiblePlayhead(@NonNull RecyclerView rv, long ms) {
        this.playheadMs = ms;
        int childCount = rv.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = rv.getChildAt(i);
            RecyclerView.ViewHolder holder = rv.getChildViewHolder(child);
            if (holder instanceof VH) {
                ((VH) holder).binding.lyricLineView.setPlayheadMs(ms);
            }
        }
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemLyricSyncLineBinding binding = ItemLyricSyncLineBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new VH(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        SyllableData.Line line = data.lines.get(position);
        ItemLyricSyncLineBinding b = h.binding;
        Context ctx = b.cardLine.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;

        int count = data.lines.size();
        float outer = 20f * density;
        float inner = 4f * density;
        float topR = (count == 1 || position == 0) ? outer : inner;
        float botR = (count == 1 || position == count - 1) ? outer : inner;

        b.cardLine.setShapeAppearanceModel(
                ShapeAppearanceModel.builder()
                        .setTopLeftCorner(CornerFamily.ROUNDED, topR)
                        .setTopRightCorner(CornerFamily.ROUNDED, topR)
                        .setBottomLeftCorner(CornerFamily.ROUNDED, botR)
                        .setBottomRightCorner(CornerFamily.ROUNDED, botR)
                        .build()
        );

        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) b.cardLine.getLayoutParams();
        lp.bottomMargin = (position == count - 1) ? 0 : Math.round(3f * density);
        b.cardLine.setLayoutParams(lp);

        int colorPrimary = MaterialColors.getColor(
                b.cardLine, androidx.appcompat.R.attr.colorPrimary, 0xFF6750A4);
        int colorOnSurfaceVariant = MaterialColors.getColor(
                b.cardLine, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF49454F);
        int colorSurfaceLow = MaterialColors.getColor(
                b.cardLine, com.google.android.material.R.attr.colorSurfaceContainerLow, 0xFFF7F2FA);
        int colorSurfaceHigh = MaterialColors.getColor(
                b.cardLine, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFFECE6F0);
        int colorSurfaceHighest = MaterialColors.getColor(
                b.cardLine, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFFE6E0E9);

        boolean isSelected = (position == activeLineIndex);
        boolean isPast = (position < activeLineIndex) || line.isFullyTimed();

        if (isSelected) {
            b.cardLine.setCardBackgroundColor(colorSurfaceHighest);
            b.cardLine.setStrokeWidth(Math.round(2f * density));
            b.cardLine.setStrokeColor(colorPrimary);
        } else if (isPast) {
            b.cardLine.setCardBackgroundColor(colorSurfaceHigh);
            b.cardLine.setStrokeWidth(0);
        } else {
            b.cardLine.setCardBackgroundColor(colorSurfaceLow);
            b.cardLine.setStrokeWidth(0);
        }

        long startMs = line.startMs();
        if (startMs >= 0) {
            b.tvTimestamp.setText(TtmlGenerator.formatTimeShort(startMs));
            b.tvTimestamp.setTextColor(colorPrimary);
        } else {
            b.tvTimestamp.setText("—");
            b.tvTimestamp.setTextColor(colorOnSurfaceVariant);
        }

        if (data.duetMode) {
            b.tvVocalist.setVisibility(View.VISIBLE);
            b.tvVocalist.setText("v" + line.vocalist);
            b.lyricLineView.setAlignRight(line.vocalist == 2);
        } else {
            b.tvVocalist.setVisibility(View.GONE);
            b.lyricLineView.setAlignRight(false);
        }

        b.tvBackgroundBadge.setVisibility(line.isBackground ? View.VISIBLE : View.GONE);
        boolean showPart = !line.songPart.isEmpty()
                && (position == 0 || !line.songPart.equals(data.lines.get(position - 1).songPart));
        if (showPart) {
            b.tvSongPart.setVisibility(View.VISIBLE);
            b.tvSongPart.setText(line.songPart);
        } else {
            b.tvSongPart.setVisibility(View.GONE);
        }

        b.lyricLineView.setBackgroundVocal(line.isBackground);
        b.lyricLineView.setTextSizeSp(line.isBackground ? 16.5f : 19f);
        b.lyricLineView.setPadding(
                line.isBackground ? Math.round(10f * density) : 0, 0, 0, 0);
        b.lyricLineView.setLine(line);
        b.lyricLineView.setSyncHighlight(
                isSelected,
                isSelected ? activeWordIndex : -1,
                isSelected ? activeWordIndex + 1 : -1);
        b.lyricLineView.setPlayheadMs(playheadMs);

        b.cardLine.setOnClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && pos < data.lines.size()) {
                callbacks.onLineClicked(pos, data.lines.get(pos));
            }
        });
        b.btnEditLine.setOnClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && pos < data.lines.size()) {
                callbacks.onEditClicked(pos, data.lines.get(pos));
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.lines.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final ItemLyricSyncLineBinding binding;

        VH(@NonNull ItemLyricSyncLineBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
