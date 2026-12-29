package moe.derp.daclift;

import android.app.*;
import android.content.*;
import android.hardware.usb.UsbManager;
import android.media.*;
import android.widget.*;
import java.util.List;
import com.google.common.collect.ImmutableList;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static android.media.AudioDeviceInfo.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static moe.derp.daclift.PipelineTest.advance;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, shadows={IdleTest.CountingAudio.class, PipelineTest.Engine.class})
public class DemandTest {
    Application app;
    SharedPreferences prefs;
    AudioManager audio;
    IdleTest.CountingAudio sim;
    AudioDeviceInfo dac, speaker;
    NotificationManager notes;
    @Before public void setup() {
        app=RuntimeEnvironment.getApplication(); prefs=app.getSharedPreferences("lift",0);
        audio=app.getSystemService(AudioManager.class); sim=(IdleTest.CountingAudio)shadowOf(audio);
        notes=app.getSystemService(NotificationManager.class);
        dac=MonitorTest.device(TYPE_USB_DEVICE); speaker=MonitorTest.device(TYPE_BUILTIN_SPEAKER);
        sim.setOutputDevices(List.of(speaker)); route(speaker);
        prefs.edit().putBoolean("armed",true).apply();
    }
    void route(AudioDeviceInfo device) { sim.setAudioDevicesForAttributes(Monitor.MEDIA, ImmutableList.of(device)); }
    void attach() { new Boot().onReceive(app,new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED)); }
    Intent next() { return shadowOf(app).getNextStartedService(); }
    @Test public void manifestWakesOnlyArmedAndEligible() {
        var intent=new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED).setPackage(app.getPackageName());
        var receivers=app.getPackageManager().queryBroadcastReceivers(intent,0);
        assertEquals(1,receivers.size()); assertFalse(receivers.get(0).activityInfo.exported);
        sim.addOutputDevice(MonitorTest.device(TYPE_USB_HEADSET),false);
        attach(); advance(4000); assertNull(next());
        prefs.edit().putBoolean("skipHeadsets",false).apply(); attach(); assertNotNull(next());
        LiftService.disarm(app); attach(); advance(4000); assertNull(next());
    }
    @Test public void portAppearsAfterBroadcastThenUnplugStopsButLeavesArmed() {
        attach(); advance(100); assertNull(next());
        sim.addOutputDevice(dac,false); route(dac); advance(3500);
        Intent wake=next(); assertNotNull(wake); assertNull(next());
        var service=Robolectric.buildService(LiftService.class).create();
        service.get().onStartCommand(wake,0,1); advance(600);
        assertTrue(LiftService.state.adjustable()); assertEquals(1,notes.getActiveNotifications().length);
        int reads=sim.reads; advance(60000); assertEquals(reads,sim.reads);
        route(speaker); sim.removeOutputDevice(dac,true); advance(650);
        assertNull(LiftService.state); assertTrue(shadowOf(service.get()).isStoppedBySelf());
        assertEquals(0,notes.getActiveNotifications().length); assertEquals(0,sim.subscriptions);
        assertTrue(prefs.getBoolean("armed",false)); service.destroy();
        reads=sim.reads; advance(600000); assertEquals(reads,sim.reads);
        sim.addOutputDevice(dac,false); attach(); assertNotNull(next());
    }
    @Test public void blockedStartupOffersTapAndCancelsOnDetach() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        sim.addOutputDevice(dac,false);
        Context blocked=new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public ComponentName startForegroundService(Intent intent) { throw new IllegalStateException("blocked"); }
        };
        new Boot().onReceive(blocked,new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED));
        assertTrue(prefs.getBoolean("armed",false)); assertNull(next());
        assertEquals(1,notes.getActiveNotifications().length);
        var tap=notes.getActiveNotifications()[0].getNotification().contentIntent;
        assertEquals(MainActivity.class.getName(),shadowOf(tap).getSavedIntent().getComponent().getClassName());
        sim.removeOutputDevice(dac,false);
        new Boot().onReceive(app,new Intent(UsbManager.ACTION_USB_DEVICE_DETACHED)); advance(1000);
        assertEquals(0,notes.getActiveNotifications().length);
    }
    @Test public void manualStopWinsOverDelayedProbeAndQueuedStart() {
        attach(); advance(100); LiftService.disarm(app);
        sim.addOutputDevice(dac,false); advance(4000); assertNull(next());
        prefs.edit().putBoolean("armed",true).apply(); attach(); Intent queued=next(); assertNotNull(queued);
        LiftService.disarm(app);
        var s=Robolectric.buildService(LiftService.class).create();
        assertEquals(Service.START_NOT_STICKY,s.get().onStartCommand(queued,0,1));
        assertStaleWakeClosed(s.get()); s.destroy();
    }
    private void assertStaleWakeClosed(LiftService service) {
        assertEquals("Promote the queued foreground start even if stale",1,shadowOf(service).getLastForegroundNotificationId());
        assertTrue(shadowOf(service).isForegroundStopped());
        assertTrue(shadowOf(service).isStoppedBySelf());
        assertEquals(0,notes.getActiveNotifications().length);
        assertNull(LiftService.state); assertNull(LiftService.dashboard);
        assertEquals(0,sim.subscriptions); assertTrue(ShadowAudioEffect.getAudioEffects().isEmpty());
    }
    @Test public void dashboardCanArmSleepSwitchModesAndStop() {
        prefs.edit().clear().putBoolean("asked",true).apply();
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        Button control=a.findViewById(R.id.toggle); control.performClick();
        assertTrue(prefs.getBoolean("armed",false)); assertNull(next());
        assertEquals("Stop monitoring",control.getText().toString());
        assertTrue(prefs.getBoolean("batteryHint",false));
        Intent request=shadowOf(app).getNextStartedActivity();
        assertNotNull("Ask Android directly on first arm",request);
        assertEquals(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,request.getAction());
        assertEquals("package:"+app.getPackageName(),request.getDataString());
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
        c.recreate(); a=c.get();
        Switch mode=a.getWindow().getDecorView().findViewWithTag("onDemand"); assertTrue(mode.isChecked());
        mode.performClick(); assertFalse(prefs.getBoolean("onDemand",true));
        Intent start=next(); assertNotNull(start);
        var s=Robolectric.buildService(LiftService.class).create(); s.get().onStartCommand(start,0,1); advance(700);
        assertNotNull(LiftService.state); mode.performClick(); advance(700); assertNull(LiftService.state);
        assertNull("No second prompt after dismissal or mode switch",shadowOf(app).getNextStartedActivity());
        a.findViewById(R.id.toggle).performClick(); assertFalse(prefs.getBoolean("armed",true));
        s.destroy(); c.pause().stop().destroy();
    }
    @Test public void topWarningAlsoAllowsManualRequestInPersistentMode() {
        prefs.edit().clear().putBoolean("onDemand",false).apply();
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        var banner=exemptionWarning(a);
        var page=(android.view.ViewGroup)((ScrollView)a.findViewById(R.id.page)).getChildAt(0);
        assertSame(page.getChildAt(1),banner);
        assertEquals(android.view.View.VISIBLE,banner.getVisibility());
        assertTrue(banner.isClickable()); assertFalse(banner instanceof Button);
        assertNull(shadowOf(app).getNextStartedActivity());
        banner.performClick();
        assertEquals(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                shadowOf(app).getNextStartedActivity().getAction());
        c.pause().stop().destroy();
    }
    private android.view.View exemptionWarning(MainActivity a) {
        android.view.View b=a.getWindow().getDecorView().findViewWithTag("battery");
        assertNotNull(b); return b;
    }
    @Test public void existingExemptionIsRespectedAndRecheckedAfterRevocation() {
        prefs.edit().putBoolean("asked",true).apply();
        var power=shadowOf(app.getSystemService(android.os.PowerManager.class));
        power.setIgnoringBatteryOptimizations(app.getPackageName(),true);
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        var b=exemptionWarning(c.get());
        assertEquals(android.view.View.GONE,b.getVisibility());
        assertNull(shadowOf(app).getNextStartedActivity());
        c.pause(); power.setIgnoringBatteryOptimizations(app.getPackageName(),false); c.resume();
        assertNull("Resume alone must not prompt",shadowOf(app).getNextStartedActivity());
        assertEquals(android.view.View.VISIBLE,b.getVisibility());
        c.pause().stop().destroy();
    }
    @Test public void oldHintAllowsManualRetryAndGrantHidesWarning() {
        prefs.edit().putBoolean("asked",true).putBoolean("batteryHint",true).apply();
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        assertNull(shadowOf(app).getNextStartedActivity());
        var b=exemptionWarning(c.get()); b.performClick();
        assertEquals(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                shadowOf(app).getNextStartedActivity().getAction());
        c.pause().resume(); assertNull(shadowOf(app).getNextStartedActivity());
        assertEquals(android.view.View.VISIBLE,b.getVisibility());
        b.performClick(); assertNotNull(shadowOf(app).getNextStartedActivity()); c.pause();
        shadowOf(app.getSystemService(android.os.PowerManager.class)).setIgnoringBatteryOptimizations(app.getPackageName(),true);
        c.resume(); assertEquals(android.view.View.GONE,b.getVisibility());
        assertTrue(prefs.getBoolean("armed",false)); assertNull(next());
        c.pause().stop().destroy();
    }
    @Test public void firstArmWaitsForNotificationResultAndForeground() {
        prefs.edit().clear().apply();
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        a.findViewById(R.id.toggle).performClick();
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS",shadowOf(app).getNextStartedActivity().getAction());
        assertNull(shadowOf(app).getNextStartedActivity());
        c.pause(); a.onRequestPermissionsResult(1,new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
        assertNull(shadowOf(app).getNextStartedActivity());
        c.resume(); assertEquals(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                shadowOf(app).getNextStartedActivity().getAction());
        c.pause().resume(); assertNull(shadowOf(app).getNextStartedActivity());
        c.pause().stop().destroy();
    }
    @Test public void unsupportedRequestOffersSettingsWithoutSendingUserAway() {
        prefs.edit().clear().putBoolean("asked",true).apply();
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        shadowOf(app).checkActivities(true);
        try {
            c.get().findViewById(R.id.toggle).performClick();
            var dialog=ShadowAlertDialog.getLatestAlertDialog(); assertNotNull(dialog);
            assertNull(shadowOf(app).getNextStartedActivity());
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick(); advance(100);
            assertNull(shadowOf(app).getNextStartedActivity()); assertTrue(prefs.getBoolean("armed",false));
        } finally { shadowOf(app).checkActivities(false); c.pause().stop().destroy(); }
    }
    @Test public void earlyWakeRestoresKnownSpeakerThenStopsAfterDelayedReturn() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,3,0);
        prefs.edit().putInt(VolumeSession.STEP,7).apply();
        sim.addOutputDevice(dac,false); attach();
        var c=Robolectric.buildService(LiftService.class).create();
        c.get().onStartCommand(next(),0,1); route(dac); advance(600);
        assertEquals(7,audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        sim.removeOutputDevice(dac,true); advance(100); route(speaker); advance(500);
        assertEquals(3,audio.getStreamVolume(AudioManager.STREAM_MUSIC)); assertNull(LiftService.state); c.destroy();
    }
    @Test public void unknownPreviousVolumeAndRapidReplug() {
        prefs.edit().putInt(VolumeSession.STEP,7).apply();
        sim.addOutputDevice(dac,false); route(dac); attach();
        var c=Robolectric.buildService(LiftService.class).create();
        c.get().onStartCommand(next(),0,1); advance(600); assertTrue(LiftService.state.adjustable());
        route(speaker); sim.removeOutputDevice(dac,true); advance(200);
        assertEquals(7,audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        route(dac); sim.addOutputDevice(dac,true); advance(700);
        assertTrue(LiftService.state.adjustable()); assertEquals(1,sim.subscriptions);
        route(speaker); sim.removeOutputDevice(dac,true); advance(650); assertNull(LiftService.state); c.destroy();
    }
    @Test public void noResumeAcrossBootButManualArmingSurvivesLateBoot() {
        var cr=app.getContentResolver();
        android.provider.Settings.Global.putInt(cr,"boot_count",5);
        prefs.edit().putBoolean("resume",false).putInt("armedBoot",4).apply();
        sim.addOutputDevice(dac,false); attach(); assertNull(next()); assertFalse(prefs.getBoolean("armed",true));
        prefs.edit().putBoolean("armed",true).putInt("armedBoot",5).apply();
        new Boot().onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertTrue(prefs.getBoolean("armed",false)); attach(); assertNotNull(next());
    }
    @Test public void staleStartupAndStickyRestartLeaveNoService() {
        sim.addOutputDevice(dac,false); attach(); var wake=next(); assertNotNull(wake);
        sim.removeOutputDevice(dac,false);
        var c=Robolectric.buildService(LiftService.class).create();
        assertEquals(Service.START_NOT_STICKY,c.get().onStartCommand(wake,0,1));
        assertStaleWakeClosed(c.get());
        assertEquals(Service.START_NOT_STICKY,c.get().onStartCommand(null,0,2));
        assertNull(LiftService.state); assertTrue(prefs.getBoolean("armed",false)); c.destroy();
    }
    @Test public void noPermissionDoesNotDisarmOrLeaveNotification() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        sim.addOutputDevice(dac,false);
        Context blocked=new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public ComponentName startForegroundService(Intent intent) { throw new SecurityException("blocked"); }
        };
        new Boot().onReceive(blocked,new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED));
        assertEquals(0,notes.getActiveNotifications().length); assertTrue(prefs.getBoolean("armed",false));
        var c=Robolectric.buildActivity(MainActivity.class).setup(); assertNotNull(next()); c.pause().stop().destroy();
    }
    @Test public void bootDoesNotStartWithoutOutput() {
        new Boot().onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED)); advance(4000);
        assertNull(next()); assertTrue(prefs.getBoolean("armed",false));
        sim.addOutputDevice(dac,false);
        new Boot().onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED)); assertNotNull(next());
    }
}
