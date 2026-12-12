package cn.local.scrollguard;

import android.accessibilityservice.GestureDescription;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import cn.local.scrollguard.core.Core;
import cn.local.scrollguard.core.Core.*;
import cn.local.scrollguard.core.Core.Trace;
import java.util.*;

/** Owns only accessibility overlay windows; never changes target app state on its own. */
final class OverlayController {
    final GuardService service;
    final WindowManager wm;
    final Handler handler=new Handler(Looper.getMainLooper());
    final List<View> shields=new ArrayList<>();
    View guard;
    LinearLayout bubble,panel;
    Rect area;
    Page page;
    Rule rule;
    boolean replaying;
    long generation;
    OverlayController(GuardService s){service=s;wm=s.getSystemService(WindowManager.class);}
    int dp(float v){return Math.round(v*service.getResources().getDisplayMetrics().density);}
    WindowManager.LayoutParams params(Rect r){
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(r.width(),r.height(),WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.LEFT;p.x=r.left;p.y=r.top;
        if(Build.VERSION.SDK_INT>=30){p.setFitInsetsTypes(0);p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;}
        return p;
    }
    void remove(View v){if(v!=null)try{wm.removeViewImmediate(v);}catch(RuntimeException ignored){}}
    void show(Page p,Rule r,boolean lock,Rect bounds){
        if(replaying){
            if(lock&&p.windowId==page.windowId&&p.pkg.equals(page.pkg)&&bounds.equals(area)){
                page=p;rule=r;
                return;
            }
            removeGuard();
        }
        page=p;rule=r;
        boolean guardChanged=false;
        if(!lock){removeGuard();}else if(guard==null||!guard.isAttachedToWindow()||area==null||!area.equals(bounds)){
            removeGuard();
            area=new Rect(bounds);
            View replacement=new TouchShield();
            wm.addView(replacement,params(area));
            guard=replacement;
            guardChanged=true;
        }
        if(!service.store.prefs.getBoolean("showControls",false)){
            closePanel();remove(bubble);bubble=null;return;
        }
        if(bubble==null){
            bubble=new LinearLayout(service);bubble.setPadding(dp(4),0,dp(4),0);bubble.setBackgroundColor(0xee164c42);
            TextView label=new TextView(service);label.setTextColor(Color.WHITE);label.setTextSize(12);label.setPadding(dp(8),dp(10),dp(8),dp(10));bubble.addView(label);
            label.setOnClickListener(v->togglePanel());label.setOnLongClickListener(v->{service.stopAll();return true;});
            label.setOnTouchListener(new View.OnTouchListener(){
                float startX,startY;int originalX,originalY;boolean dragging;
                @Override public boolean onTouch(View v,MotionEvent e){
                    if(bubble==null)return false;
                    WindowManager.LayoutParams p=(WindowManager.LayoutParams)bubble.getLayoutParams();
                    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){startX=e.getRawX();startY=e.getRawY();originalX=p.x;originalY=p.y;dragging=false;return false;}
                    if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
                        float dx=e.getRawX()-startX,dy=e.getRawY()-startY;int slop=ViewConfiguration.get(service).getScaledTouchSlop();
                        if(Math.abs(dx)>slop||Math.abs(dy)>slop){dragging=true;v.cancelLongPress();}
                        if(dragging){p.x=Math.max(0,Math.min(service.getResources().getDisplayMetrics().widthPixels-dp(110),originalX-Math.round(dx)));p.y=Math.max(dp(48),Math.min(service.getResources().getDisplayMetrics().heightPixels-dp(90),originalY+Math.round(dy)));wm.updateViewLayout(bubble,p);return true;}
                    }
                    if((e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)&&dragging){v.setPressed(false);v.cancelLongPress();service.store.prefs.edit().putInt("bubbleX",p.x).putInt("bubbleY",p.y).apply();return true;}
                    return false; // Keep native tap and long-press handling when not dragging.
                }
            });
            WindowManager.LayoutParams bp=params(new Rect(0,0,dp(110),dp(42)));bp.gravity=Gravity.TOP|Gravity.RIGHT;
            bp.x=Math.max(0,Math.min(p.width-dp(110),service.store.prefs.getInt("bubbleX",dp(8))));bp.y=Math.max(bounds.top,Math.min(p.height-dp(90),service.store.prefs.getInt("bubbleY",Math.max(bounds.top,dp(32))+dp(4))));wm.addView(bubble,bp);
        }
        ((TextView)bubble.getChildAt(0)).setText(lock?"止滑 · 已限制 ▾":"止滑 · 未限制 ▾");
        if(guardChanged)raiseControls();
    }
    void raiseControls(){
        // WindowManager z-order is independent of View.bringToFront().
        // Re-added shields must never cover the emergency stop controls.
        if(bubble!=null){WindowManager.LayoutParams p=(WindowManager.LayoutParams)bubble.getLayoutParams();remove(bubble);wm.addView(bubble,p);}
        if(panel!=null){WindowManager.LayoutParams p=(WindowManager.LayoutParams)panel.getLayoutParams();remove(panel);wm.addView(panel,p);}
    }
    void togglePanel(){if(panel!=null){remove(panel);panel=null;return;}
        panel=new LinearLayout(service);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(8),dp(8),dp(8),dp(8));panel.setBackgroundColor(0xffedf5f1);
        add("手动限制 / 解除本应用",()->{closePanel();service.toggleManual();});
        add("采集：视频正样本 ＋",()->{closePanel();service.capture(true);});
        add("采集：普通 / 评论负样本 −",()->{closePanel();service.capture(false);});
        add("退出到桌面",()->{closePanel();service.leaveHome();});
        add("停止全部限制",()->{closePanel();service.stopAll();});
        WindowManager.LayoutParams pp=params(new Rect(0,0,dp(265),dp(280)));pp.gravity=Gravity.TOP|Gravity.RIGHT;pp.x=dp(8);pp.y=dp(108);wm.addView(panel,pp);
    }
    void add(String text,Runnable action){Button b=new Button(service);b.setText(text);b.setTextSize(13);panel.addView(b,new LinearLayout.LayoutParams(-1,dp(48)));b.setOnClickListener(v->action.run());}
    void closePanel(){remove(panel);panel=null;}
    void removeGuard(){generation++;replaying=false;handler.removeCallbacksAndMessages(null);remove(guard);guard=null;for(View s:shields)remove(s);shields.clear();}
    void hide(){removeGuard();closePanel();remove(bubble);bubble=null;page=null;rule=null;area=null;}
    int seekPadding(Node n){
        return n!=null&&(n==service.finderSeek||("com.xingin.xhs".equals(page.pkg)&&Core.XHS_SEEK_BAR.equals(n.cls)))?dp(8):0;
    }
    Node seekAt(float x,float y){if(page==null)return null;
        if(page.windowId==service.finderWindow&&service.isFinder(page)
            &&Trace.onSeekBar(service.finderSeek,x,y,seekPadding(service.finderSeek)))return service.finderSeek;
        for(Node n:page.nodes)if(n.visible&&n.right-n.left>dp(64)&&n.bottom>n.top&&n.bottom-n.top<=dp(100)&&
            Trace.onSeekBar(n,x,y,seekPadding(n))&&
            (n.seek||(rule!=null&&rule.seek.stream().anyMatch(s->s.matches(n,page)))))return n;
        return null;
    }
    final class TouchShield extends View {
        final Trace trace=new Trace();final float slop=ViewConfiguration.get(service).getScaledTouchSlop();
        Node seek;int seekPadding;String pkg;int window;boolean finderSeek;
        TouchShield(){super(service);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);setContentDescription("止滑触摸保护层");}
        void move(MotionEvent e){
            float offsetX=e.getRawX()-e.getX(),offsetY=e.getRawY()-e.getY();
            for(int i=0;i<e.getHistorySize();i++){
                trace.move(e.getHistoricalX(i)+offsetX,e.getHistoricalY(i)+offsetY);
            }
            trace.move(e.getRawX(),e.getRawY());
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN -> {
                    trace.down(e.getRawX(),e.getRawY(),e.getEventTime());
                    seek=seekAt(e.getRawX(),e.getRawY());
                    seekPadding=seekPadding(seek);
                    finderSeek=seek!=null&&seek==service.finderSeek;
                    pkg=page.pkg;window=page.windowId;
                }
                case MotionEvent.ACTION_POINTER_DOWN -> trace.multi=true;
                case MotionEvent.ACTION_MOVE -> move(e);
                case MotionEvent.ACTION_CANCEL -> trace.cancelled=true;
                case MotionEvent.ACTION_UP -> {
                    move(e);Gesture g=trace.decide(e.getEventTime(),slop,seek,seekPadding);
                    if(!service.stillOn(pkg,window))return true;
                    if(g==Gesture.SEEK&&finderSeek){
                        seek=seekAt(trace.x,trace.y);
                        if(seek==null||seek!=service.finderSeek||!Trace.onSeekBar(seek,trace.lastX,trace.lastY,seekPadding))
                            g=Gesture.BLOCK;
                    }
                    if(g==Gesture.SEEK){
                        float y=seekPadding>0?(seek.top+seek.bottom)/2f:trace.y;
                        replay(trace.x,y,trace.lastX,y,70,seek);
                    }
                    else if(g==Gesture.TAP||g==Gesture.LONG_PRESS){boolean lp=g==Gesture.LONG_PRESS;
                        service.forwardTap(trace.x,trace.y,lp);
                    }else service.blocked++;
                }
            }return true;
        }
    }
    /** Expose only a tiny tap point / a thin seek corridor, keep the rest shielded. */
    void replay(float x,float y,float endX,float endY,long duration,Node seek){
        if(replaying||guard==null||area==null||page==null)return;
        final String pkg=page.pkg;final int window=page.windowId;final long token=++generation;replaying=true;
        int half=seek==null?1:dp(2);Rect hole=new Rect((int)Math.min(x,endX)-1,(int)y-half,(int)Math.max(x,endX)+2,(int)y+half+1);
        if(!hole.intersect(area)){replaying=false;return;}
        Rect a=new Rect(area);Rect[] pieces={new Rect(a.left,a.top,a.right,hole.top),new Rect(a.left,hole.bottom,a.right,a.bottom),new Rect(a.left,hole.top,hole.left,hole.bottom),new Rect(hole.right,hole.top,a.right,hole.bottom)};
        try {
            for(Rect r:pieces)if(r.width()>0&&r.height()>0){View v=new View(service);v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);v.setOnTouchListener((w,e)->true);wm.addView(v,params(r));shields.add(v);}
            remove(guard);guard=null;
            raiseControls();
        }catch(WindowManager.BadTokenException|WindowManager.InvalidDisplayException e){
            hide();
            service.schedule(350);
            return;
        }catch(RuntimeException e){service.fail("重放保护层失败："+e.getMessage());return;}
        handler.postDelayed(()->{
            if(token!=generation)return;
            if(!service.stillOn(pkg,window)){finish(token);return;}
            Path path=new Path();path.moveTo(x,y);if(x!=endX||y!=endY)path.lineTo(endX,endY);
            try{
                boolean ok=service.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,duration)).build(),new android.accessibilityservice.AccessibilityService.GestureResultCallback(){
                    @Override public void onCompleted(GestureDescription d){finish(token);}
                    @Override public void onCancelled(GestureDescription d){finish(token);}
                },handler);
                if(!ok){service.replayFailures++;finish(token);}
            }catch(RuntimeException e){service.replayFailures++;finish(token);}
        },32);
        handler.postDelayed(()->{if(token==generation&&replaying){service.replayFailures++;finish(token);}},duration+500);
    }
    void finish(long token){if(token!=generation||!replaying)return;
        // Add full guard before taking away the temporary shields.
        try{
            View replacement=new TouchShield();
            wm.addView(replacement,params(area));
            guard=replacement;
            raiseControls();
        }catch(WindowManager.BadTokenException|WindowManager.InvalidDisplayException e){
            hide();
            service.schedule(350);
            return;
        }catch(RuntimeException e){service.fail("恢复限制失败");return;}
        for(View v:shields)remove(v);shields.clear();replaying=false;generation++;service.schedule(0);
    }
}
