package com.paxsenix.lyrically.lyrics.parser;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.TreeSet;
import com.paxsenix.lyrically.lyrics.model.SyncedLyricLine;

/**
 * Pure-Java deterministic interval scheduler computing active lines and next activation boundary.
 */
public final class LyricsTimeProcessor {

	/** Gap to the next line of >= 7000ms is treated as an instrumental interlude (Apple Music 0x1b58). */
	public static final long INSTRUMENTAL_GAP_MS = 7000L;

	private final List<SyncedLyricLine> lines;

	public LyricsTimeProcessor(@NonNull List<SyncedLyricLine> lines) {
		this.lines = lines;
	}

	public static final class Result {
		public final TreeSet<Integer> activeLines;
		public final int focusLine;
		public final long nextBoundaryMs;

		Result(TreeSet<Integer> activeLines, int focusLine, long nextBoundaryMs) {
			this.activeLines = activeLines;
			this.focusLine = focusLine;
			this.nextBoundaryMs = nextBoundaryMs;
		}
	}

	@NonNull
	public Result process(long positionMs) {
		TreeSet<Integer> active = new TreeSet<>();
		long nextBoundary = Long.MAX_VALUE;

		for (int i = 0; i < lines.size(); i++) {
			SyncedLyricLine line = lines.get(i);
			if (line == null || line.isCredits || line.startMs < 0) continue;

			if (positionMs < line.startMs) {
				nextBoundary = Math.min(nextBoundary, line.startMs);
				continue;
			}

			long leadEnd = line.leadEndMs();
			long effectiveEnd = line.effectiveEndMs();
			long activeEnd = Math.max(leadEnd, effectiveEnd);
			long holdEnd = activeEnd;
			long nextStart = findNextLineStart(i, line.startMs);
			if (nextStart != Long.MIN_VALUE) {
				long gap = nextStart - activeEnd;
				holdEnd = gap >= INSTRUMENTAL_GAP_MS ? activeEnd : Math.max(activeEnd, nextStart);
			}

			if (positionMs < holdEnd) {
				active.add(i);
				nextBoundary = Math.min(nextBoundary, holdEnd);
			}
		}

		int focus = active.isEmpty() ? -1 : active.last();
		return new Result(active, focus, nextBoundary);
	}

	private long findNextLineStart(int fromIndex, long afterStartMs) {
		long earliest = Long.MIN_VALUE;
		for (int j = fromIndex + 1; j < lines.size(); j++) {
			SyncedLyricLine next = lines.get(j);
			if (next == null || next.isCredits || next.startMs < 0) continue;
			if (next.startMs > afterStartMs) {
				if (earliest == Long.MIN_VALUE || next.startMs < earliest) {
					earliest = next.startMs;
				}
			}
		}
		return earliest;
	}
}
