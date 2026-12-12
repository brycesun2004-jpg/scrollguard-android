package cn.local.scrollguard;

import android.app.Instrumentation;
import android.os.Bundle;
import cn.local.scrollguard.core.Core.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Runs Android regressions without UiAutomation or screen scraping. */
public final class CodecInstrumentation extends Instrumentation {
    int checks;
    void check(boolean v,String msg){checks++;if(!v)throw new AssertionError(msg);}
    void reject(String json)throws Exception{boolean rejected=false;try{JsonCodec.rules(json);}catch(Exception e){rejected=true;}check(rejected,"invalid rules accepted");}
    String asset(String name)throws Exception{try(InputStream in=getContext().getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString(StandardCharsets.UTF_8.name());}}
    void checkFinderTimeout() throws Exception {
        GuardService service=new GuardService();
        CountDownLatch timer=new CountDownLatch(1);
        long lostShot=37;
        int window=19;
        runOnMainSync(()->{
            service.finderShotToken=lostShot;
            service.finderWindow=window;
            service.finderShotPending=true;
            service.finderState=FinderVisual.State.VIDEO;
            service.handler.postDelayed(service.finderTimeout,GuardService.FINDER_SHOT_TIMEOUT_MS);
            service.handler.postDelayed(timer::countDown,GuardService.FINDER_SHOT_TIMEOUT_MS+25);
        });
        check(timer.await(5,TimeUnit.SECONDS),"Finder timeout did not run");
        check(!service.finderShotPending&&service.finderState==FinderVisual.State.UNKNOWN&&service.finderError==-2,
            "Missing screenshot callback left protection or the in-flight request stuck");
        check(!service.isCurrentFinderShot(lostShot,window),"Late callback was accepted after timeout");
        runOnMainSync(()->service.finderShotPending=true);
        check(service.isCurrentFinderShot(service.finderShotToken,window),"A later screenshot could not be accepted");
        runOnMainSync(service::resetFinder);
        check(!service.isCurrentFinderShot(service.finderShotToken,window),"Window reset left a screenshot active");
    }
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    @Override public void onStart(){Bundle result=new Bundle();
        try{
            Rule rule=new Rule();rule.pkg="test.app";rule.name="中文 · 视频规则";Group group=new Group();Selector selector=Selector.id("test.app:id/video");selector.cls="android.view.View";group.all.add(selector);rule.groups.add(group);
            String text=JsonCodec.rules(Collections.singletonList(rule));List<Rule> parsed=JsonCodec.rules(text);
            check(parsed.size()==1&&parsed.get(0).name.equals(rule.name),"Unicode roundtrip failed");
            check(!parsed.get(0).enabled,"disabled flag lost");check(parsed.get(0).groups.get(0).all.get(0).cls.equals(selector.cls),"selector conjunction lost");
            reject(text.replace("\"schemaVersion\": 1","\"schemaVersion\": 2"));
            reject(text.replace("\"groups\": [","\"groupz\": ["));
            reject(text.replace("\"exclude\": []","\"exclude\": {}"));
            reject(text.replace("\"id\": \"test.app:id/video\",", "" ).replace("\"class\": \"android.view.View\"",""));
            reject("{\"schemaVersion\":1,\"rules\":[{\"id\":\"a\",\"name\":\"bad\",\"packageName\":\"test.app\",\"groups\":[{\"none\":[{\"id\":\"normal\"}]}]}]}");
            List<Rule> duplicate=new ArrayList<>();duplicate.add(rule);duplicate.add(rule);reject(JsonCodec.rules(duplicate));
            Page page=new Page();page.pkg="test.app";page.time=123;page.width=1200;page.height=2670;Node node=new Node();node.index=1;node.parent=-1;node.id="test.app:id/video";node.text="中文内容";node.visible=true;node.left=10;node.right=400;node.bottom=700;page.nodes.add(node);
            node.childIndex=7;Page restored=JsonCodec.page(JsonCodec.page(page));check(restored.nodes.size()==1&&restored.nodes.get(0).text.equals(node.text)&&restored.nodes.get(0).right==400&&restored.nodes.get(0).childIndex==7,"snapshot roundtrip failed");
            List<Rule> realRules=JsonCodec.rules(asset("regression-rules.json"));JSONArray cases=new JSONArray(asset("regression-cases.json"));
            for(int i=0;i<cases.length();i++){JSONObject c=cases.getJSONObject(i);Page sample=JsonCodec.page(c.getJSONObject("page"));List<String> hits=new ArrayList<>();for(Rule r:realRules)if(r.matches(sample))hits.add(r.id);String expected=c.getString("expected");check(expected.equals("none")?hits.isEmpty():hits.size()==1&&hits.get(0).equals(expected),"real page regression: "+c.getString("name")+" got "+hits);}
            checkFinderTimeout();
            result.putString("result","PASS "+checks+" checks including "+cases.length()+" sanitized real-page regressions on Android "+android.os.Build.VERSION.SDK_INT);finish(android.app.Activity.RESULT_OK,result);
        }catch(Throwable t){result.putString("failure",t.toString());finish(android.app.Activity.RESULT_CANCELED,result);}
    }
}
