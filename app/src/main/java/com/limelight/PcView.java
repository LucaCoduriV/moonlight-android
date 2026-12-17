package com.limelight;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.Map;

import com.limelight.binding.PlatformBinding;
import com.limelight.binding.crypto.AndroidCryptoProvider;
import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.wol.WakeOnLanSender;
import com.limelight.preferences.AddComputerManually;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.StreamSettings;
import com.limelight.ui.Notice;
import com.limelight.ui.Sheet;
import com.limelight.utils.Dialog;
import com.limelight.utils.HelpLauncher;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.UiHelper;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.preference.PreferenceManager;
import android.view.KeyEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import org.xmlpull.v1.XmlPullParserException;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class PcView extends Activity {
    private View noPcFoundLayout;
    private ViewGroup cards;
    private final Map<String, ComputerDetails> computers = new LinkedHashMap<>();
    private boolean userHasMoved;
    private ShortcutHelper shortcutHelper;
    private ComputerManagerService.ComputerManagerBinder managerBinder;
    private boolean freezeUpdates, runningPolling, inForeground, completeOnCreateCalled;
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

                    // Now make the binder visible
                    managerBinder = localBinder;

                    // Start updates
                    startComputerUpdates();

                    // Force a keypair to be generated early to avoid discovery delays
                    new AndroidCryptoProvider(PcView.this).getClientCertificate();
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

        // Only reinitialize views if completeOnCreate() was called
        // before this callback. If it was not, completeOnCreate() will
        // handle initializing views with the config change accounted for.
        // This is not prone to races because both callbacks are invoked
        // in the main thread.
        if (completeOnCreateCalled) {
            // Reinitialize views just in case orientation changed
            initializeViews();
        }
    }

    private void initializeViews() {
        setContentView(R.layout.activity_pc_view);

        UiHelper.notifyNewRootView(this);

        // Allow floating expanded PiP overlays while browsing PCs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setShouldDockBigOverlays(false);
        }

        // Set default preferences if we've never been run
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);

        View settingsButton = findViewById(R.id.settingsButton);
        View addComputerButton = findViewById(R.id.manuallyAddPc);
        View helpButton = findViewById(R.id.helpButton);

        settingsButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(PcView.this, StreamSettings.class));
            }
        });
        addComputerButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(PcView.this, AddComputerManually.class);
                startActivity(i);
            }
        });
        helpButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                HelpLauncher.launchSetupGuide(PcView.this);
            }
        });

        // Amazon review didn't like the help button because the wiki was not entirely
        // navigable via the Fire TV remote (though the relevant parts were). Let's hide
        // it on Fire TV.
        if (getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) {
            helpButton.setVisibility(View.GONE);
        }

        UiHelper.applyStatusBarPadding(findViewById(R.id.pc_scroll));

        String focusedUuid = null;
        if (cards != null && cards.getFocusedChild() != null) {
            focusedUuid = (String) cards.getFocusedChild().getTag();
        }

        noPcFoundLayout = findViewById(R.id.no_pc_found_layout);
        // The translations separate their two sentences with empty lines and stray spaces
        ((TextView) findViewById(R.id.searching_text)).setText(
                getString(R.string.searching_pc).replaceAll("\\s*\n\\s*", "\n"));
        cards = findViewById(R.id.pc_cards);
        for (ComputerDetails details : computers.values()) {
            showCard(details);
        }
        updateEmptyState();

        if (focusedUuid != null) {
            cards.findViewWithTag(focusedUuid).requestFocus();
        }
    }

    private void updateEmptyState() {
        boolean empty = computers.isEmpty();
        noPcFoundLayout.setVisibility(empty ? View.VISIBLE : View.GONE);
        cards.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        userHasMoved = true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // The options button does what a long press does
        if ((event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_Y || event.getKeyCode() == KeyEvent.KEYCODE_MENU) &&
                cards != null && cards.getFocusedChild() != null) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                showOptions(computers.get((String) cards.getFocusedChild().getTag()));
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Assume we're in the foreground when created to avoid a race
        // between binding to CMS and onResume()
        inForeground = true;

        // Create a GLSurfaceView to fetch GLRenderer unless we have
        // a cached result already.
        final GlPreferences glPrefs = GlPreferences.readPreferences(this);
        if (!glPrefs.savedFingerprint.equals(Build.FINGERPRINT) || glPrefs.glRenderer.isEmpty()) {
            GLSurfaceView surfaceView = new GLSurfaceView(this);
            surfaceView.setRenderer(new GLSurfaceView.Renderer() {
                @Override
                public void onSurfaceCreated(GL10 gl10, EGLConfig eglConfig) {
                    // Save the GLRenderer string so we don't need to do this next time
                    glPrefs.glRenderer = gl10.glGetString(GL10.GL_RENDERER);
                    glPrefs.savedFingerprint = Build.FINGERPRINT;
                    glPrefs.writePreferences();

                    LimeLog.info("Fetched GL Renderer: " + glPrefs.glRenderer);

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            completeOnCreate();
                        }
                    });
                }

                @Override
                public void onSurfaceChanged(GL10 gl10, int i, int i1) {
                }

                @Override
                public void onDrawFrame(GL10 gl10) {
                }
            });
            setContentView(surfaceView);
        }
        else {
            LimeLog.info("Cached GL Renderer: " + glPrefs.glRenderer);
            completeOnCreate();
        }
    }

    private void completeOnCreate() {
        completeOnCreateCalled = true;

        shortcutHelper = new ShortcutHelper(this);

        UiHelper.setLocale(this);

        // Bind to the computer manager service
        bindService(new Intent(PcView.this, ComputerManagerService.class), serviceConnection,
                Service.BIND_AUTO_CREATE);

        initializeViews();
    }

    private void startComputerUpdates() {
        // Only allow polling to start if we're bound to CMS, polling is not already running,
        // and our activity is in the foreground.
        if (managerBinder != null && !runningPolling && inForeground) {
            freezeUpdates = false;
            managerBinder.startPolling(new ComputerManagerListener() {
                @Override
                public void notifyComputerUpdated(final ComputerDetails details) {
                    if (!freezeUpdates) {
                        PcView.this.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                updateComputer(details);
                            }
                        });

                        // Add a launcher shortcut for this PC (off the main thread to prevent ANRs)
                        if (details.pairState == PairState.PAIRED) {
                            shortcutHelper.createAppViewShortcutForOnlineHost(details);
                        }
                    }
                }
            });
            runningPolling = true;
        }
    }

    private void stopComputerUpdates(boolean wait) {
        if (managerBinder != null) {
            if (!runningPolling) {
                return;
            }

            freezeUpdates = true;

            managerBinder.stopPolling();

            if (wait) {
                managerBinder.waitForPollingStopped();
            }

            runningPolling = false;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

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
        stopComputerUpdates(false);
    }

    @Override
    protected void onStop() {
        super.onStop();

        Dialog.closeDialogs();
    }

    private String getStatusText(ComputerDetails details) {
        if (details.state == ComputerDetails.State.OFFLINE) {
            return getString(R.string.pcview_menu_header_offline);
        }
        if (details.state == ComputerDetails.State.UNKNOWN) {
            return getString(R.string.pcview_menu_header_unknown);
        }
        if (details.pairState != PairState.PAIRED) {
            return getString(R.string.pcs_needs_pairing);
        }
        return getString(details.runningGameId != 0 ? R.string.pcs_in_game : R.string.pcview_menu_header_online);
    }

    // Everything that can be done with a PC
    private void showOptions(final ComputerDetails computer) {
        Sheet sheet = new Sheet(this).title(computer.name).message(getStatusText(computer));

        if (computer.state == ComputerDetails.State.OFFLINE ||
            computer.state == ComputerDetails.State.UNKNOWN) {
            sheet.action(getString(R.string.pcview_menu_send_wol), new Runnable() {
                @Override
                public void run() {
                    doWakeOnLan(computer);
                }
            });
            addEndOfServiceAction(sheet);
        }
        else if (computer.pairState != PairState.PAIRED) {
            sheet.action(getString(R.string.pcview_menu_pair_pc), new Runnable() {
                @Override
                public void run() {
                    doPair(computer);
                }
            });
            if (computer.nvidiaServer) {
                addEndOfServiceAction(sheet);
            }
        }
        else {
            if (computer.runningGameId != 0) {
                sheet.action(getString(R.string.applist_menu_resume), new Runnable() {
                    @Override
                    public void run() {
                        if (isManagerReady()) {
                            ServerHelper.doStart(PcView.this, new NvApp("app", computer.runningGameId, false), computer, managerBinder);
                        }
                    }
                });
                sheet.action(getString(R.string.applist_menu_quit), new Runnable() {
                    @Override
                    public void run() {
                        if (isManagerReady()) {
                            confirmQuit(computer);
                        }
                    }
                });
            }
            if (computer.nvidiaServer) {
                addEndOfServiceAction(sheet);
            }
            sheet.action(getString(R.string.pcview_menu_app_list), new Runnable() {
                @Override
                public void run() {
                    doAppList(computer, false, true);
                }
            });
        }

        sheet.action(getString(R.string.pcview_menu_test_network), new Runnable() {
            @Override
            public void run() {
                ServerHelper.doNetworkTest(PcView.this);
            }
        });
        sheet.action(getString(R.string.pcview_menu_delete_pc), new Runnable() {
            @Override
            public void run() {
                confirmDelete(computer);
            }
        });
        sheet.action(getString(R.string.pcview_menu_details), new Runnable() {
            @Override
            public void run() {
                Dialog.displayDialog(PcView.this, getString(R.string.title_details), computer.toString(), false);
            }
        });
        sheet.show();
    }

    private void addEndOfServiceAction(Sheet sheet) {
        sheet.action(getString(R.string.pcview_menu_eol), new Runnable() {
            @Override
            public void run() {
                HelpLauncher.launchGameStreamEolFaq(PcView.this);
            }
        });
    }

    private boolean isManagerReady() {
        if (managerBinder == null) {
            Notice.show(this, getString(R.string.error_manager_not_running), Toast.LENGTH_LONG);
            return false;
        }
        return true;
    }

    private void confirmQuit(final ComputerDetails computer) {
        UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
            @Override
            public void run() {
                ServerHelper.doQuit(PcView.this, computer, new NvApp("app", 0, false), managerBinder, null);
            }
        }, null);
    }

    private void confirmDelete(final ComputerDetails computer) {
        if (ActivityManager.isUserAMonkey()) {
            LimeLog.info("Ignoring delete PC request from monkey");
            return;
        }
        UiHelper.displayDeletePcConfirmationDialog(this, computer, new Runnable() {
            @Override
            public void run() {
                if (isManagerReady()) {
                    removeComputer(computer);
                }
            }
        }, null);
    }

    private void doPair(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.OFFLINE || computer.activeAddress == null) {
            Notice.show(PcView.this, getResources().getString(R.string.pair_pc_offline), Toast.LENGTH_SHORT);
            return;
        }
        if (managerBinder == null) {
            Notice.show(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG);
            return;
        }

        Notice.show(PcView.this, getResources().getString(R.string.pairing), Toast.LENGTH_SHORT);
        new Thread(new Runnable() {
            @Override
            public void run() {
                NvHTTP httpConn;
                String message;
                boolean success = false;
                try {
                    // Stop updates and wait while pairing
                    stopComputerUpdates(true);

                    httpConn = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer),
                            computer.httpsPort, managerBinder.getUniqueId(), computer.serverCert,
                            PlatformBinding.getCryptoProvider(PcView.this));
                    if (httpConn.getPairState() == PairState.PAIRED) {
                        // Don't display any toast, but open the app list
                        message = null;
                        success = true;
                    }
                    else {
                        final String pinStr = PairingManager.generatePinString();

                        Dialog.displayPairing(PcView.this, computer.name, pinStr);

                        PairingManager pm = httpConn.getPairingManager();

                        PairState pairState = pm.pair(httpConn.getServerInfo(true), pinStr);
                        if (pairState == PairState.PIN_WRONG) {
                            message = getResources().getString(R.string.pair_incorrect_pin);
                        }
                        else if (pairState == PairState.FAILED) {
                            if (computer.runningGameId != 0) {
                                message = getResources().getString(R.string.pair_pc_ingame);
                            }
                            else {
                                message = getResources().getString(R.string.pair_fail);
                            }
                        }
                        else if (pairState == PairState.ALREADY_IN_PROGRESS) {
                            message = getResources().getString(R.string.pair_already_in_progress);
                        }
                        else if (pairState == PairState.PAIRED) {
                            // Just navigate to the app view without displaying a toast
                            message = null;
                            success = true;

                            // Pin this certificate for later HTTPS use
                            managerBinder.getComputer(computer.uuid).serverCert = pm.getPairedCert();

                            // Invalidate reachability information after pairing to force
                            // a refresh before reading pair state again
                            managerBinder.invalidateStateForComputer(computer.uuid);
                        }
                        else {
                            // Should be no other values
                            message = null;
                        }
                    }
                } catch (UnknownHostException e) {
                    message = getResources().getString(R.string.error_unknown_host);
                } catch (FileNotFoundException e) {
                    message = getResources().getString(R.string.error_404);
                } catch (XmlPullParserException | IOException e) {
                    e.printStackTrace();
                    message = e.getMessage();
                }

                final String toastMessage = message;
                final boolean toastSuccess = success;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        // On this thread, so a PIN that is only about to show is closed too
                        Dialog.closeDialogs();

                        if (toastMessage != null && !isFinishing() && !isDestroyed()) {
                            new Sheet(PcView.this)
                                    .title(getString(R.string.pair_fail))
                                    .message(toastMessage.equals(getString(R.string.pair_fail)) ? null : toastMessage)
                                    .action(getString(R.string.try_again), new Runnable() {
                                        @Override
                                        public void run() {
                                            doPair(computer);
                                        }
                                    })
                                    .action(getString(R.string.close), null)
                                    .show();
                        }

                        if (toastSuccess) {
                            // Open the app list after a successful pairing attempt
                            doAppList(computer, true, false);
                        }
                        else {
                            // Start polling again if we're still in the foreground
                            startComputerUpdates();
                        }
                    }
                });
            }
        }).start();
    }

    private void doWakeOnLan(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.ONLINE) {
            Notice.show(PcView.this, getResources().getString(R.string.wol_pc_online), Toast.LENGTH_SHORT);
            return;
        }

        if (computer.macAddress == null) {
            Notice.show(PcView.this, getResources().getString(R.string.wol_no_mac), Toast.LENGTH_SHORT);
            return;
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                try {
                    WakeOnLanSender.sendWolPacket(computer);
                    message = getResources().getString(R.string.wol_waking_msg);
                } catch (IOException e) {
                    message = getResources().getString(R.string.wol_fail);
                }

                final String toastMessage = message;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Notice.show(PcView.this, toastMessage, Toast.LENGTH_LONG);
                    }
                });
            }
        }).start();
    }

    private void doAppList(ComputerDetails computer, boolean newlyPaired, boolean showHiddenGames) {
        if (computer.state == ComputerDetails.State.OFFLINE) {
            Notice.show(PcView.this, getResources().getString(R.string.error_pc_offline), Toast.LENGTH_SHORT);
            return;
        }
        if (managerBinder == null) {
            Notice.show(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG);
            return;
        }

        Intent i = new Intent(this, AppView.class);
        i.putExtra(AppView.NAME_EXTRA, computer.name);
        i.putExtra(AppView.UUID_EXTRA, computer.uuid);
        i.putExtra(AppView.NEW_PAIR_EXTRA, newlyPaired);
        i.putExtra(AppView.SHOW_HIDDEN_APPS_EXTRA, showHiddenGames);
        startActivity(i);
    }

    private void removeComputer(ComputerDetails details) {
        managerBinder.removeComputer(details);

        new DiskAssetLoader(this).deleteAssetsForComputer(details.uuid);

        // Delete hidden games preference value
        getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE)
                .edit()
                .remove(details.uuid)
                .apply();

        new RecentApps(this).forget(details.uuid);

        // Disable or delete shortcuts referencing this PC
        shortcutHelper.disableComputerShortcut(details,
                getResources().getString(R.string.scut_deleted_pc));

        computers.remove(details.uuid);
        cards.removeView(cards.findViewWithTag(details.uuid));
        updateEmptyState();
    }

    private void updateComputer(ComputerDetails details) {
        boolean first = computers.isEmpty();

        computers.put(details.uuid, details);
        updateEmptyState();
        showCard(details);

        // Start on the first PC instead of the buttons above it
        if (first && !userHasMoved) {
            cards.getChildAt(0).requestFocus();
        }
    }

    // Cards are updated in place, so the focus stays where it is while the PCs are polled
    private void showCard(ComputerDetails details) {
        final String uuid = details.uuid;
        View card = cards.findViewWithTag(uuid);
        if (card == null) {
            card = getLayoutInflater().inflate(R.layout.pc_card, cards, false);
            card.setTag(uuid);
            card.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    openComputer(computers.get(uuid));
                }
            });
            card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showOptions(computers.get(uuid));
                    return true;
                }
            });

            int position = 0;
            while (position < cards.getChildCount() &&
                    computers.get((String) cards.getChildAt(position).getTag()).name.compareToIgnoreCase(details.name) <= 0) {
                position++;
            }
            cards.addView(card, position);
        }

        boolean online = details.state == ComputerDetails.State.ONLINE;
        boolean paired = details.pairState == PairState.PAIRED;
        ((TextView) card.findViewById(R.id.pc_name)).setText(details.name);
        ((TextView) card.findViewById(R.id.pc_status)).setText(getStatusText(details));
        ((ImageView) card.findViewById(R.id.pc_dot)).setColorFilter(
                getResources().getColor(!online ? R.color.off : paired ? R.color.ok : R.color.warn));
    }

    private void openComputer(ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.UNKNOWN ||
            computer.state == ComputerDetails.State.OFFLINE) {
            // Offer to wake a PC that is offline or refreshing
            showOptions(computer);
        } else if (computer.pairState != PairState.PAIRED) {
            // Pair an unpaired machine by default
            doPair(computer);
        } else {
            doAppList(computer, false, false);
        }
    }
}
