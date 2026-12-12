package cn.local.scrollguard;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import cn.local.scrollguard.core.Core.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Store {
    final Context context;
    final SharedPreferences prefs;
    Store(Context c) {context=c.getApplicationContext();prefs=context.getSharedPreferences("settings",0);}
    List<Rule> load() {
        File f=new File(context.getFilesDir(),"rules.json");if(!f.exists())return new ArrayList<>();
        try{return JsonCodec.rules(new String(new AtomicFile(f).readFully(),StandardCharsets.UTF_8));}
        catch(Exception e){prefs.edit().putBoolean("running",false).putString("error","规则读取失败，已停止："+e.getMessage()).apply();return new ArrayList<>();}
    }
    void save(List<Rule> rules) throws Exception {String json=JsonCodec.rules(rules);JsonCodec.rules(json);write(new File(context.getFilesDir(),"rules.json"),json);}
    static void write(File file,String data) throws IOException {AtomicFile af=new AtomicFile(file);FileOutputStream out=null;try{out=af.startWrite();out.write(data.getBytes(StandardCharsets.UTF_8));af.finishWrite(out);}catch(IOException e){af.failWrite(out);throw e;}}
    boolean allowed(String pkg) {return prefs.getBoolean("app:"+pkg,false);}
    void allow(String pkg,boolean v) {prefs.edit().putBoolean("app:"+pkg,v).apply();}
    List<String> packages() {Set<String> p=new TreeSet<>(Arrays.asList("com.xingin.xhs","com.twitter.android","com.shizhuang.duapp","com.tencent.mm"));for(String k:prefs.getAll().keySet())if(k.startsWith("app:"))p.add(k.substring(4));for(Rule r:load())p.add(r.pkg);return new ArrayList<>(p);}
    List<Page> samples(String pkg,boolean positive) {
        List<Page> list=new ArrayList<>();File dir=new File(context.getFilesDir(),"samples");File[] files=dir.listFiles();if(files==null)return list;
        Arrays.sort(files,Comparator.comparing(File::getName));
        for(File f:files)if(f.getName().startsWith(pkg+"-"+(positive?"pos":"neg")+"-"))try{list.add(JsonCodec.page(new JSONObject(new String(new AtomicFile(f).readFully(),StandardCharsets.UTF_8))));}catch(Exception ignored){}return list;
    }
    void sample(Page p,boolean positive) throws Exception {
        File dir=new File(context.getFilesDir(),"samples");if(!dir.exists()&&!dir.mkdirs())throw new IOException("无法创建采集目录");
        File[] files=dir.listFiles((d,n)->n.startsWith(p.pkg+"-"));if(files!=null&&files.length>=40)throw new IOException("该应用已有 40 个样本，请清理后采集");
        write(new File(dir,p.pkg+"-"+(positive?"pos":"neg")+"-"+System.currentTimeMillis()+".json"),JsonCodec.page(p).toString(2));
    }
    void clearSamples(String pkg) throws IOException {File[] fs=new File(context.getFilesDir(),"samples").listFiles((d,n)->n.startsWith(pkg+"-"));if(fs!=null)for(File f:fs)if(!f.delete())throw new IOException("无法删除样本");}
}
