package moe.derp.daclift;

import android.content.Intent;
import android.media.*;
import android.media.audiofx.AudioEffect;
import android.os.*;
import com.google.common.collect.ImmutableList;
import java.util.List;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAudioEffect;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Exercise the actual service and LoudnessEnhancer Java code. Simulate native audio only. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=35, shadows=PipelineTest.Engine.class)
public class PipelineTest {
    @Before public void useCompatibilityMode() {
        RuntimeEnvironment.getApplication().getSharedPreferences("lift",0).edit().putBoolean("onDemand",false).apply();
    }
    @Implements(AudioEffect.class)
    public static class Engine extends ShadowAudioEffect {
        @Implementation protected int native_setup(Object ref, String type, String uuid, int priority,
                int id, int dev, String addr, int[] ids, Object[] desc, Parcel source, boolean test) {
            return super.native_setup(ref,type,uuid,priority,id,ids,desc);
        }
        @Implementation protected boolean native_hasControl() { return true; }
    }
    static void advance(int ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }
    @Test public void headsetOptOutDropsGainWithoutUnplugging() {
        var controller=Robolectric.buildService(LiftService.class).create();
        var svc=controller.get(); var audio=svc.getSystemService(AudioManager.class);
        var sim=shadowOf(audio); var phones=MonitorTest.device(AudioDeviceInfo.TYPE_USB_HEADSET);
        sim.setOutputDevices(List.of(phones)); sim.setAudioDevicesForAttributes(Monitor.MEDIA,ImmutableList.of(phones));
        sim.setIsMusicActive(true); sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA));
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),0);
        svc.onStartCommand(new Intent(svc,LiftService.class),0,1); advance(550);
        assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
        assertEquals(0,LiftService.state.gain());
        assertFalse(LiftService.state.adjustable());
        svc.getSharedPreferences("lift",0).edit().putBoolean("skipHeadsets",false).apply(); advance(160);
        assertEquals(900,LiftService.state.gain());
        svc.getSharedPreferences("lift",0).edit().putBoolean("skipHeadsets",true).apply(); advance(160);
        assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
        assertEquals(0,LiftService.state.gain());
        assertTrue(LiftService.state.message().contains("headset"));
        svc.getSharedPreferences("lift",0).edit().putBoolean("skipHeadsets",false).apply(); advance(160);
        assertEquals("Recheck promptly when the filter is turned off",900,LiftService.state.gain());
        controller.destroy();
    }
    @Test public void usbBoostAndRouteSwitch() {
        var controller=Robolectric.buildService(LiftService.class).create();
        LiftService svc=controller.get();
        AudioManager audio=svc.getSystemService(AudioManager.class);
        var sim=shadowOf(audio);
        var dac=MonitorTest.device(AudioDeviceInfo.TYPE_USB_DEVICE);
        var speaker=MonitorTest.device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
        sim.setOutputDevices(List.of(dac,speaker));
        sim.setAudioDevicesForAttributes(Monitor.MEDIA,ImmutableList.of(dac));
        sim.setIsMusicActive(true);
        sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA));
        int max=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,max,0);
        svc.onStartCommand(new Intent(svc,LiftService.class),0,1);
        assertEquals("Wait for stable routing on startup",0,LiftService.state.gain());
        advance(550);
        assertEquals(LiftService.state.message(),900,LiftService.state.gain());
        assertTrue(ShadowAudioEffect.getAudioEffects().get(0).getEnabled());
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,max-1,0); advance(160);
        assertEquals(Curve.mb(max-1,max,9),LiftService.state.gain());
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,max*2/3,0); advance(160);
        assertTrue(LiftService.state.gain()>0);
        var prefs=svc.getSharedPreferences("lift",0);
        prefs.edit().putInt("boostStart",67).apply();
        assertEquals(0,LiftService.state.gain());
        assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
        prefs.edit().putInt("boostStart",50).apply();
        assertTrue(LiftService.state.gain()>0);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,max/2,0); advance(160);
        assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,max,0); advance(160);
        assertEquals(900,LiftService.state.gain());
        sim.setAudioDevicesForAttributes(Monitor.MEDIA,ImmutableList.of(speaker)); advance(160);
        assertEquals(0,LiftService.state.gain());
        assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
        controller.destroy();
    }
}
