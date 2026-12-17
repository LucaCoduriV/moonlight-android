package com.limelight.preferences;

import android.content.Context;
import android.os.Bundle;
import android.preference.ListPreference;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.ui.Sheet;

/** A list preference that shows its value on the row and its choices in a sheet. */
public class ChoicePreference extends ListPreference {
    public ChoicePreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public ChoicePreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public ChoicePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ChoicePreference(Context context) {
        super(context);
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        ((TextView) view.findViewById(R.id.pref_value)).setText(getEntry());
    }

    @Override
    protected void showDialog(Bundle state) {
        Sheet sheet = new Sheet(getContext()).title(getTitle());
        int current = findIndexOfValue(getValue());
        for (int i = 0; i < getEntries().length; i++) {
            final String value = getEntryValues()[i].toString();
            sheet.choice(getEntries()[i], i == current, new Runnable() {
                @Override
                public void run() {
                    if (callChangeListener(value)) {
                        setValue(value);
                    }
                }
            });
        }
        sheet.show();
    }
}
