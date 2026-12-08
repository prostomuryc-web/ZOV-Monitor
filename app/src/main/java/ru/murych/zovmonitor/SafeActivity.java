package ru.murych.zovmonitor;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.StandardCharsets;

public class SafeActivity extends Activity {
    private static final int BG=0xff0b121c, CARD=0xff152333, BORDER=0xff304555, WHITE=0xffedf5fa, MUTED=0xff9cb3c3, GREEN=0xff59debd, GOLD=0xffffc96c, RED=0xffff8790;
    private static final Pattern PAT=Pattern.compile("(DIG|FPV)\\s+(\\d{3,5})\\s+(\\d{1,5})");
    private final Handler h=new Handler(Looper.getMainLooper());
    private final Map<String,Sig> live=new HashMap<>();
    private final Map<String,Long> notified=new HashMap<>();
    private final ArrayList<Sig> history=new ArrayList<>();
    private BluetoothLeScanner scanner; private boolean scanning=false,started=false;
    private SharedPreferences prefs;
    private LinearLayout root,body,tabs;
    private TextView status,freDig,freFpv,levDig,levFpv,metaDig,metaFpv,count;
    private String page="scan";private boolean voice=true,beep=true,vibrate=false,digAlarm=true,fpvAlarm=true;
    private int threshold=1,cooldown=15;
    private TextToSpeech tts; private boolean ttsReady=false;
    private final Runnable tick=new Runnable(){public void run(){if("scan".equals(page))updateLive();h.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        try{
            prefs=getSharedPreferences("zov_native",MODE_PRIVATE);settingsLoad();historyLoad();
            getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
            root=column();root.setBackgroundColor(BG);setContentView(root);
            LinearLayout header=row();pad(header,15,12);LinearLayout brand=column();
            add(brand,label("◎ ZOV MONITOR",22,WHITE,true));add(brand,label("от Мурыча · мониторинг BLE",12,MUTED,false));
            header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
            header.addView(button("⚙",()->show("settings")));add(root,header);
            status=label("BLE: нажмите «ПОИСК BLE»",12,MUTED,false);status.setBackground(shape(CARD));
            pad(status,12,12);margin(root,status,5,12,14);
            ScrollView scroll=new ScrollView(this);body=column();pad(body,14,3);scroll.addView(body);
            root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            tabs=row();tabs.setBackgroundColor(0xff101c2a);add(root,tabs);
            show("scan");h.postDelayed(tick,1000);
            if(perms())h.postDelayed(this::scan,500);
        }catch(Throwable e){TextView error=label("Ошибка запуска ZOV Monitor:\n"+e+"\nСнимите экран для диагностики",17,WHITE,false);error.setBackgroundColor(BG);pad(error,20,50);setContentView(error);}
    }
    private int px(int dp){return (int)(dp*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(0);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView label(String t,int size,int color,boolean bold){TextView x=new TextView(this);x.setText(t);x.setTextColor(color);x.setTextSize(size);if(bold)x.setTypeface(null,1);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
    private GradientDrawable shape(int color){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(px(15));g.setStroke(px(1),BORDER);return g;}
    private void pad(View v,int horizontal,int vertical){v.setPadding(px(horizontal),px(vertical),px(horizontal),px(vertical));}
    private void add(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    private void margin(LinearLayout p,View v,int top,int bottom,int horizontal){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(px(horizontal),px(top),px(horizontal),px(bottom));p.addView(v,lp);}
    private LinearLayout card(){LinearLayout c=column();c.setBackground(shape(CARD));pad(c,14,13);return c;}
    private Button button(String text,Runnable go){Button b=new Button(this);b.setAllCaps(false);b.setText(text);b.setTextSize(12);b.setTextColor(WHITE);b.setBackground(shape(0xff24544d));b.setOnClickListener(v->go.run());return b;}
    private void show(String name){page=name;if(body==null)return;body.removeAllViews();tabs.removeAllViews();
        for(String a:new String[]{"scan","journal","settings"}) {
            TextView t=label(a.equals("scan")?"⌁ ПОИСК":a.equals("journal")?"☷ ЖУРНАЛ":"⚙ НАСТРОЙКИ",12,a.equals(name)?GREEN:MUTED,a.equals(name));t.setGravity(Gravity.CENTER);pad(t,8,16);
            t.setOnClickListener(v->show(a));tabs.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        }
        if(name.equals("scan"))showScan();else if(name.equals("journal"))showJournal();else showSettings();
    }
    private void showScan(){
        LinearLayout radar=card();add(radar,label("ПОИСК СИГНАЛОВ · ZOV",14,WHITE,true));
        radar.addView(new Radar(this),new LinearLayout.LayoutParams(-1,px(190)));
        count=label("Нет свежих данных",12,MUTED,false);count.setGravity(Gravity.CENTER);add(radar,count);
        margin(body,radar,2,12,0);
        margin(body,button("ПОИСК BLE / ПОДКЛЮЧИТЬ",()->{started=true;stop();permissions();}),0,16,0);
        add(body,label("ПОКАЗАНИЯ ДЕТЕКТОРА",14,WHITE,true));
        LinearLayout grid=row();LinearLayout d=signal("DIG"),f=signal("FPV");
        LinearLayout.LayoutParams da=new LinearLayout.LayoutParams(0,-2,1);da.setMargins(0,px(10),px(5),px(12));grid.addView(d,da);
        LinearLayout.LayoutParams fa=new LinearLayout.LayoutParams(0,-2,1);fa.setMargins(px(5),px(10),0,px(12));grid.addView(f,fa);add(body,grid);
        LinearLayout note=card();add(note,label("ВНИМАНИЕ",13,GOLD,true));
        margin(note,label("Уровень 1–31 рассчитан приблизительно. RSSI отражает связь телефона с детектором ZOV, не мощность радиосигнала. Не используйте приложение как единственный источник предупреждения.",12,MUTED,false),6,1,0);
        add(body,note);updateLive();
    }
    private LinearLayout signal(String type){boolean dig=type.equals("DIG");LinearLayout c=card();
        add(c,label(type,18,dig?GOLD:RED,true));
        TextView frequency=label("— МГц",20,WHITE,true);margin(c,frequency,14,7,0);
        TextView level=label("— / 31",15,dig?GOLD:RED,true);add(c,level);
        TextView meta=label("BLE — dBm",11,MUTED,false);margin(c,meta,8,0,0);
        if(dig){freDig=frequency;levDig=level;metaDig=meta;}else{freFpv=frequency;levFpv=level;metaFpv=meta;}
        return c;
    }
    private static class Sig{
        String type;int freq,raw,rssi;long time;
        Sig(String t,int f,int v,int r,long ms){type=t;freq=f;raw=v;rssi=r;time=ms;}
        JSONObject json(){JSONObject x=new JSONObject();try{x.put("t",type);x.put("f",freq);x.put("v",raw);x.put("r",rssi);x.put("ms",time);}catch(Exception ignored){}return x;}
        static Sig from(JSONObject x){return new Sig(x.optString("t"),x.optInt("f"),x.optInt("v"),x.optInt("r"),x.optLong("ms"));}
    }
    private int level(int raw){return Math.max(1,Math.min(31,(int)Math.round(1.+30.*raw/1200.)));}
    private void updateLive(){
        if(count==null)return;long now=System.currentTimeMillis();Sig d=null,f=null;int n=0;
        for(Sig x:live.values())if(now-x.time<8000){n++;if(x.type.equals("DIG")&&(d==null||x.time>d.time))d=x;if(x.type.equals("FPV")&&(f==null||x.time>f.time))f=x;}
        count.setText(n==0?"Нет свежих данных за последние 8 секунд":"Активных сигналов: "+n);
        render(d,freDig,levDig,metaDig);render(f,freFpv,levFpv,metaFpv);
    }
    private void render(Sig s,TextView freq,TextView lvl,TextView rssi){
        if(freq==null)return;
        freq.setText(s==null?"— МГц":s.freq+" МГц");lvl.setText(s==null?"— / 31":level(s.raw)+" / 31");
        rssi.setText(s==null?"BLE — dBm":"BLE "+s.rssi+" dBm");
    }
    private void showJournal(){
        add(body,label("ЖУРНАЛ ОБНАРУЖЕНИЙ",17,WHITE,true));
        margin(body,button("ЭКСПОРТ",this::export),12,8,0);
        margin(body,button("ОЧИСТИТЬ ЖУРНАЛ",()->new AlertDialog.Builder(this).setTitle("Очистить журнал?").setPositiveButton("Очистить",(a,b)->{history.clear();save();show("journal");}).setNegativeButton("Отмена",null).show()),0,10,0);
        if(history.isEmpty()){LinearLayout box=card();add(box,label("Событий пока нет",14,MUTED,false));add(body,box);return;}
        java.text.SimpleDateFormat date=new java.text.SimpleDateFormat("dd.MM HH:mm:ss",Locale.getDefault());
        for(int i=0;i<Math.min(100,history.size());i++){Sig x=history.get(i);LinearLayout box=card();
            add(box,label(x.type+" · "+x.freq+" МГц · "+level(x.raw)+"/31",15,x.type.equals("DIG")?GOLD:RED,true));
            margin(box,label(date.format(new Date(x.time))+" · raw "+x.raw+" · BLE "+x.rssi+" dBm",11,MUTED,false),5,0,0);margin(body,box,0,8,0);
        }
    }
    private void export(){
        if(history.isEmpty()){setStatus("Журнал пуст");return;}
        StringBuilder s=new StringBuilder("ZOV Monitor, экспериментальные показания\nвремя;тип;МГц;raw;BLE RSSI\n");
        for(Sig x:history)s.append(new Date(x.time)).append(';').append(x.type).append(';').append(x.freq).append(';').append(x.raw).append(';').append(x.rssi).append('\n');
        Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_TEXT,s.toString());startActivity(Intent.createChooser(i,"Экспорт ZOV Monitor"));
    }
    private void toggle(String title,String key,boolean checked){
        Switch sw=new Switch(this);sw.setText(title);sw.setTextSize(14);sw.setTextColor(WHITE);sw.setChecked(checked);pad(sw,2,11);
        sw.setOnCheckedChangeListener((btn,v)->{prefs.edit().putBoolean(key,v).apply();settingsLoad();});add(body,sw);
    }
    private void seek(String title,String key,int from,int to,int current){
        TextView t=label(title+": "+current,13,WHITE,false);margin(body,t,13,0,0);SeekBar b=new SeekBar(this);
        b.setMax(to-from);b.setProgress(current-from);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int progress,boolean user){t.setText(title+": "+(from+progress));if(user){prefs.edit().putInt(key,from+progress).apply();settingsLoad();}}
            public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}
        });add(body,b);
    }
    private void showSettings(){
        add(body,label("НАСТРОЙКИ",19,WHITE,true));
        toggle("Голосовые оповещения","voice",voice);toggle("Звуковой сигнал","beep",beep);
        toggle("Вибрация","vibrate",vibrate);toggle("Оповещения DIG","dig",digAlarm);toggle("Оповещения FPV","fpv",fpvAlarm);
        seek("Порог (оценка 1–31)","threshold",1,31,threshold);
        seek("Интервал повторов, сек","cooldown",3,120,cooldown);
        margin(body,button("ПРОВЕРКА ГОЛОСА",()->say("Проверка ZOV Monitor. Цифровой сигнал. Частота 5800 мегагерц.")),12,15,0);
        margin(body,label("Сканирование BLE выполняется при открытом приложении. Выводы об источнике сигнала предварительные.",12,MUTED,false),0,12,0);
    }
    private void settingsLoad(){voice=prefs.getBoolean("voice",true);beep=prefs.getBoolean("beep",true);vibrate=prefs.getBoolean("vibrate",false);
        digAlarm=prefs.getBoolean("dig",true);fpvAlarm=prefs.getBoolean("fpv",true);threshold=prefs.getInt("threshold",1);cooldown=prefs.getInt("cooldown",15);}
    private void historyLoad(){try{JSONArray a=new JSONArray(prefs.getString("history","[]"));for(int i=0;i<a.length();i++)history.add(Sig.from(a.getJSONObject(i)));}catch(Exception ignored){}}
    private void save(){try{JSONArray a=new JSONArray();for(Sig x:history)a.put(x.json());prefs.edit().putString("history",a.toString()).apply();}catch(Exception ignored){}}
    private void setStatus(String s){h.post(()->{if(status!=null)status.setText("● "+s);});}
    private boolean has(String name){return Build.VERSION.SDK_INT<23||checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED;}
    private boolean perms(){return(Build.VERSION.SDK_INT<31||(has(Manifest.permission.BLUETOOTH_SCAN)&&has(Manifest.permission.BLUETOOTH_CONNECT)))&&has(Manifest.permission.ACCESS_FINE_LOCATION);}
    private void permissions(){
        try{
            if(Build.VERSION.SDK_INT>=31&&(!has(Manifest.permission.BLUETOOTH_SCAN)||!has(Manifest.permission.BLUETOOTH_CONNECT))){
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT},411);return;}
            if(!has(Manifest.permission.ACCESS_FINE_LOCATION)){requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},412);return;}
            scan();
        }catch(Exception e){setStatus("Ошибка разрешения: "+e.getClass().getSimpleName());}
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] r){
        super.onRequestPermissionsResult(code,p,r);if(code!=411&&code!=412)return;
        if(r.length==0){setStatus("Разрешение не предоставлено");return;}
        for(int x:r)if(x!=PackageManager.PERMISSION_GRANTED){setStatus("Выдайте разрешения Bluetooth и геолокации");return;}
        h.postDelayed(this::permissions,300);
    }
    private final ScanCallback cb=new ScanCallback(){
        @Override public void onScanResult(int type,ScanResult res){
            try{
                if(res==null)return;ScanRecord rec=res.getScanRecord();if(rec==null)return;
                byte[] data=rec.getManufacturerSpecificData(0x31A2);if(data==null)return;
                Matcher m=PAT.matcher(new String(data,StandardCharsets.ISO_8859_1));if(!m.find())return;
                Sig sig=new Sig(m.group(1),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)),res.getRssi(),System.currentTimeMillis());
                h.post(()->accept(sig));
            }catch(Exception e){setStatus("Ошибка BLE данных: "+e.getClass().getSimpleName());}
        }
        @Override public void onScanFailed(int code){scanning=false;setStatus("Ошибка сканирования BLE: "+code);}
    };
    private void scan(){
        if(scanning)return;
        try{
            BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
            BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
            if(adapter==null){setStatus("Bluetooth недоступен");return;}
            if(!adapter.isEnabled()){setStatus("Включите Bluetooth на телефоне");return;}
            scanner=adapter.getBluetoothLeScanner();if(scanner==null){setStatus("BLE сканер недоступен");return;}
            scanner.startScan(cb);scanning=true;started=true;setStatus("Идёт сканирование BLE ZOV");
        }catch(Exception e){scanning=false;setStatus("Ошибка запуска BLE: "+e.getClass().getSimpleName());}
    }
    private void accept(Sig s){
        String key=s.type+"|"+s.freq;Sig old=live.put(key,s);
        if(old==null||s.time-old.time>12000){history.add(0,s);while(history.size()>400)history.remove(history.size()-1);save();alarm(s,key);}
        if("scan".equals(page))updateLive();
    }
    private void alarm(Sig s,String key){
        if(!(s.type.equals("DIG")?digAlarm:fpvAlarm)||level(s.raw)<threshold)return;
        long last=notified.containsKey(key)?notified.get(key):0;
        if(s.time-last<cooldown*1000L)return;notified.put(key,s.time);
        if(beep)try{ToneGenerator tone=new ToneGenerator(AudioManager.STREAM_NOTIFICATION,70);tone.startTone(ToneGenerator.TONE_PROP_BEEP,200);h.postDelayed(tone::release,400);}catch(Exception ignored){}
        if(vibrate)try{Vibrator vib=(Vibrator)getSystemService(VIBRATOR_SERVICE);if(vib!=null&&vib.hasVibrator())vib.vibrate(VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE));}catch(Exception ignored){}
        if(voice)say((s.type.equals("DIG")?"Цифровой сигнал DIG":"Сигнал FPV")+". Частота "+s.freq+" мегагерц. Условный уровень "+level(s.raw)+" из 31.");
    }
    private String pendingVoice=null;
    private void say(String words){
        try{
            if(tts==null){
                pendingVoice=words;
                tts=new TextToSpeech(this,result->{
                    if(result==TextToSpeech.SUCCESS){
                        ttsReady=true;
                        try{
                            tts.setLanguage(new Locale("ru","RU"));
                            if(pendingVoice!=null){
                                tts.speak(pendingVoice,TextToSpeech.QUEUE_FLUSH,null,"zov-first");
                                pendingVoice=null;
                            }
                        }catch(Exception ignored){}
                    }else{setStatus("Голосовой движок недоступен");}
                });
                return;
            }
            if(ttsReady)tts.speak(words,TextToSpeech.QUEUE_FLUSH,null,"zov");
            else pendingVoice=words;
        }catch(Exception e){setStatus("Ошибка озвучки: "+e.getClass().getSimpleName());}
    }
    private void stop(){if(!scanning)return;try{if(scanner!=null)scanner.stopScan(cb);}catch(Exception ignored){}scanning=false;}
    @Override protected void onPause(){stop();super.onPause();}
    @Override protected void onResume(){super.onResume();if(started&&perms())h.postDelayed(this::scan,350);}
    @Override protected void onDestroy(){h.removeCallbacksAndMessages(null);stop();if(tts!=null){try{tts.stop();tts.shutdown();}catch(Exception ignored){}}super.onDestroy();}
    private class Radar extends View{
        private final Paint p=new Paint(3);Radar(Context c){super(c);}
        @Override protected void onDraw(Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)*.84f;
            p.setColor(0xff173b3d);p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r,p);
            p.setColor(0xff38796e);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(1));
            for(int i=1;i<=3;i++)c.drawCircle(x,y,r*i/3,p);
            c.drawLine(x-r,y,x+r,y,p);c.drawLine(x,y-r,x,y+r,p);
            float a=(SystemClock.uptimeMillis()%6000)/6000f*6.283185f;
            p.setColor(GREEN);p.setStrokeWidth(px(3));c.drawLine(x,y,x+(float)Math.cos(a)*r,y+(float)Math.sin(a)*r,p);
            p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,px(4),p);postInvalidateDelayed(80);
        }
    }
}
