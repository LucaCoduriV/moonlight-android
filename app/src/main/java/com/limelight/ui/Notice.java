package com.limelight.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.R;

/** A short message at the bottom of the screen. */
public class Notice {
    @SuppressWarnings("deprecation")
    public static void show(Context context, CharSequence text, int duration) {
        Toast toast = new Toast(context.getApplicationContext());
        TextView view = (TextView) LayoutInflater.from(context).inflate(R.layout.notice, null);
        view.setText(text);
        toast.setView(view);
        toast.setDuration(duration);
        toast.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0,
                (int) (40 * context.getResources().getDisplayMetrics().density));
        toast.show();
    }
}
