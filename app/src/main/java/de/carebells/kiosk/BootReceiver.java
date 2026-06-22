package de.carebells.kiosk;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * launchOnBoot=true : start the kiosk after the device boots.
 * Note: on Android 10+ background activity starts are restricted. When the device
 * is enrolled as MDM Device Owner in lock-task/kiosk mode, the MDM relaunches the
 * locked app automatically, so this receiver is a best-effort fallback.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Intent i = new Intent(context, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(i);
        }
    }
}
