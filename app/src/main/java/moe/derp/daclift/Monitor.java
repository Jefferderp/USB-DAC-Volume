package moe.derp.daclift;

import android.media.*;
import java.util.List;
import static android.media.AudioDeviceInfo.*;
import static android.media.AudioManager.STREAM_MUSIC;

/** Synchronous, owned by the service main looper. Every bypass path releases the effect. */
final class Monitor {
    interface Effect {
        void apply(int millibels);
        void close();
    }
    record State(String message, int gain, int tick, int max, boolean fast, boolean adjustable) {
        State(String message, int gain, int tick, int max, boolean fast) {
            this(message,gain,tick,max,fast,max>0);
        }
    }
    static final AudioAttributes MEDIA = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private final AudioManager audio;
    private final Effect effect;
    private final VolumeSession volume;
    Monitor(AudioManager audio, Effect effect) { this(audio,effect,null); }
    Monitor(AudioManager audio, Effect effect, VolumeSession volume) {
        this.audio = audio; this.effect = effect; this.volume = volume;
    }
    void stop() { effect.close(); }

    static boolean usb(AudioDeviceInfo d) {
        int t = d.getType();
        return t == TYPE_USB_DEVICE || t == TYPE_USB_HEADSET || t == TYPE_USB_ACCESSORY;
    }
    static boolean same(AudioDeviceInfo a, AudioDeviceInfo b) {
        return a!=null && b!=null && a.getId() == b.getId() && a.getType() == b.getType();
    }
    private boolean connected(AudioDeviceInfo route) {
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (same(route, d)) return true;
        }
        return false;
    }
    private State bypass(String reason, int v, int max, boolean fast) {
        stop();
        return new State(reason, 0, v, max, fast);
    }
    State refresh(int peakDb, int start, boolean skipHeadsets, int requested) {
        int v = 0, max = 0;
        try {
            List<AudioDeviceInfo> routes = audio.getAudioDevicesForAttributes(MEDIA);
            if (routes.size() != 1 || !usb(routes.get(0)) || !connected(routes.get(0))) {
                stop();
                if (volume!=null) volume.nonUsb();
                return new State("USB connected · Not selected",0,0,0,false);
            }
            if (skipHeadsets && routes.get(0).getType() == TYPE_USB_HEADSET) {
                return bypass("USB headset excluded",0,0,false);
            }
            max = audio.getStreamMaxVolume(STREAM_MUSIC);
            v = audio.getStreamVolume(STREAM_MUSIC);
            if (audio.getMode() != AudioManager.MODE_NORMAL || audio.isVolumeFixed() || max <= 0 || v < 0 || v > max) {
                stop(); return new State("Volume control unavailable",0,v,max,false,false);
            }
            List<AudioPlaybackConfiguration> players = audio.getActivePlaybackConfigurations();
            // Android normally redacts third-party track device IDs. Veto conflicts when visible.
            for (AudioPlaybackConfiguration player : players) {
                int usage = player.getAudioAttributes().getUsage();
                if (usage != AudioAttributes.USAGE_MEDIA && usage != AudioAttributes.USAGE_GAME
                        && usage != AudioAttributes.USAGE_UNKNOWN) {
                    stop(); return new State("Paused for other audio",0,v,max,true,false);
                }
                AudioDeviceInfo device = player.getAudioDeviceInfo();
                if (device != null && !same(routes.get(0), device)) {
                    stop(); return new State("Mixed outputs · Bypassed",0,v,max,true,false);
                }
            }
            if (volume!=null) v=volume.enter(routes.get(0),v,requested);
            if (!audio.isMusicActive()) return bypass("USB ready · Play media",v,max,false);
            if (players.isEmpty()) return bypass("Waiting for media playback",v,max,false);
            if (audio.isStreamMute(STREAM_MUSIC)) return bypass("USB audio muted",v,max,true);
            int gain = Curve.mb(v, max, peakDb, start);
            if (gain == 0) return bypass("USB audio · Below threshold",v,max,true);
            try {
                effect.apply(gain);
                return new State("USB audio · Boosting",gain,v,max,true);
            } catch (RuntimeException unavailable) {
                return bypass("Audio effect unavailable",v,max,false);
            }
        } catch (RuntimeException error) {
            stop(); return new State("Cannot verify audio route",0,0,0,false,false);
        }
    }
}
