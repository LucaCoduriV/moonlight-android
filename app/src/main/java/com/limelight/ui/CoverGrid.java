package com.limelight.ui;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.widget.GridView;

/** The whole library. GridView does the moving around; this marks the focused cover. */
public class CoverGrid extends GridView {
    private static final float LIFT = 1.06f;

    public CoverGrid(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        mark();
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previous) {
        super.onFocusChanged(gainFocus, direction, previous);
        mark();
    }

    /** Call when the selection moved. */
    public void mark() {
        View current = isFocused() && !isInTouchMode() ? getSelectedView() : null;
        for (int i = 0; i < getChildCount(); i++) {
            CoverView cover = (CoverView) getChildAt(i);
            float scale = cover == current ? LIFT : 1.0f;
            cover.setHighlight(cover == current ? 1 : 0);
            if (cover.getTag() == null ? scale != 1.0f : (float) cover.getTag() != scale) {
                cover.setTag(scale);
                cover.animate().scaleX(scale).scaleY(scale).setDuration(140).start();
            }
        }
    }
}
