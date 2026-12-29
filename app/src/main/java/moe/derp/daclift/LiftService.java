package moe.derp.daclift;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.audiofx.*;
import android.os.*;
import java.util.List;
import java.util.Objects;
import java.util.HashSet;

public final class LiftService extends Service {
    static final String STOP = "moe.derp.daclift.STOP";
    static final String RESTORE = "moe.derp.daclift.RESTORE";
    static void disarm(Context context) {
        context.getSharedPreferences("lift", MODE_PRIVATE).edit().putBoolean("armed",false).apply();
        Boot.clearRetry(context);
        // Let a queued foreground start consume its command and close itself.
        if (active!=null) context.stopService(new Intent(context,LiftService.class));
    }
    private static final String CHANNEL = "monitor";
    private static final int ID = 1;
    // Null means no service; the user may still be armed for the next DAC.
    private static LiftService active;
    static void portHint() {
        if (active!=null) active.checkOutputs(true);
    }
    static Monitor.State state;
    static java.util.function.IntConsumer dashboard;
    static final HashSet<Runnable> observers = new HashSet<>();
    static void publish(Monitor.State next) {
        if (Objects.equals(state,next)) return;
        state = next;
        for (Runnable observer : observers) observer.run();
    }
    private AudioManager audio;
    private Monitor monitor;
    private VolumeSession volume;
    private NotificationManager notifications;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean running;
    private boolean tracking;
    private int latestStart;
    private boolean demand() { return Boot.demand(getSharedPreferences("lift",MODE_PRIVATE)); }
    private final Runnable sleep = () -> {
        if (!running || tracking || !demand()) return;
        if (Boot.eligible(this,getSharedPreferences("lift",MODE_PRIVATE))) { checkOutputs(true); return; }
        if (stopSelfResult(latestStart)) shutDown();
    };
    private void sleepIfIdle() {
        if (demand() && !main.hasCallbacks(sleep)) main.postDelayed(sleep,550);
    }
    private long suspendUntil;
    private String shown;
    private final Runnable refresh = this::update;
    private final Runnable finishReturn = () -> {
        if (running && !tracking && !volume.nonUsb()) volume.forget();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs,key) -> {
        if ("skipHeadsets".equals(key) || "onDemand".equals(key)) checkOutputs(false);
        else if ("peak".equals(key) || "boostStart".equals(key)) update();
    };

    static int boostStart(Context c) {
        int start = c.getSharedPreferences("lift", MODE_PRIVATE).getInt("boostStart", Curve.DEFAULT_START);
        return start >= 0 && start <= Curve.MAX_START ? start : Curve.DEFAULT_START;
    }
    static int peak(Context c) {
        return c.getSharedPreferences("lift", MODE_PRIVATE).getInt("peak", Curve.DEFAULT);
    }
    private static final class Mix implements Monitor.Effect {
        private LoudnessEnhancer fx;
        private int last;
        private boolean owned;
        @Override public void apply(int mb) {
            if (fx == null) {
                // Global output mix is optional. Never take over an already enabled enhancer.
                fx = new LoudnessEnhancer(0);
                if (fx.getEnabled()) throw new IllegalStateException("Enhancer already in use");
            }
            if (!fx.hasControl()) throw new IllegalStateException("No effect control");
            owned = true;
            if (last != mb) {
                fx.setTargetGain(mb);
                if (Math.abs(fx.getTargetGain() - mb) > 1) throw new IllegalStateException("Gain rejected");
                last = mb;
            }
            if (!fx.getEnabled() && fx.setEnabled(true) != AudioEffect.SUCCESS) {
                throw new IllegalStateException("Cannot enable");
            }
        }
        @Override public void close() {
            if (fx == null) return;
            if (owned) {
                try { if (fx.hasControl()) fx.setEnabled(false); } catch (RuntimeException ignored) { }
                try { if (fx.hasControl()) fx.setTargetGain(0); } catch (RuntimeException ignored) { }
            }
            try { fx.release(); } catch (RuntimeException ignored) { }
            fx = null;
            last = 0;
            owned = false;
        }
    }

    private final AudioDeviceCallback devices = new AudioDeviceCallback() {
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] out) { devicesChanged(out); }
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] out) { devicesChanged(out); }
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (tracking) checkOutputs(true); }
    };
    // Optional system hint, not a public SDK guarantee. Never trust a broadcast
    // for a level or route; read both back from AudioManager on the main looper.
    private final BroadcastReceiver levels = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!running || i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE",-1)!=AudioManager.STREAM_MUSIC) return;
            if (tracking) update(); else volume.nonUsb();
        }
    };
    private final AudioManager.AudioPlaybackCallback playback = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) { update(); }
    };
    private void devicesChanged(AudioDeviceInfo[] changed) {
        if (!running) return;
        // Android delivers all audio ports, including microphones and Bluetooth.
        if (tracking) { checkOutputs(true); return; }
        for (AudioDeviceInfo d : changed) {
            if (Monitor.usb(d)) { checkOutputs(true); return; }
        }
        volume.portsChanged();
    }
    private boolean skipHeadsets() {
        return getSharedPreferences("lift", MODE_PRIVATE).getBoolean("skipHeadsets",true);
    }
    private void stopTracking() {
        main.removeCallbacks(refresh);
        monitor.stop();
        if (!tracking) return;
        tracking = false;
        audio.unregisterAudioPlaybackCallback(playback);
        unregisterReceiver(noisy);
    }
    private boolean hasOutput() {
        boolean excluded = false, eligible = false;
        try {
            boolean skip = skipHeadsets();
            for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (!Monitor.usb(d)) continue;
                if (skip && d.getType() == AudioDeviceInfo.TYPE_USB_HEADSET) excluded = true;
                else { eligible = true; break; }
            }
        } catch (RuntimeException e) {
            stopTracking(); show(new Monitor.State("Cannot verify audio route",0,0,0,false)); sleepIfIdle(); return false;
        }
        if (!eligible) {
            boolean wasTracking=tracking;
            stopTracking();
            if (wasTracking && volume.detached()) {
                main.removeCallbacks(finishReturn);
                main.postDelayed(finishReturn,500);
            }
            sleepIfIdle();
            show(new Monitor.State(excluded ? "USB headset excluded" : "Waiting for USB audio",0,0,0,false));
            return false;
        }
        return true;
    }
    private void checkOutputs(boolean settle) {
        if (!running || !hasOutput()) return;
        main.removeCallbacks(sleep);
        main.removeCallbacks(finishReturn);
        monitor.stop();
        if (settle) suspendUntil = SystemClock.uptimeMillis() + 500;
        if (!tracking) {
            audio.registerAudioPlaybackCallback(playback,main);
            registerReceiver(noisy,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),RECEIVER_NOT_EXPORTED);
            tracking = true;
        }
        update();
    }
    private void update() { update(-1); }
    private void update(int requested) {
        if (!running || !tracking) return;
        main.removeCallbacks(refresh);
        long delay = suspendUntil - SystemClock.uptimeMillis();
        if (delay > 0) {
            show(new Monitor.State("Checking audio output",0,0,0,false));
        } else {
            Monitor.State next = monitor.refresh(peak(this),boostStart(this),skipHeadsets(),requested);
            // A stale predicted route or a missed unplug must not leave a poll loop.
            if (next.max() == 0 && !hasOutput()) return;
            show(next);
            if (!state.fast()) {
                // Playback callbacks restart checks. An active player can precede
                // isMusicActive() or switch routes without a device callback.
                try { if (audio.getActivePlaybackConfigurations().isEmpty()) return; }
                catch (RuntimeException unavailable) { return; }
            }
            delay = state.fast() ? 150 : (state.max() == 0 ? 5000 : 1000);
        }
        main.postDelayed(refresh, delay);
    }
    private void show(Monitor.State next) {
        publish(next);
        if (!state.message().equals(shown)) {
            shown = state.message();
            notifications.notify(ID, notification(shown));
        }
    }
    private Notification notification(String message) {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), flags);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, LiftService.class).setAction(STOP), flags);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.mark)
                .setContentTitle(getString(R.string.app_name)).setContentText(message).setOnlyAlertOnce(true)
                .setOngoing(true).setContentIntent(open).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
    }
    private boolean promote() {
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"USB monitoring",NotificationManager.IMPORTANCE_LOW));
        shown = "Checking audio output";
        try { startForeground(ID, notification(shown)); return true; }
        catch (IllegalStateException | SecurityException denied) { return false; }
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences settings = getSharedPreferences("lift", MODE_PRIVATE);
        latestStart=startId;
        String action=intent==null ? null : intent.getAction();
        boolean restore=RESTORE.equals(action);
        if (STOP.equals(action)) {
            settings.edit().putBoolean("armed",false).apply();
            Boot.clearRetry(this);
        }
        if (intent!=null && action==null) Boot.arm(this,settings);
        if (!Boot.armed(this,settings) || (restore && !running && !settings.getBoolean("resume",true))
                || (!running && demand() && !Boot.eligible(this,settings))) {
            // WAKE and RESTORE were sent via startForegroundService. Even if
            // unplug or Stop won the race, promote before closing, with no DSP,
            // volume session or callbacks. STOP itself is a plain service intent.
            if (!running && (restore || Boot.WAKE.equals(action)) && promote()) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            }
            if (stopSelfResult(startId)) shutDown();
            return START_NOT_STICKY;
        }
        if (running) { checkOutputs(false); return START_STICKY; }
        if (!running) {
            if (!promote()) {
                Boot.blocked(this); stopSelf(startId); return START_NOT_STICKY;
            }
            Boot.clearRetry(this);
            audio = getSystemService(AudioManager.class);
            volume = new VolumeSession(audio,settings);
            volume.nonUsb();
            monitor = new Monitor(audio,new Mix(),volume);
            running = true;
            active = this;
            dashboard = this::update;
            settings.registerOnSharedPreferenceChangeListener(changes);
            registerReceiver(levels,new IntentFilter("android.media.VOLUME_CHANGED_ACTION"),RECEIVER_NOT_EXPORTED);
            audio.registerAudioDeviceCallback(devices,main);
        }
        checkOutputs(true);
        return START_STICKY;
    }
    private void shutDown() {
        if (!running) return;
        running = false;
        active = null;
        main.removeCallbacks(sleep);
        dashboard = null;
        main.removeCallbacks(finishReturn);
        getSharedPreferences("lift",MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(changes);
        stopTracking();
        publish(null);
        audio.unregisterAudioDeviceCallback(devices);
        unregisterReceiver(levels);
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    @Override public void onDestroy() { shutDown(); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
