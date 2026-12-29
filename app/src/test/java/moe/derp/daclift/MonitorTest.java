package moe.derp.daclift;

import android.content.Context;
import android.media.*;
import com.google.common.collect.ImmutableList;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static android.media.AudioDeviceInfo.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 35)
public class MonitorTest {
    AudioManager audio;
    ShadowAudioManager sim;
    Monitor monitor;
    int gain, max;
    boolean reject;
    AudioDeviceInfo dac, speaker;
    static AudioDeviceInfo device(int kind) {
        return AudioDeviceInfoBuilder.newBuilder().setType(kind).build();
    }
    void route(AudioDeviceInfo... devices) {
        sim.setAudioDevicesForAttributes(Monitor.MEDIA, ImmutableList.copyOf(devices));
    }
    void volume(int v) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); }
    @Before public void setup() {
        audio = RuntimeEnvironment.getApplication().getSystemService(AudioManager.class);
        sim = shadowOf(audio);
        dac = device(TYPE_USB_DEVICE);
        speaker = device(TYPE_BUILTIN_SPEAKER);
        sim.setOutputDevices(List.of(dac,speaker));
        sim.setIsMusicActive(true);
        sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA));
        max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        volume(max);
        route(dac);
        monitor = new Monitor(audio, new Monitor.Effect() {
            public void apply(int mb) { gain = mb; if (reject) throw new IllegalStateException(); }
            public void close() { gain = 0; }
        });
    }
    void check(int expected) {
        Monitor.State s = monitor.refresh(6,Curve.DEFAULT_START,false,-1);
        assertEquals(s.message(),expected,s.gain());
        assertEquals(expected,gain);
    }
    @Test public void followsButtonsBothWays() {
        for (int i=max; i>=0; i--) {volume(i);check(Curve.mb(i,max,6));}
        volume(max); check(600); monitor.stop(); assertEquals(0,gain);
    }
    @Test public void pluggedInButNotSelected() {
        check(600); route(speaker); check(0);
        route(device(TYPE_BLUETOOTH_A2DP)); check(0);
        route(device(TYPE_WIRED_HEADPHONES)); check(0);
        route(dac,speaker); check(0); route(); check(0);
    }
    @Test public void androidUsbClassifications() {
        for(int type: new int[]{TYPE_USB_DEVICE,TYPE_USB_HEADSET,TYPE_USB_ACCESSORY}) {
            AudioDeviceInfo out=device(type); sim.setOutputDevices(List.of(out)); route(out); check(600);
        }
    }
    @Test public void disconnectedDespiteStaleRoute() {
        check(600); sim.setOutputDevices(List.of(speaker)); check(0);
    }
    @Test public void pauseOrCall() {
        check(600); sim.setIsMusicActive(false); check(0);
        sim.setIsMusicActive(true); audio.setMode(AudioManager.MODE_IN_COMMUNICATION); check(0);
    }
    @Test public void mixedWithAlarm() {
        check(600); sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA,
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())); check(0);
    }
    @Test public void effectErrorReleases() {
        check(600); reject=true; check(0); reject=false; check(600);
    }
}
