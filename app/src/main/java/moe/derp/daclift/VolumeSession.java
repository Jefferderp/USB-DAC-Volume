package moe.derp.daclift;

import android.content.SharedPreferences;
import android.media.*;
import static android.media.AudioManager.STREAM_MUSIC;

/** One saved USB preset. Non-USB levels live only for this service run. */
final class VolumeSession {
    static final String STEP = "dacStep";
    private final AudioManager audio;
    private final SharedPreferences prefs;
    private AudioDeviceInfo previous, active;
    private int previousStep, lastUsb;
    private boolean managed;

    VolumeSession(AudioManager audio, SharedPreferences prefs) {
        this.audio=audio; this.prefs=prefs;
    }
    private AudioDeviceInfo selected() {
        var routes=audio.getAudioDevicesForAttributes(Monitor.MEDIA);
        if (routes.size()!=1) return null;
        for (AudioDeviceInfo out:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (Monitor.same(out,routes.get(0))) return out;
        }
        return null;
    }
    private boolean writable(AudioDeviceInfo out, int current, int target) {
        return target>=audio.getStreamMinVolume(STREAM_MUSIC) && target<=audio.getStreamMaxVolume(STREAM_MUSIC)
                && audio.getMode()==AudioManager.MODE_NORMAL && !audio.isVolumeFixed()
                && audio.getStreamVolume(STREAM_MUSIC)==current && Monitor.same(out,selected());
    }
    // Called only after Monitor confirms the USB route and checks other players.
    int enter(AudioDeviceInfo out, int current, int requested) {
        if (!Monitor.same(out,active)) {
            active=out;
            managed=false;
            int preset=prefs.getInt(STEP,-1);
            if (requested<0 && preset>=0 && !audio.isStreamMute(STREAM_MUSIC) && writable(out,current,preset)) {
                if (preset!=current) audio.setStreamVolume(STREAM_MUSIC,preset,0);
                current=audio.getStreamVolume(STREAM_MUSIC);
                managed=current==preset;
            }
        } else if (requested>=0 && writable(out,current,requested)) {
            if (requested!=current) audio.setStreamVolume(STREAM_MUSIC,requested,0);
            current=audio.getStreamVolume(STREAM_MUSIC);
            if (requested==current) {
                prefs.edit().putInt(STEP,current).apply();
                managed=true;
            }
        }
        lastUsb=current;
        return current;
    }
    private boolean playbackAllowsRestore(AudioDeviceInfo out) {
        for (AudioPlaybackConfiguration player : audio.getActivePlaybackConfigurations()) {
            int usage = player.getAudioAttributes().getUsage();
            if (usage != AudioAttributes.USAGE_MEDIA && usage != AudioAttributes.USAGE_GAME
                    && usage != AudioAttributes.USAGE_UNKNOWN) return false;
            AudioDeviceInfo device = player.getAudioDeviceInfo();
            if (device != null && !Monitor.same(out,device)) return false;
        }
        return true;
    }
    // Android usually restores its own per-output index. Only correct a carried-over
    // USB index on the very same return route. Never copy a level to a new device.
    boolean nonUsb() {
        try {
            AudioDeviceInfo out=selected();
            if (out==null || Monitor.usb(out)) return false;
            int current=audio.getStreamVolume(STREAM_MUSIC);
            boolean restore=managed && Monitor.same(out,previous) && current==lastUsb && current!=previousStep;
            active=null; managed=false;
            if (restore && playbackAllowsRestore(out) && !audio.isStreamMute(STREAM_MUSIC)
                    && writable(out,current,previousStep)) {
                audio.setStreamVolume(STREAM_MUSIC,previousStep,0);
                current=audio.getStreamVolume(STREAM_MUSIC);
            }
            previous=out; previousStep=current;
            return true;
        } catch (RuntimeException unavailable) { return false; }
    }
    boolean detached() {
        active=null;
        return !nonUsb() && managed;
    }
    void portsChanged() {
        if (previous!=null || prefs.contains(STEP)) nonUsb();
    }
    void forget() { active=null; managed=false; previous=null; }
}
