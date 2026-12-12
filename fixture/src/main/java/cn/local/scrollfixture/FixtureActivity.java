package cn.local.scrollfixture;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** Explicit external test target, never pretends to be a supported commercial app. */
public final class FixtureActivity extends Activity {
    int video=1,taps=0,longs=0;float downY;TextView counter;
    @Override public void onCreate(Bundle b){super.onCreate(b);render();}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);render();}
    void render(){String page=getIntent().getStringExtra("page");LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(30,100,30,100);setContentView(box);
        TextView title=new TextView(this);title.setText("独立测试靶场 · "+(page==null?"视频":page));title.setTextSize(22);box.addView(title);
        if("normal".equals(page)||"comments".equals(page)){ScrollView sc=new ScrollView(this);sc.setId("normal".equals(page)?R.id.normal_page:R.id.comments_page);TextView t=new TextView(this);t.setText(new String(new char[80]).replace("\0","普通页面可正常滚动\n"));t.setTextSize(25);sc.addView(t);box.addView(sc);return;}
        counter=new TextView(this);counter.setId(R.id.video_label);counter.setTextSize(22);box.addView(counter);update();
        View surface=new View(this);surface.setId(R.id.video_surface);surface.setContentDescription("测试视频播放区域");surface.setBackgroundColor(0xff357663);box.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
        surface.setOnTouchListener((v,e)->{if(e.getActionMasked()==0)downY=e.getY();if(e.getActionMasked()==1){if(Math.abs(e.getY()-downY)>80)video++;else taps++;update();}return true;});
        Button like=new Button(this);like.setText("测试点击");box.addView(like);like.setOnClickListener(v->{taps++;update();});like.setOnLongClickListener(v->{longs++;update();return true;});
        SeekBar seek=new SeekBar(this);seek.setId(R.id.seek);seek.setMax(100);seek.setProgress(30);seek.setContentDescription("测试进度条");box.addView(seek);
        Button comments=new Button(this);comments.setText("打开评论");box.addView(comments);comments.setOnClickListener(v->{getIntent().putExtra("page","comments");render();});
    }
    void update(){counter.setText("video="+video+" taps="+taps+" long="+longs);}
}
