package com.limelight;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.grid.AppGridAdapter;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;
import com.limelight.ui.BackdropView;
import com.limelight.ui.CoverGrid;
import com.limelight.ui.CoverRow;
import com.limelight.ui.CoverView;
import com.limelight.ui.Notice;
import com.limelight.ui.Sheet;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.utils.UiHelper;

import android.app.Activity;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.DataSetObserver;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.xmlpull.v1.XmlPullParserException;

public class AppView extends Activity {
    private AppGridAdapter appGridAdapter;
    private String uuidString;
    private ShortcutHelper shortcutHelper;

    private ComputerDetails computer;
    private ComputerManagerService.ApplistPoller poller;
    private String lastRawApplist;
    private int lastRunningAppId;
    private boolean suspendGridUpdates;
    private boolean inForeground;
    private boolean showHiddenApps;
    private HashSet<Integer> hiddenAppIds = new HashSet<>();

    private TextView title, playHint, playKey, optionsKey;
    private View rowPage, message;
    private CoverRow row;
    private CoverGrid grid;
    private BackdropView backdrop;
    private DiskAssetLoader artFiles;
    private RecentApps recentApps;
    private final ArrayList<AppObject> rowApps = new ArrayList<>();
    private boolean useRow, gridOpen;
    private OnBackInvokedCallback closeGridCallback;

    public final static String HIDDEN_APPS_PREF_FILENAME = "HiddenApps";

    public final static String NAME_EXTRA = "Name";
    public final static String UUID_EXTRA = "UUID";
    public final static String NEW_PAIR_EXTRA = "NewPair";
    public final static String SHOW_HIDDEN_APPS_EXTRA = "ShowHiddenApps";

    private ComputerManagerService.ComputerManagerBinder managerBinder;
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        public void onServiceConnected(ComponentName className, IBinder binder) {
            final ComputerManagerService.ComputerManagerBinder localBinder =
                    ((ComputerManagerService.ComputerManagerBinder)binder);

            // Wait in a separate thread to avoid stalling the UI
            new Thread() {
                @Override
                public void run() {
                    // Wait for the binder to be ready
                    localBinder.waitForReady();

                    // Get the computer object
                    computer = localBinder.getComputer(uuidString);
                    if (computer == null) {
                        finish();
                        return;
                    }

                    // Add a launcher shortcut for this PC (forced, since this is user interaction)
                    shortcutHelper.createAppViewShortcut(computer, true, getIntent().getBooleanExtra(NEW_PAIR_EXTRA, false));
                    shortcutHelper.reportComputerShortcutUsed(computer);

                    try {
                        appGridAdapter = new AppGridAdapter(AppView.this,
                                PreferenceConfiguration.readPreferences(AppView.this),
                                computer, localBinder.getUniqueId(),
                                showHiddenApps);
                    } catch (Exception e) {
                        e.printStackTrace();
                        finish();
                        return;
                    }

                    appGridAdapter.updateHiddenApps(hiddenAppIds, true);

                    // Now make the binder visible. We must do this after appGridAdapter
                    // is set to prevent us from reaching updateUiWithServerinfo() and
                    // touching the appGridAdapter prior to initialization.
                    managerBinder = localBinder;

                    // Load the app grid with cached data (if possible).
                    // This must be done _before_ startComputerUpdates()
                    // so the initial serverinfo response can update the running
                    // icon.
                    populateAppGridWithCache();

                    // Start updates
                    startComputerUpdates();

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isChangingConfigurations()) {
                                return;
                            }

                            showLibrary();
                        }
                    });
                }
            }.start();
        }

        public void onServiceDisconnected(ComponentName className) {
            managerBinder = null;
        }
    };

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // If appGridAdapter is initialized, let it know about the configuration change.
        // If not, it will pick it up when it initializes.
        if (appGridAdapter != null) {
            // Update the app grid adapter to create grid items with the correct layout
            appGridAdapter.updateLayoutWithPreferences(this, PreferenceConfiguration.readPreferences(this));

            updateGridColumns();
            appGridAdapter.notifyDataSetChanged();
        }
    }

    private void startComputerUpdates() {
        // Don't start polling if we're not bound or in the foreground
        if (managerBinder == null || !inForeground) {
            return;
        }

        managerBinder.startPolling(new ComputerManagerListener() {
            @Override
            public void notifyComputerUpdated(final ComputerDetails details) {
                // Do nothing if updates are suspended
                if (suspendGridUpdates) {
                    return;
                }

                // Don't care about other computers
                if (!details.uuid.equalsIgnoreCase(uuidString)) {
                    return;
                }

                if (details.state == ComputerDetails.State.OFFLINE) {
                    // The PC is unreachable now
                    AppView.this.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // Display a toast to the user and quit the activity
                            Notice.show(AppView.this, getResources().getText(R.string.lost_connection), Toast.LENGTH_SHORT);
                            finish();
                        }
                    });

                    return;
                }

                // Close immediately if the PC is no longer paired
                if (details.state == ComputerDetails.State.ONLINE && details.pairState != PairingManager.PairState.PAIRED) {
                    AppView.this.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // Disable shortcuts referencing this PC for now
                            shortcutHelper.disableComputerShortcut(details,
                                    getResources().getString(R.string.scut_not_paired));

                            // Display a toast to the user and quit the activity
                            Notice.show(AppView.this, getResources().getText(R.string.scut_not_paired), Toast.LENGTH_SHORT);
                            finish();
                        }
                    });

                    return;
                }

                // App list is the same or empty
                if (details.rawAppList == null || details.rawAppList.equals(lastRawApplist)) {

                    // Let's check if the running app ID changed
                    if (details.runningGameId != lastRunningAppId) {
                        // Update the currently running game using the app ID
                        lastRunningAppId = details.runningGameId;
                        updateUiWithServerinfo(details);
                    }

                    return;
                }

                lastRunningAppId = details.runningGameId;
                lastRawApplist = details.rawAppList;

                try {
                    updateUiWithAppList(NvHTTP.getAppListByReader(new StringReader(details.rawAppList)));
                    updateUiWithServerinfo(details);
                } catch (XmlPullParserException | IOException e) {
                    e.printStackTrace();
                }
            }
        });

        if (poller == null) {
            poller = managerBinder.createAppListPoller(computer);
        }
        poller.start();
    }

    private void stopComputerUpdates() {
        if (poller != null) {
            poller.stop();
        }

        if (managerBinder != null) {
            managerBinder.stopPolling();
        }

        if (appGridAdapter != null) {
            appGridAdapter.cancelQueuedOperations();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Assume we're in the foreground when created to avoid a race
        // between binding to CMS and onResume()
        inForeground = true;

        shortcutHelper = new ShortcutHelper(this);

        UiHelper.setLocale(this);

        setContentView(R.layout.activity_app_view);

        // Allow floating expanded PiP overlays while browsing apps
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setShouldDockBigOverlays(false);
        }

        UiHelper.notifyNewRootView(this);

        showHiddenApps = getIntent().getBooleanExtra(SHOW_HIDDEN_APPS_EXTRA, false);
        uuidString = getIntent().getStringExtra(UUID_EXTRA);

        SharedPreferences hiddenAppsPrefs = getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE);
        for (String hiddenAppIdStr : hiddenAppsPrefs.getStringSet(uuidString, new HashSet<String>())) {
            hiddenAppIds.add(Integer.parseInt(hiddenAppIdStr));
        }

        String computerName = getIntent().getStringExtra(NAME_EXTRA);

        TextView label = findViewById(R.id.appListText);
        setTitle(computerName);
        label.setText(computerName);

        useRow = getResources().getBoolean(R.bool.cover_row);
        artFiles = new DiskAssetLoader(this);
        recentApps = new RecentApps(this);

        title = findViewById(R.id.library_title);
        playHint = findViewById(R.id.hint_play);
        playKey = findViewById(R.id.key_play);
        optionsKey = findViewById(R.id.key_options);
        rowPage = findViewById(R.id.library_row_page);
        message = findViewById(R.id.library_message);
        row = findViewById(R.id.library_row);
        grid = findViewById(R.id.library_grid);
        backdrop = findViewById(R.id.library_backdrop);
        updateHints(false);

        findViewById(R.id.library_settings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(AppView.this, StreamSettings.class));
            }
        });

        // Bind to the computer manager service
        bindService(new Intent(this, ComputerManagerService.class), serviceConnection,
                Service.BIND_AUTO_CREATE);
    }

    private void updateHiddenApps(boolean hideImmediately) {
        HashSet<String> hiddenAppIdStringSet = new HashSet<>();

        for (Integer hiddenAppId : hiddenAppIds) {
            hiddenAppIdStringSet.add(hiddenAppId.toString());
        }

        getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE)
                .edit()
                .putStringSet(uuidString, hiddenAppIdStringSet)
                .apply();

        appGridAdapter.updateHiddenApps(hiddenAppIds, hideImmediately);
    }

    private void populateAppGridWithCache() {
        try {
            // Try to load from cache
            lastRawApplist = CacheHelper.readInputStreamToString(CacheHelper.openCacheFileForInput(getCacheDir(), "applist", uuidString));
            List<NvApp> applist = NvHTTP.getAppListByReader(new StringReader(lastRawApplist));
            updateUiWithAppList(applist);
            LimeLog.info("Loaded applist from cache");
        } catch (IOException | XmlPullParserException e) {
            if (lastRawApplist != null) {
                LimeLog.warning("Saved applist corrupted: "+lastRawApplist);
                e.printStackTrace();
            }
            LimeLog.info("Loading applist from the network");
            // The network will bring it, and the loading message shows until then
            lastRawApplist = null;
        }
    }

    // The adapter is ready: put it on screen
    private void showLibrary() {
        row.setSource(new CoverRow.Source() {
            @Override
            public int getCount() {
                return rowApps.size();
            }

            @Override
            public void bind(CoverView cover, int position) {
                appGridAdapter.bind(cover, rowApps.get(position));
            }
        }, new CoverRow.Listener() {
            @Override
            public void onSelected(int position) {
                showSelected();
            }

            @Override
            public void onClicked(int position) {
                open(rowApps.get(position));
            }

            @Override
            public void onOptions(int position) {
                showOptions(rowApps.get(position));
            }

            @Override
            public void onLeave() {
                setGridOpen(true);
            }
        });

        updateGridColumns();
        grid.setAdapter(appGridAdapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                open(appGridAdapter.getItem(position));
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                showOptions(appGridAdapter.getItem(position));
                return true;
            }
        });
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                grid.mark();
                if (gridOpen) {
                    showSelected();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                grid.mark();
            }
        });
        UiHelper.applyStatusBarPadding(grid);

        appGridAdapter.registerDataSetObserver(new DataSetObserver() {
            @Override
            public void onChanged() {
                updateLibrary();
            }
        });
        updateLibrary();
    }

    private void updateGridColumns() {
        int width = AppGridAdapter.getCoverWidthDp(PreferenceConfiguration.readPreferences(this));
        if (useRow) {
            // The row already shows them large, the grid is there to find one quickly
            width = width * 85 / 100;
        }
        grid.setColumnWidth((int) (width * getResources().getDisplayMetrics().density));
    }

    private AppObject getSelectedApp() {
        if (useRow && !gridOpen) {
            int position = row.getSelected();
            return position < rowApps.size() ? rowApps.get(position) : null;
        }
        return (AppObject) grid.getSelectedItem();
    }

    // The apps changed, or which one is running
    private void updateLibrary() {
        AppObject selected = getSelectedApp();

        // What is running comes first, then what was played last, then the rest by name
        rowApps.clear();
        ArrayList<AppObject> rest = new ArrayList<>();
        for (int i = 0; i < appGridAdapter.getCount(); i++) {
            AppObject app = appGridAdapter.getItem(i);
            (app.isRunning ? rowApps : rest).add(app);
        }
        for (int id : recentApps.get(uuidString)) {
            for (AppObject app : rest) {
                if (app.app.getAppId() == id) {
                    rowApps.add(app);
                    rest.remove(app);
                    break;
                }
            }
        }
        rowApps.addAll(rest);

        boolean empty = rowApps.isEmpty();
        boolean loading = empty && lastRawApplist == null;
        message.setVisibility(empty ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.library_message_title)).setText(loading ? R.string.library_loading : R.string.library_empty);
        findViewById(R.id.library_message_progress).setVisibility(loading ? View.VISIBLE : View.GONE);
        TextView messageText = findViewById(R.id.library_message_text);
        messageText.setVisibility(loading ? View.GONE : View.VISIBLE);
        messageText.setText(getString(R.string.library_empty_text, getIntent().getStringExtra(NAME_EXTRA)));

        boolean wasShown = rowPage.getVisibility() == View.VISIBLE || grid.getVisibility() == View.VISIBLE;
        rowPage.setVisibility(!empty && useRow && !gridOpen ? View.VISIBLE : View.GONE);
        grid.setVisibility(!empty && (!useRow || gridOpen) ? View.VISIBLE : View.GONE);

        // The row stays on the game that was in front, or on the first place if nobody left it
        row.refresh(row.getSelected() == 0 ? 0 : rowApps.indexOf(selected));
        if (!empty && !wasShown) {
            (useRow ? row : grid).requestFocus();
        }
        showSelected();
    }

    // Name and light of the game in front
    private void showSelected() {
        AppObject app = getSelectedApp();
        if (app != null && useRow) {
            title.setText(app.app.getAppName());
            playHint.setText(app.isRunning ? R.string.library_resume : R.string.library_play);
            backdrop.show(artFiles.getFile(uuidString, app.app.getAppId()));
        }
    }

    // On a TV the whole library opens in place of the row, on the same game
    private void setGridOpen(boolean open) {
        AppObject app = getSelectedApp();
        gridOpen = open;
        rowPage.setVisibility(open ? View.GONE : View.VISIBLE);
        grid.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            for (int i = 0; i < appGridAdapter.getCount(); i++) {
                if (appGridAdapter.getItem(i) == app) {
                    grid.setSelection(i);
                }
            }
            grid.requestFocus();
        }
        else {
            row.refresh(rowApps.indexOf(app));
            row.requestFocus();
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (closeGridCallback != null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(closeGridCallback);
                closeGridCallback = null;
            }
            if (open) {
                closeGridCallback = new OnBackInvokedCallback() {
                    @Override
                    public void onBackInvoked() {
                        setGridOpen(false);
                    }
                };
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_DEFAULT, closeGridCallback);
            }
        }
    }

    @Override
    // NOTE: This will NOT be called on Android 13+ with android:enableOnBackInvokedCallback="true"
    public void onBackPressed() {
        if (gridOpen) {
            setGridOpen(false);
        }
        else {
            super.onBackPressed();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        int keyCode = event.getKeyCode();
        if (down) {
            updateHints(KeyEvent.isGamepadButton(keyCode) ||
                    (event.getSource() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK);
        }

        if ((keyCode == KeyEvent.KEYCODE_BUTTON_Y || keyCode == KeyEvent.KEYCODE_MENU) &&
                (row.isFocused() || grid.isFocused()) && getSelectedApp() != null) {
            if (!down) {
                showOptions(getSelectedApp());
            }
            return true;
        }

        // Up from the first line goes back to the row
        if (gridOpen && down && keyCode == KeyEvent.KEYCODE_DPAD_UP && event.getRepeatCount() == 0 &&
                grid.isFocused() && grid.getSelectedItemPosition() < grid.getNumColumns()) {
            setGridOpen(false);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    // Name the buttons of whatever is in the user's hands
    private void updateHints(boolean gamepad) {
        playKey.setText(gamepad ? "A" : "OK");
        optionsKey.setText(gamepad ? "Y" : getString(R.string.library_hold, "OK"));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        SpinnerDialog.closeDialogs(this);
        Dialog.closeDialogs();
        backdrop.release();

        if (managerBinder != null) {
            unbindService(serviceConnection);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Display a decoder crash notification if we've returned after a crash
        UiHelper.showDecoderCrashDialog(this);

        inForeground = true;
        startComputerUpdates();
    }

    @Override
    protected void onPause() {
        super.onPause();

        inForeground = false;
        stopComputerUpdates();
    }

    private void start(AppObject app) {
        recentApps.add(uuidString, app.app.getAppId());
        ServerHelper.doStart(this, app.app, computer, managerBinder);
    }

    private void open(AppObject app) {
        if (lastRunningAppId != 0 && lastRunningAppId != app.app.getAppId()) {
            quitAndStart(app);
        }
        else {
            // Resume is the same as start for us
            start(app);
        }
    }

    private void quitAndStart(final AppObject app) {
        UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
            @Override
            public void run() {
                start(app);
            }
        }, null);
    }

    private void showOptions(final AppObject app) {
        Sheet sheet = new Sheet(this).title(app.app.getAppName());

        if (lastRunningAppId == app.app.getAppId()) {
            sheet.action(getString(R.string.applist_menu_resume), new Runnable() {
                @Override
                public void run() {
                    start(app);
                }
            });
            sheet.action(getString(R.string.applist_menu_quit), new Runnable() {
                @Override
                public void run() {
                    confirmQuit(app);
                }
            });
        }
        else if (lastRunningAppId != 0) {
            sheet.action(getString(R.string.applist_menu_quit_and_start), new Runnable() {
                @Override
                public void run() {
                    quitAndStart(app);
                }
            });
        }
        else {
            sheet.action(getString(R.string.library_play), new Runnable() {
                @Override
                public void run() {
                    start(app);
                }
            });
        }

        // Only offer to hide if this is not the currently running app or it's already hidden
        if (lastRunningAppId != app.app.getAppId() || app.isHidden) {
            sheet.action(getString(app.isHidden ? R.string.library_show_app : R.string.applist_menu_hide_app), new Runnable() {
                @Override
                public void run() {
                    if (app.isHidden) {
                        hiddenAppIds.remove(app.app.getAppId());
                    }
                    else {
                        hiddenAppIds.add(app.app.getAppId());
                    }
                    updateHiddenApps(false);
                }
            });
        }

        sheet.action(getString(R.string.applist_menu_details), new Runnable() {
            @Override
            public void run() {
                Dialog.displayDialog(AppView.this, getString(R.string.title_details), app.app.toString(), false);
            }
        });

        // Only offer a shortcut if its picture is loaded
        final Bitmap art = appGridAdapter.getLoadedArt(app);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && art != null) {
            sheet.action(getString(R.string.applist_menu_scut), new Runnable() {
                @Override
                public void run() {
                    shortcutHelper.createPinnedGameShortcut(computer, app.app, art, new Runnable() {
                        @Override
                        public void run() {
                            Notice.show(AppView.this, getString(R.string.unable_to_pin_shortcut), Toast.LENGTH_LONG);
                        }
                    });
                }
            });
        }
        sheet.show();
    }

    private void confirmQuit(final AppObject app) {
        UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
            @Override
            public void run() {
                suspendGridUpdates = true;
                ServerHelper.doQuit(AppView.this, computer,
                        app.app, managerBinder, new Runnable() {
                    @Override
                    public void run() {
                        // Trigger a poll immediately
                        suspendGridUpdates = false;
                        if (poller != null) {
                            poller.pollNow();
                        }
                    }
                });
            }
        }, null);
    }

    private void updateUiWithServerinfo(final ComputerDetails details) {
        AppView.this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                boolean updated = false;

                    // Look through our current app list to tag the running app
                for (int i = 0; i < appGridAdapter.getCount(); i++) {
                    AppObject existingApp = (AppObject) appGridAdapter.getItem(i);

                    // There can only be one or zero apps running.
                    if (existingApp.isRunning &&
                            existingApp.app.getAppId() == details.runningGameId) {
                        // This app was running and still is, so we're done now
                        return;
                    }
                    else if (existingApp.app.getAppId() == details.runningGameId) {
                        // This app wasn't running but now is
                        existingApp.isRunning = true;
                        updated = true;
                    }
                    else if (existingApp.isRunning) {
                        // This app was running but now isn't
                        existingApp.isRunning = false;
                        updated = true;
                    }
                    else {
                        // This app wasn't running and still isn't
                    }
                }

                if (updated) {
                    appGridAdapter.notifyDataSetChanged();
                }
            }
        });
    }

    private void updateUiWithAppList(final List<NvApp> appList) {
        AppView.this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                boolean updated = false;

                // First handle app updates and additions
                for (NvApp app : appList) {
                    boolean foundExistingApp = false;

                    // Try to update an existing app in the list first
                    for (int i = 0; i < appGridAdapter.getCount(); i++) {
                        AppObject existingApp = (AppObject) appGridAdapter.getItem(i);
                        if (existingApp.app.getAppId() == app.getAppId()) {
                            // Found the app; update its properties
                            if (!existingApp.app.getAppName().equals(app.getAppName())) {
                                existingApp.app.setAppName(app.getAppName());
                                updated = true;
                            }

                            foundExistingApp = true;
                            break;
                        }
                    }

                    if (!foundExistingApp) {
                        // This app must be new
                        appGridAdapter.addApp(new AppObject(app));

                        // We could have a leftover shortcut from last time this PC was paired
                        // or if this app was removed then added again. Enable those shortcuts
                        // again if present.
                        shortcutHelper.enableAppShortcut(computer, app);

                        updated = true;
                    }
                }

                // Next handle app removals
                int i = 0;
                while (i < appGridAdapter.getCount()) {
                    boolean foundExistingApp = false;
                    AppObject existingApp = (AppObject) appGridAdapter.getItem(i);

                    // Check if this app is in the latest list
                    for (NvApp app : appList) {
                        if (existingApp.app.getAppId() == app.getAppId()) {
                            foundExistingApp = true;
                            break;
                        }
                    }

                    // This app was removed in the latest app list
                    if (!foundExistingApp) {
                        shortcutHelper.disableAppShortcut(computer, existingApp.app, "App removed from PC");
                        appGridAdapter.removeApp(existingApp);
                        updated = true;

                        // Check this same index again because the item at i+1 is now at i after
                        // the removal
                        continue;
                    }

                    // Move on to the next item
                    i++;
                }

                // An empty list has nothing to update, but it ends the loading message
                if (updated || appGridAdapter.getCount() == 0) {
                    appGridAdapter.notifyDataSetChanged();
                }
            }
        });
    }

    public static class AppObject {
        public final NvApp app;
        public boolean isRunning;
        public boolean isHidden;

        public AppObject(NvApp app) {
            if (app == null) {
                throw new IllegalArgumentException("app must not be null");
            }
            this.app = app;
        }

        @Override
        public String toString() {
            return app.getAppName();
        }
    }
}
