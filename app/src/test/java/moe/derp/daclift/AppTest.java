package moe.derp.daclift;

import android.content.*;
import android.widget.*;
import android.media.AudioManager;
import android.os.Looper;
import android.app.NotificationManager;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk = {34,35})
public class AppTest {
    @Before public void useCompatibilityMode() {
        RuntimeEnvironment.getApplication().getSharedPreferences("lift",0).edit().putBoolean("onDemand",false).apply();
    }
    @Test public void startsOffStoresPeakAndRequestsForegroundService() {
        var controller = Robolectric.buildActivity(MainActivity.class).setup();
        var activity = controller.get();
        assertEquals(AudioManager.STREAM_MUSIC,activity.getVolumeControlStream());
        assertNull(LiftService.state);
        SeekBar peak = activity.findViewById(R.id.peak);
        assertEquals(9,peak.getProgress());
        peak.setProgress(4);
        controller.recreate();
        activity=controller.get();
        assertEquals(4,((SeekBar)activity.findViewById(R.id.peak)).getProgress());
        activity.findViewById(R.id.toggle).performClick();
        Intent intent = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
        assertEquals(LiftService.class.getName(),intent.getComponent().getClassName());
        controller.pause().stop().destroy();
    }
    @Test public void resumeDefaultsOnOnlyWhenPreviouslyArmed() {
        var app=RuntimeEnvironment.getApplication();
        var boot=new Intent(Intent.ACTION_BOOT_COMPLETED);
        new Boot().onReceive(app,boot);
        assertNull(shadowOf(app).getNextStartedService());
        app.getSharedPreferences("lift",0).edit().putBoolean("armed",true).apply();
        new Boot().onReceive(app,boot);
        var restore=shadowOf(app).getNextStartedService();
        assertNotNull(restore);
        assertEquals(LiftService.RESTORE,restore.getAction());
        var c=Robolectric.buildService(LiftService.class).create();
        assertEquals(android.app.Service.START_STICKY,c.get().onStartCommand(restore,0,1));
        c.destroy();
    }
    @Test public void bootRequiresResumeAndPreviousRun() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        var prefs=app.getSharedPreferences("lift",0);
        var boot=new Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(app.getPackageName());
        var receivers=app.getPackageManager().queryBroadcastReceivers(boot,0);
        assertEquals("boot receiver",1,receivers.size());
        var receiver=(BroadcastReceiver)Class.forName(receivers.get(0).activityInfo.name).getConstructor().newInstance();
        for(boolean resume:new boolean[]{false,true}) for(boolean armed:new boolean[]{false,true}) {
            prefs.edit().putBoolean("resume",resume).putBoolean("armed",armed).apply();
            receiver.onReceive(app,boot);
            assertEquals(resume && armed,shadowOf(app).getNextStartedService()!=null);
        }
        receiver.onReceive(app,new Intent("unexpected")); assertNull(shadowOf(app).getNextStartedService());
    }
    @Test public void skippedBootCannotRearmOnNextBoot() {
        var app=RuntimeEnvironment.getApplication();
        var prefs=app.getSharedPreferences("lift",0);
        prefs.edit().putBoolean("armed",true).putBoolean("resume",false).apply();
        new Boot().onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        prefs.edit().putBoolean("resume",true).apply();
        new Boot().onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertNull("No explicit start between boots",shadowOf(app).getNextStartedService());
    }
    @Test public void lateBootCannotDisarmRunningService() {
        var app=RuntimeEnvironment.getApplication();
        var svc=Robolectric.buildService(LiftService.class).create();
        svc.get().onStartCommand(new Intent(),0,1);
        new Boot().onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertTrue(app.getSharedPreferences("lift",0).getBoolean("armed",false));
        svc.destroy();
    }
    @Test public void stickyRestartHonorsStop() {
        var c=Robolectric.buildService(LiftService.class).create();
        var s=c.get();
        assertEquals(android.app.Service.START_NOT_STICKY,s.onStartCommand(null,0,1));
        assertEquals(android.app.Service.START_STICKY,s.onStartCommand(new Intent(s,LiftService.class),0,2));
        c.destroy();
        c=Robolectric.buildService(LiftService.class).create(); s=c.get();
        assertEquals(android.app.Service.START_STICKY,s.onStartCommand(null,0,3));
        assertNotNull(LiftService.state);
        s.onStartCommand(new Intent(LiftService.STOP),0,4);
        assertEquals(android.app.Service.START_NOT_STICKY,s.onStartCommand(null,0,5));
        assertNull(LiftService.state); c.destroy();
    }
    @Test public void serviceWaitsForUsbAndStops() {
        var controller = Robolectric.buildService(LiftService.class).create();
        LiftService service = controller.get();
        service.onStartCommand(new Intent(service,LiftService.class),0,1);
        // Initial device enumeration starts the half-second route settling window.
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(550));
        assertEquals(0,LiftService.state.gain());
        assertTrue(LiftService.state.message().contains("Waiting for USB"));
        var notes = service.getSystemService(NotificationManager.class).getActiveNotifications();
        assertEquals(1,notes.length);
        assertEquals("USB DAC Volume",notes[0].getNotification().extras.getCharSequence(android.app.Notification.EXTRA_TITLE));
        assertEquals("Stop",notes[0].getNotification().actions[0].title.toString());
        service.onStartCommand(new Intent(LiftService.STOP),0,2);
        assertNull(LiftService.state);
        controller.destroy();
    }
}
