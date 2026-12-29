package moe.derp.daclift;

import android.content.*;
import android.media.*;
import com.google.common.collect.ImmutableList;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAudioManager;
import static android.media.AudioDeviceInfo.*;
import static android.media.AudioManager.STREAM_MUSIC;
import static moe.derp.daclift.PipelineTest.advance;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, shadows=PipelineTest.Engine.class)
public class VolumeTest {
    private void useCompatibilityMode() {
        RuntimeEnvironment.getApplication().getSharedPreferences("lift",0).edit().putBoolean("onDemand",false).apply();
    }
    ServiceController<LiftService> controller;
    LiftService service;
    SharedPreferences prefs;
    AudioManager audio;
    ShadowAudioManager sim;
    AudioDeviceInfo speaker, dac;
    int max;
    void route(AudioDeviceInfo... outputs) {
        sim.setAudioDevicesForAttributes(Monitor.MEDIA, ImmutableList.copyOf(outputs));
    }
    void volume(int v) { audio.setStreamVolume(STREAM_MUSIC,v,0); }
    int volume() { return audio.getStreamVolume(STREAM_MUSIC); }
    @Before public void setup() {
        useCompatibilityMode();
        controller=Robolectric.buildService(LiftService.class).create();
        service=controller.get(); audio=service.getSystemService(AudioManager.class);
        sim=shadowOf(audio); prefs=service.getSharedPreferences("lift",0);
        speaker=MonitorTest.device(TYPE_BUILTIN_SPEAKER); dac=MonitorTest.device(TYPE_USB_DEVICE);
        sim.setOutputDevices(List.of(speaker)); route(speaker); volume(3);
        max=audio.getStreamMaxVolume(STREAM_MUSIC);
        prefs.edit().putInt("dacStep",max-1).apply();
        service.onStartCommand(new Intent(),0,1); advance(600);
    }
    @After public void cleanup() { controller.destroy(); }
    void plug() { route(dac); sim.addOutputDevice(dac,true); advance(550); }
    void unplug() { route(speaker); sim.removeOutputDevice(dac,true); advance(650); }
    @Test public void lowerSliderRequiresSelectedDacAndPersistsWithoutTouchingBoost() {
        prefs.edit().remove("dacStep").apply();
        var screen=Robolectric.buildActivity(MainActivity.class).setup();
        var root=screen.get().getWindow().getDecorView();
        android.widget.SeekBar bar=root.findViewWithTag("dacVolume");
        assertNotNull(bar); assertFalse(bar.isEnabled());
        plug(); assertTrue(bar.isEnabled()); assertEquals(3,bar.getProgress());
        assertFalse(prefs.contains("dacStep"));
        bar.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_RIGHT,new android.view.KeyEvent(0,android.view.KeyEvent.KEYCODE_DPAD_RIGHT));
        advance(250); assertEquals(4,volume()); assertEquals(4,prefs.getInt("dacStep",-1));
        assertEquals(9,LiftService.peak(service));
        unplug(); assertFalse(bar.isEnabled()); assertEquals(3,volume());
        plug(); assertEquals(4,volume());
        route(speaker); volume(3); // race: output changed before dashboard gets the next event
        bar.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_RIGHT,new android.view.KeyEvent(0,android.view.KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(3,volume()); assertEquals(4,prefs.getInt("dacStep",-1));
        assertFalse(bar.isEnabled());
        root.findViewWithTag("clearDac").performClick(); assertFalse(prefs.contains("dacStep"));
        screen.pause().stop().destroy();
    }
    void changed(int step) {
        volume(step);
        service.sendBroadcast(new Intent("android.media.VOLUME_CHANGED_ACTION")
                .putExtra("android.media.EXTRA_VOLUME_STREAM_TYPE",STREAM_MUSIC));
        advance(100);
    }
    @Test public void usesLatestNonUsbVolumeAndPausedKeyChanges() {
        changed(5); plug(); assertEquals(max-1,volume());
        changed(6); assertEquals(6,LiftService.state.tick());
        unplug(); assertEquals(5,volume());
    }
    @Test public void staleRouteAtRemovalGetsOneBoundedRecheck() {
        plug(); sim.removeOutputDevice(dac,true); advance(100);
        assertEquals(max-1,volume()); route(speaker); advance(500); assertEquals(3,volume());
        volume(5); advance(60000); assertEquals(5,volume());
    }
    @Test public void leaveAndroidsOwnRestoredVolumeAlone() {
        plug(); volume(2); unplug(); assertEquals(2,volume());
    }
    @Test public void noPresetLeavesVolumeAlone() {
        prefs.edit().remove("dacStep").apply(); plug(); assertEquals(3,volume());
        volume(8); unplug(); assertEquals(8,volume());
    }
    @Test public void bluetoothIsNotTheOriginalSpeaker() {
        plug(); var bt=MonitorTest.device(TYPE_BLUETOOTH_A2DP);
        sim.addOutputDevice(bt,false); route(bt); sim.removeOutputDevice(dac,true); advance(650);
        assertEquals(max-1,volume());
    }
    @Test public void captureNewOutputBeforeUsbEvenWithoutVolumeKey() {
        var bt=MonitorTest.device(TYPE_BLUETOOTH_A2DP);
        route(bt); volume(5); sim.addOutputDevice(bt,true); advance(600);
        plug(); assertEquals(max-1,volume());
        route(bt); sim.removeOutputDevice(dac,true); advance(600); assertEquals(5,volume());
    }
    @Test public void hardwareMuteIsNotOverriddenByRecall() {
        audio.adjustStreamVolume(STREAM_MUSIC,AudioManager.ADJUST_MUTE,0);
        assertTrue(audio.isStreamMute(STREAM_MUSIC));
        plug(); assertTrue(audio.isStreamMute(STREAM_MUSIC));
        audio.adjustStreamVolume(STREAM_MUSIC,AudioManager.ADJUST_UNMUTE,0);
        assertEquals(3,volume());
    }
    @Test public void invalidPresetDoesNotRaiseVolume() {
        prefs.edit().putInt("dacStep",max+1).apply(); plug(); assertEquals(3,volume());
    }
    @Test public void conflictingPlayerBlocksRestore() {
        prefs.edit().putInt("dacStep",1).apply(); plug(); assertEquals(1,volume());
        sim.setActivePlaybackConfigurationsFor(List.of(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM).build()));
        unplug(); assertEquals(1,volume());
    }
    @Test public void startAlreadyConnectedLearnsFirstReturnForNextSession() {
        controller.destroy();
        controller=Robolectric.buildService(LiftService.class).create(); service=controller.get();
        audio=service.getSystemService(AudioManager.class); sim=shadowOf(audio);
        sim.setOutputDevices(List.of(dac,speaker)); route(dac); volume(6);
        service.onStartCommand(new Intent(),0,1); advance(600);
        assertEquals(max-1,volume()); volume(4); unplug(); assertEquals(4,volume());
        plug(); assertEquals(max-1,volume()); unplug(); assertEquals(4,volume());
    }
    @Test public void notSelectedMixedOrExcludedNeverGetsPreset() {
        sim.addOutputDevice(dac,true); advance(550); assertEquals(3,volume());
        route(speaker,dac); sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA),true); advance(550);
        assertEquals(3,volume()); unplug();
        prefs.edit().putBoolean("skipHeadsets",true).apply(); dac=MonitorTest.device(TYPE_USB_HEADSET);
        plug(); assertEquals(3,volume());
    }
    @Test public void noApplyDuringCallOrConflictingPlayer() {
        audio.setMode(AudioManager.MODE_IN_COMMUNICATION); plug(); assertEquals(3,volume());
        audio.setMode(AudioManager.MODE_NORMAL);
        sim.setActivePlaybackConfigurationsFor(List.of(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()),true);
        advance(550); assertEquals(3,volume());
    }
    @Test public void returnWithoutUnplugAndReselect() {
        sim.setIsMusicActive(true); sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA));
        plug(); assertEquals(Curve.mb(max-1,max,9),LiftService.state.gain());
        route(speaker); advance(200); assertEquals(3,volume()); assertEquals(0,LiftService.state.gain());
        route(dac); advance(5200); assertEquals(max-1,volume());
    }
    @Test public void appliesOnceEvenPausedAndRestoresOnUnplug() {
        plug(); assertEquals(max-1,volume());
        volume(7); sim.setIsMusicActive(true); sim.setActivePlaybackConfigurationsFor(List.of(Monitor.MEDIA),true);
        advance(900); assertEquals("Do not fight hardware keys",7,volume());
        unplug(); assertEquals(3,volume());
        plug(); assertEquals(max-1,volume());
    }
}
