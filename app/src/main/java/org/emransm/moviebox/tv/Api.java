package org.emransm.moviebox.tv;

import android.os.Build;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;

/** Native service adapter. Uses fresh guest identity, never phone account data. */
public final class Api {
    static final String NATIVE="https://api6.aoneroom.com",PREFIX="/wefeed-mobile-bff";
    static final String WEB="https://h5-api.aoneroom.com/wefeed-h5api-bff";
    static final String UA="MovieBoxAndroidTV/0.2.1 (Android "+Build.VERSION.RELEASE+"; "+Build.MODEL+")";
    private volatile String webToken="",nativeToken="";
    private final JSONObject client;
    private final Map<String,JSONObject> resourceContext=new java.util.concurrent.ConcurrentHashMap<>();
    public Api(String identity) throws JSONException {
        // Existing desktop/Tizen wire-protocol compatibility fields. The APK,
        // User-Agent, device model and store remain independently identified;
        // no upstream certificate, account session or attestation is supplied.
        client=new JSONObject().put("package_name","com.community.oneroom").put("version_name","4.0.03.0930.03").put("version_code",50020104)
            .put("os","android").put("os_version",Build.VERSION.RELEASE).put("device_id",identity).put("gaid",identity.substring(0,16))
            .put("install_ch","independent").put("install_store","sideload").put("brand",Build.BRAND).put("model",Build.MODEL)
            .put("system_language","en").put("net","NETWORK_WIFI").put("region","US").put("timezone",TimeZone.getDefault().getID())
            .put("sp_code","20801").put("X-Child-UID","").put("X-Play-Mode","2").put("X-Idle-Data","1").put("X-Family-Mode","0").put("X-Content-Mode","0");
    }
    static String md5(byte[] bytes) throws Exception {byte[] digest=MessageDigest.getInstance("MD5").digest(bytes);StringBuilder value=new StringBuilder();for(byte b:digest)value.append(String.format(Locale.ROOT,"%02x",b&255));return value.toString();}
    static String encode(String value) throws Exception{return URLEncoder.encode(value,"UTF-8");}
    static String query(Map<String,String> params) throws Exception {StringBuilder out=new StringBuilder();for(Map.Entry<String,String> entry:params.entrySet()){if(out.length()>0)out.append('&');out.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));}return out.toString();}
    static Map<String,String> args(Object... pairs){Map<String,String> result=new TreeMap<>();for(int i=0;i<pairs.length;i+=2)result.put(pairs[i].toString(),String.valueOf(pairs[i+1]));return result;}
    static byte[] read(InputStream stream,int max) throws IOException {try(InputStream input=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[16384];int n;while((n=input.read(buffer))!=-1){if(out.size()+n>max)throw new IOException("Response exceeds limit");out.write(buffer,0,n);}return out.toByteArray();}}
    public Object request(String path,Map<String,String> params,JSONObject body,boolean nativeApi) throws Exception {
        String location=(nativeApi?NATIVE+PREFIX:WEB)+path+(params==null||params.isEmpty()?"":"?"+query(params));
        URL url=new URL(location);HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
        connection.setConnectTimeout(8000);connection.setReadTimeout(10000);connection.setInstanceFollowRedirects(false);
        byte[] payload=body==null?null:body.toString().getBytes(StandardCharsets.UTF_8);String method=payload==null?"GET":"POST";
        connection.setRequestMethod(method);connection.setRequestProperty("Accept","application/json");connection.setRequestProperty("Content-Type","application/json");connection.setRequestProperty("User-Agent",UA);
        String timestamp=String.valueOf(nativeApi?System.currentTimeMillis():System.currentTimeMillis()/1000);
        connection.setRequestProperty("X-Client-Token",timestamp+","+md5(new StringBuilder(timestamp).reverse().toString().getBytes(StandardCharsets.UTF_8)));
        connection.setRequestProperty("X-Client-Info",nativeApi?client.toString():new JSONObject().put("timezone",TimeZone.getDefault().getID()).toString());
        String token=nativeApi?nativeToken:webToken;if(!token.isEmpty())connection.setRequestProperty("Authorization","Bearer "+token);
        if(nativeApi){
            StringBuilder canonical=new StringBuilder(url.getPath());if(params!=null&&!params.isEmpty()){canonical.append('?');for(Map.Entry<String,String> entry:new TreeMap<>(params).entrySet())canonical.append(entry.getKey()).append('=').append(entry.getValue()).append('&');canonical.setLength(canonical.length()-1);}
            String message=method+"\napplication/json\napplication/json\n"+(payload==null?"":payload.length)+"\n"+timestamp+"\n"+(payload==null?"":md5(Arrays.copyOf(payload,Math.min(payload.length,102400))))+"\n"+canonical;
            byte[] key=Base64.decode("76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O",Base64.DEFAULT);Mac signer=Mac.getInstance("HmacMD5");signer.init(new SecretKeySpec(key,"HmacMD5"));
            connection.setRequestProperty("x-tr-signature",timestamp+"|2|"+Base64.encodeToString(signer.doFinal(message.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP));
            connection.setRequestProperty("X-Client-Status","0");
            for(String field:new String[]{"X-Child-UID","X-Play-Mode","X-Idle-Data","X-Family-Mode","X-Content-Mode"})connection.setRequestProperty(field,client.optString(field));
        }else{connection.setRequestProperty("Referer","https://movieboxhd.net/");connection.setRequestProperty("X-Request-Lang","en");connection.setRequestProperty("X-Vip-Restrict","1");}
        try{
            if(payload!=null){connection.setDoOutput(true);try(OutputStream output=connection.getOutputStream()){output.write(payload);}}
            int status=connection.getResponseCode();if(status!=200)throw new IOException("Service unavailable (HTTP "+status+"). Try again.");
            String user=connection.getHeaderField("x-user");if(user!=null){String fresh=new JSONObject(user).optString("token");if(nativeApi)nativeToken=fresh;else webToken=fresh;}
            JSONObject result=new JSONObject(JsonUtf8.decode(read(connection.getInputStream(),4*1024*1024)));
            if(result.optInt("code",0)!=0)throw new IOException(result.optString("message","Service refused this request"));
            return result.has("data")&&!result.isNull("data")?result.get("data"):result;
        }finally{connection.disconnect();}
    }
    public synchronized void warm() throws Exception {if(nativeToken.isEmpty())request("/tab-operating",args("page",1,"tabId",0,"version",""),null,true);}
    public List<JSONObject> home() throws Exception {
        Object result=request("/home",args("host","movieboxhd.net"),null,false);LinkedHashMap<String,JSONObject> found=new LinkedHashMap<>();collect(result,found);
        if(result instanceof JSONObject){JSONArray sections=((JSONObject)result).optJSONArray("operatingList");if(sections!=null)for(int i=0;i<sections.length();i++){
            JSONObject section=sections.optJSONObject(i);JSONObject banner=section==null?null:section.optJSONObject("banner");JSONArray items=banner==null?null:banner.optJSONArray("items");if(items==null)continue;
            for(int j=0;j<items.length();j++){JSONObject row=items.optJSONObject(j);if(row==null)continue;JSONObject subject=row.optJSONObject("subject"),image=row.optJSONObject("image");String id=row.optString("subjectId");JSONObject selected=found.get(id);
                if(subject==null||image==null||selected==null||!id.equals(subject.optString("subjectId"))||row.optInt("subjectType")!=subject.optInt("subjectType")||!selected.optString("title").equals(subject.optString("title"))||!selected.optString("releaseDate").equals(subject.optString("releaseDate")))continue;
                JSONObject art=new JSONObject(image.toString()).put("subjectId",id);selected.put("banner",art);
            }
        }}
        return new ArrayList<>(found.values());
    }
    private void collect(Object value,Map<String,JSONObject> found) throws JSONException {
        if(value instanceof JSONObject){JSONObject item=(JSONObject)value;int type=item.optInt("subjectType");if(item.has("subjectId")&&!item.optString("title").isEmpty()&&(type==1||type==2)){found.put(item.optString("subjectId"),item);return;}Iterator<String> keys=item.keys();while(keys.hasNext())collect(item.opt(keys.next()),found);}
        else if(value instanceof JSONArray){JSONArray array=(JSONArray)value;for(int i=0;i<array.length();i++)collect(array.opt(i),found);}
    }
    static List<JSONObject> items(Object value) throws JSONException {JSONArray list=value instanceof JSONArray?(JSONArray)value:((JSONObject)value).optJSONArray("items");if(list==null)list=((JSONObject)value).optJSONArray("list");List<JSONObject> result=new ArrayList<>();if(list!=null)for(int i=0;i<list.length();i++)if(list.optJSONObject(i)!=null)result.add(list.getJSONObject(i));return result;}
    public List<JSONObject> catalogue(int type,int page,JSONObject filters) throws Exception {JSONObject body=new JSONObject(filters.toString()).put("channelId",type).put("page",page).put("perPage",30);return items(request("/subject/filter",null,body,false));}
    public List<JSONObject> search(String keyword) throws Exception {warm();return items(request("/subject-api/search",args("host",NATIVE),new JSONObject().put("keyword",keyword).put("page",1).put("perPage",30).put("subjectType",0),true));}
    public List<String> suggest(String keyword) throws Exception {warm();Object response=request("/subject-api/search-suggest",args("keyword",keyword,"perPage",8,"resultMode",0),null,true);List<String> result=new ArrayList<>();for(JSONObject item:items(response)){String text=item.optString("title",item.optString("keyword"));if(!text.isEmpty())result.add(text);}return result;}
    public JSONObject detail(JSONObject subject) throws Exception {warm();JSONObject result=(JSONObject)request("/subject-api/get",args("host",NATIVE,"subjectId",subject.getString("subjectId")),null,true);if(result.optInt("subjectType")==2){JSONObject seasons=(JSONObject)request("/subject-api/season-info",args("host",NATIVE,"subjectId",subject.getString("subjectId")),null,true);result.put("seasons",seasons.optJSONArray("seasons"));}return result;}
    private JSONObject resources(JSONObject subject,int season,int episode,int quality) throws Exception{return (JSONObject)request("/subject-api/resource",args("host",NATIVE,"subjectId",subject.getString("subjectId"),"page",1,"perPage",20,"all",0,"startPosition",1,"endPosition",1,"pagerMode",season>0?2:0,"resolution",quality,"se",season,"epFrom",episode,"epTo",episode),null,true);}
    private static final java.util.regex.Pattern BAD_OFFER=java.util.regex.Pattern.compile(
        "(?i)(?<![a-z0-9])((hd|hq)?[ ._-]?cam(rip|print)?|ts|tc|telecine|telesync|trailer|teaser|preview|screener|low quality|coming soon|unavailable)(?![a-z0-9])");
    private static boolean usable(JSONObject row){
        if(row!=null&&row.has("isAvailable")&&!row.optBoolean("isAvailable")&&row.optInt("isAvailable")!=1)return false;
        if(row==null||row.has("hasResource")&&!row.optBoolean("hasResource")&&row.optInt("hasResource")!=1)return false;
        for(String field:new String[]{"isCam","isCAM","cam","isTrailer","isPreview","isComingSoon","isForbid","limited","vipLocked","vip_locked","isVip","locked","requireMemberType","requiredVipLevel","isUnavailable","isLowQuality"})
            if(!row.optString(field).matches("(?i)false|0|"))return false;
        for(String field:new String[]{"title","name","quality","qualityTag","qualityLabel","versionName","resourceName","fileName","status","tags","labels","corner"})
            if(BAD_OFFER.matcher(row.optString(field)).find())return false;
        return !row.has("accessStrategy")||usable(row.optJSONObject("accessStrategy"));
    }
    private static boolean validAddress(String link){
        try{URI uri=new URI(link);return "https".equals(uri.getScheme())&&uri.getHost()!=null&&uri.getUserInfo()==null&&uri.getPath().length()>1;}
        catch(Exception e){return false;}
    }
    private static boolean featuredCandidate(JSONObject row){
        String country=row.optString("countryName",row.optString("country",row.optString("countryCode")));
        String lang=row.optString("originalLanguage",row.optString("originalLanguageCode",row.optString("language",row.optString("lanCode")))).split("[-_]")[0];
        boolean us=country.matches("(?i)us|usa|united states( of america)?")&&lang.matches("(?i)en|eng|english|");
        boolean india=country.matches("(?i)in|india|ind")&&(lang.matches("(?i)hi|hin|hindi")||
            (lang.isEmpty()&&(row.optString("industry")+" "+row.optString("genre")+" "+row.optString("tags")).toLowerCase(Locale.ROOT).contains("bollywood")));
        if(!(us||india)||!usable(row)||row.optString("title").trim().matches("(?i)unknown|untitled|n/a|")||
            row.optString("subjectId").matches("0|")||row.optJSONObject("cover")==null||!validAddress(row.optJSONObject("cover").optString("url")))return false;
        int type=row.optInt("subjectType");
        if(type!=1&&type!=2)return false;
        JSONObject season=type==2?row.optJSONObject("currentSeason"):null;
        if(season!=null&&!usable(season))return false;
        String date=row.optString("releaseDate");
        if(type==2)date=season==null?row.optString("seasonReleaseDate",date):season.optString("releaseDate",date);
        java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US);fmt.setLenient(false);
        try{
            long days=fmt.parse(fmt.format(new Date())).getTime()-fmt.parse(date).getTime();
            if(days<0||days>365L*86400000)return false;
        }catch(Exception e){return false;}
        for(String key:new String[]{"rank","popularityRank","trendingRank","isTrending","isPopular","trending","imdbVotes","imdbRatingCount","imdbVoteCount"})
            if(row.optBoolean(key)||row.optInt(key)>=(key.startsWith("imdb")?1000:1))return true;
        return false;
    }
    List<JSONObject> featured(List<JSONObject> rows,java.util.concurrent.Callable<Boolean> stale){
        List<JSONObject> shuffled=new ArrayList<>(rows),result=new ArrayList<>();
        Collections.shuffle(shuffled);
        Set<String> ids=new HashSet<>(),names=new HashSet<>(),covers=new HashSet<>();int remaining=8;
        for(JSONObject subject:shuffled)try{
            if(remaining==0||stale.call())break;
            if(!featuredCandidate(subject))continue;
            String name=subject.optString("title").toLowerCase(Locale.ROOT).replaceFirst("\\s*\\[[a-z]+\\]$","").trim();
            if(!ids.add(subject.optString("subjectId"))||!names.add(name)||!covers.add(subject.getJSONObject("cover").getString("url").split("\\?")[0]))continue;
            JSONObject season=subject.optJSONObject("currentSeason");int type=subject.optInt("subjectType");
            int se=type==1?0:season!=null?season.optInt("se",1):subject.optInt("currentSeason",subject.optInt("seasonNumber",1));
            int ep=type==1?0:season!=null?season.optInt("firstEpisode",1):1;
            if(type==2&&(se<1||ep<1))continue;
            remaining--;warm();JSONObject batch=resources(subject,se,ep,1080);
            if(!usable(batch))continue;
            Playback policy=new Playback();restrictions(policy,batch,true);
            JSONArray list=batch.optJSONArray("list");
            if(list==null)continue;
            boolean clean=false;
            for(int i=0;i<list.length();i++){
                JSONObject row=list.optJSONObject(i);if(row==null)continue;
                int q=row.optInt("resolution",batch.optInt("resolution"));
                long size=row.optLong("size"),duration=row.optLong("duration");
                String link=row.optString("resourceLink");
                if(policy.locked.contains(q)||link.isEmpty()||!Policies.eligibleResource(type,se,ep,row.optInt("se"),row.optInt("ep"),row.optInt("requireMemberType"),row.optBoolean("vipLocked"),q,size,duration))continue;
                if(!usable(row)||size<3145728||duration<300||!validAddress(link)||BAD_OFFER.matcher(new URI(link).getPath()).find()){
                    clean=false;break;
                }
                clean=true;
            }
            if(clean)result.add(subject);
        }catch(Exception error){break;}
        return result;
    }
    static final class Playback {
        final List<JSONObject> streams=new ArrayList<>();
        final Set<Integer> allowed=new TreeSet<>(Collections.reverseOrder()), locked=new HashSet<>();
        final List<Integer> retry=new ArrayList<>();
    }
    private static void restrictions(Playback result,JSONObject batch,boolean initial){
        JSONArray qualities=batch.optJSONArray("collectionResolutions");
        if(qualities!=null)for(int i=0;i<qualities.length();i++){
            JSONObject row=qualities.optJSONObject(i);if(row==null)continue;
            int q=row.optInt("resolution");
            if(row.optInt("requireMemberType")!=0||row.optBoolean("vipLocked"))result.locked.add(q);
            else if(initial&&q>0&&q<=2160)result.allowed.add(q);
        }
        JSONArray list=batch.optJSONArray("list");
        if(list!=null)for(int i=0;i<list.length();i++){
            JSONObject row=list.optJSONObject(i);if(row==null)continue;
            if(row.optInt("requireMemberType")!=0||row.optBoolean("vipLocked"))
                result.locked.add(row.optInt("resolution",batch.optInt("resolution")));
        }
    }
    private List<JSONObject> playable(Playback result,List<JSONObject> batches,JSONObject subject,int season,int episode,boolean recovery) throws JSONException {
        Map<Integer,JSONObject> selected=new TreeMap<>(Collections.reverseOrder());
        int type=subject.optInt("subjectType");
        for(JSONObject batch:batches){JSONArray list=batch.optJSONArray("list");if(list==null)continue;for(int i=0;i<list.length();i++){
            JSONObject row=list.getJSONObject(i);int q=row.optInt("resolution",batch.optInt("resolution"));
            if(recovery&&(q<=480||(!result.allowed.isEmpty()&&!result.allowed.contains(q))||!validAddress(row.optString("resourceLink"))))continue;
            if(result.locked.contains(q)||!Policies.eligibleResource(type,season,episode,row.optInt("se"),row.optInt("ep"),row.optInt("requireMemberType"),row.optBoolean("vipLocked"),q,row.optLong("size"),row.optLong("duration")))continue;
            String link=row.optString("resourceLink");if(!link.startsWith("https://"))continue;
            row.put("resolution",q);
            JSONObject old=selected.get(q);if(old==null||row.optLong("size")>old.optLong("size"))selected.put(q,row);
            resourceContext.put(subject.optString("subjectId")+":"+row.optString("resourceId"),row);
        }}
        return new ArrayList<>(selected.values());
    }
    public Playback playback(JSONObject subject,int season,int episode) throws Exception {
        warm();int type=subject.optInt("subjectType");if(type==1){season=0;episode=0;}else if(type==2&&(season<1||episode<1))throw new IOException("Choose a season and episode first.");
        Playback result=new Playback();
        JSONObject first=resources(subject,season,episode,1080);
        restrictions(result,first,true);
        List<JSONObject> batches=new ArrayList<>();batches.add(first);
        boolean retryable=true;
        for(int q:result.allowed)if(q!=1080&&!result.locked.contains(q)){
            try{
                JSONObject batch=resources(subject,season,episode,q);
                restrictions(result,batch,false);batches.add(batch);
            }catch(Exception error){if(!Policies.transientFailure(error)){retryable=false;break;}}
        }
        result.streams.addAll(playable(result,batches,subject,season,episode,false));
        if(result.streams.isEmpty())throw new IOException("No playable unlocked source is available for this selection.");
        if(retryable&&result.locked.isEmpty()&&result.streams.size()==1&&result.streams.get(0).optInt("resolution")==480){
            if(result.allowed.isEmpty())result.retry.add(1080);
            for(int q:result.allowed)if(q>480&&!result.locked.contains(q)&&result.retry.size()<3)result.retry.add(q);
        }
        return result;
    }
    List<JSONObject> refreshQualities(Playback result,JSONObject subject,int season,int episode) throws JSONException {
        if(subject.optInt("subjectType")==1)season=episode=0;
        List<JSONObject> batches=new ArrayList<>();
        for(int q:result.retry){
            if(result.locked.contains(q))continue;
            try{
                JSONObject batch=resources(subject,season,episode,q);
                restrictions(result,batch,false);batches.add(batch);
            }catch(Exception error){if(!Policies.transientFailure(error))break;}
        }
        return playable(result,batches,subject,season,episode,true);
    }
    public List<JSONObject> captions(JSONObject subject,JSONObject stream) throws Exception {
        JSONArray ext=stream.optJSONArray("extCaptions");if(ext!=null&&ext.length()>0)return items(ext);
        Object response=request("/subject-api/get-ext-captions",args("host",NATIVE,"subjectId",subject.getString("subjectId"),"resourceId",stream.optString("resourceId"),"episode",stream.optInt("episode",stream.optInt("ep"))),null,true);
        if(response instanceof JSONArray)return items(response);
        JSONObject result=(JSONObject)response;for(String key:new String[]{"captions","extCaptions","list","items"})if(result.optJSONArray(key)!=null)return items(result.getJSONArray(key));
        return Collections.emptyList();
    }
    public static byte[] download(String location,int max) throws Exception {
        URL url=new URL(location);if(!"https".equals(url.getProtocol()))throw new IOException("Only HTTPS downloads are supported.");
        HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();connection.setConnectTimeout(8000);connection.setReadTimeout(10000);connection.setRequestProperty("User-Agent",UA);
        try{if(connection.getResponseCode()!=200)throw new IOException("Download unavailable");return read(connection.getInputStream(),max);}finally{connection.disconnect();}
    }
    public static String artwork(String location,int width){
        try{android.net.Uri uri=android.net.Uri.parse(location);String host=uri.getHost();if(!"https".equals(uri.getScheme())||host==null||!(host.equals("aoneroom.com")||host.endsWith(".aoneroom.com"))||uri.getPath()==null||!uri.getPath().startsWith("/image/"))return location;
            android.net.Uri.Builder builder=uri.buildUpon().clearQuery();for(String key:uri.getQueryParameterNames())if(!key.equals("x-oss-process"))for(String value:uri.getQueryParameters(key))builder.appendQueryParameter(key,value);
            return builder.appendQueryParameter("x-oss-process","image/resize,w_"+Math.max(120,Math.min(1280,width))+"/format,webp").build().toString();
        }catch(Exception ignored){return location;}
    }
}
