package cn.local.scrollguard;

import android.app.*;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import cn.local.scrollguard.core.Core;
import cn.local.scrollguard.core.Core.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class MainActivity extends Activity {
    Store store;LinearLayout body;String exportText="";TextView serviceStatus;
    Button accessibilityButton;
    Switch runningToggle;
    long waitingSince=-1;
    final android.os.Handler statusHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    final Runnable refreshStatus=new Runnable(){public void run(){updateServiceStatus();statusHandler.postDelayed(this,1000);}};
    final String[] pkgs={"com.xingin.xhs","com.twitter.android","com.shizhuang.duapp","com.tencent.mm"};
    final String[] labels={"小红书","X / Twitter","得物","微信 · 仅视频号"};
    @Override public void onCreate(Bundle b){super.onCreate(b);store=new Store(this);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);}
    @Override protected void onResume(){super.onResume();render();statusHandler.removeCallbacks(refreshStatus);statusHandler.post(refreshStatus);}
    @Override protected void onPause(){statusHandler.removeCallbacks(refreshStatus);super.onPause();}
    int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    void text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(Color.rgb(25,42,38));v.setTextIsSelectable(true);v.setPadding(0,dp(6),0,dp(6));body.addView(v);}
    Button button(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);body.addView(b,new LinearLayout.LayoutParams(-1,-2));b.setOnClickListener(v->action.run());return b;}
    Switch toggle(String label,boolean checked,java.util.function.Consumer<Boolean> action){Switch s=new Switch(this);s.setText(label);s.setTextSize(16);s.setPadding(0,dp(12),0,dp(12));s.setChecked(checked);body.addView(s);s.setOnCheckedChangeListener((b,v)->action.accept(v));return s;}
    String label(String pkg){for(int i=0;i<pkgs.length;i++)if(pkgs[i].equals(pkg))return labels[i];try{return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception e){return pkg;}}
    boolean serviceEnabled(){
        if(Settings.Secure.getInt(getContentResolver(),Settings.Secure.ACCESSIBILITY_ENABLED,0)==0)return false;
        String services=Settings.Secure.getString(getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if(services==null)return false;
        ComponentName target=new ComponentName(this,GuardService.class);
        for(String entry:services.split(":")){
            if(target.equals(ComponentName.unflattenFromString(entry)))return true;
        }
        return false;
    }
    void updateServiceStatus(){
        boolean running=store.prefs.getBoolean("running",false);
        runningToggle.setChecked(running);
        GuardService service=GuardService.instance;
        if(service!=null){
            waitingSince=-1;
            String state=running?"无障碍已连接 · 止滑运行中":"无障碍已连接 · 止滑已停止";
            if(running&&!service.foregroundError.isEmpty())state+="\n系统限制后台运行，自动保护仍在工作";
            serviceStatus.setText(state);
            accessibilityButton.setVisibility(View.GONE);
        }else if(serviceEnabled()){
            long now=SystemClock.uptimeMillis();
            if(waitingSince<0)waitingSince=now;
            boolean showHelp=now-waitingSince>=5000;
            serviceStatus.setText(showHelp?"无障碍已开启，但系统尚未连接。若持续这样，可在系统设置里关闭再开启止滑。":"无障碍已开启，正在等待系统连接…");
            accessibilityButton.setText("打开无障碍设置");
            accessibilityButton.setVisibility(showHelp?View.VISIBLE:View.GONE);
        }else{
            waitingSince=-1;
            serviceStatus.setText("无障碍未开启");
            accessibilityButton.setText("权限说明与开启无障碍");
            accessibilityButton.setVisibility(View.VISIBLE);
        }
    }
    void render(){
        ScrollView scroll=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(22),dp(24),dp(22),dp(40));body.setBackgroundColor(0xfff5f7f3);scroll.addView(body);setContentView(scroll);
        getWindow().getDecorView().setOnApplyWindowInsetsListener((v,insets)->{if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());scroll.setPadding(bars.left,bars.top,bars.right,bars.bottom);}else{scroll.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());}return insets;});
        text("止滑",30);text("看完这一条，然后主动选择。",16);text("0.1.5 · 真机实验版\n小红书、X、得物按已启用规则识别；微信视频号当前只验证了群聊分享视频路径。",13);
        serviceStatus=new TextView(this);serviceStatus.setTextSize(16);serviceStatus.setTextColor(Color.rgb(25,42,38));serviceStatus.setPadding(0,dp(6),0,dp(6));body.addView(serviceStatus);
        accessibilityButton=button("权限说明与开启无障碍",this::openAccessibility);
        runningToggle=toggle("运行止滑",store.prefs.getBoolean("running",false),v->{
            if(v!=store.prefs.getBoolean("running",false))store.prefs.edit().putBoolean("autoRunConfigured",true).putBoolean("running",v).apply();
            updateServiceStatus();
        });
        updateServiceStatus();
        toggle("显示操作悬浮窗（手动限制 / 采样）",store.prefs.getBoolean("showControls",false),v->store.prefs.edit().putBoolean("showControls",v).apply());
        toggle("微信视频号自动限制（本机画面判别）",store.prefs.getBoolean("wechatFinderAuto",true),v->store.prefs.edit().putBoolean("wechatFinderAuto",v).apply());
        button("立即停止全部限制",()->{if(GuardService.instance!=null)GuardService.instance.stopAll();else store.prefs.edit().putBoolean("autoRunConfigured",true).putBoolean("running",false).apply();render();});
        text("目标应用",22);text("默认在后台识别。微信视频号在当前测试版本使用本机窗口画面区分播放与评论，不保存画面；识别不确定时自动放行。其他应用命中已启用规则才限制拖动。需要手动限制或采集时，临时开启上方操作悬浮窗。",13);
        List<Rule> rules=store.load();
        for(String pkg:store.packages()){
            text(label(pkg),18);String version="未安装";try{version=getPackageManager().getPackageInfo(pkg,0).versionName;}catch(Exception ignored){}
            long count=rules.stream().filter(r->pkg.equals(r.pkg)&&r.enabled).count();String coverage="com.tencent.mm".equals(pkg)?"群聊分享视频路径已实测，其他入口待验证":"部分页面路径已实测，其他路径待验证";text(pkg+"\n版本 "+version+" · 已启用规则 "+count+" · "+coverage,12);
            toggle("允许在此应用识别 / 手动限制",store.allowed(pkg),v->store.allow(pkg,v));
            button("规则与页面样本",()->manage(pkg));
        }
        button("添加其他应用",this::addApp);
        text("规则文件",22);button("导入 JSON 规则（导入后默认禁用）",()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),10));
        button("导出全部规则",()->{try{export(JsonCodec.rules(store.load()),"scrollguard-rules.json");}catch(Exception e){message(e.getMessage());}});
        button("高级编辑全部规则",()->{try{edit(JsonCodec.rules(store.load()));}catch(Exception e){message(e.getMessage());}});
        text("状态与恢复",22);GuardService s=GuardService.instance;if(s!=null)text(s.diagnostic+"\n最近识别耗时 "+s.lastEvalMs+" ms · 已阻断 "+s.blocked+" 次 · 重放失败 "+s.replayFailures+" 次",13);
        String error=store.prefs.getString("error","");if(!error.isEmpty())text("上次异常："+error,13);
        text("可下拉通知栏使用“停止止滑”快捷磁贴（首次手动添加），或按 Home 回到此页停止。开启操作悬浮窗时也可长按它停止。无法恢复时，在系统无障碍设置关闭服务。\n\n本工具不限制使用时长。未覆盖音量键切换、无障碍滚动动作、自动连播及 App 内其他换视频入口。",13);
    }
    void openAccessibility(){
        Intent settings=new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        if(serviceEnabled()){startActivity(settings);return;}
        new AlertDialog.Builder(this).setTitle("无障碍权限用途")
            .setMessage("止滑会读取已选择应用的页面结构、控件 ID、非输入框文字与描述，在本机识别视频页并限制滑动。微信视频号候选页会在本机内存中用窗口画面区分视频和评论，画面不会保存或上传。采集的样本只留本机，导出时可能包含私人内容。\n\n操作悬浮窗默认隐藏。系统 Home、通知栏和导航区保持可用。\n\n同意后在系统设置中开启。侧载受限时，可先到应用信息菜单允许受限设置。")
            .setPositiveButton("同意并打开设置",(d,w)->startActivity(settings)).setNegativeButton("取消",null).show();
    }
    void manage(String pkg){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(12),dp(8),dp(12),dp(8));
        List<Rule> rules=store.load();
        TextView help=new TextView(this);help.setText("先运行止滑并打开目标 App，用悬浮面板采集至少 2 个不同视频正样本、2 个普通页负样本。负样本应包含图文、评论、搜索；微信还须聊天与朋友圈。生成后先测试，再自行启用。\n");box.addView(help);
        for(Rule r:rules)if(pkg.equals(r.pkg)){
            Switch sw=new Switch(this);sw.setText(r.name+"\n"+r.status+" · "+r.note);sw.setChecked(r.enabled);box.addView(sw);
            sw.setOnCheckedChangeListener((b,v)->{r.enabled=v;save(rules);});
            Button test=new Button(this);test.setText("测试此规则的全部正负样本");box.addView(test);test.setOnClickListener(v->testRule(r));
            Button del=new Button(this);del.setText("删除规则："+r.name);box.addView(del);del.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("删除这条规则？").setPositiveButton("删除",(d,w)->{rules.remove(r);save(rules);sw.setEnabled(false);del.setEnabled(false);}).setNegativeButton("取消",null).show());
        }
        List<Page> pos=store.samples(pkg,true),neg=store.samples(pkg,false);
        Button generate=new Button(this);generate.setText("从样本生成草稿（正 "+pos.size()+" / 负 "+neg.size()+"）");box.addView(generate);
        generate.setOnClickListener(v->{try{Rule r=Core.generate(pos,neg);r.name=label(pkg)+" · 采样规则";rules.add(r);save(rules);message("已生成禁用草稿。重新打开规则页测试并启用。");}catch(Exception e){message(e.getMessage());}});
        Button inspect=new Button(this);inspect.setText("查看 / 导出页面结构，选择特征建规则");box.addView(inspect);inspect.setOnClickListener(v->sampleList(pkg));
        Button clear=new Button(this);clear.setText("清除本应用样本");box.addView(clear);clear.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("清除本应用全部正负样本？规则保留。").setPositiveButton("清除",(d,w)->{try{store.clearSamples(pkg);message("已清除样本");}catch(Exception e){message(e.getMessage());}}).setNegativeButton("取消",null).show());
        if(!Arrays.asList(pkgs).contains(pkg)){
            Button remove=new Button(this);remove.setText("移除此自定义应用和规则（保留样本）");box.addView(remove);remove.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("移除此应用及其规则？本地样本仍保留。").setPositiveButton("移除",(d,w)->{rules.removeIf(r->pkg.equals(r.pkg));save(rules);store.prefs.edit().remove("app:"+pkg).apply();remove.setEnabled(false);}).setNegativeButton("取消",null).show());
        }
        ScrollView sv=new ScrollView(this);sv.addView(box);new AlertDialog.Builder(this).setTitle(label(pkg)).setView(sv).setPositiveButton("关闭",(d,w)->render()).show();
    }
    void testRule(Rule r){StringBuilder out=new StringBuilder();int falsePos=0,miss=0;List<Page> pos=store.samples(r.pkg,true),neg=store.samples(r.pkg,false);
        for(Page p:pos){String result=r.explain(p);if(!result.equals("命中"))miss++;out.append("正 ").append(p.time).append(": ").append(result).append('\n');}
        for(Page p:neg){String result=r.explain(p);if(result.equals("命中"))falsePos++;out.append("负 ").append(p.time).append(": ").append(result).append('\n');}
        message("正样本漏判 "+miss+" / "+pos.size()+"；负样本误判 "+falsePos+" / "+neg.size()+"\n"+out+"\n仅表示当前样本集结果，不能证明所有页面兼容。规则是否启用不影响此测试。");
    }
    void sampleList(String pkg){List<Page> pages=store.samples(pkg,true);int positiveCount=pages.size();pages.addAll(store.samples(pkg,false));if(pages.isEmpty()){message("请先用悬浮面板采样");return;}
        String[] names=new String[pages.size()];for(int i=0;i<pages.size();i++){Page p=pages.get(i);names[i]=(i<positiveCount?"＋ 视频正样本 ":"− 普通页负样本 ")+new java.text.SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(new Date(p.time))+" · "+p.nodes.size()+" 节点";}
        new AlertDialog.Builder(this).setTitle("本地页面样本").setItems(names,(d,w)->inspect(pages.get(w))).show();
    }
    void inspect(Page p){
        List<Selector> choices=new ArrayList<>();List<String> names=new ArrayList<>();Set<String> unique=new HashSet<>();
        for(Node n:p.nodes)if(n.visible){if(!n.id.isEmpty()&&unique.add("id:"+n.id)){choices.add(Selector.id(n.id));names.add("ID: "+n.id);}
            if(!n.cls.isEmpty()&&unique.add("class:"+n.cls)){Selector s=new Selector();s.cls=n.cls;choices.add(s);names.add("控件类型: "+n.cls);}
            if(!n.desc.isEmpty()&&n.desc.length()<80&&unique.add("desc:"+n.desc)){Selector s=new Selector();s.desc=n.desc;choices.add(s);names.add("描述: "+n.desc);}
            if(!n.text.isEmpty()&&n.text.length()<50&&unique.add("text:"+n.text)){Selector s=new Selector();s.text=n.text;choices.add(s);names.add("文字: "+n.text);}}
        boolean[] selected=new boolean[choices.size()];new AlertDialog.Builder(this).setTitle("选择同时存在的页面特征").setMultiChoiceItems(names.toArray(new String[0]),selected,(d,w,c)->selected[w]=c)
            .setPositiveButton("创建禁用规则",(d,w)->{Rule r=new Rule();r.pkg=p.pkg;r.name=label(p.pkg)+" · 手选特征";Group g=new Group();for(int i=0;i<selected.length;i++)if(selected[i])g.all.add(choices.get(i));if(g.all.size()<2){message("请至少选择两个不同特征，并采集负样本检查误判");return;}r.groups.add(g);List<Rule> rules=store.load();rules.add(r);save(rules);})
            .setNeutralButton("查看 / 导出完整结构",(d,w)->{try{String json=JsonCodec.page(p).toString(2);new AlertDialog.Builder(this).setTitle("仅本地，导出可能含私人内容").setMessage(json).setPositiveButton("导出",(a,b)->export(json,"page-"+p.time+".json")).setNegativeButton("关闭",null).show();}catch(Exception e){message(e.getMessage());}}).setNegativeButton("取消",null).show();
    }
    void addApp(){Intent intent=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);List<ResolveInfo> apps=getPackageManager().queryIntentActivities(intent,0);apps.sort(Comparator.comparing(a->a.loadLabel(getPackageManager()).toString()));
        String[] names=apps.stream().map(a->a.loadLabel(getPackageManager())+"\n"+a.activityInfo.packageName).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle("选择应用").setItems(names,(d,w)->{String p=apps.get(w).activityInfo.packageName;if(!p.equals(getPackageName()))store.allow(p,true);render();}).setNeutralButton("手输包名",(d,w)->{EditText input=new EditText(this);input.setSingleLine();new AlertDialog.Builder(this).setTitle("Android 包名").setView(input).setPositiveButton("添加",(a,b)->{String p=input.getText().toString().trim();if(p.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")&&!p.equals(getPackageName())){store.allow(p,true);render();}else message("包名不正确");}).show();}).show();
    }
    void edit(String json){EditText input=new EditText(this);input.setText(json);input.setTextSize(12);input.setGravity(Gravity.TOP);ScrollView sc=new ScrollView(this);sc.addView(input);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("规则 JSON · 保存前严格校验").setView(sc).setPositiveButton("校验并保存",null).setNegativeButton("取消",null).create();d.setOnShowListener(v->d.getButton(-1).setOnClickListener(w->{try{List<Rule> rules=JsonCodec.rules(input.getText().toString());store.save(rules);changed();d.dismiss();render();}catch(Exception e){message(e.getMessage());}}));d.show();
    }
    void save(List<Rule> rules){try{store.save(rules);changed();}catch(Exception e){message(e.getMessage());}}
    void changed(){store.prefs.edit().putLong("rulesRevision",System.currentTimeMillis()).apply();}
    void export(String value,String filename){exportText=value;startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE,filename).addCategory(Intent.CATEGORY_OPENABLE),11);}
    @Override public void onSaveInstanceState(Bundle b){b.putString("export",exportText);super.onSaveInstanceState(b);}
    @Override protected void onRestoreInstanceState(Bundle b){super.onRestoreInstanceState(b);exportText=b.getString("export","");}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();
        try{if(req==11){try(OutputStream out=getContentResolver().openOutputStream(uri)){if(out==null)throw new IOException("无法创建文件");out.write(exportText.getBytes(StandardCharsets.UTF_8));}message("已导出");}
            if(req==10){String value;try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("无法读取文件");ByteArrayOutputStream buffer=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int size;while((size=in.read(chunk))!=-1){buffer.write(chunk,0,size);if(buffer.size()>512_000)throw new IOException("文件超过 512 KB");}byte[] bytes=buffer.toByteArray();if(bytes.length>512_000)throw new IOException("文件超过 512 KB");value=new String(bytes,StandardCharsets.UTF_8);}
                List<Rule> imported=JsonCodec.rules(value),all=store.load();for(Rule r:imported){r.enabled=false;r.status="imported-unverified";r.id=UUID.randomUUID().toString();all.add(r);}if(all.size()>100)throw new IOException("合并后规则超过 100 条");store.save(all);changed();message("已导入 "+imported.size()+" 条，默认禁用；请测试后启用");render();}
        }catch(Exception e){message("文件操作失败："+e.getMessage());}
    }
    void message(String text){new AlertDialog.Builder(this).setMessage(text).setPositiveButton("知道了",null).show();}
}
