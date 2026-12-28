package com.paxsenix.lyrically.lyrics.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewPropertyAnimator;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.paxsenix.lyrically.R;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LyricsItemAnimator extends SimpleItemAnimator {

	public interface Listener {
		default void onAddStarting(@NonNull RecyclerView.ViewHolder holder) {}
		default void onRemoveStarting(@NonNull RecyclerView.ViewHolder holder) {}
		default void onRemoveFinished(@NonNull RecyclerView.ViewHolder holder) {}
	}

	// Apple Music uses 750ms (0x2ee) as the default move duration (and dynamically
	// adjusts between 480ms..750ms for word-synced lyrics).
	public static final long BASE_MOVE_DURATION_MS = 750L;
	public static final long DOTS_REMOVE_DURATION_MS = 1000L;

	private final SparseArray<Long> customRemoveDurations = new SparseArray<>();
	private final SparseArray<Float> customRemoveAlphas = new SparseArray<>();
	private final Map<RecyclerView.ViewHolder, ValueAnimator> customRemoveTimers = new HashMap<>();
	private boolean skipNextCustomRemoveDelay = false;
	@Nullable
	private Listener listener;

	public LyricsItemAnimator() {
		setMoveDuration(BASE_MOVE_DURATION_MS);
		setAddDuration(120L);
		setRemoveDuration(120L);
		setChangeDuration(250L);
		// Exact Apple Music overrides (PlayerLyricsViewFragment.smali:9360-9398):
		// keep instrumental dots alive for 1000ms at alpha=1.0f so DotsHolder.hideDots() owns
		// the 750ms grow+tail -> 250ms shrink+fade exit while pending moves wait 1000ms.
		customRemoveDurations.put(R.id.lyrics_instrumental_root, DOTS_REMOVE_DURATION_MS);
		customRemoveAlphas.put(R.id.lyrics_instrumental_root, 1.0f);
	}

	public void setListener(@Nullable Listener listener) {
		this.listener = listener;
	}

	/** Skips the 1000ms dots removal hold on the next removal (e.g. explicit user tap/seek). */
	public void skipNextCustomRemoveDelay() {
		this.skipNextCustomRemoveDelay = true;
	}

	/** True while an instrumental dots row is in its 1000ms exit animation. */
	public boolean isRemovingCustomItem() {
		return !customRemoveTimers.isEmpty();
	}

	@Override
	public boolean canReuseUpdatedViewHolder(@NonNull RecyclerView.ViewHolder viewHolder,
											 @NonNull List<Object> payloads) {
		return true;
	}

	@Override
	public boolean canReuseUpdatedViewHolder(@NonNull RecyclerView.ViewHolder viewHolder) {
		return true;
	}

	private long removeDurationFor(@NonNull RecyclerView.ViewHolder holder) {
		if (skipNextCustomRemoveDelay && customRemoveDurations.get(holder.itemView.getId()) != null) {
			return getRemoveDuration();
		}
		Long custom = customRemoveDurations.get(holder.itemView.getId());
		return custom != null ? custom : getRemoveDuration();
	}

	private float removeTargetAlphaFor(@NonNull RecyclerView.ViewHolder holder) {
		if (skipNextCustomRemoveDelay && customRemoveAlphas.get(holder.itemView.getId()) != null) {
			return 0f;
		}
		Float custom = customRemoveAlphas.get(holder.itemView.getId());
		return custom != null ? custom : 0f;
	}

	private static final TimeInterpolator DEFAULT_INTERPOLATOR = new ValueAnimator().getInterpolator();
	// Apple's lyrics line-move interpolator is com.apple.android.music.utils.b0.k =
	// PathInterpolator(0.4, 0.1, 0.0, 1.0). Users can override this curve in LyricsOptionsBottomSheet.
	private static final TimeInterpolator DEFAULT_MOVE_INTERPOLATOR = new PathInterpolator(0.4f, 0.1f, 0f, 1f);
	@NonNull
	private TimeInterpolator moveInterpolator = DEFAULT_MOVE_INTERPOLATOR;

	private long staggerBaseMs = 25L;
	private int focusedPosition = -1;

	public void setMoveInterpolator(@Nullable TimeInterpolator interpolator) {
		this.moveInterpolator = interpolator != null ? interpolator : DEFAULT_MOVE_INTERPOLATOR;
	}

	private final ArrayList<RecyclerView.ViewHolder> mPendingRemovals = new ArrayList<>();
	private final ArrayList<RecyclerView.ViewHolder> mPendingAdditions = new ArrayList<>();
	private final ArrayList<MoveInfo> mPendingMoves = new ArrayList<>();
	private final ArrayList<ChangeInfo> mPendingChanges = new ArrayList<>();

	private final ArrayList<ArrayList<RecyclerView.ViewHolder>> mAdditionsList = new ArrayList<>();
	private final ArrayList<ArrayList<MoveInfo>> mMovesList = new ArrayList<>();
	private final ArrayList<ArrayList<ChangeInfo>> mChangesList = new ArrayList<>();

	private final ArrayList<RecyclerView.ViewHolder> mAddAnimations = new ArrayList<>();
	private final ArrayList<RecyclerView.ViewHolder> mMoveAnimations = new ArrayList<>();
	private final ArrayList<RecyclerView.ViewHolder> mRemoveAnimations = new ArrayList<>();
	private final ArrayList<RecyclerView.ViewHolder> mChangeAnimations = new ArrayList<>();

	public void setFocusedPosition(int focusedPosition) {
		this.focusedPosition = focusedPosition;
	}

	public void setStaggerBaseMs(long staggerBaseMs) {
		this.staggerBaseMs = staggerBaseMs;
	}

	private static class MoveInfo {
		public RecyclerView.ViewHolder holder;
		public int fromX, fromY, toX, toY;

		MoveInfo(RecyclerView.ViewHolder holder, int fromX, int fromY, int toX, int toY) {
			this.holder = holder;
			this.fromX = fromX;
			this.fromY = fromY;
			this.toX = toX;
			this.toY = toY;
		}
	}

	private static class ChangeInfo {
		public RecyclerView.ViewHolder oldHolder, newHolder;
		public int fromX, fromY, toX, toY;

		ChangeInfo(RecyclerView.ViewHolder oldHolder, RecyclerView.ViewHolder newHolder) {
			this.oldHolder = oldHolder;
			this.newHolder = newHolder;
		}

		ChangeInfo(RecyclerView.ViewHolder oldHolder, RecyclerView.ViewHolder newHolder,
				   int fromX, int fromY, int toX, int toY) {
			this(oldHolder, newHolder);
			this.fromX = fromX;
			this.fromY = fromY;
			this.toX = toX;
			this.toY = toY;
		}
	}

	@Override
	public void runPendingAnimations() {
		boolean removalsPending = !mPendingRemovals.isEmpty();
		boolean movesPending = !mPendingMoves.isEmpty();
		boolean changesPending = !mPendingChanges.isEmpty();
		boolean additionsPending = !mPendingAdditions.isEmpty();
		if (!removalsPending && !movesPending && !additionsPending && !changesPending) {
			return;
		}
		long maxRemoveDuration = 0L;
		for (RecyclerView.ViewHolder holder : mPendingRemovals) {
			long dur = removeDurationFor(holder);
			float targetAlpha = removeTargetAlphaFor(holder);
			if (dur > maxRemoveDuration) maxRemoveDuration = dur;
			animateRemoveImpl(holder, dur, targetAlpha);
		}
		skipNextCustomRemoveDelay = false;
		mPendingRemovals.clear();
		if (movesPending) {
			final ArrayList<MoveInfo> moves = new ArrayList<>(mPendingMoves);
			mMovesList.add(moves);
			mPendingMoves.clear();
			Runnable mover = () -> {
				for (MoveInfo moveInfo : moves) {
					animateMoveImpl(moveInfo.holder, moveInfo.fromX, moveInfo.fromY,
							moveInfo.toX, moveInfo.toY);
				}
				moves.clear();
				mMovesList.remove(moves);
			};
			if (removalsPending) {
				View view = moves.get(0).holder.itemView;
				view.postOnAnimationDelayed(mover, maxRemoveDuration);
			} else {
				mover.run();
			}
		}
		if (changesPending) {
			final ArrayList<ChangeInfo> changes = new ArrayList<>(mPendingChanges);
			mChangesList.add(changes);
			mPendingChanges.clear();
			Runnable changer = () -> {
				for (ChangeInfo change : changes) {
					animateChangeImpl(change);
				}
				changes.clear();
				mChangesList.remove(changes);
			};
			if (removalsPending) {
				ChangeInfo first = changes.get(0);
				RecyclerView.ViewHolder holder = first.oldHolder != null ? first.oldHolder : first.newHolder;
				if (holder != null) {
					holder.itemView.postOnAnimationDelayed(changer, maxRemoveDuration);
				} else {
					changer.run();
				}
			} else {
				changer.run();
			}
		}
		if (additionsPending) {
			final ArrayList<RecyclerView.ViewHolder> additions = new ArrayList<>(mPendingAdditions);
			mAdditionsList.add(additions);
			mPendingAdditions.clear();
			Runnable adder = () -> {
				for (RecyclerView.ViewHolder holder : additions) {
					animateAddImpl(holder);
				}
				additions.clear();
				mAdditionsList.remove(additions);
			};
			if (removalsPending || movesPending || changesPending) {
				long removeDuration = removalsPending ? maxRemoveDuration : 0;
				long moveDuration = movesPending ? getMoveDuration() : 0;
				long changeDuration = changesPending ? getChangeDuration() : 0;
				long totalDelay = removeDuration + Math.max(moveDuration, changeDuration);
				View view = additions.get(0).itemView;
				view.postOnAnimationDelayed(adder, totalDelay);
			} else {
				adder.run();
			}
		}
	}

	@Override
	public boolean animateRemove(final RecyclerView.ViewHolder holder) {
		resetAnimation(holder);
		mPendingRemovals.add(holder);
		return true;
	}

	private void animateRemoveImpl(final RecyclerView.ViewHolder holder, long durationMs, float targetAlpha) {
		final View view = holder.itemView;
		mRemoveAnimations.add(holder);
		// When targetAlpha == 1.0f (instrumental dots custom exit), do NOT run a ViewPropertyAnimator
		// on view.alpha because that overwrites DotsHolder.hideDots()'s root alpha fade (1 -> 0) on
		// every vsync frame! Use a pure timer ValueAnimator so DotsHolder exclusively owns root.alpha.
		if (targetAlpha >= 0.999f) {
			ValueAnimator timer = ValueAnimator.ofFloat(0f, 1f);
			timer.setDuration(durationMs);
			customRemoveTimers.put(holder, timer);
			timer.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationStart(Animator animator) {
					dispatchRemoveStarting(holder);
					if (listener != null) listener.onRemoveStarting(holder);
				}

				@Override
				public void onAnimationEnd(Animator animator) {
					customRemoveTimers.remove(holder);
					if (listener != null) listener.onRemoveFinished(holder);
					view.setAlpha(1f);
					dispatchRemoveFinished(holder);
					mRemoveAnimations.remove(holder);
					dispatchFinishedWhenDone();
				}
			});
			timer.start();
			return;
		}
		final ViewPropertyAnimator animation = view.animate();
		animation.setDuration(durationMs).alpha(targetAlpha).setListener(new AnimatorListenerAdapter() {
			@Override
			public void onAnimationStart(Animator animator) {
				dispatchRemoveStarting(holder);
				// Fast removal (skipNextCustomRemoveDelay / non-custom items): do NOT fire
				// onRemoveStarting scroll-lock or 1000ms dots hide animation.
			}

			@Override
			public void onAnimationEnd(Animator animator) {
				animation.setListener(null);
				view.setAlpha(1);
				if (listener != null) listener.onRemoveFinished(holder);
				dispatchRemoveFinished(holder);
				mRemoveAnimations.remove(holder);
				dispatchFinishedWhenDone();
			}
		}).start();
	}

	@Override
	public boolean animateAdd(final RecyclerView.ViewHolder holder) {
		resetAnimation(holder);
		// Only dynamically inserted instrumental dots should run the delayed add animation.
		// Normal lyric lines entering the viewport via scroll must stay immediately visible
		// rather than hiding at alpha=0 for moveDuration (750ms) and fading in late.
		if (holder.itemView.getId() != R.id.lyrics_instrumental_root) {
			holder.itemView.setAlpha(1f);
			dispatchAddFinished(holder);
			return false;
		}
		mPendingAdditions.add(holder);
		return true;
	}

	private void animateAddImpl(final RecyclerView.ViewHolder holder) {
		final View view = holder.itemView;
		final ViewPropertyAnimator animation = view.animate();
		mAddAnimations.add(holder);
		animation.alpha(1).setDuration(getAddDuration())
				.setListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationStart(Animator animator) {
						dispatchAddStarting(holder);
						if (listener != null) listener.onAddStarting(holder);
					}

					@Override
					public void onAnimationCancel(Animator animator) {
						view.setAlpha(1);
					}

					@Override
					public void onAnimationEnd(Animator animator) {
						animation.setListener(null);
						dispatchAddFinished(holder);
						mAddAnimations.remove(holder);
						dispatchFinishedWhenDone();
					}
				}).start();
	}

	@Override
	public boolean animateMove(final RecyclerView.ViewHolder holder, int fromX, int fromY,
							   int toX, int toY) {
		final View view = holder.itemView;
		fromX += (int) holder.itemView.getTranslationX();
		fromY += (int) holder.itemView.getTranslationY();
		resetAnimation(holder);
		int deltaX = toX - fromX;
		int deltaY = toY - fromY;
		if (deltaX == 0 && deltaY == 0) {
			dispatchMoveFinished(holder);
			return false;
		}
		if (deltaX != 0) {
			view.setTranslationX(-deltaX);
		}
		if (deltaY != 0) {
			view.setTranslationY(-deltaY);
		}
		mPendingMoves.add(new MoveInfo(holder, fromX, fromY, toX, toY));
		return true;
	}

	private void animateMoveImpl(final RecyclerView.ViewHolder holder, int fromX, int fromY,
								 int toX, int toY) {
		final View view = holder.itemView;
		final int deltaX = toX - fromX;
		final int deltaY = toY - fromY;
		if (deltaX != 0) {
			view.animate().translationX(0);
		}
		if (deltaY != 0) {
			view.animate().translationY(0);
		}
		final ViewPropertyAnimator animation = view.animate();
		mMoveAnimations.add(holder);

		long moveDuration = getMoveDuration();
		int pos = holder.getAbsoluteAdapterPosition();
		if (focusedPosition != -1 && pos != RecyclerView.NO_POSITION && pos > focusedPosition) {
			int n = Math.min(pos - focusedPosition, 4);
			long delay = Math.round((staggerBaseMs * 0.25f) * ((n * 5) - ((n + 1) * n) / 2.0));
			animation.setStartDelay(delay);
		} else {
			animation.setStartDelay(0);
		}
		animation.setInterpolator(moveInterpolator);

		animation.setDuration(moveDuration).setListener(new AnimatorListenerAdapter() {
			@Override
			public void onAnimationStart(Animator animator) {
				dispatchMoveStarting(holder);
			}

			@Override
			public void onAnimationCancel(Animator animator) {
				if (deltaX != 0) {
					view.setTranslationX(0);
				}
				if (deltaY != 0) {
					view.setTranslationY(0);
				}
			}

			@Override
			public void onAnimationEnd(Animator animator) {
				animation.setListener(null);
				animation.setStartDelay(0);
				animation.setInterpolator(DEFAULT_INTERPOLATOR);
				dispatchMoveFinished(holder);
				mMoveAnimations.remove(holder);
				dispatchFinishedWhenDone();
			}
		}).start();
	}

	@Override
	public boolean animateChange(RecyclerView.ViewHolder oldHolder, RecyclerView.ViewHolder newHolder,
								 int fromX, int fromY, int toX, int toY) {
		if (oldHolder == newHolder) {
			return animateMove(oldHolder, fromX, fromY, toX, toY);
		}
		final float prevTranslationX = oldHolder.itemView.getTranslationX();
		final float prevTranslationY = oldHolder.itemView.getTranslationY();
		final float prevAlpha = oldHolder.itemView.getAlpha();
		resetAnimation(oldHolder);
		int deltaX = (int) (toX - fromX - prevTranslationX);
		int deltaY = (int) (toY - fromY - prevTranslationY);
		oldHolder.itemView.setTranslationX(prevTranslationX);
		oldHolder.itemView.setTranslationY(prevTranslationY);
		oldHolder.itemView.setAlpha(prevAlpha);
		if (newHolder != null) {
			resetAnimation(newHolder);
			newHolder.itemView.setTranslationX(-deltaX);
			newHolder.itemView.setTranslationY(-deltaY);
			newHolder.itemView.setAlpha(0);
		}
		mPendingChanges.add(new ChangeInfo(oldHolder, newHolder, fromX, fromY, toX, toY));
		return true;
	}

	private void animateChangeImpl(final ChangeInfo changeInfo) {
		final RecyclerView.ViewHolder holder = changeInfo.oldHolder;
		final View view = holder == null ? null : holder.itemView;
		final RecyclerView.ViewHolder newHolder = changeInfo.newHolder;
		if (view != null) {
			final ViewPropertyAnimator oldViewAnim = view.animate().setDuration(
					getChangeDuration());
			mChangeAnimations.add(changeInfo.oldHolder);
			oldViewAnim.translationX(changeInfo.toX - changeInfo.fromX);
			oldViewAnim.translationY(changeInfo.toY - changeInfo.fromY);
			oldViewAnim.alpha(0).setListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationStart(Animator animator) {
					dispatchChangeStarting(changeInfo.oldHolder, true);
				}

				@Override
				public void onAnimationEnd(Animator animator) {
					oldViewAnim.setListener(null);
					view.setAlpha(1);
					view.setTranslationX(0);
					view.setTranslationY(0);
					dispatchChangeFinished(changeInfo.oldHolder, true);
					mChangeAnimations.remove(changeInfo.oldHolder);
					dispatchFinishedWhenDone();
				}
			}).start();
		}
		if (newHolder != null) {
			final View newView = newHolder.itemView;
			final ViewPropertyAnimator newViewAnimation = newView.animate();
			mChangeAnimations.add(changeInfo.newHolder);
			newViewAnimation.translationX(0).translationY(0).setDuration(getChangeDuration())
					.alpha(1).setListener(new AnimatorListenerAdapter() {
						@Override
						public void onAnimationStart(Animator animator) {
							dispatchChangeStarting(changeInfo.newHolder, false);
						}

						@Override
						public void onAnimationEnd(Animator animator) {
							newViewAnimation.setListener(null);
							newView.setAlpha(1);
							newView.setTranslationX(0);
							newView.setTranslationY(0);
							dispatchChangeFinished(changeInfo.newHolder, false);
							mChangeAnimations.remove(changeInfo.newHolder);
							dispatchFinishedWhenDone();
						}
					}).start();
		}
	}

	private void endChangeAnimation(List<ChangeInfo> infoList, RecyclerView.ViewHolder item) {
		for (int i = infoList.size() - 1; i >= 0; i--) {
			ChangeInfo changeInfo = infoList.get(i);
			if (endChangeAnimationIfNecessary(changeInfo, item)) {
				if (changeInfo.oldHolder == null && changeInfo.newHolder == null) {
					infoList.remove(changeInfo);
				}
			}
		}
	}

	private void endChangeAnimationIfNecessary(ChangeInfo changeInfo) {
		if (changeInfo.oldHolder != null) {
			endChangeAnimationIfNecessary(changeInfo, changeInfo.oldHolder);
		}
		if (changeInfo.newHolder != null) {
			endChangeAnimationIfNecessary(changeInfo, changeInfo.newHolder);
		}
	}

	private boolean endChangeAnimationIfNecessary(ChangeInfo changeInfo, RecyclerView.ViewHolder item) {
		boolean oldItem = false;
		if (changeInfo.newHolder == item) {
			changeInfo.newHolder = null;
		} else if (changeInfo.oldHolder == item) {
			changeInfo.oldHolder = null;
			oldItem = true;
		} else {
			return false;
		}
		item.itemView.setAlpha(1);
		item.itemView.setTranslationX(0);
		item.itemView.setTranslationY(0);
		dispatchChangeFinished(item, oldItem);
		return true;
	}

	@Override
	public void endAnimation(RecyclerView.ViewHolder item) {
		final View view = item.itemView;
		ValueAnimator removeTimer = customRemoveTimers.remove(item);
		if (removeTimer != null) {
			removeTimer.cancel();
		}
		view.animate().cancel();
		for (int i = mPendingMoves.size() - 1; i >= 0; i--) {
			MoveInfo moveInfo = mPendingMoves.get(i);
			if (moveInfo.holder == item) {
				view.setTranslationY(0);
				view.setTranslationX(0);
				dispatchMoveFinished(item);
				mPendingMoves.remove(i);
			}
		}
		endChangeAnimation(mPendingChanges, item);
		if (mPendingRemovals.remove(item)) {
			view.setAlpha(1);
			dispatchRemoveFinished(item);
		}
		if (mPendingAdditions.remove(item)) {
			view.setAlpha(1);
			dispatchAddFinished(item);
		}

		for (int i = mChangesList.size() - 1; i >= 0; i--) {
			ArrayList<ChangeInfo> changes = mChangesList.get(i);
			endChangeAnimation(changes, item);
			if (changes.isEmpty()) {
				mChangesList.remove(i);
			}
		}
		for (int i = mMovesList.size() - 1; i >= 0; i--) {
			ArrayList<MoveInfo> moves = mMovesList.get(i);
			for (int j = moves.size() - 1; j >= 0; j--) {
				MoveInfo moveInfo = moves.get(j);
				if (moveInfo.holder == item) {
					view.setTranslationY(0);
					view.setTranslationX(0);
					dispatchMoveFinished(item);
					moves.remove(j);
					if (moves.isEmpty()) {
						mMovesList.remove(i);
					}
					break;
				}
			}
		}
		for (int i = mAdditionsList.size() - 1; i >= 0; i--) {
			ArrayList<RecyclerView.ViewHolder> additions = mAdditionsList.get(i);
			if (additions.remove(item)) {
				view.setAlpha(1);
				dispatchAddFinished(item);
				if (additions.isEmpty()) {
					mAdditionsList.remove(i);
				}
			}
		}

		mRemoveAnimations.remove(item);
		mAddAnimations.remove(item);
		mChangeAnimations.remove(item);
		mMoveAnimations.remove(item);
		dispatchFinishedWhenDone();
	}

	private void resetAnimation(RecyclerView.ViewHolder holder) {
		holder.itemView.animate().setInterpolator(DEFAULT_INTERPOLATOR);
		endAnimation(holder);
	}

	@Override
	public boolean isRunning() {
		return (!mPendingAdditions.isEmpty()
				|| !mPendingChanges.isEmpty()
				|| !mPendingMoves.isEmpty()
				|| !mPendingRemovals.isEmpty()
				|| !mMoveAnimations.isEmpty()
				|| !mRemoveAnimations.isEmpty()
				|| !mAddAnimations.isEmpty()
				|| !mChangeAnimations.isEmpty()
				|| !mMovesList.isEmpty()
				|| !mAdditionsList.isEmpty()
				|| !mChangesList.isEmpty());
	}

	private void dispatchFinishedWhenDone() {
		if (!isRunning()) {
			dispatchAnimationsFinished();
		}
	}

	@Override
	public void endAnimations() {
		int count = mPendingMoves.size();
		for (int i = count - 1; i >= 0; i--) {
			MoveInfo item = mPendingMoves.get(i);
			View view = item.holder.itemView;
			view.setTranslationY(0);
			view.setTranslationX(0);
			dispatchMoveFinished(item.holder);
			mPendingMoves.remove(i);
		}
		count = mPendingRemovals.size();
		for (int i = count - 1; i >= 0; i--) {
			RecyclerView.ViewHolder item = mPendingRemovals.get(i);
			dispatchRemoveFinished(item);
			mPendingRemovals.remove(i);
		}
		count = mPendingAdditions.size();
		for (int i = count - 1; i >= 0; i--) {
			RecyclerView.ViewHolder item = mPendingAdditions.get(i);
			item.itemView.setAlpha(1);
			dispatchAddFinished(item);
			mPendingAdditions.remove(i);
		}
		count = mPendingChanges.size();
		for (int i = count - 1; i >= 0; i--) {
			endChangeAnimationIfNecessary(mPendingChanges.get(i));
		}
		mPendingChanges.clear();
		if (!isRunning()) {
			return;
		}

		for (int listCount = mMovesList.size() - 1; listCount >= 0; listCount--) {
			ArrayList<MoveInfo> moves = mMovesList.get(listCount);
			for (int i = moves.size() - 1; i >= 0; i--) {
				MoveInfo moveInfo = moves.get(i);
				RecyclerView.ViewHolder item = moveInfo.holder;
				View view = item.itemView;
				view.setTranslationY(0);
				view.setTranslationX(0);
				dispatchMoveFinished(item);
				moves.remove(i);
				if (moves.isEmpty()) {
					mMovesList.remove(moves);
				}
			}
		}
		for (int listCount = mAdditionsList.size() - 1; listCount >= 0; listCount--) {
			ArrayList<RecyclerView.ViewHolder> additions = mAdditionsList.get(listCount);
			for (int i = additions.size() - 1; i >= 0; i--) {
				RecyclerView.ViewHolder item = additions.get(i);
				item.itemView.setAlpha(1);
				dispatchAddFinished(item);
				additions.remove(i);
				if (additions.isEmpty()) {
					mAdditionsList.remove(additions);
				}
			}
		}
		for (int listCount = mChangesList.size() - 1; listCount >= 0; listCount--) {
			ArrayList<ChangeInfo> changes = mChangesList.get(listCount);
			for (int i = changes.size() - 1; i >= 0; i--) {
				endChangeAnimationIfNecessary(changes.get(i));
				changes.remove(i);
				if (changes.isEmpty()) {
					mChangesList.remove(changes);
				}
			}
		}

		cancelAll(mRemoveAnimations);
		cancelAll(mMoveAnimations);
		cancelAll(mAddAnimations);
		cancelAll(mChangeAnimations);

		dispatchAnimationsFinished();
	}

	private void cancelAll(List<RecyclerView.ViewHolder> viewHolders) {
		for (int i = viewHolders.size() - 1; i >= 0; i--) {
			RecyclerView.ViewHolder holder = viewHolders.get(i);
			ValueAnimator removeTimer = customRemoveTimers.remove(holder);
			if (removeTimer != null) {
				removeTimer.cancel();
			}
			holder.itemView.animate().cancel();
		}
	}
}
