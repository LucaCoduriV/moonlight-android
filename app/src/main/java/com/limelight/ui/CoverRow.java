package com.limelight.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayDeque;

/**
 * The library's row of covers on a TV. The focused cover stands large at the start margin and the row slides
 * under it, so the eye stays in one place. The row itself holds the focus; it only keeps the covers on
 * screen alive, and reuses them.
 */
public class CoverRow extends ViewGroup {
    public interface Source {
        int getCount();
        void bind(CoverView cover, int position);
    }

    public interface Listener {
        void onSelected(int position);
        void onClicked(int position);
        void onOptions(int position);
        /** Down was pressed: the whole library is wanted. */
        void onLeave();
    }

    private static final int SMALL_DP = 148;
    private static final int LARGE_DP = 195;
    private static final int GAP_DP = 15;
    private static final int LARGE_GAP_DP = 24;

    private final float density;
    private final int coverWidth, coverHeight;
    private final SparseArray<CoverView> live = new SparseArray<>();
    private final ArrayDeque<CoverView> pool = new ArrayDeque<>();

    private Source source;
    private Listener listener;
    private ValueAnimator slide;
    private int selected;
    private float position;

    public CoverRow(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        coverWidth = (int) (SMALL_DP * density);
        coverHeight = coverWidth * 4 / 3;

        setFocusable(true);
        setClipChildren(false);
        setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setDefaultFocusHighlightEnabled(false);
        }
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null && getCount() > 0) {
                    listener.onClicked(selected);
                }
            }
        });
        setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (listener != null && getCount() > 0) {
                    listener.onOptions(selected);
                }
                return true;
            }
        });
    }

    public void setSource(Source source, Listener listener) {
        this.source = source;
        this.listener = listener;
    }

    private int getCount() {
        return source == null ? 0 : source.getCount();
    }

    public int getSelected() {
        return selected;
    }

    /** The list changed: show it again, standing on this game. */
    public void refresh(int newSelected) {
        if (slide != null) {
            slide.cancel();
        }
        selected = Math.max(0, Math.min(newSelected, getCount() - 1));
        position = selected;
        for (int i = 0; i < live.size(); i++) {
            if (live.keyAt(i) < getCount()) {
                source.bind(live.valueAt(i), live.keyAt(i));
            }
        }
        place();
    }

    private void select(int newSelected, boolean fast) {
        if (newSelected < 0 || newSelected >= getCount() || newSelected == selected) {
            return;
        }
        selected = newSelected;
        if (slide != null) {
            slide.cancel();
        }
        slide = ValueAnimator.ofFloat(position, selected);
        slide.setDuration(fast ? 140 : 240);
        slide.setInterpolator(new DecelerateInterpolator(fast ? 1.0f : 2.2f));
        slide.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                position = (float) animation.getAnimatedValue();
                place();
            }
        });
        slide.start();
        listener.onSelected(selected);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        boolean forward = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (forward || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
                forward = !forward;
            }
            select(selected + (forward ? 1 : -1), event.getRepeatCount() > 0);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && listener != null && getCount() > 0) {
            if (event.getRepeatCount() == 0) {
                listener.onLeave();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previous) {
        super.onFocusChanged(gainFocus, direction, previous);
        place();
    }

    private CoverView obtain(final int index) {
        CoverView cover = pool.poll();
        if (cover == null) {
            cover = new CoverView(getContext());
            addView(cover, new LayoutParams(coverWidth, coverHeight));
        }
        cover.setVisibility(VISIBLE);
        cover.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                // Only reached by touch or a mouse pointer
                if (index == selected) {
                    listener.onClicked(index);
                }
                else {
                    select(index, false);
                }
            }
        });
        cover.setFocusable(false);
        source.bind(cover, index);
        return cover;
    }

    private void place() {
        if (getWidth() == 0) {
            return;
        }

        int count = getCount();
        float step = coverWidth + GAP_DP * density;
        float first = (LARGE_DP + LARGE_GAP_DP) * density;
        float zoom = (float) LARGE_DP / SMALL_DP - 1;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;

        int from = Math.max(0, (int) Math.floor(position) - 1);
        int to = from;
        while (to < count && offset(to - position, first, step) < getWidth()) {
            to++;
        }

        for (int i = live.size() - 1; i >= 0; i--) {
            int index = live.keyAt(i);
            if (index < from || index >= to) {
                CoverView cover = live.valueAt(i);
                cover.setVisibility(GONE);
                pool.add(cover);
                live.removeAt(i);
            }
        }

        for (int i = from; i < to; i++) {
            CoverView cover = live.get(i);
            if (cover == null) {
                cover = obtain(i);
                live.put(i, cover);
            }
            float distance = i - position;
            float near = Math.max(0, 1 - Math.abs(distance));
            float x = offset(distance, first, step);
            cover.setPivotX(rtl ? coverWidth : 0);
            cover.setPivotY(coverHeight);
            cover.setScaleX(1 + zoom * near);
            cover.setScaleY(1 + zoom * near);
            cover.setTranslationX(rtl ? getWidth() - getPaddingLeft() - getPaddingRight() - coverWidth - x : x);
            cover.setHighlight(isFocused() ? near : 0);
            cover.setDim(0.24f * (1 - near));
        }
    }

    private static float offset(float distance, float first, float step) {
        if (distance <= 0) {
            return distance * step;
        }
        return distance < 1 ? distance * first : first + (distance - 1) * step;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(coverWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(coverHeight, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int bottom = b - t - getPaddingBottom();
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).layout(getPaddingLeft(), bottom - coverHeight, getPaddingLeft() + coverWidth, bottom);
        }
        if (changed) {
            // Covers can't be added while the row is being laid out
            post(new Runnable() {
                @Override
                public void run() {
                    place();
                }
            });
        }
    }
}
