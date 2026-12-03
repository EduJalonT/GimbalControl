package com.baseus.gimbalcontrol.mirror;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.widget.Toast;

/** Pide permiso para capturar la pantalla y arranca el servicio de espejado. */
public class GcMirrorPermissionActivity extends Activity {
    private static final int REQ = 7301;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) return;
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        try {
            startActivityForResult(m.createScreenCaptureIntent(), REQ);
        } catch (Throwable t) {
            Toast.makeText(this, "Este dispositivo no permite espejar la pantalla.", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ) {
            if (res == RESULT_OK && data != null) {
                Intent s = new Intent(this, GcMirrorService.class)
                        .putExtra(GcMirrorService.EXTRA_RESULT, res)
                        .putExtra(GcMirrorService.EXTRA_DATA, data);
                startForegroundService(s);
            } else {
                Toast.makeText(this, "Espejado cancelado.", Toast.LENGTH_SHORT).show();
            }
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
