package org.emransm.moviebox.tv;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.text.*;
import android.util.LruCache;
import androidx.recyclerview.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.SubtitleView;
import androidx.media3.session.MediaSession;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Native TV UI: no embedded website, JavaScript runtime or phone APK wrapper. */
@androidx.media3.common.util.UnstableApi
public class TvActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService network=new ThreadPoolExecutor(4,4,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(24),new ThreadPoolExecutor.DiscardOldestPolicy()),images=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.DiscardOldestPolicy());
    private final Map<String,List<JSONObject>> catalogueCache=new HashMap<>();
    private final Map<String,Long> cacheTimes=new HashMap<>();
    private final LruCache<String,Bitmap> bitmapCache=new LruCache<String,Bitmap>(12*1024*1024){protected int sizeOf(String key,Bitmap bitmap){return bitmap.getByteCount();}};
    private Library library;private Api api;private float uiScale=1f;
    private FrameLayout root,playerRoot,episodeDrawer;
    private LinearLayout shell,content,controls,playerButtons;
    private TextView status,clock,titleLabel;
    private RecyclerView grid;
    private ExoPlayer player;private PlayerView video;private MediaSession mediaSession;
    private ProgressBar buffering;
    private SeekBar seek;private Button pauseButton;
    private JSONObject subject,currentAudio;
    private List<JSONObject> streams=new ArrayList<>(),captions=new ArrayList<>();
    private final TreeMap<Integer,int[]> seasons=new TreeMap<>();
    private String route="Discover",query="";
    private JSONObject pendingUpdate;private boolean updateInFlight=false;
    private volatile int generation=0;
    private int season=0,episode=0,page=1,streamIndex=0;
    private JSONObject filters=new JSONObject();
    private int bg=0xff090e12,panel=0xff10181e,ink=0xfff0f5f7,accent=0xff48e6b0,secondary=0xffa2b3be,surface=0xff19242c,selectionColor=0xff204238,heroColor=0xff09191d;
    private String themeKey="obsidian",themeName="Obsidian Cinema",themeLayout="sidebar";
    private List<JSONObject> heroSlides=new ArrayList<>();
    private int heroIndex=0;private HeroHeader heroHeader;
    private boolean visibleControls=false,drawerOpen=false,dragging=false,stopped=false,selectionMode=false,nextHintShown=false;
    private final Set<String> selected=new HashSet<>();
    private long pendingSeek=-1,lastSave=0,lastRemoteInput=0;
    private final Runnable hideControls=()->{if(player!=null&&player.isPlaying()&&!drawerOpen){controls.setVisibility(View.GONE);visibleControls=false;}};
    private final Runnable doSeek=()->{if(player!=null&&pendingSeek>=0){long target=Policies.seekPosition(pendingSeek,player.getDuration());pendingSeek=-1;if(target>=0)player.seekTo(target);}};
    private final Runnable showBuffer=()->{if(player!=null&&player.getPlaybackState()==Player.STATE_BUFFERING)buffering.setVisibility(View.VISIBLE);};
    interface Work<T>{T run()throws Exception;} interface Result<T>{void accept(T value)throws Exception;}
    private <T> void work(Work<T> task,Result<T> result){final int request=generation;network.execute(()->{if(request!=generation||Thread.currentThread().isInterrupted())return;try{T value=task.run();ui.post(()->{if(!isFinishing()&&!isDestroyed()&&request==generation)try{result.accept(value);}catch(Exception error){problem(error);}});}catch(Exception error){ui.post(()->{if(!isFinishing()&&!isDestroyed()&&request==generation)problem(error);});}});}
    @Override public void onCreate(Bundle saved){super.onCreate(saved);uiScale=Math.max(.7f,Math.min(1f,getResources().getConfiguration().screenWidthDp/1280f));getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,WindowManager.LayoutParams.FLAG_FULLSCREEN);immersive();
        try{library=new Library(this);api=new Api(library.data.getString("identity"));library.save();applyTheme();root=new FrameLayout(this);root.setBackgroundColor(bg);setContentView(root);browse("Discover");}catch(Exception error){TextView fallback=new TextView(this);fallback.setText("MovieBox could not load local settings. Restart the app.");setContentView(fallback);}
    }
    private void immersive(){getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density*uiScale);}
    private GradientDrawable rounded(int color){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(9));return shape;}
    private TextView text(String value,float size){TextView view=new TextView(this);view.setText(value);view.setTextSize(size*uiScale);view.setTextColor(ink);if(size>=22&&themeKey.equals("eclipse"))view.setTypeface(Typeface.SERIF);view.setPadding(0,dp(4),0,dp(4));return view;}
    private LinearLayout column(){LinearLayout view=new LinearLayout(this);view.setOrientation(LinearLayout.VERTICAL);return view;}
    private LinearLayout row(){LinearLayout view=new LinearLayout(this);view.setOrientation(LinearLayout.HORIZONTAL);view.setGravity(Gravity.CENTER_VERTICAL);return view;}
    private Button button(String label,String description,Runnable action){Button button=new Button(this);button.setText(label);button.setStateListAnimator(null);button.setTextSize(13*uiScale);button.setAllCaps(false);button.setTextColor(ink);button.setContentDescription(description);button.setMinWidth(0);button.setMinimumWidth(0);button.setMinHeight(dp(44));button.setMinimumHeight(dp(44));button.setPadding(dp(15),0,dp(15),0);button.setBackground(rounded(panel));button.setFocusable(true);button.setOnClickListener(v->action.run());focusEffect(button,1.04f);return button;}
    private void focusEffect(View view,float scale){view.setOnFocusChangeListener((v,hasFocus)->{v.animate().scaleX(hasFocus?scale:1).scaleY(hasFocus?scale:1).translationY(hasFocus?-dp(2):0).setDuration(130).start();v.setElevation(hasFocus?dp(8):0);if(v instanceof Button){((Button)v).setTextColor(hasFocus?accent:ink);v.setBackground(rounded(hasFocus?selectionColor:panel));}});}
    private void addButton(LinearLayout parent,Button button){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(44));lp.setMargins(0,0,dp(8),0);parent.addView(button,lp);}
    private void applyTheme(){
        try{
            JSONObject themes=new JSONObject(new String(Api.read(getAssets().open("themes.json"),128000),java.nio.charset.StandardCharsets.UTF_8));
            String selected=library.settings().optString("theme","obsidian").toLowerCase(Locale.ROOT);if(!themes.has(selected))selected="obsidian";
            themeKey=selected;JSONObject theme=themes.getJSONObject(selected);themeName=theme.getString("name");themeLayout=theme.getString("layout");
            bg=Color.parseColor(theme.getString("base"));panel=Color.parseColor(theme.getString("panel"));surface=Color.parseColor(theme.getString("surface"));ink=Color.parseColor(theme.getString("text"));accent=Color.parseColor(theme.getString("accent"));secondary=Color.parseColor(theme.getString("secondary"));selectionColor=Color.parseColor(theme.getString("select"));heroColor=Color.parseColor(theme.getString("hero"));setTheme(getResources().getIdentifier("Theme"+selected.substring(0,1).toUpperCase(Locale.ROOT)+selected.substring(1),"style",getPackageName()));
        }catch(Exception ignored){}
    }
    private ImageView brandLogo(){ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setImageResource(getResources().getIdentifier("logo_"+themeKey,"drawable",getPackageName()));return image;}

    private void appShell(String heading){
        if(heroHeader!=null)heroHeader.stop();heroHeader=null;root.removeAllViews();
        LinearLayout outer=row();outer.setGravity(Gravity.TOP);outer.setPadding(dp(12),dp(12),dp(14),dp(12));outer.setBackgroundColor(bg);root.addView(outer,new FrameLayout.LayoutParams(-1,-1));
        boolean full=themeLayout.equals("sidebar");LinearLayout side=column();side.setPadding(dp(6),dp(7),dp(12),dp(7));outer.addView(side,new LinearLayout.LayoutParams(dp(full?155:68),-1));
        LinearLayout brand=row();brand.addView(brandLogo(),new LinearLayout.LayoutParams(dp(32),dp(39)));if(full){TextView name=text("MovieBox",20);name.setPadding(dp(8),0,0,0);brand.addView(name);}side.addView(brand,new LinearLayout.LayoutParams(-1,dp(61)));
        String[] names={"Discover","Movies","TV Shows","My list","History","Search","Settings"};String[] icons={"⌂","▣","▤","♧","◷","⌕","⚙"};
        for(int i=0;i<names.length;i++){final String name=names[i];if(i==3&&full){TextView label=text("YOUR LIBRARY",10);label.setTextColor(secondary);label.setLetterSpacing(.14f);label.setPadding(dp(10),dp(18),0,dp(8));side.addView(label);}if(i==5){View space=new View(this);side.addView(space,new LinearLayout.LayoutParams(1,0,1));}
            String label=full?icons[i]+"   "+(name.equals("Discover")?"Home":name.equals("History")?"Continue watching":name):icons[i];
            Button nav=button(full?(name.equals("Discover")?"Home":name.equals("History")?"Continue watching":name):"",name,()->browse(name));nav.setCompoundDrawables(new NavIcon(name,secondary,dp(19)),null,null,null);nav.setCompoundDrawablePadding(dp(10));nav.setTextSize((full?12:18)*uiScale);nav.setGravity(full?Gravity.CENTER_VERTICAL|Gravity.START:Gravity.CENTER);nav.setPadding(dp(full?10:2),0,dp(3),0);nav.setStateListAnimator(null);nav.setBackground(rounded(name.equals(route)?selectionColor:Color.TRANSPARENT));if(name.equals(route))nav.setTextColor(accent);
            nav.setOnFocusChangeListener((v,focused)->{v.animate().translationY(focused?-dp(2):0).scaleX(focused?1.03f:1).scaleY(focused?1.03f:1).setDuration(130).start();v.setBackground(rounded(focused||name.equals(route)?selectionColor:Color.TRANSPARENT));nav.setTextColor(focused||name.equals(route)?accent:ink);});
            LinearLayout.LayoutParams entry=new LinearLayout.LayoutParams(-1,dp(43));entry.bottomMargin=dp(7);side.addView(nav,entry);
        }
        shell=column();outer.addView(shell,new LinearLayout.LayoutParams(0,-1,1));
        if(themeLayout.equals("top")){
            LinearLayout top=row();top.setPadding(dp(8),0,dp(8),dp(6));top.setBackground(rounded(panel));
            for(String name:new String[]{"Discover","Movies","TV Shows","My list"}){Button item=button(name.equals("Discover")?"Home":name,name,()->browse(name));item.setCompoundDrawables(new NavIcon(name,secondary,dp(16)),null,null,null);item.setCompoundDrawablePadding(dp(8));item.setTextSize(13*uiScale);if(name.equals(route)){item.setTextColor(accent);item.setBackground(rounded(selectionColor));}addButton(top,item);}shell.addView(top,new LinearLayout.LayoutParams(-1,dp(42)));
        }
        LinearLayout topbar=row();TextView breadcrumb=text("MovieBox  /  "+heading,12);breadcrumb.setTextColor(secondary);topbar.addView(breadcrumb,new LinearLayout.LayoutParams(0,dp(43),1));
        addButton(topbar,button("⌕  Search movies, series, anime","Search",()->browse("Search")));shell.addView(topbar,new LinearLayout.LayoutParams(-1,dp(51)));
        LinearLayout canvas=column();canvas.setPadding(dp(13),dp(10),dp(13),dp(8));canvas.setBackground(rounded(panel));shell.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout headingRow=row();titleLabel=text(heading.equals("History")?"Continue watching":heading,26);headingRow.addView(titleLabel,new LinearLayout.LayoutParams(0,dp(52),1));
        if(route.equals("Movies")||route.equals("TV Shows"))addButton(headingRow,button("Filters","Filter catalogue",this::filterDialog));
        if(route.equals("My list")||route.equals("History")){
            addButton(headingRow,button(selectionMode?"Done":"Select","Select titles to remove",()->{selectionMode=!selectionMode;selected.clear();browse(route);}));
            if(selectionMode){addButton(headingRow,button("Select all","Select all visible titles",()->{if(grid!=null&&grid.getAdapter() instanceof Posters){for(JSONObject item:((Posters)grid.getAdapter()).items)selected.add(item.optString("subjectId"));grid.getAdapter().notifyDataSetChanged();}}));addButton(headingRow,button("Remove","Remove selected titles",this::removeSelected));}
        }
        if(!heading.equals("Discover"))canvas.addView(headingRow);
        content=column();canvas.addView(content,new LinearLayout.LayoutParams(-1,0,1));status=text("",11);status.setTextColor(secondary);canvas.addView(status);
    }

    private void browse(String name){releasePlayer();generation++;route=name;subject=null;page=1;if(!name.equals("History")&&!name.equals("My list")){selectionMode=false;selected.clear();}appShell(name);
        if(name.equals("Settings")){settings();return;}if(name.equals("Search")){searchScreen();return;}
        if(name.equals("My list")||name.equals("History")){try{showTitles(library.listing(name.equals("History")?"history":"list"),false);}catch(Exception e){problem(e);}return;}
        String key=name+filters.toString();List<JSONObject> cached=catalogueCache.get(key);if(cached!=null){showTitles(cached,false);if(System.currentTimeMillis()-(cacheTimes.containsKey(key)?cacheTimes.get(key):0L)<300000)return;}
        status.setText(cached==null?"Loading titles…":"Checking for new titles…");work(()->name.equals("Discover")?api.home():api.catalogue(name.equals("Movies")?1:2,1,filters),items->{catalogueCache.put(key,items);cacheTimes.put(key,System.currentTimeMillis());showTitles(items,false);status.setText(items.size()+" titles · Choose with your remote");});}
    private void showTitles(List<JSONObject> titles,boolean append){
        if(append&&grid!=null&&grid.getAdapter() instanceof Posters){Posters adapter=(Posters)grid.getAdapter();Set<String> ids=new HashSet<>();for(JSONObject item:adapter.items)ids.add(item.optString("subjectId"));for(JSONObject item:titles)if(ids.add(item.optString("subjectId")))adapter.items.add(item);adapter.notifyDataSetChanged();return;}
        content.removeAllViews();if(titles.isEmpty()){content.addView(text("Nothing here yet. Browse titles or try another search.",18));return;}
        grid=new RecyclerView(this);int columns=themeLayout.equals("sidebar")?5:6;GridLayoutManager manager=new GridLayoutManager(this,columns);manager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup(){public int getSpanSize(int position){return position==0&&grid.getAdapter() instanceof Posters&&((Posters)grid.getAdapter()).featured?columns:1;}});grid.setLayoutManager(manager);grid.setClipToPadding(false);grid.setPadding(dp(5),dp(10),dp(5),dp(15));grid.setItemAnimator(null);grid.setAdapter(new Posters(titles));content.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        if(route.equals("Movies")||route.equals("TV Shows")){Button more=button("Load more","Load next catalogue page",()->{final int next=page+1;work(()->api.catalogue(route.equals("Movies")?1:2,next,filters),items->{page=next;showTitles(items,true);status.setText(items.isEmpty()?"No more titles available.":"Loaded page "+page);});});content.addView(more);}
        ui.post(()->{if(route.equals("Discover")&&heroHeader!=null)heroHeader.watch.requestFocus();else if(grid!=null&&grid.getChildCount()>0)grid.getChildAt(0).requestFocus();});
    }
    private class Posters extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        final List<JSONObject> items;
        boolean featured;
        Posters(List<JSONObject> value){
            items=new ArrayList<>(value);setHasStableIds(false);
            if(route.equals("Discover")){
                heroSlides=new ArrayList<>();heroIndex=0;
                int request=generation;
                work(()->api.featured(value,()->generation!=request),offers->{
                    if(grid==null||grid.getAdapter()!=this||offers.isEmpty())return;
                    heroSlides=offers;featured=true;notifyItemInserted(0);
                });
            }
        }
        @Override public int getItemViewType(int position){return featured&&position==0?1:0;}
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent,int type){if(type==1){heroHeader=new HeroHeader();return new RecyclerView.ViewHolder(heroHeader){};}LinearLayout card=column();card.setPadding(dp(7),dp(7),dp(7),dp(7));card.setFocusable(true);card.setClickable(true);card.setBackground(rounded(Color.TRANSPARENT));focusEffect(card,1.045f);RecyclerView.LayoutParams lp=new RecyclerView.LayoutParams(-1,dp(251));lp.setMargins(dp(5),dp(5),dp(5),dp(9));card.setLayoutParams(lp);ImageView cover=new ImageView(TvActivity.this);cover.setScaleType(ImageView.ScaleType.FIT_CENTER);card.addView(cover,new LinearLayout.LayoutParams(-1,dp(193)));TextView title=text("",14);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(title);return new Poster(card,cover,title);}
        @Override public void onBindViewHolder(RecyclerView.ViewHolder raw,int position){if(getItemViewType(position)==1){((HeroHeader)raw.itemView).update();return;}Poster holder=(Poster)raw;JSONObject item=items.get(position-(featured?1:0));holder.title.setText((selected.contains(item.optString("subjectId"))?"✓ ":"")+item.optString("title"));holder.itemView.setContentDescription(item.optString("title"));loadPoster(holder.cover,coverUrl(item));holder.itemView.setOnClickListener(v->{if(selectionMode){String id=item.optString("subjectId");if(!selected.add(id))selected.remove(id);int bound=holder.getBindingAdapterPosition();if(bound!=RecyclerView.NO_POSITION)notifyItemChanged(bound);}else openDetail(item);});}
        @Override public void onViewRecycled(RecyclerView.ViewHolder raw){if(raw instanceof Poster){Poster holder=(Poster)raw;holder.cover.setTag(null);holder.cover.setImageDrawable(null);}else ((HeroHeader)raw.itemView).stop();}
        @Override public void onViewAttachedToWindow(RecyclerView.ViewHolder holder){if(holder.itemView instanceof HeroHeader)((HeroHeader)holder.itemView).start();}
        @Override public void onViewDetachedFromWindow(RecyclerView.ViewHolder holder){if(holder.itemView instanceof HeroHeader)((HeroHeader)holder.itemView).stop();}
        @Override public int getItemCount(){return items.size()+(featured?1:0);}
    }
    private class HeroHeader extends LinearLayout {
        final FrameLayout hero;final ImageView art,watermark;final TextView name,metadata,counter;final Button watch;Button pause;boolean rotating=true,attached=false;
        final Runnable advance=new Runnable(){public void run(){if(attached&&rotating&&player==null&&route.equals("Discover")&&!stopped&&!heroSlides.isEmpty()&&SystemClock.elapsedRealtime()-lastRemoteInput>5000){heroIndex=(heroIndex+1)%heroSlides.size();update();}if(attached)ui.postDelayed(this,7000);}};
        HeroHeader(){super(TvActivity.this);setOrientation(VERTICAL);setPadding(dp(5),dp(2),dp(5),dp(8));setLayoutParams(new RecyclerView.LayoutParams(-1,dp(255)));
            hero=new FrameLayout(TvActivity.this);hero.setBackground(rounded(heroColor));hero.setClipToOutline(true);addView(hero,new LinearLayout.LayoutParams(-1,dp(180)));
            art=new ImageView(TvActivity.this);art.setScaleType(ImageView.ScaleType.CENTER_CROP);hero.addView(art,new FrameLayout.LayoutParams(-1,-1));watermark=brandLogo();watermark.setAlpha(.12f);FrameLayout.LayoutParams mark=new FrameLayout.LayoutParams(dp(100),dp(112),Gravity.END|Gravity.CENTER_VERTICAL);mark.rightMargin=dp(45);hero.addView(watermark,mark);
            View shade=new View(TvActivity.this);shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{heroColor,heroColor,(heroColor&0xffffff)|0x66000000,0x00000000}));hero.addView(shade,new FrameLayout.LayoutParams(-1,-1));
            LinearLayout copy=column();copy.setPadding(dp(20),dp(15),dp(20),dp(14));FrameLayout.LayoutParams copyLp=new FrameLayout.LayoutParams(-1,-1);hero.addView(copy,copyLp);
            TextView label=text("LATEST MOVIES + TV SHOWS",10);label.setLetterSpacing(.18f);label.setTextColor(accent);copy.addView(label);
            name=text("Ready when you are",24);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);if(!themeKey.equals("eclipse"))name.setTypeface(null,Typeface.BOLD);copy.addView(name,new LinearLayout.LayoutParams(dp(460),-2));
            metadata=text("",12);metadata.setTextColor(secondary);copy.addView(metadata);View spacer=new View(TvActivity.this);copy.addView(spacer,new LinearLayout.LayoutParams(1,0,1));
            LinearLayout footer=row();LinearLayout actions=row();watch=button("▶ Watch now","Watch the featured title",()->featured(true));watch.setTextColor(bg);watch.setBackground(rounded(accent));watch.setOnFocusChangeListener((v,focus)->{v.animate().translationY(focus?-dp(2):0).scaleX(focus?1.035f:1).scaleY(focus?1.035f:1).setDuration(130).start();});addButton(actions,watch);addButton(actions,button("More info","Featured title details",()->featured(false)));addButton(actions,button("My list","Save featured title",()->{if(heroSlides.isEmpty())return;try{boolean saved=library.toggle(heroSlides.get(heroIndex));toast(saved?"Added to My list":"Removed from My list");}catch(Exception error){problem(error);}}));footer.addView(actions,new LinearLayout.LayoutParams(0,-2,1));
            addButton(footer,button("‹","Previous featured title",()->step(-1)));addButton(footer,button("›","Next featured title",()->step(1)));pause=button("Ⅱ","Pause or resume featured rotation",()->{rotating=!rotating;pause.setText(rotating?"Ⅱ":"▶");});addButton(footer,pause);counter=text("",11);counter.setTextColor(secondary);footer.addView(counter);copy.addView(footer);
            TextView heading=text("Find your next favorite",24);if(!themeKey.equals("eclipse"))heading.setTypeface(null,Typeface.BOLD);heading.setPadding(0,dp(10),0,0);addView(heading);TextView sub=text("Browse something brilliant. Make tonight a movie night.",11);sub.setTextColor(secondary);addView(sub);
        }
        void featured(boolean play){if(!heroSlides.isEmpty())openDetail(heroSlides.get(heroIndex),play);}
        void step(int delta){lastRemoteInput=SystemClock.elapsedRealtime();if(heroSlides.isEmpty())return;heroIndex=(heroIndex+delta+heroSlides.size())%heroSlides.size();update();}
        void start(){attached=true;ui.removeCallbacks(advance);ui.postDelayed(advance,7000);}
        void stop(){attached=false;ui.removeCallbacks(advance);art.setTag(null);}
        void update(){if(heroSlides.isEmpty())return;JSONObject slide=heroSlides.get(heroIndex);name.setText(slide.optString("title"));String date=slide.optString("releaseDate");metadata.setText((date.length()>=4?date.substring(0,4):"")+"  ·  "+(slide.optInt("subjectType")==2?"TV show":"Movie")+"  ·  IMDb "+slide.optString("imdbRatingValue","—"));counter.setText((heroIndex+1)+" / "+heroSlides.size());String url=bannerUrl(slide);watermark.setVisibility(View.VISIBLE);art.setImageDrawable(null);art.setTag(url);if(!url.isEmpty())loadHeroArt(art,url);}
    }
    private String bannerUrl(JSONObject item){
        try{JSONArray verified=new JSONArray(new String(Api.read(getAssets().open("verified-banners.json"),128000),java.nio.charset.StandardCharsets.UTF_8));for(int i=0;i<verified.length();i++){JSONObject record=verified.getJSONObject(i);JSONArray ids=record.getJSONArray("subjectIds"),titles=record.getJSONArray("titles");boolean sameId=false,sameTitle=false;for(int j=0;j<ids.length();j++)if(ids.getString(j).equals(item.optString("subjectId")))sameId=true;for(int j=0;j<titles.length();j++)if(titles.getString(j).equals(item.optString("title")))sameTitle=true;if(sameId&&sameTitle&&item.optString("releaseDate").startsWith(record.getString("year"))&&item.optInt("subjectType")==record.getInt("subjectType"))return record.getString("url");}}catch(Exception ignored){}
        for(String key:new String[]{"stills","banner","backdrop"}){Object value=item.opt(key);JSONArray candidates=value instanceof JSONArray?(JSONArray)value:new JSONArray().put(value);for(int i=0;i<candidates.length();i++){JSONObject candidate=candidates.optJSONObject(i);if(candidate==null)continue;double width=candidate.optDouble("width"),height=candidate.optDouble("height");if(width>=1280&&height>=600&&width/height>=1.45&&width/height<=3.2&&(!candidate.has("subjectId")||candidate.optString("subjectId").equals(item.optString("subjectId"))))return candidate.optString("url");}}return "";
    }
    private void loadHeroArt(ImageView view,String url){images.execute(()->{try{byte[] bytes=Api.download(Api.artwork(url,1280),12*1024*1024);BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);int sample=1;while(bounds.outWidth/sample>1600||bounds.outHeight/sample>1000)sample*=2;BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=sample;Bitmap image=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);ui.post(()->{if(url.equals(view.getTag())&&!isDestroyed()){view.setScaleType(ImageView.ScaleType.MATRIX);view.setImageBitmap(image);view.post(()->{if(!url.equals(view.getTag()))return;float scale=Math.max(view.getWidth()/(float)image.getWidth(),view.getHeight()/(float)image.getHeight());float sourceHeight=view.getHeight()/scale;float y=Math.max(0,Math.min(image.getHeight()-sourceHeight,image.getHeight()*.22f-sourceHeight/2));Matrix matrix=new Matrix();matrix.setScale(scale,scale);matrix.postTranslate((view.getWidth()-image.getWidth()*scale)/2,-y*scale);view.setImageMatrix(matrix);});if(heroHeader!=null&&view==heroHeader.art)heroHeader.watermark.setVisibility(View.GONE);}});}catch(Exception ignored){}});}
    private static class Poster extends RecyclerView.ViewHolder {final ImageView cover;final TextView title;Poster(View view,ImageView cover,TextView title){super(view);this.cover=cover;this.title=title;}}
    private String coverUrl(JSONObject item){Object cover=item.opt("cover");if(cover instanceof JSONObject)return ((JSONObject)cover).optString("url");return cover instanceof String?(String)cover:"";}
    private void loadPoster(ImageView view,String url){view.setTag(url);view.setImageDrawable(rounded(panel));if(!url.startsWith("https://"))return;Bitmap cached=bitmapCache.get(url);if(cached!=null){view.setImageBitmap(cached);return;}
        images.execute(()->{try{byte[] bytes=Api.download(Api.artwork(url,360),8*1024*1024);BitmapFactory.Options size=new BitmapFactory.Options();size.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,size);if(size.outWidth<=0||size.outHeight<=0)return;int sample=1;while(size.outWidth/sample>640||size.outHeight/sample>960)sample*=2;BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=sample;options.inPreferredConfig=Bitmap.Config.RGB_565;Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);if(bitmap!=null){bitmapCache.put(url,bitmap);ui.post(()->{if(url.equals(view.getTag())&&!isDestroyed())view.setImageBitmap(bitmap);});}}catch(Exception ignored){/* Keep a neutral placeholder for this title only. */}});}
    private void searchScreen(){LinearLayout bar=row();AutoCompleteTextView input=new AutoCompleteTextView(this);input.setSingleLine();input.setTextColor(ink);input.setTextSize(18*uiScale);input.setHint("Search movies and TV shows");input.setHintTextColor(0xff899b95);input.setThreshold(2);input.setText(query);bar.addView(input,new LinearLayout.LayoutParams(0,dp(54),1));addButton(bar,button("Search","Search catalogue",()->runSearch(input.getText().toString())));content.addView(bar);LinearLayout results=column();content.addView(results,new LinearLayout.LayoutParams(-1,0,1));content=results;
        input.setOnEditorActionListener((v,action,event)->{runSearch(input.getText().toString());return true;});
        input.addTextChangedListener(new TextWatcher(){Runnable pending;public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int start,int before,int count){if(pending!=null)ui.removeCallbacks(pending);String text=s.toString();if(text.trim().length()<2)return;pending=()->{int request=generation;network.execute(()->{try{List<String> suggestions=api.suggest(text);ui.post(()->{if(request==generation&&input.getText().toString().equals(text)){input.setAdapter(new ArrayAdapter<>(TvActivity.this,android.R.layout.simple_dropdown_item_1line,suggestions));if(input.hasFocus())input.showDropDown();}});}catch(Exception ignored){}});};ui.postDelayed(pending,400);}public void afterTextChanged(Editable e){}});
        input.setOnItemClickListener((parent,view,position,id)->runSearch(input.getText().toString()));input.requestFocus();((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);}
    private void runSearch(String value){query=value.trim();if(query.isEmpty())return;((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(root.getWindowToken(),0);status.setText("Searching…");work(()->api.search(query),items->{showTitles(items,false);status.setText(items.size()+" search results");});}
    private void filterDialog(){
        try{
            JSONObject groups=new JSONObject(new String(Api.read(getAssets().open("catalogue-filters.json"),512000),java.nio.charset.StandardCharsets.UTF_8)).getJSONObject(route.equals("Movies")?"movies":"series");
            groups.put("rate",new JSONArray().put(new JSONObject().put("value","All").put("label","Any rating")).put(new JSONObject().put("value","6").put("label","6+")).put(new JSONObject().put("value","7").put("label","7+")).put(new JSONObject().put("value","8").put("label","8+")).put(new JSONObject().put("value","9").put("label","9+")));
            JSONObject draft=new JSONObject(filters.toString());LinearLayout choices=column();choices.setPadding(dp(15),dp(8),dp(15),dp(8));
            String[] fields={"genre","year","country","classify","sort","rate"},labels={"Genre","Year","Country","Audio / edition","Sort","Minimum rating"};
            for(int index=0;index<fields.length;index++){
                final String field=fields[index],label=labels[index];final JSONArray options=groups.optJSONArray(field);if(options==null)continue;String[] names=new String[options.length()];for(int j=0;j<names.length;j++)names[j]=options.getJSONObject(j).optString("label");
                final Button[] holder=new Button[1];holder[0]=button(label+": "+draft.optString(field,"All"),label,()->new AlertDialog.Builder(this).setTitle(label).setItems(names,(dialog,which)->{try{String value=options.getJSONObject(which).getString("value");if(value.equals("All")||value.isEmpty())draft.remove(field);else if(field.equals("rate"))draft.put(field,new JSONArray().put(value).put("10"));else draft.put(field,value);holder[0].setText(label+": "+names[which]);}catch(Exception error){problem(error);}}).show());choices.addView(holder[0]);
            }
            new AlertDialog.Builder(this).setTitle("Catalogue filters").setView(choices).setPositiveButton("Apply",(dialog,which)->{filters=draft;browse(route);}).setNeutralButton("Reset",(dialog,which)->{filters=new JSONObject();browse(route);}).setNegativeButton("Cancel",null).show();
        }catch(Exception error){problem(error);}
    }
    private void openDetail(JSONObject item){openDetail(item,false);}
    private void openDetail(JSONObject item,boolean autoPlay){releasePlayer();generation++;subject=item;appShell("Details");Button back=button("‹ Back","Back to browsing",()->browse(route));content.addView(back);status.setText("Loading details…");work(()->api.detail(item),detail->{subject=detail;renderDetail();status.setText("Ready · Choose an episode or press Watch");if(autoPlay)playSelection(subject,season,episode,false);});}
    private void readSeasons(){seasons.clear();JSONArray rows=subject.optJSONArray("seasons");if(subject.optInt("subjectType")==2&&rows!=null)for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null||row.optInt("se")<=0)continue;int[] numbers=Policies.episodes(row.optString("allEp"),row.optInt("maxEp"));if(numbers.length>0)seasons.put(row.optInt("se"),numbers);}
        if(seasons.isEmpty()){season=0;episode=0;}else if(!seasons.containsKey(season)){season=seasons.firstKey();episode=seasons.get(season)[0];}else if(!contains(seasons.get(season),episode))episode=seasons.get(season)[0];}
    private static boolean contains(int[] values,int target){for(int value:values)if(value==target)return true;return false;}
    private void renderDetail(){content.removeAllViews();readSeasons();ScrollView scroll=new ScrollView(this);LinearLayout body=column();LinearLayout hero=row();hero.setGravity(Gravity.TOP);ImageView poster=new ImageView(this);poster.setScaleType(ImageView.ScaleType.FIT_CENTER);hero.addView(poster,new LinearLayout.LayoutParams(dp(185),dp(278)));loadPoster(poster,coverUrl(subject));LinearLayout info=column();info.setPadding(dp(24),0,0,0);TextView name=text(subject.optString("title"),29);name.setTypeface(null,Typeface.BOLD);info.addView(name);info.addView(text(subject.optString("releaseDate")+"  ·  "+subject.optString("genre")+"  ·  IMDb "+subject.optString("imdbRatingValue","—"),14));TextView description=text(subject.optString("description"),16);description.setMaxLines(5);description.setEllipsize(android.text.TextUtils.TruncateAt.END);info.addView(description);
        LinearLayout actions=row();Button watch=button("▶ Watch now","Watch or resume",()->playSelection(subject,season,episode,false));addButton(actions,watch);addButton(actions,button(library.contains(subject)?"✓ In my list":"＋ My list","Toggle saved title",()->{try{library.toggle(subject);renderDetail();}catch(Exception e){problem(e);}}));if(subject.optInt("subjectType")==2)addButton(actions,button("Seasons & episodes","Choose season and episode",()->episodeMenu(false)));info.addView(actions);hero.addView(info,new LinearLayout.LayoutParams(0,-2,1));body.addView(hero);
        if(subject.optInt("subjectType")==2){body.addView(text("Season "+season+" · "+(seasons.containsKey(season)?seasons.get(season).length:0)+" episodes",21));if(seasons.containsKey(season)){LinearLayout line=row();HorizontalScrollView episodes=new HorizontalScrollView(this);for(int number:seasons.get(season))addButton(line,button("Episode "+number,"Play episode "+number,()->{episode=number;playSelection(subject,season,episode,false);}));episodes.addView(line);body.addView(episodes);}else body.addView(text("No episode metadata is available for this title.",16));}
        scroll.addView(body);content.addView(scroll,new LinearLayout.LayoutParams(-1,-1));watch.requestFocus();}
    private void episodeMenu(boolean inPlayer){if(seasons.isEmpty())return;if(inPlayer){showEpisodeDrawer();return;}String[] names=new String[seasons.size()];int i=0;for(int number:seasons.keySet())names[i++]="Season "+number;new AlertDialog.Builder(this).setTitle("Choose season").setItems(names,(dialog,which)->{season=new ArrayList<>(seasons.keySet()).get(which);episode=seasons.get(season)[0];renderDetail();}).show();}
    private void playSelection(JSONObject selection,int requestedSeason,int requestedEpisode,boolean fresh){
        releasePlayer();generation++;currentAudio=selection;season=requestedSeason;episode=requestedEpisode;status.setText("Opening video…");
        work(()->api.playback(selection,requestedSeason,requestedEpisode),result->{
            streams=result.streams;streamIndex=0;captions=new ArrayList<>();
            long resume=fresh?0:library.position(subject,season,episode);
            startStream(resume,true,null);loadCaptions();
            if(!result.retry.isEmpty())scheduleQualityRefresh(result,selection,requestedSeason,requestedEpisode);
        });
    }
    private void scheduleQualityRefresh(Api.Playback result,JSONObject selection,int se,int ep){
        int request=generation;
        ui.postDelayed(()->{
            if(player==null||request!=generation||streams!=result.streams)return;
            network.execute(()->{
                if(request!=generation)return;
                try{
                    List<JSONObject> extra=api.refreshQualities(result,selection,se,ep);
                    ui.post(()->{
                        if(player==null||request!=generation||streams!=result.streams)return;
                        long duration=streams.get(0).optLong("duration");
                        if(duration<=0)duration=player.getDuration()/1000;
                        // Append so even an open quality dialog keeps its current selection and indices.
                        for(JSONObject row:extra)if(Policies.sameRuntime(duration,row.optLong("duration")))streams.add(row);
                    });
                }catch(JSONException ignored){/* Keep the active source and controls available. */}
            });
        },2500);
    }
    private MediaItem mediaItem(JSONObject source,File subtitle,String language){MediaItem.Builder item=new MediaItem.Builder().setUri(source.optString("resourceLink"));if(subtitle!=null){String mime=subtitle.getName().endsWith(".vtt")?MimeTypes.TEXT_VTT:MimeTypes.APPLICATION_SUBRIP;item.setSubtitleConfigurations(Collections.singletonList(new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subtitle)).setMimeType(mime).setLanguage(language).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()));}return item.build();}
    private void startStream(long position,boolean play,File subtitle){
        if(player!=null){saveProgress(false);if(mediaSession!=null){mediaSession.release();mediaSession=null;}player.release();player=null;}
        root.removeAllViews();playerRoot=new FrameLayout(this);playerRoot.setBackgroundColor(Color.BLACK);root.addView(playerRoot,new FrameLayout.LayoutParams(-1,-1));
        video=new PlayerView(this);video.setUseController(false);video.setKeepScreenOn(true);video.setFocusable(false);playerRoot.addView(video,new FrameLayout.LayoutParams(-1,-1));
        SubtitleView subtitles=video.getSubtitleView();
        if(subtitles!=null){
            subtitles.setApplyEmbeddedStyles(false);
            int savedSize=library.settings().optInt("subtitleSize",0);
            if(savedSize>0)subtitles.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,savedSize);
            else subtitles.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14);
            subtitles.setStyle(new CaptionStyleCompat(Color.WHITE,Color.TRANSPARENT,Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_NONE,Color.TRANSPARENT,Typeface.DEFAULT));
        }
        DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setUserAgent(Api.UA).setConnectTimeoutMs(8000).setReadTimeoutMs(10000).setAllowCrossProtocolRedirects(false);
        player=new ExoPlayer.Builder(this).setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this,http))).setReleaseTimeoutMs(1000).setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(8000,30000,800,1500).setPrioritizeTimeOverSizeThresholds(true).build()).build();video.setPlayer(player);mediaSession=new MediaSession.Builder(this,player).build();player.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setPreferredTextLanguage(library.settings().optString("subtitleLanguage","en")).build());
        buffering=new ProgressBar(this);FrameLayout.LayoutParams spinner=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.CENTER);playerRoot.addView(buffering,spinner);buffering.setVisibility(View.GONE);
        controls=column();controls.setPadding(dp(18),dp(14),dp(18),dp(12));controls.setBackgroundColor(0xe6101519);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);playerRoot.addView(controls,lp);
        TextView caption=text(subject.optString("title")+(season>0?" · S"+season+" E"+episode:""),17);controls.addView(caption);
        seek=new SeekBar(this);seek.setMax(10000);seek.setContentDescription("Seek video");controls.addView(seek,new LinearLayout.LayoutParams(-1,dp(30)));seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar bar){dragging=true;}public void onProgressChanged(SeekBar bar,int value,boolean user){if(user&&player!=null&&player.getDuration()>0)pendingSeek=player.getDuration()*value/10000;}public void onStopTrackingTouch(SeekBar bar){dragging=false;doSeek.run();showControls(false);}});
        seek.setOnKeyListener((v,key,event)->{if(event.getAction()==KeyEvent.ACTION_DOWN&&(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT)){queueSeek(key==KeyEvent.KEYCODE_DPAD_LEFT?-10000:10000);return true;}return false;});
        HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);playerButtons=row();addButton(playerButtons,button("‹","Back to details",this::leavePlayer));pauseButton=button("Ⅱ","Play or pause",this::togglePlayback);addButton(playerButtons,pauseButton);addButton(playerButtons,button("−10","Seek back ten seconds",()->queueSeek(-10000)));addButton(playerButtons,button("+10","Seek forward ten seconds",()->queueSeek(10000)));clock=text("0:00 / 0:00",13);clock.setMinWidth(dp(110));playerButtons.addView(clock);addButton(playerButtons,button("HD","Video quality",this::qualityDialog));addButton(playerButtons,button("♫","Audio tracks and editions",this::audioDialog));addButton(playerButtons,button("CC","Subtitle language",this::subtitleDialog));if(subject.optInt("subjectType")==2)addButton(playerButtons,button("☷","Seasons and episodes",this::showEpisodeDrawer));addButton(playerButtons,button("↻","Retry source",()->{if(player!=null){player.prepare();player.play();}}));scroll.addView(playerButtons);controls.addView(scroll);
        final ExoPlayer activePlayer=player;final int activeGeneration=generation;player.addListener(new Player.Listener(){@Override public void onPlaybackStateChanged(int state){if(player!=activePlayer||activeGeneration!=generation)return;ui.removeCallbacks(showBuffer);buffering.setVisibility(View.GONE);if(state==Player.STATE_BUFFERING)ui.postDelayed(showBuffer,700);if(state==Player.STATE_ENDED){saveProgress(true);int[] next=nextEpisode();if(next!=null){playSelection(currentAudio,next[0],next[1],true);}else leavePlayer();}}
            @Override public void onIsPlayingChanged(boolean playing){if(player!=activePlayer||activeGeneration!=generation)return;pauseButton.setText(playing?"Ⅱ":"▶");if(playing)showControls(false);}
            @Override public void onPlayerError(PlaybackException error){if(player!=activePlayer||activeGeneration!=generation)return;ui.removeCallbacks(showBuffer);buffering.setVisibility(View.GONE);showControls(true);toast("Playback stopped. Retry, choose another quality, or go back.");}});
        player.setMediaItem(mediaItem(streams.get(streamIndex),subtitle,library.settings().optString("subtitleLanguage","en")),Math.max(0,position));player.prepare();player.setPlayWhenReady(play);nextHintShown=false;showControls(true);immersive();ui.removeCallbacks(tick);ui.post(tick);
    }
    private final Runnable tick=new Runnable(){@Override public void run(){if(player==null)return;long duration=player.getDuration(),position=player.getCurrentPosition();clock.setText(time(position)+" / "+time(duration));if(!dragging&&pendingSeek<0&&duration>0)seek.setProgress((int)Math.min(10000,position*10000/duration));if(SystemClock.elapsedRealtime()-lastSave>5000){saveProgress(false);lastSave=SystemClock.elapsedRealtime();}if(!nextHintShown&&duration>0&&duration-position<30000&&nextEpisode()!=null){nextHintShown=true;Button next=button("Next episode","Play next episode now",()->{int[] value=nextEpisode();if(value!=null)playSelection(currentAudio,value[0],value[1],true);});addButton(playerButtons,next);}ui.postDelayed(this,500);}};
    private String time(long millis){if(millis<0)return "—";long seconds=millis/1000;return seconds>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60):String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);}
    private void queueSeek(long delta){if(player==null)return;long duration=player.getDuration();long target=Policies.seekPosition((pendingSeek>=0?pendingSeek:player.getCurrentPosition())+delta,duration);if(target<0)return;pendingSeek=target;seek.setProgress((int)(target*10000/duration));clock.setText(time(target)+" / "+time(duration));ui.removeCallbacks(doSeek);ui.postDelayed(doSeek,250);showControls(false);}
    private void togglePlayback(){if(player==null)return;if(player.getPlayWhenReady())player.pause();else player.play();showControls(false);}
    private void showControls(boolean focus){if(player==null)return;controls.setVisibility(View.VISIBLE);visibleControls=true;ui.removeCallbacks(hideControls);ui.postDelayed(hideControls,4000);if(focus)pauseButton.requestFocus();}
    private void saveProgress(boolean complete){if(player==null||subject==null)return;try{library.progress(subject,season,episode,player.getCurrentPosition(),player.getDuration(),complete);}catch(Exception ignored){}}
    private void releasePlayer(){ui.removeCallbacks(tick);ui.removeCallbacks(hideControls);ui.removeCallbacks(showBuffer);ui.removeCallbacks(doSeek);pendingSeek=-1;if(player!=null){saveProgress(player.getPlaybackState()==Player.STATE_ENDED);if(video!=null)video.setPlayer(null);if(mediaSession!=null){mediaSession.release();mediaSession=null;}player.release();player=null;}drawerOpen=false;visibleControls=false;}
    private void leavePlayer(){releasePlayer();generation++;if(subject!=null){appShell("Details");renderDetail();}else browse(route);}
    private int[] nextEpisode(){if(subject==null||subject.optInt("subjectType")!=2)return null;for(Map.Entry<Integer,int[]> entry:seasons.entrySet())for(int number:entry.getValue())if(entry.getKey()>season||(entry.getKey()==season&&number>episode))return new int[]{entry.getKey(),number};return null;}
    private void qualityDialog(){String[] names=new String[streams.size()];for(int i=0;i<names.length;i++)names[i]=streams.get(i).optInt("resolution")+"p";new AlertDialog.Builder(this).setTitle("Video quality").setSingleChoiceItems(names,streamIndex,(dialog,which)->{if(player==null)return;long position=player.getCurrentPosition();boolean playing=player.getPlayWhenReady();streamIndex=which;dialog.dismiss();startStream(position,playing,null);loadCaptions();}).setNegativeButton("Close",null).show();}
    private void audioDialog(){List<Tracks.Group> groups=player==null?Collections.emptyList():player.getCurrentTracks().getGroups();List<String> names=new ArrayList<>();List<Runnable> actions=new ArrayList<>();for(Tracks.Group group:groups)if(group.getType()==C.TRACK_TYPE_AUDIO)for(int i=0;i<group.length;i++){if(!group.isTrackSupported(i))continue;final int index=i;Format format=group.getTrackFormat(i);names.add(format.label!=null?format.label:format.language!=null?format.language:"Original audio");actions.add(()->{if(player!=null)player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setOverrideForType(new TrackSelectionOverride(group.getMediaTrackGroup(),index)).build());});}
        JSONArray dubs=subject.optJSONArray("dubs");if(dubs!=null)for(int i=0;i<dubs.length();i++){JSONObject dub=dubs.optJSONObject(i);if(dub==null||dub.optInt("type",-1)!=0||dub.optString("subjectId").isEmpty())continue;names.add(dub.optString("lanName",dub.optString("lanCode","Audio edition"))+" · open edition");actions.add(()->{try{JSONObject selection=new JSONObject(subject.toString()).put("subjectId",dub.getString("subjectId"));playSelection(selection,season,episode,true);}catch(Exception e){problem(e);}});}
        if(names.isEmpty()){toast("No additional audio tracks are available for this source.");return;}new AlertDialog.Builder(this).setTitle("Audio · editions start from their own beginning").setItems(names.toArray(new String[0]),(dialog,which)->actions.get(which).run()).setNegativeButton("Close",null).show();}
    private void loadCaptions(){if(streams.isEmpty()||currentAudio==null)return;JSONObject source=streams.get(streamIndex);work(()->api.captions(currentAudio,source),result->{captions=result;if(library.settings().optBoolean("subtitles",true)){String preferred=library.settings().optString("subtitleLanguage","en");for(JSONObject caption:captions)if(caption.optString("lan",caption.optString("lanCode",caption.optString("language"))).equalsIgnoreCase(preferred)){useCaption(caption);break;}}});}
    private void subtitleDialog(){List<String> labels=new ArrayList<>();labels.add("Subtitles off");for(JSONObject caption:captions)labels.add(caption.optString("lanName",caption.optString("language",caption.optString("lan","Subtitle"))));new AlertDialog.Builder(this).setTitle("Subtitles").setItems(labels.toArray(new String[0]),(dialog,which)->{if(which==0){try{library.settings().put("subtitles",false);library.save();if(player!=null)player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build());}catch(Exception e){problem(e);}}else useCaption(captions.get(which-1));}).setNeutralButton("Reload available tracks",(dialog,which)->loadCaptions()).setNegativeButton("Close",null).show();}
    private void useCaption(JSONObject caption){String language=caption.optString("lan",caption.optString("lanCode",caption.optString("language","en")));String url=caption.optString("url",caption.optString("captionUrl",caption.optString("subtitleUrl")));if(!url.startsWith("https://"))return;String identity=currentAudio.optString("subjectId")+":"+season+":"+episode+":"+streams.get(streamIndex).optString("resourceId")+":"+language;
        work(()->{String extension=url.toLowerCase(Locale.ROOT).contains(".vtt")?".vtt":".srt";File directory=new File(getFilesDir(),"subtitles");directory.mkdirs();File target=new File(directory,Api.md5(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8))+extension);if(!target.exists()){byte[] bytes=Api.download(url,2*1024*1024);android.util.AtomicFile file=new android.util.AtomicFile(target);FileOutputStream output=file.startWrite();try{output.write(bytes);file.finishWrite(output);}catch(Exception error){file.failWrite(output);throw error;}}return target;},file->{if(player==null)return;library.settings().put("subtitles",true).put("subtitleLanguage",language);library.save();long position=player.getCurrentPosition();boolean playing=player.getPlayWhenReady();player.setMediaItem(mediaItem(streams.get(streamIndex),file,language),position);player.prepare();player.setPlayWhenReady(playing);player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT,false).build());});}
    private void showEpisodeDrawer(){if(player==null||seasons.isEmpty()||drawerOpen)return;drawerOpen=true;ui.removeCallbacks(hideControls);episodeDrawer=new FrameLayout(this);episodeDrawer.setBackgroundColor(panel);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(330),-1,Gravity.END);playerRoot.addView(episodeDrawer,lp);ScrollView scroll=new ScrollView(this);LinearLayout list=column();list.setPadding(dp(18),dp(20),dp(18),dp(18));list.addView(text("Seasons & episodes",23));Button close=button("Close","Close episodes",this::hideEpisodeDrawer);list.addView(close);for(Map.Entry<Integer,int[]> entry:seasons.entrySet()){list.addView(text("Season "+entry.getKey(),18));for(int number:entry.getValue()){int se=entry.getKey();Button choice=button((se==season&&number==episode?"▶ ":"")+"Episode "+number,"Play season "+se+" episode "+number,()->playSelection(currentAudio,se,number,true));list.addView(choice);}}scroll.addView(list);episodeDrawer.addView(scroll);episodeDrawer.setTranslationX(dp(330));episodeDrawer.animate().translationX(0).setDuration(180).start();close.requestFocus();}
    private void hideEpisodeDrawer(){if(!drawerOpen)return;drawerOpen=false;if(episodeDrawer!=null)playerRoot.removeView(episodeDrawer);showControls(true);}
    private void settings(){content.addView(text("Make it yours",24));addButton(content,button("Theme: "+themeName,"Choose theme",()->new AlertDialog.Builder(this).setTitle("Theme").setItems(new String[]{"Obsidian Cinema","Orbital","Prism","Aurora","Eclipse"},(dialog,which)->{try{library.settings().put("theme",new String[]{"obsidian","orbital","prism","aurora","eclipse"}[which]);library.save();applyTheme();root.setBackgroundColor(bg);browse("Settings");}catch(Exception e){problem(e);}}).show()));
        int size=library.settings().optInt("subtitleSize",0);
        addButton(content,button("Subtitle size: "+(size>0?size+" sp":"14 px"),"Change subtitle size",()->
            new AlertDialog.Builder(this).setTitle("Subtitle size").setItems(
                new String[]{"Default (14 px)","18 sp","22 sp","24 sp","28 sp","32 sp"},(dialog,which)->{
                    try{
                        if(which==0)library.settings().remove("subtitleSize");
                        else library.settings().put("subtitleSize",new int[]{18,22,24,28,32}[which-1]);
                        library.save();browse("Settings");
                    }catch(Exception e){problem(e);}
                }).show()));
        addButton(content,button("Update notices: "+(library.settings().optBoolean("updates",true)?"On":"Off"),"Toggle optional update notices",()->{try{library.settings().put("updates",!library.settings().optBoolean("updates",true));library.save();browse("Settings");}catch(Exception e){problem(e);}}));addButton(content,button("Check for updates","Check optional GitHub updates",()->checkUpdates(true)));content.addView(text("MovieBox Android TV 0.1.0 · Development build\nNative Android player and remote navigation.\nNo app telemetry. Titles and playable sources depend on the upstream service.",16));}
    private void removeSelected(){if(selected.isEmpty()){toast("Select one or more titles first.");return;}new AlertDialog.Builder(this).setTitle("Remove "+selected.size()+" selected titles?").setMessage("This removes saved entries on this device.").setPositiveButton("Remove",(dialog,which)->{try{library.removeTitles(route.equals("History")?"history":"list",selected);selected.clear();browse(route);}catch(Exception e){problem(e);}}).setNegativeButton("Cancel",null).show();}
    private void problem(Exception error){if(status!=null)status.setText(error.getMessage()==null?"That request could not finish. Try again.":error.getMessage());toast(error.getMessage()==null?"Request failed. Try again.":error.getMessage());}
    private void checkUpdates(boolean manual){
        if(library==null||updateInFlight||(!manual&&!library.settings().optBoolean("updates",true)))return;
        long last=library.settings().optLong("updateChecked"),now=System.currentTimeMillis();if(!manual&&last>0&&now>=last&&now-last<86400000)return;
        try{library.settings().put("updateChecked",now);library.save();}catch(Exception ignored){}
        updateInFlight=true;if(manual)status.setText("Checking for a published update…");
        network.execute(()->{JSONObject notice=null;boolean failed=false;try{notice=Updates.check();}catch(Exception ignored){failed=true;}final JSONObject result=notice;final boolean unavailable=failed;
            ui.post(()->{if(isDestroyed())return;updateInFlight=false;pendingUpdate=result;if(manual)status.setText(unavailable?"Update service unavailable. You can continue using MovieBox.":result==null?"No newer published version is available.":"A newer version is available.");showUpdate();});});
    }
    private void showUpdate(){
        if(pendingUpdate==null||player!=null||stopped||!library.settings().optBoolean("updates",true)||System.currentTimeMillis()<library.settings().optLong("updateLater"))return;
        String tag=pendingUpdate.optString("tag");if(tag.equals(library.settings().optString("updateSkipped")))return;
        JSONObject notice=pendingUpdate;pendingUpdate=null;
        new AlertDialog.Builder(this).setTitle("MovieBox "+tag+" is available").setMessage("A new Android TV version is published on GitHub. Updating is optional.")
            .setPositiveButton("View release",(dialog,which)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(notice.optString("url"))));}catch(ActivityNotFoundException error){toast("Open github.com/"+Updates.REPOSITORY+"/releases on your phone or computer.");}})
            .setNegativeButton("Later",(dialog,which)->{try{library.settings().put("updateLater",System.currentTimeMillis()+86400000);library.save();}catch(Exception ignored){}})
            .setNeutralButton("Skip this version",(dialog,which)->{try{library.settings().put("updateSkipped",tag);library.save();}catch(Exception ignored){}}).show();
    }
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    @Override public boolean dispatchKeyEvent(KeyEvent event){if(event.getAction()==KeyEvent.ACTION_DOWN)lastRemoteInput=SystemClock.elapsedRealtime();if(player!=null&&event.getAction()==KeyEvent.ACTION_DOWN){int key=event.getKeyCode();if(key==KeyEvent.KEYCODE_BACK){if(drawerOpen)hideEpisodeDrawer();else if(visibleControls){controls.setVisibility(View.GONE);visibleControls=false;}else leavePlayer();return true;}if(key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){togglePlayback();return true;}if(key==KeyEvent.KEYCODE_MEDIA_PLAY){player.play();return true;}if(key==KeyEvent.KEYCODE_MEDIA_PAUSE){player.pause();showControls(true);return true;}if(!drawerOpen&&!visibleControls){if(key==KeyEvent.KEYCODE_DPAD_UP&&subject.optInt("subjectType")==2){if(event.getRepeatCount()==0)showEpisodeDrawer();return true;}if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){queueSeek(key==KeyEvent.KEYCODE_DPAD_LEFT?-10000:10000);return true;}if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){if(event.getRepeatCount()==0)togglePlayback();showControls(true);return true;}if(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_UP){showControls(true);return true;}}else if(!drawerOpen){ui.removeCallbacks(hideControls);ui.postDelayed(hideControls,4000);}}
        return super.dispatchKeyEvent(event);}
    @Override public void onBackPressed(){if(player!=null){leavePlayer();return;}if(subject!=null){subject=null;browse(route);return;}if(!route.equals("Discover")){browse("Discover");return;}super.onBackPressed();}
    @Override protected void onPause(){super.onPause();if(player!=null){saveProgress(false);player.pause();}if(library!=null)library.save();}
    @Override protected void onStop(){super.onStop();stopped=true;releasePlayer();}
    @Override protected void onResume(){super.onResume();immersive();if(stopped&&subject!=null&&root!=null){appShell("Details");renderDetail();}stopped=false;ui.postDelayed(()->checkUpdates(false),12000);showUpdate();}
    @Override protected void onDestroy(){generation++;releasePlayer();ui.removeCallbacksAndMessages(null);network.shutdownNow();images.shutdownNow();if(library!=null)library.close();super.onDestroy();}
}
