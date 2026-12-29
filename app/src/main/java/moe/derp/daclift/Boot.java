package moe.derp.daclift;

import android.app.*;
import android.content.*;
import android.hardware.usb.UsbManager;
import android.media.*;
import android.os.*;
import android.provider.Settings;

/** USB broadcasts are hints, never proof of a connected or selected audio route. */
public final class Boot extends BroadcastReceiver {
    static final String WAKE = "moe.derp.daclift.WAKE";
    static boolean demand(SharedPreferences p) { return p.getBoolean("onDemand",true); }
    static int bootNumber(Context c) {
        return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
    }
    static void arm(Context c, SharedPreferences p) {
        p.edit().putBoolean("armed",true).putInt("armedBoot",bootNumber(c)).apply();
    }
    static boolean armed(Context c, SharedPreferences p) {
        if (!p.getBoolean("armed",false)) return false;
        // USB events and manual launches can precede BOOT_COMPLETED after unlock.
        if (!p.getBoolean("resume",true) && p.getInt("armedBoot",-2)!=bootNumber(c)) {
            p.edit().putBoolean("armed",false).apply();
            return false;
        }
        return true;
    }
    static boolean eligible(Context c, SharedPreferences p) {
        try {
            boolean skip=p.getBoolean("skipHeadsets",true);
            for (AudioDeviceInfo d:c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (Monitor.usb(d) && !(skip && d.getType()==AudioDeviceInfo.TYPE_USB_HEADSET)) return true;
            }
        } catch (RuntimeException unavailable) { /* fail closed */ }
        return false;
    }
    private static final int RETRY=2;
    static void clearRetry(Context c) { c.getSystemService(NotificationManager.class).cancel(RETRY); }
    static void blocked(Context c) {
        if (c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                !=android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            var nm=c.getSystemService(NotificationManager.class);
            if (!nm.areNotificationsEnabled()) return;
            nm.createNotificationChannel(new NotificationChannel("retry","Startup help",NotificationManager.IMPORTANCE_DEFAULT));
            var tap=PendingIntent.getActivity(c,2,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
            nm.notify(RETRY,new Notification.Builder(c,"retry").setSmallIcon(R.drawable.mark)
                    .setContentTitle(c.getString(R.string.app_name)).setOnlyAlertOnce(true)
                    .setContentText("Android blocked monitoring. Tap to retry.")
                    .setContentIntent(tap).setAutoCancel(true).setTimeoutAfter(300000).build());
        } catch (RuntimeException unavailable) { /* Manual launch remains possible. */ }
    }
    static boolean request(Context c, String action) {
        try {
            if (c.startForegroundService(new Intent(c,LiftService.class).setAction(action))!=null) return true;
        } catch (IllegalStateException | SecurityException unavailable) { /* background restrictions */ }
        blocked(c);
        return false;
    }
    @Override public void onReceive(Context c, Intent intent) {
        String action=intent.getAction();
        boolean reboot=Intent.ACTION_BOOT_COMPLETED.equals(action);
        boolean detach=UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)
                || UsbManager.ACTION_USB_ACCESSORY_DETACHED.equals(action);
        if (!reboot && !detach && !UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)
                && !UsbManager.ACTION_USB_ACCESSORY_ATTACHED.equals(action)) return;
        SharedPreferences p=c.getSharedPreferences("lift",Context.MODE_PRIVATE);
        if (!armed(c,p)) return;
        if (reboot && (!p.getBoolean("resume",true) || LiftService.state!=null)) return;
        if (!demand(p)) {
            if (reboot) request(c,LiftService.RESTORE);
            return;
        }
        if (detach) {
            LiftService.portHint();
            if (!eligible(c,p)) clearRetry(c);
            else {
                // A USB detach can precede the removal of the audio port.
                Context app=c.getApplicationContext();
                PendingResult token=goAsync();
                new Handler(Looper.getMainLooper()).postDelayed(()->{
                    try {
                        LiftService.portHint();
                        if (!eligible(app,p)) clearRetry(app);
                    } finally { if (token!=null) token.finish(); }
                },750);
            }
            return;
        }
        // Audio ports may be published after USB enumeration. Keep only this
        // broadcast alive for at most 3 s, not a service or a scheduled job.
        Context app=c.getApplicationContext();
        String command=reboot ? LiftService.RESTORE : WAKE;
        if (probe(app,p,command)) return;
        PendingResult token=goAsync();
        Handler main=new Handler(Looper.getMainLooper());
        main.postDelayed(new Runnable() {
            int attempt;
            @Override public void run() {
                if (probe(app,p,command) || attempt==2) {
                    if (token!=null) token.finish();
                } else main.postDelayed(this,++attempt==1 ? 750 : 2000);
            }
        },250);
    }
    private static boolean probe(Context c, SharedPreferences p, String command) {
        if (!armed(c,p) || !demand(p)) return true;
        if (!eligible(c,p)) return false;
        if (LiftService.state!=null) LiftService.portHint();
        else request(c,command);
        return true;
    }
}
