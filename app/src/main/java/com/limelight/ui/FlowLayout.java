package com.limelight.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import com.limelight.R;

/** Cards side by side, as many per line as fit; one full-width column on a narrow screen. */
public class FlowLayout extends ViewGroup {
    private final int gap;
    private final int cardWidth;

    public FlowLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        gap = (int) (17 * getResources().getDisplayMetrics().density);
        cardWidth = getResources().getDimensionPixelSize(R.dimen.pc_card_width);
    }

    private int columns(int width) {
        return Math.max(1, (width + gap) / (cardWidth + gap));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
        int columns = columns(width);
        int height = 0, line = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int childHeight = child.getLayoutParams().height;
            child.measure(MeasureSpec.makeMeasureSpec(columns == 1 ? width : cardWidth, MeasureSpec.EXACTLY),
                    childHeight > 0 ? MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY)
                            : MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            line = Math.max(line, child.getMeasuredHeight());
            boolean last = i == getChildCount() - 1;
            if (last || i % columns == columns - 1) {
                height += line + (last ? 0 : gap);
                line = 0;
            }
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height + getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = r - l - getPaddingLeft() - getPaddingRight();
        int columns = columns(width);
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int y = getPaddingTop(), line = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int x = (i % columns) * (child.getMeasuredWidth() + gap);
            int left = getPaddingLeft() + (rtl ? width - x - child.getMeasuredWidth() : x);
            child.layout(left, y, left + child.getMeasuredWidth(), y + child.getMeasuredHeight());
            line = Math.max(line, child.getMeasuredHeight());
            if (i % columns == columns - 1) {
                y += line + gap;
                line = 0;
            }
        }
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new LayoutParams(getContext(), attrs);
    }
}
