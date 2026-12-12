package cn.local.scrollguard;

import cn.local.scrollguard.core.Core.*;
import org.json.*;
import java.util.*;

final class JsonCodec {
    private JsonCodec() {}
    static String str(JSONObject o,String k) throws JSONException { return o.has(k)?o.getString(k):""; }
    static void keys(JSONObject o,String... allowed) throws JSONException {
        Set<String> set=new HashSet<>(Arrays.asList(allowed));
        for(Iterator<String> it=o.keys();it.hasNext();) {String k=it.next();if(!set.contains(k))throw new JSONException("未知字段: "+k);}
    }
    static JSONArray array(JSONObject o,String key) throws JSONException {
        if(!o.has(key))return null;Object value=o.get(key);if(!(value instanceof JSONArray))throw new JSONException(key+" 必须是数组");return (JSONArray)value;
    }
    static Selector selector(JSONObject o) throws JSONException {
        keys(o,"id","text","desc","class","parentId","clickable","scrollable");
        Selector s=new Selector();s.id=str(o,"id");s.text=str(o,"text");s.desc=str(o,"desc");s.cls=str(o,"class");s.parentId=str(o,"parentId");
        if(o.has("clickable"))s.clickable=o.getBoolean("clickable");if(o.has("scrollable"))s.scrollable=o.getBoolean("scrollable");
        if(s.empty())throw new JSONException("不允许空选择器");return s;
    }
    static void selectors(JSONArray a,List<Selector> list) throws JSONException {
        if(a==null)return;if(a.length()>32)throw new JSONException("每组最多 32 个特征");
        for(int i=0;i<a.length();i++)list.add(selector(a.getJSONObject(i)));
    }
    static List<Rule> rules(String text) throws JSONException {
        if(text.length()>512_000)throw new JSONException("规则文件过大");JSONObject doc=new JSONObject(text);keys(doc,"schemaVersion","rules");
        if(doc.getInt("schemaVersion")!=1)throw new JSONException("不支持的规则版本");JSONArray a=doc.getJSONArray("rules");
        if(a.length()>100)throw new JSONException("最多 100 条规则");List<Rule> out=new ArrayList<>();Set<String> ids=new HashSet<>();
        for(int i=0;i<a.length();i++) {
            JSONObject o=a.getJSONObject(i);keys(o,"id","name","packageName","enabled","status","note","activities","groups","exclude","seek");
            Rule r=new Rule();r.id=o.getString("id");r.name=o.getString("name");r.pkg=o.getString("packageName");r.enabled=o.optBoolean("enabled",false);r.status=o.optString("status","draft");r.note=o.optString("note","");
            if(r.id.trim().isEmpty()||!ids.add(r.id))throw new JSONException("规则 ID 为空或重复");
            if(!r.pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+"))throw new JSONException("包名无效");
            JSONArray acts=array(o,"activities");if(acts!=null)for(int j=0;j<acts.length();j++)r.activities.add(acts.getString(j));
            JSONArray gs=o.getJSONArray("groups");if(gs.length()==0||gs.length()>12)throw new JSONException("需要 1–12 个组合条件");
            for(int j=0;j<gs.length();j++) {JSONObject go=gs.getJSONObject(j);keys(go,"all","any","none");Group g=new Group();selectors(array(go,"all"),g.all);selectors(array(go,"any"),g.any);selectors(array(go,"none"),g.none);if(g.all.isEmpty()&&g.any.isEmpty())throw new JSONException("每组至少需要一个正向页面特征，禁止整包误拦");r.groups.add(g);}
            selectors(array(o,"exclude"),r.exclude);selectors(array(o,"seek"),r.seek);out.add(r);
        }return out;
    }
    static JSONObject selector(Selector s) throws JSONException {
        JSONObject o=new JSONObject();if(!s.id.isEmpty())o.put("id",s.id);if(!s.text.isEmpty())o.put("text",s.text);if(!s.desc.isEmpty())o.put("desc",s.desc);if(!s.cls.isEmpty())o.put("class",s.cls);if(!s.parentId.isEmpty())o.put("parentId",s.parentId);if(s.clickable!=null)o.put("clickable",s.clickable);if(s.scrollable!=null)o.put("scrollable",s.scrollable);return o;
    }
    static JSONArray selectors(List<Selector> ss) throws JSONException {JSONArray a=new JSONArray();for(Selector s:ss)a.put(selector(s));return a;}
    static String rules(List<Rule> rules) throws JSONException {
        JSONArray a=new JSONArray();for(Rule r:rules) {
            JSONArray groups=new JSONArray();for(Group g:r.groups)groups.put(new JSONObject().put("all",selectors(g.all)).put("any",selectors(g.any)).put("none",selectors(g.none)));
            a.put(new JSONObject().put("id",r.id).put("name",r.name).put("packageName",r.pkg).put("enabled",r.enabled).put("status",r.status).put("note",r.note).put("activities",new JSONArray(r.activities)).put("groups",groups).put("exclude",selectors(r.exclude)).put("seek",selectors(r.seek)));
        }return new JSONObject().put("schemaVersion",1).put("rules",a).toString(2);
    }
    static JSONObject page(Page p) throws JSONException {
        JSONArray ns=new JSONArray();for(Node n:p.nodes)ns.put(new JSONObject().put("index",n.index).put("parent",n.parent).put("childIndex",n.childIndex).put("id",n.id).put("text",n.text).put("desc",n.desc).put("class",n.cls).put("bounds",new JSONArray(new int[]{n.left,n.top,n.right,n.bottom})).put("visible",n.visible).put("clickable",n.clickable).put("longClickable",n.longClickable).put("scrollable",n.scrollable).put("editable",n.editable).put("seek",n.seek));
        return new JSONObject().put("packageName",p.pkg).put("activity",p.activity).put("version",p.version).put("width",p.width).put("height",p.height).put("windowId",p.windowId).put("time",p.time).put("complete",p.complete).put("nodes",ns);
    }
    static Page page(JSONObject o) throws JSONException {
        Page p=new Page();p.pkg=o.getString("packageName");p.activity=o.optString("activity");p.version=o.optString("version");p.width=o.getInt("width");p.height=o.getInt("height");p.windowId=o.optInt("windowId");p.time=o.getLong("time");p.complete=o.getBoolean("complete");
        JSONArray ns=o.getJSONArray("nodes");for(int i=0;i<ns.length();i++) {JSONObject j=ns.getJSONObject(i);Node n=new Node();n.index=j.getInt("index");n.parent=j.getInt("parent");n.childIndex=j.optInt("childIndex",-1);n.id=j.getString("id");n.text=j.getString("text");n.desc=j.getString("desc");n.cls=j.getString("class");JSONArray b=j.getJSONArray("bounds");n.left=b.getInt(0);n.top=b.getInt(1);n.right=b.getInt(2);n.bottom=b.getInt(3);n.visible=j.getBoolean("visible");n.clickable=j.getBoolean("clickable");n.longClickable=j.getBoolean("longClickable");n.scrollable=j.getBoolean("scrollable");n.editable=j.getBoolean("editable");n.seek=j.getBoolean("seek");p.nodes.add(n);}return p;
    }
}
