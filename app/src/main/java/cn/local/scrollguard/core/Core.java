package cn.local.scrollguard.core;

import java.util.*;

/** Platform-free rule and gesture decisions. No Android objects are retained. */
public final class Core {
    public static final String XHS_SEEK_BAR = "com.xingin.redview.seekbar.VideoSeekBar";
    private Core() {}
    public static final class Node {
        public int index, parent, childIndex=-1, left, top, right, bottom;
        public String id="", text="", desc="", cls="";
        public boolean visible, clickable, longClickable, scrollable, editable, seek;
        public boolean contains(float x,float y) { return x>=left && x<right && y>=top && y<bottom; }
    }
    public static final class Page {
        public String pkg="", activity="", version="";
        public int width,height, windowId;
        public long time;
        public boolean complete=true;
        public final List<Node> nodes=new ArrayList<>();
        public Set<String> ids() {
            Set<String> ids=new TreeSet<>();
            for(Node n:nodes) if(n.visible && !n.id.isEmpty() && !n.id.startsWith("android:")) ids.add(n.id);
            return ids;
        }
    }
    /** Fields within one selector apply to the same visible node. */
    public static final class Selector {
        public String id="", text="", desc="", cls="", parentId="";
        public Boolean clickable, scrollable;
        public boolean matches(Node n,Page p) {
            if(!n.visible || (!id.isEmpty() && !id.equals(n.id)) || (!text.isEmpty() && !text.equals(n.text)) ||
                (!desc.isEmpty() && !desc.equals(n.desc)) || (!cls.isEmpty() && !cls.equals(n.cls)) ||
                (clickable!=null && clickable!=n.clickable) || (scrollable!=null && scrollable!=n.scrollable)) return false;
            if(!parentId.isEmpty()) return p.nodes.stream().anyMatch(a->a.index==n.parent && parentId.equals(a.id));
            return true;
        }
        public boolean exists(Page p) { return p.nodes.stream().anyMatch(n->matches(n,p)); }
        public boolean empty() { return id.isEmpty()&&text.isEmpty()&&desc.isEmpty()&&cls.isEmpty()&&parentId.isEmpty()&&clickable==null&&scrollable==null; }
        public static Selector id(String id) { Selector s=new Selector();s.id=id;return s; }
    }
    public static final class Group {
        public final List<Selector> all=new ArrayList<>(),any=new ArrayList<>(),none=new ArrayList<>();
        public boolean matches(Page p) { return all.stream().allMatch(s->s.exists(p)) && (any.isEmpty()||any.stream().anyMatch(s->s.exists(p))) && none.stream().noneMatch(s->s.exists(p)); }
    }
    public static final class Rule {
        public String id=UUID.randomUUID().toString(), name="新规则",pkg="",status="draft",note="";
        public boolean enabled=false;
        public final List<String> activities=new ArrayList<>();
        public final List<Group> groups=new ArrayList<>();
        public final List<Selector> exclude=new ArrayList<>(),seek=new ArrayList<>();
        public String explain(Page p) {
            if(!pkg.equals(p.pkg)) return "应用不同";
            if(!p.complete) return "节点树不完整，停止自动限制";
            if(!activities.isEmpty()&&!activities.contains(p.activity)) return "Activity 不符或未知";
            if(exclude.stream().anyMatch(s->s.exists(p))) return "命中排除页面特征";
            if(groups.isEmpty()||groups.stream().noneMatch(g->g.matches(p))) return "页面组合特征未命中";
            if("com.xingin.xhs".equals(pkg)&&hasClippedXhsPlayer(p)) return "小红书后台视频控件";
            return "命中";
        }
        public boolean matches(Page p) { return enabled && "命中".equals(explain(p)); }
    }
    private static boolean hasClippedXhsPlayer(Page p) {
        if(p.width<=0) return false;
        // The author profile can share the player's window and leave its clipped controls visible to accessibility.
        boolean hasSeekBar=false;
        for(Node n:p.nodes) {
            if(!n.visible||!XHS_SEEK_BAR.equals(n.cls)) continue;
            if(n.right-n.left>=p.width*.75) return false;
            hasSeekBar=true;
        }
        return hasSeekBar;
    }
    public static Rule generate(List<Page> pos,List<Page> neg) {
        if(pos.size()<2||neg.size()<2) throw new IllegalArgumentException("至少采集 2 个视频正样本和 2 个普通页面负样本（含图文、评论或聊天等）");
        String pkg=pos.get(0).pkg;
        for(Page p:concat(pos,neg)) if(!pkg.equals(p.pkg)||!p.complete) throw new IllegalArgumentException("样本须为同一应用且节点树完整");
        Map<String,Selector> candidates=new TreeMap<>();
        for(Node n:pos.get(0).nodes)if(n.visible){
            if(!n.id.isEmpty()&&!n.id.startsWith("android:")&&!n.id.contains("obfuscated"))candidates.put("id:"+n.id,Selector.id(n.id));
            if(!n.cls.isEmpty()&&(n.cls.endsWith("SeekBar")||(!n.cls.startsWith("android.")&&!n.cls.startsWith("androidx.")))){Selector s=new Selector();s.cls=n.cls;candidates.put("class:"+n.cls,s);}
            if(!n.desc.isEmpty()&&n.desc.length()<40&&!n.desc.matches(".*[0-9].*")){Selector s=new Selector();s.desc=n.desc;candidates.put("desc:"+n.desc,s);}
        }
        List<Selector> stable=new ArrayList<>();for(Selector s:candidates.values())if(pos.stream().allMatch(s::exists))stable.add(s);
        stable.sort(Comparator.comparingLong(s->neg.stream().filter(s::exists).count()));
        // A conjunction can separate pages even when each feature appears in a different negative.
        if(stable.isEmpty()) throw new IllegalArgumentException("没有稳定可用的控件 ID、类型或描述；请补采样或手选组合特征。可先用手动模式。");
        Rule r=new Rule();r.pkg=pkg;r.name="采样规则 · "+pkg;r.note="仅通过本机采样集，未完成跨版本验证";
        Group g=new Group();stable.stream().limit(6).forEach(g.all::add);r.groups.add(g);
        for(Page p:pos) if(!r.activities.contains(p.activity)&&!p.activity.isEmpty()) r.activities.add(p.activity);
        for(Page p:pos) if(!"命中".equals(r.explain(p))) throw new IllegalArgumentException("正样本未全部通过");
        for(Page p:neg) if("命中".equals(r.explain(p))) throw new IllegalArgumentException("存在负样本误判，请增加特征");
        return r;
    }
    private static List<Page> concat(List<Page> a,List<Page> b) { List<Page> c=new ArrayList<>(a);c.addAll(b);return c; }
    public enum Gesture { TAP,LONG_PRESS,SEEK,BLOCK }
    public static final class Trace {
        public float x,y,lastX,lastY,maxDx,maxDy;
        public boolean cancelled,multi;
        public long start;
        public void down(float x,float y,long t) {this.x=lastX=x;this.y=lastY=y;start=t;maxDx=maxDy=0;cancelled=multi=false;}
        public void move(float x,float y) {lastX=x;lastY=y;maxDx=Math.max(maxDx,Math.abs(x-this.x));maxDy=Math.max(maxDy,Math.abs(y-this.y));}
        public Gesture decide(long end,float slop,Node seek) {
            return decide(end,slop,seek,0);
        }
        public Gesture decide(long end,float slop,Node seek,int seekPadding) {
            if(cancelled||multi) return Gesture.BLOCK;
            if(maxDx<=slop&&maxDy<=slop) return end-start>=500?Gesture.LONG_PRESS:Gesture.TAP;
            if(onSeekBar(seek,x,y,seekPadding)&&onSeekBar(seek,lastX,lastY,seekPadding)
                    &&maxDx>slop&&maxDy<=slop&&Math.abs(lastX-x)>maxDy*2&&Math.abs(lastX-x)>slop) return Gesture.SEEK;
            return Gesture.BLOCK;
        }
        public static boolean onSeekBar(Node seek,float x,float y,int padding) {
            return seek!=null&&x>=seek.left&&x<seek.right&&y>=seek.top-padding&&y<seek.bottom+padding;
        }
    }
}
