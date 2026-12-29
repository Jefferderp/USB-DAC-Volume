package moe.derp.daclift;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.AudioManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.Locale;


@SuppressLint("SetTextI18n")
public final class MainActivity extends Activity {
    private int ink, subtle, accent, card, tinted;
    private boolean wide;
    private SharedPreferences prefs;
    private TextView status, target, volume, threshold, startLabel, ceiling;
    private Button toggle;
    private LinearLayout battery;
    private TextView modeHint;
    private boolean asking, blocked, resumed, batteryPending;
    private SeekBar dac;
    private TextView dacLevel, dacHint;
    private Button clearDac;
    private Graph graph;
    private final Runnable refresh=this::render;
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private GradientDrawable box(int color, int radius) {
        GradientDrawable bg=new GradientDrawable(); bg.setColor(color); bg.setCornerRadius(dp(radius)); return bg;
    }
    private LinearLayout column() {
        LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l;
    }
    private LinearLayout row() {
        LinearLayout r=new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); return r;
    }
    private TextView text(LinearLayout parent,String value,int size,int color,int top) {
        TextView t=new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(0,dp(top),0,0); t.setIncludeFontPadding(false);
        if(size>=16) t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        parent.addView(t,-1,-2); return t;
    }
    private LinearLayout panel(LinearLayout parent,int color) {
        LinearLayout p=column(); p.setPadding(dp(18),dp(wide?9:16),dp(18),dp(wide?9:16)); p.setBackground(box(color,24));
        parent.addView(p,-1,-2); return p;
    }
    private Button action(String label, int bg, int fg) {
        Button b=new Button(this); b.setAllCaps(false); b.setTextSize(16); b.setTextColor(fg);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(dp(50)); b.setMinimumHeight(dp(50));
        b.setSingleLine(false); b.setPadding(dp(10),dp(9),dp(10),dp(9));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf((fg&0xffffff)|0x32000000),box(bg,28),null));
        b.setStateListAnimator(null); b.setElevation(0); b.setText(label); return b;
    }
    private void option(LinearLayout panel,String key,String label) {
        Switch s=new Switch(this); s.setText(label); s.setTextColor(ink); s.setTextSize(16);
        s.setSingleLine(false); s.setSwitchPadding(dp(8)); s.setMinHeight(dp(54)); s.setTag(key);
        s.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{accent,subtle}));
        s.setThumbTintList(ColorStateList.valueOf(getColor(R.color.on_accent)));
        s.setChecked(prefs.getBoolean(key,true));
        s.setOnCheckedChangeListener((v,on)->{
            if ("resume".equals(key) && Boot.armed(this,prefs)) Boot.arm(this,prefs);
            prefs.edit().putBoolean(key,on).apply();
            if ("onDemand".equals(key)) batteryPending=on && prefs.getBoolean("armed",false);
            if (!"resume".equals(key)) reconcile();
        });
        panel.addView(s,-1,-2);
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b!=null) {
            asking=b.getBoolean("notificationPending");
            batteryPending=b.getBoolean("batteryPending");
        }
        prefs=getSharedPreferences("lift",MODE_PRIVATE);
        ink=getColor(R.color.ink); subtle=getColor(R.color.subtle); accent=getColor(R.color.accent);
        card=getColor(R.color.card); tinted=getColor(R.color.tinted);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll=new ScrollView(this); scroll.setId(R.id.page); scroll.setBackgroundColor(getColor(R.color.surface));
        scroll.setOnApplyWindowInsetsListener((view,insets)->{
            Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom); return insets;
        });
        var config=getResources().getConfiguration();
        wide=config.screenWidthDp>=640 && config.fontScale<=1.35f;
        LinearLayout page=column(); page.setPadding(dp(16),dp(wide?6:14),dp(16),dp(24));
        scroll.addView(page,-1,-2);
        LinearLayout header=row(); page.addView(header,-1,-2);
        ImageView icon=new ImageView(this); icon.setImageResource(R.drawable.mark); icon.setColorFilter(accent);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); header.addView(icon,dp(26),dp(26));
        TextView title=text(header,getString(R.string.app_name),22,ink,0); title.setTag("title"); title.setPadding(dp(10),0,0,0); title.setAccessibilityHeading(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        if(wide && config.fontScale<=1.3f) text(header,"USB audio only",14,subtle,0).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        addBatteryWarning(page);
        LinearLayout body=wide?row():column(); body.setGravity(Gravity.TOP); body.setPadding(0,dp(wide?6:14),0,0);
        page.addView(body,-1,-2);
        LinearLayout live=column(), settings=column(); live.setTag("live"); settings.setTag("settings");
        if(wide) {
            body.addView(live,new LinearLayout.LayoutParams(0,-2,1));
            body.addView(new Space(this),dp(14),1);
            body.addView(settings,new LinearLayout.LayoutParams(0,-2,1));
        } else {
            body.addView(live,-1,-2); body.addView(new Space(this),1,dp(12)); body.addView(settings,-1,-2);
        }
        LinearLayout hero=panel(live,tinted);
        status=text(hero,"",17,ink,0); status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        target=text(hero,"",36,accent,6); target.setTag("target");
        volume=text(hero,"",14,subtle,2);
        hero.addView(new Space(this),1,dp(wide?6:14));
        toggle=action("Start monitoring",accent,getColor(R.color.on_accent)); toggle.setId(R.id.toggle);
        toggle.setOnClickListener(v->toggleMonitoring()); hero.addView(toggle,-1,-2);
        live.addView(new Space(this),1,dp(wide?8:12));
        LinearLayout plot=panel(live,card);
        LinearLayout head=row(); plot.addView(head,-1,-2);
        LinearLayout caption=column(); head.addView(caption,new LinearLayout.LayoutParams(0,-2,1));
        startLabel=text(caption,"",17,ink,0); startLabel.setTag("startLabel");
        threshold=text(caption,"",14,subtle,2); threshold.setTag("threshold");
        graph=new Graph(this); plot.addView(graph,-1,dp(wide?80:116));
        configure(graph,"boostStart",0,Curve.MAX_START,LiftService.boostStart(this),
                "Boost starts at",value->showThreshold(LiftService.state));
        stepButton(head,graph,-1,"threshold by 1 percentage point").setTag("startMinus");
        head.addView(new Space(this),dp(6),1);
        stepButton(head,graph,1,"threshold by 1 percentage point").setTag("startPlus");
        LinearLayout controls=panel(settings,card);
        ceiling=text(controls,"",18,ink,0);
        LinearLayout adjust=row(); controls.addView(adjust,-1,-2);
        SeekBar peak=new SeekBar(this); peak.setId(R.id.peak);
        peak.setProgressBackgroundTintList(ColorStateList.valueOf(subtle));
        configure(peak,"peak",1,Curve.MAX,LiftService.peak(this),"Maximum gain in decibels",this::showPeak);
        stepButton(adjust,peak,-1,"maximum by 1 decibel");
        adjust.addView(peak,new LinearLayout.LayoutParams(0,dp(54),1));
        stepButton(adjust,peak,1,"maximum by 1 decibel");
        text(controls,"+1 to +12 dB. Start low to avoid distortion.",14,subtle,0);
        settings.addView(new Space(this),1,dp(12));
        LinearLayout level=panel(settings,card);
        dacLevel=text(level,"",18,ink,0);
        dac=new SeekBar(this); dac.setTag("dacVolume"); dac.setSaveEnabled(false);
        dac.setContentDescription("USB DAC media volume");
        dac.setProgressBackgroundTintList(ColorStateList.valueOf(subtle));
        dac.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user) {
                if (!user || !bar.isEnabled() || LiftService.dashboard==null) return;
                LiftService.dashboard.accept(value);
                render();
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        level.addView(dac,-1,dp(52));
        dacHint=text(level,"",14,subtle,0);
        clearDac=action("Forget saved volume",tinted,accent); clearDac.setTag("clearDac");
        clearDac.setOnClickListener(v->{prefs.edit().remove(VolumeSession.STEP).apply(); render();});
        LinearLayout.LayoutParams clearParams=new LinearLayout.LayoutParams(-1,-2);
        clearParams.topMargin=dp(8); level.addView(clearDac,clearParams);
        settings.addView(new Space(this),1,dp(12));
        LinearLayout opts=panel(settings,card);
        option(opts,"onDemand","On-demand monitoring");
        modeHint=text(opts,"",14,subtle,0);
        option(opts,"resume","Resume after reboot");
        text(opts,"Only if monitoring was on before restart.",14,subtle,0);
        option(opts,"skipHeadsets","Exclude USB headsets");
        text(opts,"Some car DACs also identify as headsets.",14,subtle,0);
        text(settings,"Uses Android’s USB media route. Gain is a target, not a measurement. Some players bypass effects.",14,subtle,14);
        String rev=getString(R.string.source_revision);
        text(settings,getString(R.string.app_name)+" "+getString(R.string.app_version)+"  ·  "+rev.substring(0,Math.min(8,rev.length())),12,subtle,10);
        setContentView(scroll);
    }
    private Button stepButton(LinearLayout parent, SeekBar seek, int delta, String step) {
        Button button=action(delta<0?"−":"+",tinted,accent);
        button.setContentDescription((delta<0?"Decrease ":"Increase ")+step);
        button.setOnClickListener(v->seek.incrementProgressBy(delta));
        parent.addView(button,dp(50),-2);
        return button;
    }
    private void configure(SeekBar seek,String key,int min,int max,int initial,
                           String description,java.util.function.IntConsumer display) {
        seek.setTag(key); seek.setContentDescription(description);
        seek.setSaveEnabled(false);
        seek.setMin(min); seek.setMax(max); seek.setKeyProgressIncrement(1); seek.setProgress(initial);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user) {
                display.accept(value);
                prefs.edit().putInt(key,value).apply();
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        display.accept(seek.getProgress());
    }
    private void showThreshold(Monitor.State state) {
        int max=state==null?0:state.max(), start=graph.getProgress();
        String value=start+"%";
        startLabel.setText("Boost starts at "+value);
        graph.setStateDescription(value);
        threshold.setText(max>0?"First boost: step "+Curve.firstStep(max,start)+" of "+max:"Drag the handle to adjust");
        graph.invalidate();
    }
    private void showPeak(int peak) {
        ceiling.setText("Maximum gain   +"+peak+" dB"); graph.peak=peak; graph.invalidate();
    }
    private void addBatteryWarning(LinearLayout page) {
        battery=row(); battery.setTag("battery"); battery.setFocusable(true);
        int fg=getColor(R.color.on_warning);
        battery.setBackground(new RippleDrawable(ColorStateList.valueOf((fg&0xffffff)|0x28000000),
                box(getColor(R.color.warning),18),null));
        battery.setPadding(dp(14),dp(12),dp(14),dp(12));
        ImageView alert=new ImageView(this); alert.setImageResource(android.R.drawable.ic_dialog_alert);
        alert.setColorFilter(fg); alert.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        battery.addView(alert,dp(26),dp(26));
        LinearLayout copy=column(); copy.setPadding(dp(12),0,0,0);
        battery.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        String title="Battery exemption off";
        String detail="Android may block USB auto-start. Tap to request an exemption.";
        text(copy,title,17,fg,0); text(copy,detail,14,fg,3);
        copy.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        battery.setContentDescription(title+". "+detail);
        battery.setOnClickListener(v->openBattery());
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);
        bp.topMargin=dp(wide?6:12); page.addView(battery,bp);
    }
    private boolean batteryExempt() {
        return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
    }
    private void openBattery() {
        if (!resumed || asking || isFinishing() || batteryExempt()) return;
        prefs.edit().putBoolean("batteryHint",true).apply();
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:"+getPackageName())));
        } catch (ActivityNotFoundException | SecurityException missing) {
            new android.app.AlertDialog.Builder(this).setTitle("Battery request unavailable")
                    .setMessage("This phone can’t show the request. You can choose Battery → Unrestricted in app settings.")
                    .setNegativeButton("Not now",null).setPositiveButton("App settings",(d,w)->openAppSettings()).show();
        }
    }
    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:"+getPackageName())));
        } catch (ActivityNotFoundException | SecurityException missing) {
            Toast.makeText(this,"Open Settings → Apps → "+getString(R.string.app_name)+" → Battery",Toast.LENGTH_LONG).show();
        }
    }
    private void toggleMonitoring() {
        if (prefs.getBoolean("armed",false) || LiftService.state!=null) {
            batteryPending=false; LiftService.disarm(this); render(); return;
        }
        Boot.arm(this,prefs);
        batteryPending=Boot.demand(prefs);
        reconcile();
    }
    private void requestBatteryIfPending() {
        if (!batteryPending || !resumed || asking) return;
        batteryPending=false;
        if (Boot.demand(prefs) && prefs.getBoolean("armed",false) && !prefs.getBoolean("batteryHint",false)) openBattery();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("notificationPending",asking);
        out.putBoolean("batteryPending",batteryPending);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if (code==1) { asking=false; requestBatteryIfPending(); }
    }
    private void reconcile() {
        boolean demand=Boot.demand(prefs);
        blocked=false;
        boolean exempt=batteryExempt();
        modeHint.setText(!demand ? "Persistent mode keeps a notification even when no DAC is connected."
                : exempt ? "Battery exemption active. No notification while waiting for USB audio."
                : "No notification while waiting for USB audio.");
        battery.setVisibility(exempt ? View.GONE : View.VISIBLE);
        if (Boot.armed(this,prefs)) {
            if (LiftService.state==null) {
                if (!demand || Boot.eligible(this,prefs)) {
                    blocked=!Boot.request(this,Boot.WAKE);
                    if (blocked) Toast.makeText(this,getString(R.string.monitoring_blocked,
                            getString(R.string.app_name)),Toast.LENGTH_LONG).show();
                } else Boot.clearRetry(this);
            }
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
                    && !prefs.getBoolean("asked",false)) {
                asking=true; prefs.edit().putBoolean("asked",true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},1);
            } else requestBatteryIfPending();
        }
        render();
    }
    @Override protected void onResume() {
        super.onResume(); resumed=true; LiftService.observers.add(refresh);
        if (LiftService.dashboard!=null) LiftService.dashboard.accept(-1);
        reconcile();
    }
    @Override protected void onPause() { resumed=false; LiftService.observers.remove(refresh); super.onPause(); }
    private void render() {
        Monitor.State s=LiftService.state;
        int mb=s==null?0:s.gain();
        boolean armed=prefs.getBoolean("armed",false);
        status.setText(s!=null ? s.message() : !armed ? "Monitoring off" : blocked ? "Startup blocked · Reopen to retry"
                : Boot.demand(prefs) ? "Armed · Waiting for USB audio" : "Starting monitoring…");
        target.setText(mb==0?"0 dB":String.format(Locale.getDefault(),"+%.2f dB",mb/100.0));
        boolean routed=s!=null && s.max()>0 && s.tick()>=0 && s.tick()<=s.max();
        boolean enabled=routed && s.adjustable();
        int saved=prefs.getInt(VolumeSession.STEP,-1);
        dac.setEnabled(enabled);
        if (routed) dac.setMax(s.max());
        else if (saved>=0) dac.setMax(Math.max(1,getSystemService(AudioManager.class).getStreamMaxVolume(AudioManager.STREAM_MUSIC)));
        dac.setProgress(routed?s.tick():Math.max(0,saved));
        dacLevel.setText(routed?"USB DAC volume   "+s.tick()+" / "+s.max():"USB DAC volume");
        String hint=enabled?"Move to save for all USB audio.":s==null?(armed?"Connect a USB DAC.":"Start monitoring to detect a DAC."):
                s.max()>0?s.message():"Select a USB DAC for media playback.";
        dacHint.setText(saved<0?hint:(enabled?"USB selected":"USB inactive")+"  ·  Saved: "+saved+" / "+dac.getMax());
        clearDac.setVisibility(saved<0?View.GONE:View.VISIBLE);
        volume.setText(routed?"Target gain  ·  Volume "+s.tick()+" / "+s.max():"Target gain  ·  USB audio only");
        showThreshold(s);
        graph.position=routed?(float)s.tick()/s.max():-1;
        graph.live=mb>0; graph.invalidate();
        toggle.setText(armed || s!=null ? "Stop monitoring" : "Start monitoring");
    }
    // Keep native adjustable range semantics and keyboard control, but draw only the chart.
    private final class Graph extends SeekBar {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int slop=ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
        private float downX, offset;
        private boolean dragging;
        int peak; float position=-1; boolean live;
        Graph(Context c) {
            super(c); setBackground(null); setThumb(null); setProgressDrawable(null);
            setPadding(dp(24),0,dp(24),0); setFocusable(true);
        }
        private float span() { return getWidth()-getPaddingLeft()-getPaddingRight(); }
        private float handleX() { return getPaddingLeft()+span()*getProgress()/100f; }
        private float axisY() { return getHeight()-dp(38); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN) {
                if(!isEnabled() || span()<=0 || Math.abs(e.getX()-handleX())>dp(24)
                        || Math.abs(e.getY()-axisY())>dp(24)) return false;
                downX=e.getX(); offset=downX-handleX(); dragging=false;
                setPressed(true); getParent().requestDisallowInterceptTouchEvent(true);
                invalidate(); return true;
            }
            if(!isPressed()) return false;
            // Stop tracking on a second finger instead of jumping to a new pointer.
            if(action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP) {
                if(Math.abs(e.getX()-downX)>slop) dragging=true;
                if(dragging) setProgress(Math.round(100f*(e.getX()-offset-getPaddingLeft())/span()));
                if(action==MotionEvent.ACTION_MOVE) return true;
            }
            setPressed(false); getParent().requestDisallowInterceptTouchEvent(false);
            if(action==MotionEvent.ACTION_UP && !dragging) performClick();
            invalidate(); return true;
        }
        @Override public boolean performClick() { return super.performClick(); }
        @Override protected void onDraw(Canvas canvas) {
            int start=getProgress();
            float l=getPaddingLeft(),w=span(),r=l+w,y=axisY(),x=handleX();
            float h=(y-dp(11))*peak/Curve.MAX;
            pen.setStrokeCap(Paint.Cap.ROUND); pen.setColor(tinted);
            canvas.drawRoundRect(x,dp(5),r,y+dp(3),dp(5),dp(5),pen);
            pen.setStrokeWidth(dp(4)); pen.setColor(subtle); canvas.drawLine(l,y,x,y,pen);
            pen.setColor(accent); canvas.drawLine(x,y,r,y-h,pen);
            if(position>=0 && position<=1) {
                float px=l+w*position,py=y-h*Math.max(0,(100*position-start)/(100-start));
                pen.setColor(card); canvas.drawCircle(px,py,dp(8),pen);
                pen.setColor(live?accent:ink); canvas.drawCircle(px,py,dp(6),pen);
            }
            // Draw last so the live volume dot never hides the grip.
            float a=dp(isPressed()?21:18), b=dp(isPressed()?16:13);
            pen.setColor(card);
            canvas.drawRoundRect(x-a-dp(2),y-b-dp(2),x+a+dp(2),y+b+dp(2),b,b,pen);
            pen.setColor(accent); canvas.drawRoundRect(x-a,y-b,x+a,y+b,b,b,pen);
            pen.setColor(getColor(R.color.on_accent)); pen.setStrokeWidth(dp(2));
            for(int i=-1;i<=1;i++) canvas.drawLine(x+i*dp(5),y-dp(5),x+i*dp(5),y+dp(5),pen);
            pen.setColor(subtle); pen.setTextSize(dp(13)); pen.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("0%",l,y+dp(33),pen);
            canvas.drawText("100%",r,y+dp(33),pen);
        }
    }
}
