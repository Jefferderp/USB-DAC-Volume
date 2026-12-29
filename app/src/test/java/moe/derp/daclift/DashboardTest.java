package moe.derp.daclift;

import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DashboardTest {
    private static View tagged(MainActivity a, String tag) {
        View v=a.getWindow().getDecorView().findViewWithTag(tag);
        assertNotNull(tag,v); return v;
    }
    @Test public void adaptiveAudioIcon() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        var icon=(android.graphics.drawable.AdaptiveIconDrawable)app.getDrawable(R.mipmap.ic_launcher);
        assertNotNull(icon.getMonochrome());
        Bitmap b=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,256,256); icon.draw(new Canvas(b));
        File dir=new File("build/dashboard"); dir.mkdirs();
        try(var out=new FileOutputStream(new File(dir,"icon.png"))) { b.compress(Bitmap.CompressFormat.PNG,100,out); }
        assertEquals("USB DAC Volume",app.getString(R.string.app_name));
    }
    @Test public void dashboardReceivesStartAndStopWithoutTimer() {
        var c=Robolectric.buildActivity(MainActivity.class).setup();
        Button button=c.get().findViewById(R.id.toggle);
        c.get().getSharedPreferences("lift",0).edit().putBoolean("onDemand",false).apply();
        var svc=Robolectric.buildService(LiftService.class).create();
        svc.get().onStartCommand(new android.content.Intent(),0,1);
        assertEquals("Stop monitoring",button.getText().toString());
        svc.get().onStartCommand(new android.content.Intent(LiftService.STOP),0,2);
        svc.destroy();
        assertEquals("Start monitoring",button.getText().toString());
        c.pause().stop().destroy();
    }
    @Test public void dragStartTo67AndReopenWithoutChangingPresetOrPeak() {
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("lift",0);
        prefs.edit().putInt("peak",6).putInt(VolumeSession.STEP,7).apply();
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(320));
        SeekBar bar=(SeekBar)tagged(a,"boostStart");
        assertTrue(bar.isEnabled()); assertEquals(50,bar.getProgress());
        assertEquals(0,bar.getMin()); assertEquals(99,bar.getMax());
        assertFalse(tagged(a,"dacVolume").isEnabled());
        int left=bar.getPaddingLeft(), width=bar.getWidth()-left-bar.getPaddingRight();
        assertTrue(width>99); assertTrue(bar.getHeight()>=80*a.getResources().getDisplayMetrics().density);
        long now=android.os.SystemClock.uptimeMillis();
        for (int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}) {
            float x=left+width*(action==MotionEvent.ACTION_DOWN?50f:67f)/100f;
            MotionEvent e=MotionEvent.obtain(now,now+action,action,x,bar.getHeight()-38*a.getResources().getDisplayMetrics().density,0);
            assertTrue(bar.dispatchTouchEvent(e)); e.recycle();
        }
        assertEquals(67,bar.getProgress());
        assertEquals(67,prefs.getInt("boostStart",-1));
        assertEquals(6,prefs.getInt("peak",-1)); assertEquals(7,prefs.getInt(VolumeSession.STEP,-1));
        c.pause().stop().destroy();
        c=Robolectric.buildActivity(MainActivity.class).setup(); a=c.get();
        assertEquals(67,((SeekBar)tagged(a,"boostStart")).getProgress());
        LiftService.publish(new Monitor.State("USB audio · Below threshold",0,10,15,true));
        assertTrue(((TextView)tagged(a,"threshold")).getText().toString().contains("11"));
        ((SeekBar)tagged(a,"boostStart")).setProgress(50);
        assertTrue(((TextView)tagged(a,"threshold")).getText().toString().contains("8"));
        c.pause().stop().destroy(); LiftService.publish(null);
    }
    private boolean touch(View g,int action,float percent) {
        float x=g.getPaddingLeft()+(g.getWidth()-g.getPaddingLeft()-g.getPaddingRight())*percent/100f;
        float y=g.getHeight()-38*g.getResources().getDisplayMetrics().density;
        MotionEvent e=MotionEvent.obtain(0,10,action,x,y,0);
        try { return g.dispatchTouchEvent(e); } finally { e.recycle(); }
    }
    @Test public void chartRequiresHandleAndClampsAtBothEnds() {
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        SeekBar g=(SeekBar)tagged(a,"boostStart");
        assertFalse(touch(g,MotionEvent.ACTION_DOWN,10)); assertEquals(50,g.getProgress());
        for(int edge:new int[]{0,99,67,50}) {
            assertTrue(touch(g,MotionEvent.ACTION_DOWN,g.getProgress()));
            float x=edge==0?-12:edge==99?110:edge;
            assertTrue(touch(g,MotionEvent.ACTION_MOVE,x)); assertEquals(edge,g.getProgress());
            assertTrue(touch(g,MotionEvent.ACTION_UP,x)); assertFalse(g.isPressed());
            assertEquals(edge,a.getSharedPreferences("lift",0).getInt("boostStart",-1));
        }
        assertTrue(touch(g,MotionEvent.ACTION_DOWN,51));
        assertTrue(touch(g,MotionEvent.ACTION_CANCEL,10)); assertFalse(g.isPressed());
        assertEquals(50,g.getProgress()); c.pause().stop().destroy();
    }
    @Test @Config(qualifiers="w360dp-h800dp-port-notnight-xhdpi")
    public void scrollContainerLetsHandleTrackThroughVerticalDrift() {
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        SeekBar g=(SeekBar)tagged(a,"boostStart"); ScrollView page=a.findViewById(R.id.page);
        Rect chart=new Rect(); g.getDrawingRect(chart); page.offsetDescendantRectToMyCoords(g,chart);
        float density=g.getResources().getDisplayMetrics().density;
        assertTrue(chart.bottom<=page.getHeight());
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}) {
            float x=chart.left+g.getPaddingLeft()+(chart.width()-g.getPaddingLeft()-g.getPaddingRight())*(action==0?.50f:.67f);
            float y=chart.bottom-(action==0?38:70)*density;
            MotionEvent e=MotionEvent.obtain(0,10,action,x,y,0);
            assertTrue(page.dispatchTouchEvent(e)); e.recycle();
        }
        assertEquals(0,page.getScrollY()); assertEquals(67,g.getProgress());
        c.pause().stop().destroy();
    }
    @Test public void chartSupportsOnePercentAndAccessibility() {
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        SeekBar g=(SeekBar)tagged(a,"boostStart");
        var args=new android.os.Bundle();
        args.putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,67f);
        assertTrue(g.performAccessibilityAction(android.R.id.accessibilityActionSetProgress,args));
        assertEquals(67,g.getProgress()); assertEquals("67%",g.getStateDescription().toString());
        tagged(a,"startMinus").performClick(); assertEquals(66,g.getProgress());
        tagged(a,"startPlus").performClick(); assertEquals(67,g.getProgress());
        c.pause().stop().destroy();
    }
    @Test public void savesOptionsAndStopsPersistently() {
        var c=Robolectric.buildActivity(MainActivity.class).setup(); var a=c.get();
        for(String tag:new String[]{"skipHeadsets","resume"}) {
            CompoundButton check=(CompoundButton)tagged(a,tag);
            assertTrue(check.isChecked()); check.performClick();
        }
        c.recreate(); a=c.get();
        for(String tag:new String[]{"skipHeadsets","resume"}) assertFalse(((CompoundButton)tagged(a,tag)).isChecked());
        var svc=Robolectric.buildService(LiftService.class).create();
        svc.get().onStartCommand(new android.content.Intent(),0,1);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(550));
        a.findViewById(R.id.toggle).performClick();
        assertFalse(a.getSharedPreferences("lift",0).getBoolean("armed",true));
        svc.destroy(); c.pause().stop().destroy();
    }
    @Test @Config(qualifiers="w360dp-h800dp-port-notnight-xhdpi") public void portraitLight() throws Exception { layout("light",false); }
    @Test @Config(qualifiers="w780dp-h360dp-land-night-xhdpi") public void landscapeDark() throws Exception { layout("land",true); }
    @Test @Config(qualifiers="w320dp-h600dp-port-night-xhdpi",fontScale=1.5f) public void largeFont() throws Exception { layout("large",false); }
    private void layout(String name,boolean wide) throws Exception {
        var app=RuntimeEnvironment.getApplication();
        boolean exempt=!name.equals("light");
        shadowOf(app.getSystemService(android.os.PowerManager.class)).setIgnoringBatteryOptimizations(app.getPackageName(),exempt);
        var c=Robolectric.buildActivity(MainActivity.class).setup(); MainActivity a=c.get();
        View root=a.findViewById(android.R.id.content);
        var dm=a.getResources().getDisplayMetrics();
        LiftService.publish(new Monitor.State("USB audio · Boosting",660,13,15,true));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(320));
        int w=dm.widthPixels,h=dm.heightPixels;
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root.layout(0,0,w,h);
        assertEquals("USB DAC Volume",a.getApplicationInfo().loadLabel(a.getPackageManager()).toString());
        assertEquals("USB DAC Volume",((TextView)tagged(a,"title")).getText().toString());
        assertTrue(((TextView)tagged(a,"threshold")).getText().toString().contains("8"));
        assertTrue(((TextView)tagged(a,"target")).getText().toString().contains("6.60"));
        View toggle=a.findViewById(R.id.toggle); Rect rect=new Rect(); toggle.getDrawingRect(rect);
        ((ViewGroup)root).offsetDescendantRectToMyCoords(toggle,rect);
        View banner=tagged(a,"battery");
        assertEquals(exempt?View.GONE:View.VISIBLE,banner.getVisibility());
        if(!exempt) {
            Rect warning=new Rect(); banner.getDrawingRect(warning);
            ((ViewGroup)root).offsetDescendantRectToMyCoords(banner,warning);
            assertTrue(warning.top>=0 && warning.bottom<rect.top && warning.width()>=w-34*dm.density);
        }
        assertTrue(rect.toString(),rect.top>=0 && rect.bottom<=h && rect.height()>=48*dm.density);
        assertEquals(wide,tagged(a,"settings").getLeft()>tagged(a,"live").getLeft());
        View dac=tagged(a,"dacVolume"); assertTrue(dac instanceof SeekBar);
        assertTrue(dac.isEnabled()); assertEquals(15,((SeekBar)dac).getMax());
        assertEquals(13,((SeekBar)dac).getProgress());
        int[] top=new int[2], bottom=new int[2];
        a.findViewById(R.id.peak).getLocationOnScreen(top); dac.getLocationOnScreen(bottom);
        View start=tagged(a,"boostStart"); int[] middle=new int[2]; start.getLocationOnScreen(middle);
        assertTrue(top[1]<bottom[1]);
        assertSame(tagged(a,"live"),start.getParent().getParent());
        assertTrue(wide ? middle[0]<top[0] : middle[1]<top[1]);
        assertTrue(((TextView)tagged(a,"startLabel")).getText().toString().contains("50%"));
        assertTrue(((TextView)tagged(a,"startLabel")).getLineCount()<=2);
        assertTrue(start.getHeight()>=48*dm.density);
        assertTrue(dac.getHeight()>=48*dm.density);
        verify(root);
        if(wide) {
            View live=tagged(a,"live"); live.getDrawingRect(rect);
            ((ViewGroup)root).offsetDescendantRectToMyCoords(live,rect);
            assertTrue("Graph must fit in 360dp landscape: "+rect,rect.bottom<=h);
        }
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); root.draw(new Canvas(b));
        File dir=new File("build/dashboard"); dir.mkdirs();
        try(var stream=new FileOutputStream(new File(dir,name+".png"))) { assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,stream)); }
        ScrollView scroll=a.findViewById(R.id.page);
        scroll.scrollTo(0,scroll.getChildAt(0).getHeight());
        View end=tagged(a,"skipHeadsets"); end.getDrawingRect(rect);
        ((ViewGroup)root).offsetDescendantRectToMyCoords(end,rect);
        assertTrue("Headset control reachable: "+rect,rect.bottom<=h && rect.top>=0);
        c.pause().stop().destroy(); LiftService.publish(null);
        assertTrue(LiftService.observers.isEmpty());
    }
    private void verify(View view) {
        if(view.getVisibility()!=View.VISIBLE) return;
        if (view instanceof TextView t && t.getVisibility()==View.VISIBLE && t.getText().length()>0) {
            var layout=t.getLayout(); assertNotNull(t.getText().toString(),layout);
            assertTrue(t.getText().toString(),layout.getHeight()<=t.getHeight()-t.getPaddingTop()-t.getPaddingBottom()+1);
            for(int i=0;i<layout.getLineCount();i++) assertEquals(t.getText().toString(),0,layout.getEllipsisCount(i));
        }
        if(view instanceof ViewGroup g) for(int i=0;i<g.getChildCount();i++) verify(g.getChildAt(i));
    }
}
