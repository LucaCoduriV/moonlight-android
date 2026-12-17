package com.limelight.ui;

import android.app.Dialog;
import android.content.Context;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;

/**
 * The app's one dialog: a title, a text, and a column of actions to move through with the D-pad. Messages,
 * questions, menus and lists of choices are all made of it.
 */
public class Sheet extends Dialog {
    private static final int WIDTH_DP = 480;

    private final LinearLayout actions;
    private final ScrollView actionScroll;
    private final ScrollView messageScroll;
    private final TextView message;
    private final ViewGroup content;
    private View initialFocus;

    public Sheet(Context context) {
        super(context, R.style.SheetTheme);
        setContentView(R.layout.sheet);
        actions = findViewById(R.id.sheet_actions);
        actionScroll = findViewById(R.id.sheet_action_scroll);
        messageScroll = findViewById(R.id.sheet_message_scroll);
        message = findViewById(R.id.sheet_message);
        content = findViewById(R.id.sheet_content);
        setCanceledOnTouchOutside(true);
    }

    public Sheet title(CharSequence text) {
        TextView title = findViewById(R.id.sheet_title);
        title.setText(text);
        title.setVisibility(text == null || text.length() == 0 ? View.GONE : View.VISIBLE);
        return this;
    }

    public Sheet message(CharSequence text) {
        message.setText(text);
        messageScroll.setVisibility(text == null || text.length() == 0 ? View.GONE : View.VISIBLE);
        return this;
    }

    public Sheet content(View view) {
        content.addView(view);
        content.setVisibility(View.VISIBLE);
        return this;
    }

    /** An action closes the sheet, then runs. */
    public Sheet action(CharSequence label, Runnable run) {
        add(label, false, run);
        return this;
    }

    /** One of a list of choices; the one in use is ticked and gets the focus. */
    public Sheet choice(CharSequence label, boolean checked, Runnable run) {
        View row = add(label, checked, run);
        if (checked) {
            initialFocus = row;
        }
        return this;
    }

    public Sheet focus(View view) {
        initialFocus = view;
        return this;
    }

    /** Give the focus to the action added last, for questions where yes loses something. */
    public Sheet focusLast() {
        initialFocus = actions.getChildAt(actions.getChildCount() - 1);
        return this;
    }

    private View add(CharSequence label, boolean checked, final Runnable run) {
        View row = LayoutInflater.from(getContext()).inflate(R.layout.sheet_row, actions, false);
        ((TextView) row.findViewById(R.id.sheet_row_label)).setText(label);
        row.findViewById(R.id.sheet_row_check).setVisibility(checked ? View.VISIBLE : View.GONE);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (run != null) {
                    run.run();
                }
            }
        });
        actions.addView(row);
        return row;
    }

    @Override
    public void show() {
        DisplayMetrics metrics = getContext().getResources().getDisplayMetrics();
        int width = Math.min((int) (WIDTH_DP * metrics.density), metrics.widthPixels - (int) (32 * metrics.density));
        getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (actions.getChildCount() > 4) {
            // A long list gives way to the screen's height, a few buttons never do
            ((LinearLayout.LayoutParams) actionScroll.getLayoutParams()).weight = 1;
        }
        actionScroll.setVisibility(actions.getChildCount() == 0 ? View.GONE : View.VISIBLE);

        super.show();

        final View first = initialFocus != null ? initialFocus : actions.getChildAt(0);
        if (first != null) {
            first.requestFocus();
        }
        messageScroll.post(new Runnable() {
            @Override
            public void run() {
                // A text longer than the sheet can be scrolled with the D-pad
                messageScroll.setFocusable(message.getHeight() > messageScroll.getHeight());
            }
        });
    }
}
