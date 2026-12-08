package fr.coppernic.scansample;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import fr.coppernic.sdk.utils.core.CpcResult.RESULT;
import fr.coppernic.sdk.utils.helpers.OsHelper;
import timber.log.Timber;

public class MainActivity extends AppCompatActivity {

    public static final String ACTION_SERVICE_START = "fr.coppernic.intent.action.start.barcode.service";
    public static final String ACTION_SERVICE_STOP = "fr.coppernic.intent.action.stop.barcode.service";
    public static final String INTENT_SERVICE_STARTED = "fr.coppernic.intent.barcode.service.STARTED";
    public static final String INTENT_SERVICE_STOPPED = "fr.coppernic.intent.barcode.service.STOPPED";
    public static final String ACTION_SCAN_SUCCESS = "fr.coppernic.intent.scansuccess";
    public static final String ACTION_SCAN_ERROR = "fr.coppernic.intent.scanfailed";
    public static final String INTENT_ACTION_SCAN = "fr.coppernic.intent.action.SCAN";
    public static final String INTENT_ACTION_STOP_SCAN = "fr.coppernic.intent.action.scan.STOP";
    public static final String BARCODE_DATA = "BarcodeData";
    public static final String KEY_RESULT = "res";
    public static final String KEY_PACKAGE = "package";
    private static final String BARCODE_PERMISSION = "fr.coppernic.permission.BARCODE";
    /**
     * Base of the Barcode service package on Access. Resolved with
     * OsHelper.getSystemServicePackage(), like the Barcode client: fr.coppernic.features.barcode.access14
     * on Access Android 14.
     */
    private static final String BARCODE_SERVICE_PACKAGE_BASE = "fr.coppernic.features.barcode.access";
    private static final int BARCODE_SERVICE_CODE_PERMISSION = 41;
    private static final int BARCODE_CODE_PERMISSION = 42;
    private static final int BARCODE_SERVICE_TIMEOUT = 5000;
    private boolean isServiceRunning = true;
    private String packageName = "";
    private Button btnStartStop = null;
    private CountDownTimer cdtService = null;
    private boolean isConeV1 = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        FloatingActionButton fab = findViewById(R.id.fab);
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                //ask permission for Android 8 and upper
                if (needsBarcodePermission()) {
                    requestPermissions(new String[]{BARCODE_PERMISSION}, BARCODE_CODE_PERMISSION);
                } else {
                    startScan();
                }
            }
        });
        btnStartStop = findViewById(R.id.btnStartStop);
        btnStartStop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //ask permission for Android 8 and upper
                if (needsBarcodePermission()) {
                    requestPermissions(new String[]{BARCODE_PERMISSION},
                            BARCODE_SERVICE_CODE_PERMISSION);
                } else {
                    startStopService();
                }
            }
        });
        //to avoid Keyboard wedge behavior when Carriage Return is enable in BCManager settings
        btnStartStop.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                // Only drop keys that would click the button (Carriage Return from keyboard
                // wedge). Other keys, like the pistol grip trigger, must reach onKeyDown/onKeyUp.
                return keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                        || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_SPACE;
            }
        });
        packageName = getBarcodeServicePackage();
        Timber.d("Barcode service package : %s", packageName);
        if (packageName.contains("service")) {
            isConeV1 = true;
        }
        cdtService = new CountDownTimer(BARCODE_SERVICE_TIMEOUT, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                btnStartStop.setText(getString(R.string.service_waiting, millisUntilFinished / 1000));
            }

            @Override
            public void onFinish() {
                Toast.makeText(getApplicationContext(), getString(R.string.service_not_responding),
                        Toast.LENGTH_SHORT).show();
                if (isServiceRunning) {
                    btnStartStop.setText(R.string.stop_service);
                } else {
                    btnStartStop.setText(R.string.start_service);
                }
            }
        };
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(serviceResult);
    }

    /**
     * No broadcast receiver for the C-OneV1 from his service
     */
    private BroadcastReceiver serviceResult = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getAction() != null) {
                switch (intent.getAction()) {
                    case ACTION_SCAN_SUCCESS:
                        scanSuccess(intent);
                        break;
                    case ACTION_SCAN_ERROR:
                        scanError(intent);
                        break;
                    case INTENT_SERVICE_STARTED:
                        displayServiceStatus(true);
                        break;
                    case INTENT_SERVICE_STOPPED:
                        displayServiceStatus(false);
                        break;
                }
            }
        }
    };


    /**
     * Stop the barcode scan
     **/
    private void stopScan() {
        if (!packageName.isEmpty()) {
            Intent scanIntent = new Intent();
            // We need to set package to send an explicit intent.
            scanIntent.setPackage(packageName);
            // We want a scan
            scanIntent.setAction(INTENT_ACTION_STOP_SCAN);
            //We are telling who we are to barcode service.
            scanIntent.putExtra(KEY_PACKAGE, BuildConfig.APPLICATION_ID);
            ComponentName info = startService(scanIntent);
            if (info != null) {
                Timber.d("Stop scan");
            } else {
                Timber.e("Barcode service not found");
            }
        } else {
            Toast.makeText(getApplicationContext(), (R.string.service_install_error_message), Toast.LENGTH_LONG).show();
        }
    }



    /**
     * Triggers a barcode scan
     **/
    private void startScan() {
        if (!packageName.isEmpty()) {
            Intent scanIntent = new Intent();
            // We need to set package to send an explicit intent.
            scanIntent.setPackage(packageName);
            // We want a scan
            scanIntent.setAction(INTENT_ACTION_SCAN);
            //We are telling who we are to barcode service.
            scanIntent.putExtra(KEY_PACKAGE, BuildConfig.APPLICATION_ID);
            ComponentName info = startService(scanIntent);
            if (info != null) {
                Timber.d("Scan Success with System Service");
            } else {
                Timber.e("Barcode service not found");
            }
        } else {
            Toast.makeText(getApplicationContext(), (R.string.service_install_error_message), Toast.LENGTH_LONG).show();
        }
    }

    private void startStopService() {
        if (!packageName.isEmpty()) {
            Intent startStopIntent = new Intent();
            startStopIntent.setPackage(packageName);
            //We are telling who we are to barcode service.
            startStopIntent.putExtra(KEY_PACKAGE, BuildConfig.APPLICATION_ID);
            if (isServiceRunning) {
                cdtService.start();
                startStopIntent.setAction(ACTION_SERVICE_STOP);
                if (isConeV1) {//to simulate ConeV2 display, no broadcast from v1 service
                    displayServiceStatus(false);
                }
            } else {
                cdtService.start();
                startStopIntent.setAction(ACTION_SERVICE_START);
                if (isConeV1) {//to simulate ConeV2 display, no broadcast from v1 service
                    displayServiceStatus(true);
                }
            }
            ComponentName info = startService(startStopIntent);
            if (info == null) {
                Timber.e("Barcode service in System Service not found");
            }
        }
    }

    private void registerReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_SCAN_SUCCESS);
        filter.addAction(ACTION_SCAN_ERROR);
        filter.addAction(INTENT_SERVICE_STARTED);
        filter.addAction(INTENT_SERVICE_STOPPED);
        // Broadcasts are sent by the Barcode service, another application
        ContextCompat.registerReceiver(this, serviceResult, filter, ContextCompat.RECEIVER_EXPORTED);
    }

    /**
     * Gets the package of the Barcode service, the same way as the Barcode client.
     * <p>
     * OsHelper.getSystemServicePackage() returns the package of the application when no service
     * is found (device other than Access) : the package is then searched among the installed
     * Barcode Manager and CpcSystemServices applications.
     */
    private String getBarcodeServicePackage() {
        String servicePackage = OsHelper.getSystemServicePackage(this, BARCODE_SERVICE_PACKAGE_BASE);
        if (!getPackageName().equals(servicePackage)) {
            return servicePackage;
        }
        return new AndroidInteractor(getApplicationContext()).loadPackage();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        switch (requestCode) {
            case BARCODE_CODE_PERMISSION:
                if (grantResults.length > 0
                        && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    startScan();
                } else {
                    Toast.makeText(this, R.string.permission_required,
                            Toast.LENGTH_SHORT).show();
                }
                break;
            case BARCODE_SERVICE_CODE_PERMISSION:
                if (grantResults.length > 0
                        && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    startStopService();
                } else {
                    Toast.makeText(this, R.string.permission_required,
                            Toast.LENGTH_SHORT).show();
                }
                break;
        }
    }

    /**
     * The barcode permission must be requested only on devices whose BarcodeManager declares it
     * (Android 8+). Newer BarcodeManager versions (e.g. Access-ER Android 14) do not declare it,
     * so requesting it would always be denied.
     */
    private boolean needsBarcodePermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        try {
            getPackageManager().getPermissionInfo(BARCODE_PERMISSION, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
        return checkSelfPermission(BARCODE_PERMISSION) != PackageManager.PERMISSION_GRANTED;
    }

    private void scanSuccess(Intent intent) {
        String dataRead = intent.getStringExtra(BARCODE_DATA);
        TextView tvBarcode = findViewById(R.id.tvBarcode);
        tvBarcode.setText(dataRead);
    }

    private void scanError(Intent intent) {
        int result = intent.getIntExtra(KEY_RESULT, RESULT.ERROR.ordinal());
        RESULT resultAsEnum = RESULT.values()[result];
        // In this case, cancelled means timeout
        if (resultAsEnum == RESULT.CANCELLED) {
            resultAsEnum = RESULT.TIMEOUT;
        }
        Toast.makeText(getApplicationContext(), getString(R.string.scan_error, resultAsEnum.toString()),
                Toast.LENGTH_SHORT)
                .show();
    }

    private void displayServiceStatus(boolean start) {
        //declared here in case of start/stop service button spam
        Toast toast = Toast.makeText(getApplicationContext(),
                getString(R.string.service_started), Toast.LENGTH_SHORT);

        if (!start) {
            toast.setText(getString(R.string.service_stopped));
        }
        toast.show();
        isServiceRunning = start;
        cdtService.cancel();//don't go to onFinish
        if (isServiceRunning) {
            btnStartStop.setText(R.string.stop_service);
            Timber.d("Barcode service started");
        } else {
            btnStartStop.setText(R.string.start_service);
            Timber.d("Barcode service stopped");
        }
    }

    boolean scanIsStopped = true;
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent keyEvent) {
        if (keyCode == OsHelper.getTriggerKey()) {
            // Used with Pistol trigger
            if (scanIsStopped) {
                startScan();
            }
            scanIsStopped = false;
            return false;
        }
        return super.onKeyDown(keyCode, keyEvent);
    }
    @Override
    public boolean onKeyUp(int keyCode, KeyEvent keyEvent) {
        if (keyCode == OsHelper.getTriggerKey()) {
            // Used with Pistol trigger
            stopScan();
            scanIsStopped = true;
            return false;
        }
        return super.onKeyDown(keyCode, keyEvent);
    }

}
