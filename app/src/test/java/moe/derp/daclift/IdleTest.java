package moe.derp.daclift;

import android.content.Intent;
import android.media.*;
import android.os.Handler;
import com.google.common.collect.ImmutableList;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static android.media.AudioDeviceInfo.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static moe.derp.daclift.PipelineTest.advance;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, shadows={IdleTest.CountingAudio.class, PipelineTest.Engine.class})
public class IdleTest {
    private void useCompatibilityMode() {
        RuntimeEnvironment.getApplication().getSharedPreferences("lift",0).edit().putBoolean("onDemand",false).apply();
    }
    @Implements(AudioManager.class)
    public static class CountingAudio extends ShadowAudioManager {
        int reads, subscriptions;
        @Implementation @Override public AudioDeviceInfo[] getDevices(int flags) {
            reads++; return super.getDevices(flags);
        }
        @Implementation @Override protected List<AudioDeviceInfo> getAudioDevicesForAttributes(AudioAttributes attrs) {
            reads++; return super.getAudioDevicesForAttributes(attrs);
        }
        @Implementation @Override protected void registerAudioPlaybackCallback(AudioManager.AudioPlaybackCallback cb,Handler h) {
            super.registerAudioPlaybackCallback(cb,h); subscriptions++;
        }
        @Implementation @Override protected void unregisterAudioPlaybackCallback(AudioManager.AudioPlaybackCallback cb) {
            super.unregisterAudioPlaybackCallback(cb); subscriptions--;
        }
    }
    ServiceController<LiftService> controller;
    LiftService service;
    CountingAudio sim;
    AudioDeviceInfo dac;
    @Before public void prepare() {
        useCompatibilityMode();
        controller=Robolectric.buildService(LiftService.class).create(); service=controller.get();
        AudioManager audio=service.getSystemService(AudioManager.class);
        sim=(CountingAudio)shadowOf(audio);
        dac=MonitorTest.device(TYPE_USB_DEVICE);
        sim.setOutputDevices(List.of());
        sim.setAudioDevicesForAttributes(Monitor.MEDIA,ImmutableList.of(dac)); // stale route
        sim.setIsMusicActive(true); sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA));
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),0);
        service.onStartCommand(new Intent(),0,1); advance(550);
    }
    @After public void cleanup() { controller.destroy(); }
    private void idle() {
        int baseline=sim.reads;
        advance(600_000);
        assertEquals("No ten-minute polling traffic",baseline,sim.reads);
        assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
        assertEquals(0,LiftService.state.gain());
    }
    @Test public void noUsbIgnoresMusicAndOtherDevices() {
        idle(); assertEquals(0,sim.subscriptions);
        int before=sim.reads;
        sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA),true);
        sim.addOutputDevice(MonitorTest.device(TYPE_BLUETOOTH_A2DP),true);
        sim.addInputDevice(dac,true);
        advance(600);
        assertEquals(0,sim.subscriptions);
        assertEquals(0,LiftService.state.gain());
        assertTrue(sim.reads-before<=1); idle();
    }
    @Test public void pausedWaitsForPlaybackCallback() {
        sim.addOutputDevice(dac,true); advance(550);
        assertEquals(900,LiftService.state.gain());
        sim.setIsMusicActive(false); sim.setActivePlaybackConfigurationsFor(List.of(),true); advance(0);
        idle(); assertEquals(1,sim.subscriptions);
        sim.setIsMusicActive(true); sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA),true); advance(100);
        assertEquals(900,LiftService.state.gain());
    }
    @Test public void noPollingAfterMissedRemovalDuringPlayback() {
        sim.addOutputDevice(dac,true); advance(550);
        assertEquals(900,LiftService.state.gain());
        sim.removeOutputDevice(dac,false); advance(160);
        assertEquals(0,LiftService.state.gain());
        assertEquals(0,sim.subscriptions); idle();
    }
    @Test public void unplugDuringSettleCancelsCheckAndStopIgnoresReplug() {
        sim.addOutputDevice(dac,true); advance(200);
        sim.removeOutputDevice(dac,true); advance(0); idle();
        service.onStartCommand(new Intent(LiftService.STOP),0,2);
        sim.addOutputDevice(dac,true); advance(600);
        assertNull(LiftService.state); assertEquals(0,sim.subscriptions);
    }
    @Test public void detachReleasesImmediatelyReattachWorks() {
        for(int i=0;i<3;i++) {
            sim.addOutputDevice(dac,true); advance(550);
            assertEquals(900,LiftService.state.gain()); assertEquals(1,sim.subscriptions);
            sim.removeOutputDevice(dac,true); advance(0);
            assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
            assertEquals(0,sim.subscriptions); idle();
        }
    }
}
