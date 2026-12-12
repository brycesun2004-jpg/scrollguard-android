import cn.local.scrollguard.core.Core;
import cn.local.scrollguard.core.Core.*;
import java.util.*;
public class CoreTest {
    static int checks;
    static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static Node node(String id){Node n=new Node();n.id=id;n.visible=true;n.index=1;n.left=0;n.right=1000;n.top=900;n.bottom=940;return n;}
    static Page page(String... ids){Page p=new Page();p.pkg="test.app";p.activity="test.Activity";for(String id:ids)p.nodes.add(node(id));return p;}
    static void throwsError(Runnable r){boolean threw=false;try{r.run();}catch(IllegalArgumentException e){threw=true;}check(threw,"unsafe sample generation accepted");}
    static void checkXhsProfile(){
        Page p=page("com.xingin.xhs:id/noteContentLayout");
        p.pkg="com.xingin.xhs";
        p.width=1200;
        Node seek=node("");
        seek.cls="com.xingin.redview.seekbar.VideoSeekBar";
        p.nodes.add(seek);
        Rule r=new Rule();
        r.pkg=p.pkg;
        r.enabled=true;
        Group g=new Group();
        g.all.add(Selector.id(p.nodes.get(0).id));
        Selector seekBar=new Selector();
        seekBar.cls=seek.cls;
        g.all.add(seekBar);
        r.groups.add(g);
        seek.left=0;
        seek.right=571;
        check(!r.matches(p),"XHS author profile matched its clipped background player");
        Node fullSeek=node("");
        fullSeek.cls=seek.cls;
        fullSeek.left=33;
        fullSeek.right=1167;
        fullSeek.visible=false;
        p.nodes.add(fullSeek);
        check(!r.matches(p),"invisible full-width XHS player overrode the exclusion");
        fullSeek.visible=true;
        check(r.matches(p),"visible full-width XHS player was excluded");
    }
    public static void main(String[] args){
        checkXhsProfile();
        Page v1=page("video","play","dynamic1"),v2=page("video","play","dynamic2"),normal=page("normal"),comments=page("comments");
        Rule r=Core.generate(Arrays.asList(v1,v2),Arrays.asList(normal,comments));
        check(!r.enabled,"generated rule auto-enabled");r.enabled=true;
        check(r.matches(v1)&&r.matches(v2),"positive sample missed");check(!r.matches(normal)&&!r.matches(comments),"negative misclassified");
        Page foreign=page("video","play");foreign.pkg="other.app";check(!r.matches(foreign),"cross-package match");
        Page incomplete=page("video","play");incomplete.complete=false;check(!r.matches(incomplete),"partial tree must fail open");
        r.exclude.add(Selector.id("comments"));check(!r.matches(page("video","play","comments")),"comment exclusion failed");
        v1.nodes.get(0).visible=false;check(!r.matches(v1),"invisible retained node matched");v1.nodes.get(0).visible=true;
        throwsError(()->Core.generate(Collections.singletonList(v1),Arrays.asList(normal,comments)));
        throwsError(()->Core.generate(Arrays.asList(normal,normal),Arrays.asList(normal,normal)));
        Page wrong=page("video");wrong.pkg="foreign.pkg";throwsError(()->Core.generate(Arrays.asList(v1,wrong),Arrays.asList(normal,comments)));
        // Conditions must match the same node rather than independently across the tree.
        Rule conjunction=Core.generate(Arrays.asList(page("a","b"),page("a","b")),Arrays.asList(page("a"),page("b")));conjunction.enabled=true;
        check(conjunction.matches(page("a","b"))&&!conjunction.matches(page("a"))&&!conjunction.matches(page("b")),"combined features not distinguished");
        Page mixed1=page("app:id/0_resource_name_obfuscated"),mixed2=page("app:id/0_resource_name_obfuscated");mixed1.nodes.get(0).cls=mixed2.nodes.get(0).cls="com.example.VideoSeekBar";
        Rule typed=Core.generate(Arrays.asList(mixed1,mixed2),Arrays.asList(normal,comments));typed.enabled=true;
        check(typed.matches(mixed1)&&typed.groups.get(0).all.get(0).id.isEmpty(),"obfuscated ID was treated as stable identity");
        Page split=page("a","b");split.nodes.get(0).text="first";split.nodes.get(1).text="second";
        Selector s=Selector.id("a");s.text="second";check(!s.exists(split),"selector conditions leaked across nodes");
        Trace t=new Trace();Node seek=node("seek");
        t.down(200,400,0);t.move(200,100);t.move(200,400);check(t.decide(300,12,seek)==Gesture.BLOCK,"out-and-back swipe bypass");
        t.down(200,920,0);t.move(600,920);check(t.decide(300,12,seek)==Gesture.SEEK,"horizontal seek rejected");
        t.down(200,920,0);t.move(600,925);t.move(600,800);t.move(600,920);check(t.decide(300,12,seek)==Gesture.BLOCK,"vertical excursion accepted as seek");
        t.down(200,946,0);t.move(600,946);
        check(t.decide(300,12,seek,8)==Gesture.SEEK&&t.decide(300,12,seek)==Gesture.BLOCK,"seek padding was not limited to the caller's progress bar");
        t.down(200,946,0);t.move(600,959);t.move(600,946);
        check(t.decide(300,12,seek,8)==Gesture.BLOCK,"padded progress bar admitted a vertical excursion");
        t.down(200,946,0);t.move(600,946);t.move(201,946);
        check(t.decide(300,12,seek,8)==Gesture.BLOCK,"horizontal out-and-back replayed as a tap");
        t.down(200,400,0);t.move(600,400);check(t.decide(300,12,seek)==Gesture.BLOCK,"horizontal video drag bypass");
        t.down(200,400,0);check(t.decide(600,12,null)==Gesture.LONG_PRESS,"long press classification");
        t.down(200,400,0);check(t.decide(50,12,null)==Gesture.TAP,"tap classification");
        t.multi=true;check(t.decide(60,12,null)==Gesture.BLOCK,"multi-touch bypass");
        t.down(200,400,0);t.cancelled=true;check(t.decide(60,12,null)==Gesture.BLOCK,"cancel became tap");
        System.out.println("PASS "+checks+" safety and recognition checks");
    }
}
