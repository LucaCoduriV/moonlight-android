package com.limelight.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.os.Build;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.limelight.R;

/**
 * One game's box art: rounded, with the game's name on a plain cover when the PC has no art for it.
 * The focused cover gets a white ring and a soft glow (setHighlight).
 */
public class CoverView extends FrameLayout {
    private final float density;
    private final float radius;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final FrameLayout art;
    public final ImageView image;
    public final TextView name;
    private final TextView tag;

    private float highlight;
    private float dim;

    public CoverView(Context context) {
        this(context, null);
    }

    public CoverView(Context context, AttributeSet attrs) {
        super(context, attrs);

        density = getResources().getDisplayMetrics().density;
        radius = 11 * density;
        setClipChildren(false);

        ViewOutlineProvider rounded = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        };

        // The glow is this view's shadow, in white
        setOutlineProvider(rounded);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            setOutlineSpotShadowColor(0xA0FFFFFF);
            setOutlineAmbientShadowColor(0xA0FFFFFF);
        }

        art = new FrameLayout(context);
        art.setBackgroundResource(R.drawable.cover_empty);
        art.setOutlineProvider(rounded);
        art.setClipToOutline(true);
        addView(art, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_XY);
        art.addView(image, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int pad = (int) (12 * density);
        name = new TextView(context, null, 0, R.style.Text_Medium);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        name.setPadding(pad, pad, pad, pad);
        name.setMaxLines(5);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setVisibility(INVISIBLE);
        art.addView(name, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        tag = new TextView(context, null, 0, R.style.Text_Medium);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tag.setTextColor(getResources().getColor(R.color.ink));
        tag.setBackgroundResource(R.drawable.cover_tag_bg);
        tag.setPadding((int) (9 * density), (int) (4 * density), (int) (9 * density), (int) (4 * density));
        tag.setText(R.string.library_running);
        tag.setVisibility(GONE);
        LayoutParams tagParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        int margin = (int) (8 * density);
        tagParams.setMargins(margin, margin, margin, margin);
        art.addView(tag, tagParams);

        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(Color.WHITE);
        ring.setStrokeWidth(2.6f * density);
        shade.setColor(Color.BLACK);
    }

    /** 0 is a resting cover, 1 the focused one. */
    public void setHighlight(float value) {
        if (value != highlight) {
            highlight = value;
            setElevation(value * 22 * density);
            invalidate();
        }
    }

    /** How far the cover steps back behind the focused one. */
    public void setDim(float value) {
        if (value != dim) {
            dim = value;
            invalidate();
        }
    }

    public void setState(boolean running, boolean hidden) {
        tag.setVisibility(running ? VISIBLE : GONE);
        art.setAlpha(hidden ? 0.4f : 1.0f);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Box art is 3:4
        int width = MeasureSpec.getSize(widthMeasureSpec);
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(width * 4 / 3, MeasureSpec.EXACTLY));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);

        if (dim > 0) {
            shade.setAlpha((int) (dim * 255));
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, shade);
        }
        if (highlight > 0) {
            float out = ring.getStrokeWidth() / 2;
            ring.setAlpha((int) (highlight * 255));
            canvas.drawRoundRect(-out, -out, getWidth() + out, getHeight() + out, radius + out, radius + out, ring);
        }
    }
}
