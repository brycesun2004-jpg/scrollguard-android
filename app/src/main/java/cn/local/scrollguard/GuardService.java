package cn.local.scrollguard;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.accessibility.*;
import android.widget.Toast;
import cn.local.scrollguard.core.Core.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.io.File;

public final class GuardService extends AccessibilityService implements SharedPreferences.OnSharedPreferenceChangeListener {
    static GuardService instance;
    Store store;OverlayController overlay;List<Rule> rules=new ArrayList<>();
    final Handler handler=new Handler(Looper.getMainLooper());
    final Map<String,String> activities=new ConcurrentHashMap<>();
    final ExecutorService reader=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"page-reader");t.setPriority(Thread.MIN_PRIORITY);return t;});
    final ScheduledExecutorService safety=Executors.newSingleThreadScheduledExecutor();
    volatile long mainPulse=SystemClock.uptimeMillis(),scanStarted;
    long overdueSince;
    int pendingActions;
    boolean scanning,scanTimedOut;long scanGeneration,scanTicket,lastScanEnd;
    String current="",manual="",suppressed="";
    String manualActivity="";int manualWindow=-1;
    volatile Page lastPage;long blocked,replayFailures,lastEvalMs;String diagnostic="等待页面";
    volatile boolean connected;
    ScheduledFuture<?> watchdog;
    long nextEvaluation=Long.MAX_VALUE;
    boolean foreground;
    String foregroundError="";
    long nextForegroundAttempt;
    int bootCount;
    static final String FINDER_ACTIVITY="com.tencent.mm.plugin.finder.ui.FinderShareFeedRelUI";
    static final String WECHAT="com.tencent.mm";
    static final long FINDER_SHOT_INTERVAL_MS=700, FINDER_SHOT_TIMEOUT_MS=1800;
    private record ActivityWindow(int window, String name) {}
    volatile ActivityWindow wechatActivity;
    FinderVisual.State finderState=FinderVisual.State.UNKNOWN;
    Node finderSeek;
    int finderWindow=-1,finderError;long finderShotAt,finderShotToken;boolean finderShotPending;String finderMetrics="";
    final Runnable finderTimeout=()->{
        finderShotToken++;
        completeFinderShot(FinderVisual.State.UNKNOWN,-2,"",null);
    };
    final Runnable evaluate=()->{nextEvaluation=Long.MAX_VALUE;evaluate();};
    final Runnable heartbeat=new Runnable(){public void run(){
        if(!connected)return;
        mainPulse=SystemClock.uptimeMillis();
        schedule(0);
        handler.postDelayed(this,1000);
    }};
    final BroadcastReceiver screen=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
        if(!connected)return;
        clearPageState();
        if(!Intent.ACTION_SCREEN_OFF.equals(i.getAction()))schedule(0);
    }};

    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        if(connected){clearPageState();schedule(0);return;}
        store=new Store(this);
        bootCount=Settings.Global.getInt(getContentResolver(),Settings.Global.BOOT_COUNT,-1);
        File marker=new File(getFilesDir(),"unsafe-session");boolean unsafe=marker.exists();
        if(!store.prefs.getBoolean("autoRunConfigured",false))store.prefs.edit().putBoolean("autoRunConfigured",true).putBoolean("running",!unsafe).apply();
        if(unsafe){store.prefs.edit().putBoolean("running",false).putString("error","上次服务响应超时，已安全停止。诊断保存在本机。").apply();marker.delete();}
        rules=store.load();
        overlay=new OverlayController(this);
        store.prefs.registerOnSharedPreferenceChangeListener(this);
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen,filter);
        mainPulse=SystemClock.uptimeMillis();
        connected=true;
        instance=this;
        updateForeground();
        handler.post(heartbeat);
        watchdog=safety.scheduleWithFixedDelay(this::checkResponsive,1,1,TimeUnit.SECONDS);
    }

    void updateForeground(){
        boolean wanted=connected&&store.prefs.getBoolean("running",false);
        if(!wanted){
            if(foreground)stopForeground(STOP_FOREGROUND_REMOVE);
            foreground=false;
            foregroundError="";
            nextForegroundAttempt=0;
            return;
        }
        long now=SystemClock.uptimeMillis();
        if(foreground||now<nextForegroundAttempt)return;
        nextForegroundAttempt=now+60_000;
        try{
            String channel="guard-running";
            NotificationManager manager=getSystemService(NotificationManager.class);
            NotificationChannel status=new NotificationChannel(channel,"止滑运行状态",NotificationManager.IMPORTANCE_LOW);
            status.setShowBadge(false);
            manager.createNotificationChannel(status);
            PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
            Notification notification=new Notification.Builder(this,channel)
                .setSmallIcon(R.drawable.icon).setContentTitle("止滑正在运行")
                .setContentText("已启用规则会在对应视频页面限制滑动")
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build();
            startForeground(1,notification);
            foreground=true;
            foregroundError="";
        }catch(IllegalStateException|SecurityException e){
            foregroundError=e.getClass().getSimpleName();
        }
    }

    boolean canProtect(){
        return connected&&store.prefs.getBoolean("running",false)
            &&getSystemService(PowerManager.class).isInteractive()
            &&!getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    void clearPageState(){
        scanGeneration++;
        if(overlay!=null)overlay.hide();
        current=manual=suppressed="";
        lastPage=null;
        resetFinder();
    }
    void checkResponsive(){
        long now=SystemClock.uptimeMillis();boolean overdue=now-mainPulse>4000;
        if(!connected||!overdue){overdueSince=0;return;}if(overdueSince==0){overdueSince=now;return;}if(now-overdueSince<2000)return;
        try{
            Store.write(new File(getFilesDir(),"unsafe-session"),"stopped "+System.currentTimeMillis());
            StringBuilder log=new StringBuilder("Service timeout; mainAge="+(now-mainPulse)+" scanAge="+(scanStarted==0?0:now-scanStarted)+"\n");
            for(Map.Entry<Thread,StackTraceElement[]> entry:Thread.getAllStackTraces().entrySet())if(entry.getKey().getName().equals("main")||entry.getKey().getName().equals("page-reader")){log.append(entry.getKey().getName()).append('\n');for(StackTraceElement frame:entry.getValue())log.append("  ").append(frame).append('\n');}
            Store.write(new File(getFilesDir(),"thread-stall.txt"),log.toString());
        }catch(Exception ignored){}finally{android.os.Process.killProcess(android.os.Process.myPid());}
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){if(!connected||e==null)return;
        String pkg=Snapshotter.string(e.getPackageName());
        if(e.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED&&!pkg.equals(getPackageName())){
            String cls=Snapshotter.string(e.getClassName());
            try{
                getPackageManager().getActivityInfo(new ComponentName(pkg,cls),0);
                if(WECHAT.equals(pkg))wechatActivity=new ActivityWindow(e.getWindowId(),cls);
                else activities.put(pkg,cls);
            }catch(android.content.pm.PackageManager.NameNotFoundException|IllegalArgumentException ignored){}
        }
        if(!pkg.equals(getPackageName())&&(e.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED||e.getEventType()==AccessibilityEvent.TYPE_WINDOWS_CHANGED)&&lastPage!=null&&!stillOn(lastPage.pkg,lastPage.windowId)){
            clearPageState();
        }
        if(!pkg.equals(getPackageName()))schedule(e.getEventType()==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED?120:0);
    }
    void schedule(long delay){
        long at=SystemClock.uptimeMillis()+delay;
        if(!connected||at>=nextEvaluation)return;
        nextEvaluation=at;
        handler.removeCallbacks(evaluate);
        handler.postAtTime(evaluate,at);
    }
    AccessibilityNodeInfo targetRoot(){
        // Focus is authoritative. Ignore our overlay, but never look through IME/system dialogs.
        List<AccessibilityWindowInfo> windows=getWindows();
        for(AccessibilityWindowInfo w:windows)if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD)return null;
        for(AccessibilityWindowInfo w:windows){
            if((w.isFocused()||w.isActive())&&w.getType()!=AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY){
                if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)return null;
                AccessibilityNodeInfo n=w.getRoot();if(n!=null)return n;
            }
        }
        AccessibilityNodeInfo n=getRootInActiveWindow();if(n!=null&&getPackageName().contentEquals(n.getPackageName())){n.recycle();return null;}return n;
    }
    Page readPage(){AccessibilityNodeInfo root=targetRoot();if(root==null)return null;String pkg=Snapshotter.string(root.getPackageName());
        if(!store.allowed(pkg)||pkg.equals(getPackageName())){root.recycle();return null;}
        String activity=activities.getOrDefault(pkg,"");
        if(WECHAT.equals(pkg)){
            ActivityWindow observed=wechatActivity;
            int window=root.getWindowId();
            if(observed!=null&&observed.window()==window)activity=observed.name();
            else if(window>=0&&bootCount>=0&&bootCount==store.prefs.getInt("finderLastBoot",-1)
                    &&window==store.prefs.getInt("finderLastWindow",-1))activity=FINDER_ACTIVITY;
        }
        android.util.DisplayMetrics m=getResources().getDisplayMetrics();Page p=Snapshotter.capture(root,activity,m.widthPixels,m.heightPixels);
        try{p.version=getPackageManager().getPackageInfo(pkg,0).versionName;}catch(Exception ignored){}return p;
    }
    void evaluate(){if(!connected)return;
        updateForeground();
        if(!canProtect()){if(lastPage!=null)clearPageState();return;}
        if(scanning){
            if(!scanTimedOut&&SystemClock.uptimeMillis()-scanStarted>=8000){
                scanTimedOut=true;
                clearPageState();
                diagnostic="页面暂未响应，恢复后自动识别";
            }
            return;
        }
        long remaining=250-(SystemClock.uptimeMillis()-lastScanEnd);if(remaining>0){schedule(remaining);return;}
        scanning=true;scanTimedOut=false;long ticket=++scanTicket;long token=scanGeneration;long started=SystemClock.uptimeMillis();scanStarted=started;
        reader.execute(()->{
            Page result=null;String error=null;try{result=readPage();}catch(RuntimeException e){error=e.getClass().getSimpleName();}
            final Page p=result;final String problem=error;
            handler.post(()->{if(ticket!=scanTicket)return;
                scanning=false;scanStarted=0;lastScanEnd=SystemClock.uptimeMillis();lastEvalMs=lastScanEnd-started;
                if(!connected)return;if(token!=scanGeneration){schedule(0);return;}
                if(problem!=null){fail("识别异常："+problem);return;}applyPage(p);
            });
        });
    }
    void applyPage(Page p){
        try{
            if(!canProtect())return;
            if(p==null||!stillOn(p.pkg,p.windowId)){
                if(lastPage!=null)clearPageState();
                diagnostic="等待目标页面";
                return;
            }
            if(!current.equals(p.pkg)){manual="";suppressed="";current=p.pkg;}
            if(!manual.isEmpty()&&(manualWindow!=p.windowId||!manualActivity.equals(p.activity)))manual="";
            lastPage=p;
            if(WECHAT.equals(p.pkg)&&p.windowId>=0&&bootCount>=0){
                int savedWindow=store.prefs.getInt("finderLastWindow",-1);
                int savedBoot=store.prefs.getInt("finderLastBoot",-1);
                if(FINDER_ACTIVITY.equals(p.activity)&&(savedWindow!=p.windowId||savedBoot!=bootCount))
                    store.prefs.edit().putInt("finderLastWindow",p.windowId).putInt("finderLastBoot",bootCount).remove("finderLastSeen").apply();
                else if(!p.activity.isEmpty()&&!FINDER_ACTIVITY.equals(p.activity)&&savedWindow==p.windowId)
                    store.prefs.edit().remove("finderLastWindow").remove("finderLastBoot").remove("finderLastSeen").apply();
            }
            Rule hit=null;for(Rule r:rules)if(r.matches(p)){hit=r;break;}
            boolean finder=isFinder(p);
            if(finder){if(finderWindow!=p.windowId){resetFinder();finderWindow=p.windowId;}requestFinderShot(p);}
            else resetFinder();
            boolean finderLock=finder&&finderState==FinderVisual.State.VIDEO;
            boolean lock=(hit!=null||manual.equals(p.pkg)||finderLock)&&!suppressed.equals(p.pkg);
            Rect bounds=safeBounds(p);if(bounds==null)lock=false;
            diagnostic=lock?(!manual.isEmpty()?"手动 · 同 Activity 页面需手动解除":finderLock?"自动 · 微信视频号（本机画面判别）":"自动 · "+hit.name):finder?"视频号候选 · "+finderState+" / 截图错误 "+finderError:"未命中 / 已解除";
            if(bounds==null)bounds=new Rect(0,0,p.width,p.height);
            try{overlay.show(p,hit,lock,bounds);}
            catch(WindowManager.BadTokenException|WindowManager.InvalidDisplayException e){
                overlay.hide();
                diagnostic="页面窗口暂不可用，等待恢复";
                schedule(350);
            }
        }catch(RuntimeException e){fail("识别异常："+e.getClass().getSimpleName());}
    }
    Rect safeBounds(Page p){
        Rect b=new Rect();if(!p.nodes.isEmpty()){Node root=p.nodes.get(0);b.set(root.left,root.top,root.right,root.bottom);}
        if((b.width()<=0||b.height()<=0)&&(manual.equals(p.pkg)||(isFinder(p)&&finderState==FinderVisual.State.VIDEO))){
            // A sparse accessibility tree may still expose a trustworthy application window.
            for(AccessibilityWindowInfo w:getWindows())if(w.getId()==p.windowId&&w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION){w.getBoundsInScreen(b);break;}
        }
        if(b.width()<p.width*.9||b.height()<p.height*.65)return null; // fail open for split-screen / small popup windows
        Rect display=new Rect(0,0,p.width,p.height);if(!b.intersect(display))return null;
        WindowManager wm=getSystemService(WindowManager.class);
        if(Build.VERSION.SDK_INT>=30){android.graphics.Insets in=wm.getCurrentWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());b.left=Math.max(b.left,in.left);b.top=Math.max(b.top,in.top);b.right=Math.min(b.right,p.width-in.right);b.bottom=Math.min(b.bottom,p.height-in.bottom);}
        return b.width()>0&&b.height()>0?b:null;
    }
    boolean isFinder(Page p){return Build.VERSION.SDK_INT>=34&&store.prefs.getBoolean("wechatFinderAuto",true)&&WECHAT.equals(p.pkg)&&FINDER_ACTIVITY.equals(p.activity);}
    void resetFinder(){
        handler.removeCallbacks(finderTimeout);
        finderShotToken++;
        finderWindow=-1;finderState=FinderVisual.State.UNKNOWN;finderShotPending=false;finderShotAt=0;finderError=0;finderMetrics="";
        finderSeek=null;
    }
    void completeFinderShot(FinderVisual.State state,int error,String metrics,Rect seek){
        handler.removeCallbacks(finderTimeout);
        finderShotPending=false;
        finderState=state;
        finderError=error;
        finderMetrics=metrics;
        finderSeek=null;
        if(seek!=null){
            finderSeek=new Node();
            finderSeek.left=seek.left;finderSeek.top=seek.top;finderSeek.right=seek.right;finderSeek.bottom=seek.bottom;
        }
        schedule(error==0?0:250);
    }
    boolean isCurrentFinderShot(long token,int window){
        return finderShotPending&&token==finderShotToken&&window==finderWindow;
    }
    @android.annotation.TargetApi(34)
    void requestFinderShot(Page p){
        long now=SystemClock.uptimeMillis();if(finderShotPending||now-finderShotAt<FINDER_SHOT_INTERVAL_MS)return;
        finderShotPending=true;finderShotAt=now;long token=++finderShotToken;int window=p.windowId;
        handler.postDelayed(finderTimeout,FINDER_SHOT_TIMEOUT_MS);
        try{takeScreenshotOfWindow(window,getMainExecutor(),new TakeScreenshotCallback(){
            @Override public void onSuccess(ScreenshotResult result){
                FinderVisual.State state=FinderVisual.State.UNKNOWN;
                String metrics="";
                Rect seek=null;
                HardwareBuffer buffer=result.getHardwareBuffer();Bitmap hardware=null,software=null;
                try{
                    if(!isCurrentFinderShot(token,window))return;
                    hardware=Bitmap.wrapHardwareBuffer(buffer,result.getColorSpace());
                    if(hardware!=null){
                        software=hardware.copy(Bitmap.Config.ARGB_8888,false);
                        state=FinderVisual.classify(software);
                        metrics=FinderVisual.metrics(software);
                        if(state==FinderVisual.State.VIDEO&&software.getWidth()==p.width&&software.getHeight()==p.height)
                            seek=FinderVisual.seekBar(software);
                    }
                }
                catch(RuntimeException ignored){}finally{if(software!=null)software.recycle();if(hardware!=null)hardware.recycle();buffer.close();}
                completeFinderShot(state,0,metrics,seek);
            }
            @Override public void onFailure(int errorCode){
                if(isCurrentFinderShot(token,window))completeFinderShot(FinderVisual.State.UNKNOWN,errorCode,"",null);
            }
        });}catch(RuntimeException e){completeFinderShot(FinderVisual.State.UNKNOWN,-1,"",null);}
    }
    boolean stillOn(String pkg,int window){
        if(!canProtect()||!store.allowed(pkg))return false;
        // Window IDs are system-issued; validate them without issuing concurrent node queries.
        List<AccessibilityWindowInfo> windows=getWindows();for(AccessibilityWindowInfo w:windows)if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD)return false;
        for(AccessibilityWindowInfo w:windows)if((w.isFocused()||w.isActive())&&w.getType()!=AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY)return w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION&&w.getId()==window;
        return false;
    }
    void forwardTap(float x,float y,boolean longPress){
        Page p=lastPage;if(p==null||pendingActions>=3)return;pendingActions++;
        reader.execute(()->{boolean ok=nodeAction(p,x,y,longPress);handler.post(()->{pendingActions--;if(!ok&&stillOn(p.pkg,p.windowId)&&overlay.page!=null&&overlay.page.windowId==p.windowId)overlay.replay(x,y,x,y,longPress?650:45,null);});});
    }
    boolean nodeAction(Page p,float x,float y,boolean longPress){
        if(!p.complete)return false;Node best=null;long area=Long.MAX_VALUE;
        for(Node n:p.nodes){long size=(long)(n.right-n.left)*(n.bottom-n.top);if(n.visible&&n.contains(x,y)&&(longPress?n.longClickable:n.clickable)&&size>0&&size<=area){best=n;area=size;}}
        if(best==null)return false;Node selected=best;List<Integer> path=new ArrayList<>();
        while(best.parent>=0){if(best.childIndex<0)return false;path.add(best.childIndex);best=p.nodes.get(best.parent);}Collections.reverse(path);
        AccessibilityNodeInfo target=targetRoot();if(target==null)return false;
        try{
            if(!p.pkg.contentEquals(target.getPackageName())||target.getWindowId()!=p.windowId)return false;
            for(int child:path){AccessibilityNodeInfo next=target.getChild(child);target.recycle();target=next;if(target==null)return false;}
            Rect bounds=new Rect();target.getBoundsInScreen(bounds);
            if(!target.isVisibleToUser()||!bounds.contains((int)x,(int)y)||!selected.cls.equals(Snapshotter.string(target.getClassName()))||!selected.id.equals(Snapshotter.string(target.getViewIdResourceName())))return false;
            return target.performAction(longPress?AccessibilityNodeInfo.ACTION_LONG_CLICK:AccessibilityNodeInfo.ACTION_CLICK);
        }catch(RuntimeException e){return false;}finally{if(target!=null)target.recycle();}
    }
    void capture(boolean positive){String expected=current;toast("正在采集，请保持当前页面");reader.execute(()->{try{Page p=readPage();if(p==null||!p.pkg.equals(expected))throw new IllegalStateException("页面已切换或无法读取");if(!p.complete)throw new IllegalStateException("节点树采集超限，请重试；不保存不完整样本");store.sample(p,positive);handler.post(()->toast((positive?"正":"负")+"样本已保存："+p.nodes.size()+" 个节点"));}catch(Exception e){handler.post(()->toast(e.getMessage()));}});}
    void toggleManual(){if(current.isEmpty())return;
        if(overlay.guard!=null||overlay.replaying){manual="";suppressed=current;}else {manual=current;suppressed="";manualActivity=lastPage.activity;manualWindow=lastPage.windowId;}
        schedule(0);
    }
    void leaveHome(){overlay.hide();manual="";performGlobalAction(GLOBAL_ACTION_HOME);}
    void stopAll(){store.prefs.edit().putBoolean("autoRunConfigured",true).putBoolean("running",false).apply();toast("止滑已停止");}
    void fail(String reason){store.prefs.edit().putBoolean("running",false).putString("error",reason).apply();clearPageState();diagnostic=reason;}
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key){
        if(!connected||key==null)return;
        if("running".equals(key)){
            clearPageState();
            updateForeground();
        }else if("wechatFinderAuto".equals(key)||key.startsWith("app:")){
            clearPageState();
        }else if("rulesRevision".equals(key)){
            rules=store.load();
            scanGeneration++;
        }else if(!"showControls".equals(key))return;
        schedule(0);
    }
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);clearPageState();schedule(200);}
    @Override public void onInterrupt(){clearPageState();schedule(200);}
    @Override public boolean onUnbind(Intent intent){
        disconnect();
        return super.onUnbind(intent);
    }
    void disconnect(){
        if(!connected)return;
        connected=false;
        if(instance==this)instance=null;
        if(watchdog!=null)watchdog.cancel(false);
        handler.removeCallbacksAndMessages(null);
        scanTicket++;
        scanning=false;
        scanStarted=0;
        nextEvaluation=Long.MAX_VALUE;
        clearPageState();
        overdueSince=0;
        updateForeground();
        store.prefs.unregisterOnSharedPreferenceChangeListener(this);
        unregisterReceiver(screen);
        activities.clear();
        wechatActivity=null;
    }
    @Override protected void dump(FileDescriptor fd,PrintWriter out,String[] args){
        out.println("connected="+connected+" running="+(store!=null&&store.prefs.getBoolean("running",false)));
        out.println("foreground="+foreground+" foregroundError="+foregroundError);
        out.println("package="+current+" activity="+(lastPage==null?"":lastPage.activity));
        out.println("guard="+(overlay!=null&&overlay.guard!=null)+" replaying="+(overlay!=null&&overlay.replaying)+" manual="+manual);
        out.println("nodes="+(lastPage==null?0:lastPage.nodes.size())+" complete="+(lastPage!=null&&lastPage.complete)+" evaluateMs="+lastEvalMs);
        out.println("finder="+finderState+" screenshotError="+finderError+" pending="+finderShotPending+" window="+finderWindow+" metrics="+finderMetrics);
        if(finderSeek!=null)out.println("finderSeek="+finderSeek.left+","+finderSeek.top+","+finderSeek.right+","+finderSeek.bottom);
        out.println("blocked="+blocked+" replayFailures="+replayFailures+" state="+diagnostic);
        if((getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0&&args!=null&&Arrays.asList(args).contains("snapshot")&&lastPage!=null){
            try{out.println(JsonCodec.page(lastPage).toString(2));}catch(Exception e){out.println("snapshotError="+e.getMessage());}
        }
    }
    @Override public void onDestroy(){
        disconnect();
        reader.shutdownNow();
        safety.shutdownNow();
        super.onDestroy();
    }
}
