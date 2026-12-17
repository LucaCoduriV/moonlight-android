package com.limelight.utils;

import java.util.ArrayList;

import android.app.Activity;
import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.ui.Sheet;

public class Dialog implements Runnable {
    private final Activity activity;
    private final String title;
    private final String message;
    private final String pin;
    private final Runnable runOnDismiss;

    private android.app.Dialog alert;

    private static final ArrayList<Dialog> rundownDialogs = new ArrayList<>();

    private Dialog(Activity activity, String title, String message, String pin, Runnable runOnDismiss)
    {
        this.activity = activity;
        this.title = title;
        this.message = message;
        this.pin = pin;
        this.runOnDismiss = runOnDismiss;
    }

    public static void closeDialogs()
    {
        synchronized (rundownDialogs) {
            for (Dialog d : rundownDialogs) {
                if (d.alert.isShowing()) {
                    d.alert.dismiss();
                }
            }

            rundownDialogs.clear();
        }
    }

    public static void displayDialog(final Activity activity, String title, String message, final boolean endAfterDismiss)
    {
        displayDialog(activity, title, message, new Runnable() {
            @Override
            public void run() {
                if (endAfterDismiss) {
                    activity.finish();
                }
            }
        });
    }

    public static void displayDialog(Activity activity, String title, String message, Runnable runOnDismiss)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, null, runOnDismiss));
    }

    /** The PIN to enter on the PC, over the whole screen until closeDialogs() or until the user closes it. */
    public static void displayPairing(Activity activity, String computerName, String pin)
    {
        activity.runOnUiThread(new Dialog(activity, computerName, null, pin, null));
    }

    private void acknowledge() {
        synchronized (rundownDialogs) {
            rundownDialogs.remove(this);
        }

        if (runOnDismiss != null) {
            runOnDismiss.run();
        }
    }

    @Override
    public void run() {
        // If we're dying, don't bother creating a dialog
        if (activity.isFinishing())
            return;

        alert = pin != null ? createPairing() : createMessage();
        alert.setCanceledOnTouchOutside(false);

        // Back means the same as OK
        alert.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface dialog) {
                acknowledge();
            }
        });

        synchronized (rundownDialogs) {
            rundownDialogs.add(this);
            alert.show();
        }
    }

    private android.app.Dialog createMessage() {
        return new Sheet(activity)
                .title(title)
                .message(message)
                .action(activity.getText(android.R.string.ok), new Runnable() {
                    @Override
                    public void run() {
                        acknowledge();
                    }
                })
                .action(activity.getText(R.string.help), new Runnable() {
                    @Override
                    public void run() {
                        acknowledge();
                        HelpLauncher.launchTroubleshooting(activity);
                    }
                });
    }

    private android.app.Dialog createPairing() {
        final android.app.Dialog scene = new android.app.Dialog(activity, R.style.SceneTheme);
        scene.setContentView(R.layout.scene_pairing);
        ((TextView) scene.findViewById(R.id.pairing_title)).setText(activity.getString(R.string.pair_with, title));

        ViewGroup digits = scene.findViewById(R.id.pairing_pin);
        for (char c : pin.toCharArray()) {
            TextView digit = (TextView) LayoutInflater.from(activity).inflate(R.layout.pin_digit, digits, false);
            digit.setText(String.valueOf(c));
            digits.addView(digit);
        }

        scene.findViewById(R.id.pairing_close).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scene.cancel();
            }
        });
        return scene;
    }
}
