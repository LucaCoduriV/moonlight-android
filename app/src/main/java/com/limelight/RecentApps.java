package com.limelight;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** The apps started from this device, last one first, so the library can put them in front. */
class RecentApps {
    private static final int KEPT = 12;

    private final SharedPreferences prefs;

    RecentApps(Context context) {
        prefs = context.getSharedPreferences("RecentApps", Context.MODE_PRIVATE);
    }

    List<Integer> get(String computerUuid) {
        ArrayList<Integer> ids = new ArrayList<>();
        for (String id : prefs.getString(computerUuid, "").split(",")) {
            if (!id.isEmpty()) {
                ids.add(Integer.parseInt(id));
            }
        }
        return ids;
    }

    void add(String computerUuid, int appId) {
        List<Integer> ids = get(computerUuid);
        ids.remove((Integer) appId);
        ids.add(0, appId);

        StringBuilder text = new StringBuilder();
        for (int i = 0; i < ids.size() && i < KEPT; i++) {
            text.append(i == 0 ? "" : ",").append(ids.get(i));
        }
        prefs.edit().putString(computerUuid, text.toString()).apply();
    }

    void forget(String computerUuid) {
        prefs.edit().remove(computerUuid).apply();
    }
}
