package cn.local.scrollguard;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import cn.local.scrollguard.core.Core.*;
import java.util.*;

final class Snapshotter {
    private record Item(AccessibilityNodeInfo info,int parent,int depth,int childIndex) {}
    static Page capture(AccessibilityNodeInfo root,String activity,int width,int height) {
        Page p=new Page();p.pkg=String.valueOf(root.getPackageName());p.activity=activity;p.width=width;p.height=height;p.time=System.currentTimeMillis();p.windowId=root.getWindowId();
        long start=SystemClock.uptimeMillis();ArrayDeque<Item> q=new ArrayDeque<>();q.add(new Item(root,-1,0,-1));
        while(!q.isEmpty()) {
            Item it=q.removeFirst();AccessibilityNodeInfo a=it.info;
            try {
                if(p.nodes.size()>=1500||SystemClock.uptimeMillis()-start>450||it.depth>60){p.complete=false;continue;}
                Node n=new Node();n.index=p.nodes.size();n.parent=it.parent;n.childIndex=it.childIndex;n.id=string(a.getViewIdResourceName());n.cls=string(a.getClassName());
                n.editable=a.isEditable();if(!a.isPassword()&&!n.editable){n.text=bounded(a.getText());n.desc=bounded(a.getContentDescription());}
                n.visible=a.isVisibleToUser();n.clickable=a.isClickable();n.longClickable=a.isLongClickable();n.scrollable=a.isScrollable();
                n.seek=n.cls.endsWith("SeekBar");Rect b=new Rect();a.getBoundsInScreen(b);n.left=b.left;n.top=b.top;n.right=b.right;n.bottom=b.bottom;p.nodes.add(n);
                int available=Math.max(0,1500-p.nodes.size()-q.size());int count=Math.min(a.getChildCount(),available);if(count<a.getChildCount())p.complete=false;
                for(int i=0;i<count;i++){
                    if(SystemClock.uptimeMillis()-start>450){p.complete=false;break;}
                    AccessibilityNodeInfo child=a.getChild(i);
                    if(child!=null)q.addLast(new Item(child,n.index,it.depth+1,i));
                }
            }catch(RuntimeException e){p.complete=false;}finally{a.recycle();}
        }return p;
    }
    static String string(CharSequence s){return s==null?"":s.toString();}
    static String bounded(CharSequence s){String v=string(s);return v.length()>500?v.substring(0,500):v;}
}
