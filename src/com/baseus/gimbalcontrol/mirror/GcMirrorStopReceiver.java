package com.baseus.gimbalcontrol.mirror;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Botón "Detener" de la notificación. */
public class GcMirrorStopReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        c.stopService(new Intent(c, GcMirrorService.class));
    }
}
