package tr.interfon.personeltakip;
import android.widget.Spinner;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.journeyapps.barcodescanner.ScanIntentResult;
import com.journeyapps.barcodescanner.ScanOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLException;

public final class MainActivity extends Activity {
    private static final int SCAN_QR = 121;
    private static final int SCAN_ENROLLMENT = 123;
    private static final int SCAN_TABLET_KEY = 124;
    private static final String TABLET_KEY_PREFIX = "PTDEV1:";
    private static final int BG = Color.rgb(242,246,244);
    private static final int INK = Color.rgb(22,47,41);
    private static final int GREEN = Color.rgb(20,104,93);
    private static final int MUTED = Color.rgb(69,93,85);
    private static final int RED = Color.rgb(160,49,43);
    private static final ZoneId TURKEY = ZoneId.of("Europe/Istanbul");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(TURKEY);
    private static final DateTimeFormatter DATE_LABEL = DateTimeFormatter.ofPattern("dd.MM.uuuu")
        .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("LLLL uuuu", new java.util.Locale("tr", "TR"));
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm").withZone(TURKEY);
    private final Runnable workRefresh = this::refreshWork;
    private int workRequestPage = -1;
    private TextView welcome;
    private TextView workSummary;
    private LinearLayout actions;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService jobs = Executors.newFixedThreadPool(2);
    private LinearLayout page;
    private TextView status;
    private LocalSettings settings;
    private ApiClient api;
    private Updates updates;
    private Runnable previousMenu;
    private int myEmployee;
    private boolean mayApprove;
    private static final int PICK_STAFF=191;

    private android.speech.tts.TextToSpeech voice;
    private boolean voiceReady,voiceMissing;
    private String pendingSpeech;
    private void initVoice(){
        if(voice!=null)return;
        voice=new android.speech.tts.TextToSpeech(getApplicationContext(),code->handler.post(()->{
            if(voice==null||isDestroyed())return;
            voiceReady=code==android.speech.tts.TextToSpeech.SUCCESS &&
                voice.setLanguage(new java.util.Locale("tr","TR"))>=0;
            voiceMissing=!voiceReady;
            if(voiceReady&&pendingSpeech!=null&&isReaderHome())announce(pendingSpeech);
            pendingSpeech=null;
        }));
    }
    private void announce(String words){
        if(!settings.tabletMode())return;
        initVoice();
        if(!voiceReady){pendingSpeech=words;return;}
        if(voice.speak(words,android.speech.tts.TextToSpeech.QUEUE_ADD,null,"okut"+SystemClock.elapsedRealtime())<0)
            voiceMissing=true;
    }
    private boolean mayDaily;
    private void cell(LinearLayout row,String label,int width,boolean head){
        TextView t=text(label,14,head?Color.WHITE:INK,head);
        t.setPadding(dp(6),dp(10),dp(6),dp(10));t.setGravity(Gravity.CENTER);
        row.addView(t,dp(width),-2);
    }
    private LinearLayout tableRow(LinearLayout table,int i){
        LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackgroundColor(i<0?GREEN:i%2==0?Color.WHITE:0xffe6f0ef);
        table.addView(r,-1,-2);return r;
    }
    private int secondsInput(String input){
        String t=input.trim();
        if(!t.matches("[0-9]{1,2}:[0-5][0-9](:[0-5][0-9])?"))return -1;
        String[] p=t.split(":");return Integer.parseInt(p[0])*3600+Integer.parseInt(p[1])*60+(p.length>2?Integer.parseInt(p[2]):0);
    }
    private String pauseStamp(JSONObject pause,String key,LocalDate day){
        Instant at=Instant.parse(pause.optString(key));
        LocalDate actual=at.atZone(TURKEY).toLocalDate();
        return (actual.equals(day)?"":DATE_LABEL.format(actual)+" ")+
            DateTimeFormatter.ofPattern("HH:mm:ss",java.util.Locale.ROOT).withZone(TURKEY).format(at);
    }
    private void showPauses(JSONObject person,LocalDate day){
        JSONArray pauses=person.optJSONArray("pauses");
        StringBuilder details=new StringBuilder(DATE_LABEL.format(day));
        details.append("\nToplam mola süresi · ").append(timeText(person.optLong("pauseSeconds")));
        if(pauses==null||pauses.length()==0)details.append("\n\nMola kaydı yok.");
        else for(int i=0;i<pauses.length();i++){
            JSONObject b=pauses.optJSONObject(i);
            details.append("\n\n").append(i+1).append(". mola · ").append(timeText(b.optLong("seconds")))
                .append("\nBaşlangıç  ").append(pauseStamp(b,"startUtc",day))
                .append("\nBitiş           ").append(pauseStamp(b,"endUtc",day));
        }
        new AlertDialog.Builder(this).setTitle(person.optString("name")+" · Mola detayları")
            .setMessage(details.toString()).setPositiveButton("Kapat",null).show();
    }
    private void approvalDay(LocalDate date){
        screen("approvalDay","Çalışma Saati Onayla",this::home,false);if(canManageAdmins)button("Onaylı saatleri düzenle",false,()->history(date,1));
        button(DATE_LABEL.format(date)+" · Tarih seç",false,()->new DatePickerDialog(this,
            (v,y,m,d)->approvalDay(LocalDate.of(y,m+1,d)),date.getYear(),date.getMonthValue()-1,date.getDayOfMonth()).show());
        String bearer=token;
        task("Onay bekleyenler yükleniyor…",()->api.object("GET","/v1/day-approvals?date="+date,null,bearer),data->{
            JSONArray rows=data.getJSONArray("rows");
            if(!data.isNull("otherDate")){
                LocalDate other=LocalDate.parse(data.getString("otherDate"));
                button("Diğer bekleyen gün · "+DATE_LABEL.format(other),false,()->approvalDay(other));
            }
            if(rows.length()==0){note("Bu gün için onay bekleyen tamamlanmış mesai yok.");return;}
            note("Net çalışma saatlerinden molalar düşülmüştür. Hedef aşımı ücret hesabı değildir. Giriş gününe göre tamamlanan mesailer. ✓ işaretli saatler önceden onaylandı. Yalnızca bekleyen süreyi düzenleyin. Mola ayrıntıları için süreye dokunun. Tabloyu yana kaydırın. Onay süresi saat:dakika veya saat:dakika:saniye biçimindedir.");
            for(int i=0;i<rows.length();i++){JSONObject rec=rows.getJSONObject(i);if(!rec.isNull("warning"))note(rec.optString("name")+" · "+rec.optString("warning"));}
            int cols=0;
            for(int i=0;i<rows.length();i++)cols=Math.max(cols,rows.getJSONObject(i).getJSONArray("shifts").length());
            CheckBox all=new CheckBox(this);all.setText("Tümünü seç");add(all,0,4);
            android.widget.HorizontalScrollView scroll=new android.widget.HorizontalScrollView(this);
            LinearLayout table=new LinearLayout(this);table.setOrientation(LinearLayout.VERTICAL);scroll.addView(table);add(scroll,0,8);
            LinearLayout header=tableRow(table,-1);cell(header,"Seç",48,true);cell(header,"Personel",155,true);
            for(int i=1;i<=cols;i++){cell(header,i+". giriş",84,true);cell(header,i+". çıkış",84,true);}
            cell(header,"Net çalışma",104,true);cell(header,"Toplam mola süresi",128,true);cell(header,"Günlük sınır",92,true);cell(header,"Önceki onay",96,true);
            cell(header,"Onay süresi",125,true);cell(header,"Ek mesai",102,true);
            CheckBox[] pick=new CheckBox[rows.length()];EditText[] amounts=new EditText[rows.length()];
            for(int i=0;i<rows.length();i++){
                JSONObject item=rows.getJSONObject(i);JSONArray list=item.getJSONArray("shifts");
                LinearLayout r=tableRow(table,i);
                pick[i]=new CheckBox(this);pick[i].setContentDescription(item.getString("name"));r.addView(pick[i],dp(48),dp(48));
                cell(r,item.getString("name"),155,false);
                for(int k=0;k<cols;k++){
                    JSONObject v=list.optJSONObject(k);
                    for(String key:new String[]{"startUtc","endUtc"}){
                        Instant at=v==null?null:Instant.parse(v.getString(key));
                        cell(r,at==null?"—":(!v.isNull("approved")?"✓ ":"")+CLOCK.format(at)+(at.atZone(TURKEY).toLocalDate().equals(date)?"":"\n"+DATE_LABEL.format(at.atZone(TURKEY).toLocalDate())),84,false);
                    }
                }
                String total=timeText(item.getLong("seconds"));cell(r,timeText(item.getLong("worked")),104,false);
                if(item.isNull("pauseSeconds"))cell(r,"API güncelleyin",128,false);
                else if(item.optJSONArray("pauses")==null||item.getJSONArray("pauses").length()==0)
                    cell(r,"00:00:00",128,false);
                else{
                    String duration=timeText(item.getLong("pauseSeconds"));
                    Button pauses=makeButton(duration,false,()->showPauses(item,date));
                    pauses.setTextSize(15);pauses.setPadding(dp(4),dp(4),dp(4),dp(4));
                    pauses.setContentDescription(item.getString("name")+" · Toplam mola süresi "+duration+" · Detaylar");
                    LinearLayout.LayoutParams pad=new LinearLayout.LayoutParams(dp(118),dp(48));
                    pad.setMargins(dp(5),dp(4),dp(5),dp(4));r.addView(pauses,pad);
                }
                int limit=item.getInt("target"),credited=item.getInt("credited");
                cell(r,timeText(limit),92,false);cell(r,credited==0?"—":timeText(credited),96,false);
                EditText edit=amounts[i]=new EditText(this);edit.setSingleLine();edit.setTextSize(15);edit.setTextColor(GREEN);
                edit.setInputType(TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                edit.setText(total);edit.setSelectAllOnFocus(true);edit.setContentDescription(item.getString("name")+" onay süresi");
                r.addView(edit,dp(125),-2);
                TextView extra=text("",14,GREEN,true);extra.setGravity(Gravity.CENTER);r.addView(extra,dp(102),-2);
                edit.addTextChangedListener(new android.text.TextWatcher(){
                    public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                    public void onTextChanged(CharSequence s,int a,int b,int c){}
                    public void afterTextChanged(android.text.Editable s){
                        int n=secondsInput(s.toString());
                        extra.setText(n<0?"?":n+credited>limit?timeText(n+credited-limit):"—");
                    }
                });
                edit.setText(total);
            }
            all.setOnCheckedChangeListener((v,on)->{for(CheckBox b:pick)b.setChecked(on);});
            button("Seçilenleri onayla",true,()->{
                try{
                    JSONArray selected=new JSONArray();long sum=0;
                    for(int i=0;i<pick.length;i++)if(pick[i].isChecked()){
                        JSONObject item=rows.getJSONObject(i);int n=secondsInput(value(amounts[i]));
                        boolean unchanged=value(amounts[i]).trim().equals(timeText(item.getLong("seconds")));
                        if(!unchanged&&(n<0||n>86400)){amounts[i].requestFocus();amounts[i].setError("00:00 – 24:00");return;}
                        sum+=unchanged?item.getLong("seconds"):n;
                        selected.put(ApiClient.json("employeeId",item.getInt("employeeId"),"expected",item.getInt("seconds"),"ids",item.getJSONArray("ids"),"seconds",unchanged?JSONObject.NULL:n));
                    }
                    if(selected.length()==0){message("Personel seçin.",true);return;}
                    JSONObject body=ApiClient.json("date",date.toString(),"rows",selected);
                    new AlertDialog.Builder(this).setTitle("Mesaileri onayla").setMessage(DATE_LABEL.format(date)+" · "+selected.length()+" kişi · "+timeText(sum)+"\nSeçilen süreler rapora aktarılsın mı?")
                    .setNegativeButton("Vazgeç",null).setPositiveButton("Onayla",(d,k)->task("Kaydediliyor…",()->
                        api.object("POST","/v1/day-approvals",body,bearer),ok->approvalDay(date),true)).show();
                }catch(Exception e){message(errorText(e),true);}
            });
        },true);
    }


    private void permissionBoxes(CheckBox shift,CheckBox daily,boolean manager){
        shift.setEnabled(!manager);daily.setEnabled(!manager&&shift.isChecked());
        if(manager){shift.setChecked(true);daily.setChecked(true);}
        else if(!shift.isChecked())daily.setChecked(false);
    }
    private void editProfile(JSONObject row){
        int id=row.optInt("id");boolean manager="ADMIN".equals(row.optString("role"));
        boolean account=!row.isNull("username")&&!"admin".equals(row.optString("username"))&&id!=myEmployee&&(!manager||canManageAdmins);
        LinearLayout old=page;ScrollView scroll=new ScrollView(this);
        page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(18),dp(10),dp(18),dp(8));scroll.addView(page);
        EditText name=field("Ad soyad",row.optString("fullName"),TEXT);
        EditText tc=field("TC No",row.optString("employeeNumber"),NUM);tc.setEnabled(canManageAdmins);
        EditText phone=field("Telefon (zorunlu)",targetText(row,"phone"),InputType.TYPE_CLASS_PHONE);
        Job contract=new Job(targetText(row,"workplace"),targetText(row,"kind"),targetText(row,"schedule"));EditText duty=field("Görev",targetText(row,"duty"),TEXT);
        CheckBox shift=new CheckBox(this),daily=new CheckBox(this);
        shift.setText("Çalışma saati onaylama yetkisi ver");shift.setChecked(row.optBoolean("approvalRight"));
        daily.setText("Günlük izin hakkı tanımlayabilsin");daily.setChecked(row.optBoolean("dailyRight"));
        if(!row.isNull("username")){add(shift,0,2);add(daily,0,5);}
        permissionBoxes(shift,daily,manager);
        shift.setOnCheckedChangeListener((b,on)->permissionBoxes(shift,daily,manager));
        EditText hours=field("Günlük çalışma saati",targetText(row,"hours"),NUM|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        hours.setHint("Boş bırakılırsa genel süre · Örn. 8,5");
        LocalDate[] date={LocalDate.parse(row.optString("hireDate"))};
        Button hire=makeButton("İşe giriş · "+DATE_LABEL.format(date[0]),false,()->{});
        hire.setEnabled(canManageAdmins);hire.setOnClickListener(v->new DatePickerDialog(this,(dlg,y,m,d)->{
            date[0]=LocalDate.of(y,m+1,d);hire.setText("İşe giriş · "+DATE_LABEL.format(date[0]));
        },date[0].getYear(),date[0].getMonthValue()-1,date[0].getDayOfMonth()).show());add(hire,2,8);
        if(!row.isNull("username"))note("Kullanıcı adı · "+row.optString("username"));
        CheckBox active=new CheckBox(this);active.setText("Hesap aktif");active.setChecked(row.optBoolean("active"));
        if(account)add(active,2,4);
        EditText pass=account?field("Yeni geçici parola (isteğe bağlı)","",PASS):null;
        EditText confirm=account?field("Yeni geçici parola tekrar","",PASS):null;
        TextView error=text("",14,RED,false);add(error,4,4);page=old;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Bilgileri düzenle").setView(scroll)
            .setNegativeButton("Vazgeç",null).setPositiveButton("Kaydet",null).show();
        Button save=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setOnClickListener(v->{
            try{
                if(account&&!value(pass).equals(value(confirm))){error.setText("Parolalar eşleşmiyor.");return;}
                String number=value(tc).trim();
                if(canManageAdmins&&!number.equals(row.optString("employeeNumber"))&&!StaffSheet.valid(number)){tc.setError("Geçersiz TC No");tc.requestFocus();return;}
                JSONObject body=ApiClient.json("fullName",value(name).trim(),"duty",value(duty).trim(),"phone",value(phone).trim(),"hours",targetNumber(hours),
                    "approvalRight",shift.isChecked(),"dailyRight",daily.isChecked(),"active",active.isChecked());
                contract.fill(body);if(canManageAdmins){body.put("hireDate",date[0].toString());if(!number.equals(row.optString("employeeNumber")))body.put("tcNo",number);}
                if(account&&!value(pass).isEmpty())body.put("password",value(pass));
                String bearer=token;int current=viewId;
                save.setEnabled(false);error.setText("Kaydediliyor…");dialog.setCancelable(false);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
                jobs.execute(()->{
                    String failure=null;
                    try{api.object("PUT","/v1/admin/employees/"+id+"/profile",body,bearer);}catch(Exception e){failure=errorText(e);}
                    String reason=failure;
                    handler.post(()->{
                        if(isFinishing()||!dialog.isShowing())return;
                        if(reason==null||current!=viewId){dialog.dismiss();if(current==viewId)refreshEmployees();return;}
                        dialog.setCancelable(true);save.setEnabled(true);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                        error.setText(reason);scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
                    });
                });
            }catch(Exception e){error.setText(formError(e));}
        });
    }


    private void dailyLeave(){
        screen("dailyLeave","Günlük izin kaydet",this::home,false);
        String bearer=token;
        task("Personel yükleniyor…",()->api.array("/v1/daily-leave",bearer),people->{
            if(people.length()==0){note("Aktif personel bulunamadı.");return;}
            String[] names=new String[people.length()];
            for(int i=0;i<names.length;i++)names[i]=people.getJSONObject(i).getString("name");
            heading("Personel");
            android.widget.Spinner person=choice(names);
            LocalDate today=LocalDate.now(TURKEY);
            EditText first=leaveDateField("Başlangıç",today),last=leaveDateField("Bitiş",today);
            TextView length=text(leaveSummary(1,today),15,INK,true);add(length,4,8);
            android.text.TextWatcher recalc=new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(android.text.Editable s){
                    try{LocalDate end=parseLeaveDate(last);length.setText(leaveSummary(leaveDays(parseLeaveDate(first),end),end));}
                    catch(Exception e){length.setText("Tarih aralığını kontrol edin.");}
                }
            };
            first.addTextChangedListener(recalc);last.addTextChangedListener(recalc);
            CheckBox deduct=new CheckBox(this);deduct.setText("Yıllık izinden düş");add(deduct,0,5);
            EditText note=field("Açıklama (isteğe bağlı)","",TEXT);
            button("Günlük izni kaydet",true,()->{
                try{
                    JSONObject p=people.getJSONObject(person.getSelectedItemPosition());
                    LocalDate from=parseLeaveDate(first),end=parseLeaveDate(last);
                    long days=leaveDays(from,end);
                    JSONObject body=ApiClient.json("employeeId",p.getInt("id"),"start",from.toString(),"end",end.toString(),
                        "deductAnnual",deduct.isChecked(),"note",value(note));
                    new AlertDialog.Builder(this).setTitle(p.getString("name"))
                        .setMessage(DATE_LABEL.format(from)+" – "+DATE_LABEL.format(end)+" · "+days+" gün\n"+
                        (deduct.isChecked()?"Yıllık izin bakiyesinden düşülecek.":"Yıllık bakiye değişmeyecek.")+"\nOnaylı izin olarak kaydedilsin mi?")
                        .setNegativeButton("Vazgeç",null).setPositiveButton("Kaydet",(d,k)->task("Kaydediliyor…",()->
                            api.object("POST","/v1/daily-leave",body,bearer),ok->{home();message("Günlük izin kaydedildi.",false);},true)).show();
                }catch(Exception ex){message("Tarih aralığını kontrol edin.",true);}
            });
        },true);
    }


    private void pickStaff(){
        Intent open=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        try {startActivityForResult(open,PICK_STAFF);}
        catch(Exception ex){message("Excel dosyası seçilemedi.",true);}
    }
    private void previewStaff(java.util.List<StaffSheet.Person> list){
        screen("import","Oluşturulacak hesaplar",this::employees,false);
        note("Geçici parola 0 · İlk girişte değiştirilir. Boş tarihlerde aktarım günü kullanılır.");
        java.util.List<CheckBox> items=new java.util.ArrayList<>();
        java.util.List<Job> contracts=new java.util.ArrayList<>();java.util.List<EditText> phones=new java.util.ArrayList<>();
        java.util.List<EditText> numbers=new java.util.ArrayList<>();
        java.util.List<Button> dates=new java.util.ArrayList<>();
        LocalDate[] selected=new LocalDate[list.size()];
        Button common=makeButton("Ortak işe giriş tarihi seç",false,()->{
            LocalDate now=LocalDate.now(TURKEY);
            new DatePickerDialog(this,(v,y,m,d)->{
                LocalDate value=LocalDate.of(y,m+1,d);
                for(int i=0;i<dates.size();i++){
                    selected[i]=value;
                    dates.get(i).setText(DATE_LABEL.format(value));
                }
            },now.getYear(),now.getMonthValue()-1,now.getDayOfMonth()).show();
        });
        add(common,2,6);
        CheckBox all=new CheckBox(this);all.setText("Tümünü seç · "+list.size()+" hesap");all.setChecked(true);add(all,2,4);
        all.setOnCheckedChangeListener((v,on)->{for(CheckBox item:items)item.setChecked(on);});
        for(int n=0;n<list.size();n++){
            final int i=n;
            StaffSheet.Person p=list.get(i);
            CheckBox include=new CheckBox(this);
            include.setText(p.name+" · "+p.duty+"\n"+p.login);
            include.setChecked(true);
            items.add(include);
            Button date=makeButton("Aktarım günü",false,()->{
                LocalDate now=selected[i]==null?LocalDate.now(TURKEY):selected[i];
                DatePickerDialog picker=new DatePickerDialog(this,(v,y,m,d)->{
                    selected[i]=LocalDate.of(y,m+1,d);
                    dates.get(i).setText(DATE_LABEL.format(selected[i]));
                },now.getYear(),now.getMonthValue()-1,now.getDayOfMonth());
                picker.setButton(AlertDialog.BUTTON_NEUTRAL,"Aktarım günü",(v,k)->{selected[i]=null;dates.get(i).setText("Aktarım günü");});
                picker.show();
            });
            dates.add(date);date.setTextSize(13);
            LinearLayout line=new LinearLayout(this);line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(include,new LinearLayout.LayoutParams(0,-2,1));
            line.addView(date,new LinearLayout.LayoutParams(dp(116),-2));
            add(line,5,6);
            EditText tc=field("TC No",p.tc,NUM);
            if(!StaffSheet.valid(p.tc))tc.setError("TC No eksik veya geçersiz");
            numbers.add(tc);
            contracts.add(new Job(p.site,"",""));phones.add(field("Telefon (isteğe bağlı)",p.phone,InputType.TYPE_CLASS_PHONE));
        }
        button("İşaretli hesapları oluştur",true,()->{
            JSONArray rows=new JSONArray();
            try{
                for(int i=0;i<list.size();i++)if(items.get(i).isChecked()){
                    StaffSheet.Person p=list.get(i);
                    String tc=value(numbers.get(i)).trim();
                    if(!StaffSheet.valid(tc)){numbers.get(i).requestFocus();numbers.get(i).setError("TC No geçersiz");message(p.name+" için TC No düzeltin.",true);return;}
                    rows.put(contracts.get(i).fill(ApiClient.json("tcNo",tc,"phone",value(phones.get(i)).trim(),"fullName",p.name,"duty",p.duty,"hireDate",selected[i]==null?JSONObject.NULL:selected[i].toString())));
                }
            }catch(Exception e){message(errorText(e),true);return;}
            if(rows.length()==0){message("En az bir hesap seçin.",true);return;}
            String bearer=token;
            new AlertDialog.Builder(this).setTitle("Hesapları oluştur")
                .setMessage(rows.length()+" personel hesabı oluşturulsun mu?")
                .setNegativeButton("Vazgeç",null)
                .setPositiveButton("Oluştur",(d,k)->task("Hesaplar oluşturuluyor…",()->
                    api.object("POST","/v1/admin/import",ApiClient.json("rows",rows),bearer),
                    result->{employees(); new AlertDialog.Builder(this).setMessage(result.optInt("count")+" hesap oluşturuldu.").setPositiveButton("Tamam",null).show();},true)).show();
        });
    }

    private void hireDate(int id,JSONObject row){
        LocalDate old=LocalDate.parse(row.optString("hireDate"));
        new DatePickerDialog(this,(v,y,m,d)->manageEmployee(id,"hire","date",LocalDate.of(y,m+1,d).toString()),
            old.getYear(),old.getMonthValue()-1,old.getDayOfMonth()).show();
    }

    private String timeText(long sec){
        return String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",sec/3600,(sec/60)%60,sec%60);
    }
    private void approveShift(JSONObject r,int index){
        long real=elapsedSeconds(r,"startUtc","endUtc",Instant.now());
        EditText input=new EditText(this);
        input.setSingleLine(true);input.setText(timeText(real));
        input.setSelectAllOnFocus(true);input.setHint("SS:DD:SN");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(r.optString("name"))
            .setMessage(when(r,"startUtc")+" – "+when(r,"endUtc")+"\nKayıtlı süre "+timeText(real)+"\nOnaylanacak süre (saat:dakika:saniye)")
            .setView(input).setNegativeButton("Vazgeç",null).setPositiveButton("Onayla",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=input.getText().toString().trim();
            if(!value.matches("[0-9]{1,6}:[0-5][0-9](:[0-5][0-9])?")){input.setError("Örnek 08:30 veya 08:30:00");return;}
            String[] p=value.split(":");
            long seconds=Long.parseLong(p[0])*3600+Long.parseLong(p[1])*60+(p.length==3?Long.parseLong(p[2]):0);
            if(seconds!=real && seconds>86400){ input.setError("Düzenlenen süre 24 saati aşamaz.");return; }
            dialog.dismiss();
            String bearer=token;
            task("Mesai onaylanıyor…",()->api.object("POST","/v1/shifts/"+r.optLong("id")+"/approve",
                ApiClient.json("seconds",seconds==real?JSONObject.NULL:seconds),bearer),done->sheet(null,null,index),true);
        });
    }

    private void sheet(Integer emp,LocalDate day,int index){
        boolean pending=day==null;
        Runnable back=pending?this::home:emp==null?this::employees:()->report(admin&&emp!=myEmployee?emp:null,day);
        screen("timesheet",pending?"Çalışma Saati Onayla":"Günlük Mesai Cetveli",back,false);
        if(pending)note("Çıkış yapan personelin onay bekleyen mesaileri · Süreler mola hariç");
        else button(DATE_LABEL.format(day)+"  ·  Tarih seç",false,()->new DatePickerDialog(this,
            (v,y,m,d)->sheet(emp,LocalDate.of(y,m+1,d),1),day.getYear(),day.getMonthValue()-1,day.getDayOfMonth()).show());
        String path="/v1/shifts?page="+index+(pending?"":"&date="+day)+(emp==null?"":"&employeeId="+emp);
        String bearer=token;
        task("Mesailer yükleniyor…",()->api.object("GET",path,null,bearer),result->{
            JSONArray rows=result.getJSONArray("rows");
            if(rows.length()==0 && index>1){sheet(emp,day,index-1);return;}
            if(rows.length()==0)note(pending?"Onay bekleyen mesai yok.":"Bu tarihte mesai yok.");
            int total=result.getInt("total");
            if(total>0)note(total+" kayıt · Sayfa "+index+" / "+((total+49)/50));
            LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);add(panel,0,8);
            drawShifts(panel,result,index,pending);
            if(!pending)watchSheet(panel,path,index);
            if(index>1)button("Önceki sayfa",false,()->sheet(emp,day,index-1));
            if(index*50<total)button("Sonraki sayfa",false,()->sheet(emp,day,index+1));
            button("Yenile",false,()->sheet(emp,day,index));
        },true);
    }
    private void watchSheet(LinearLayout panel,String path,int index){
        final int current=viewId;
        String bearer=token;
        handler.postDelayed(()->{
            if(viewId!=current||isFinishing())return;
            if(!visible){watchSheet(panel,path,index);return;}
            jobs.execute(()->{
                JSONObject result;
                try {result=api.object("GET",path,null,bearer);}catch(Exception e){result=null;}
                JSONObject data=result;
                handler.post(()->{
                    if(viewId!=current||isFinishing())return;
                    if(data!=null){drawShifts(panel,data,index,false);message("",false);}
                    else message("Bağlantı bekleniyor. Son alınan cetvel gösteriliyor.",true);
                    watchSheet(panel,path,index);
                });
            });
        },8000);
    }
    private void drawShifts(LinearLayout panel,JSONObject data,int index,boolean pending){
        panel.removeAllViews();
        JSONArray rows=data.optJSONArray("rows");
        Instant now=Instant.parse(data.optString("now"));
        for(int i=0;i<rows.length();i++){
            JSONObject r=rows.optJSONObject(i);
            LinearLayout box=new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);box.setBackground(rounded(Color.WHITE,12));box.setPadding(dp(14),dp(14),dp(14),dp(14));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);panel.addView(box,lp);
            box.addView(text(r.optString("name"),17,INK,true));
            String duty=r.optString("duty");
            if(!duty.isEmpty())box.addView(text(duty,14,MUTED,false));
            boolean open=r.isNull("endUtc"),approved=!r.isNull("approved");
            int target=r.optInt("target",-1);
            long seconds=Math.max(0,elapsedSeconds(r,"startUtc","endUtc",now)-r.optLong("paused"));
            box.addView(text(when(r,"startUtc")+" – "+(open?"Devam ediyor":when(r,"endUtc"))+(r.optBoolean("auto")?" · Otomatik çıkış":""),14,MUTED,false));
            box.addView(text(timeText(seconds)+(target>0?" / "+timeText(target):target==0?" · Ek mesai":" · Hedef yok"),18,INK,true));
            android.widget.ProgressBar bar=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            if(open&&target<=0)bar.setIndeterminate(true);
            else bar.setProgress(target<=0?1000:(int)Math.min(1000,1000L*seconds/target),true);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(approved?GREEN:open?0xff357cc0:0xffcc8317));
            box.addView(bar,new LinearLayout.LayoutParams(-1,dp(22)));
            TextView label=text("",15,approved?GREEN:open?INK:0xff865107,true);
            box.addView(label);
            if(open){
                long base=SystemClock.elapsedRealtime();
                int current=viewId;
                TextView duration=(TextView)box.getChildAt(box.getChildCount()-3);
                new Runnable(){public void run(){
                    if(current!=viewId||box.getParent()!=panel)return;
                    long elapsed=seconds+(r.optBoolean("onPause")?0:(SystemClock.elapsedRealtime()-base)/1000);
                    duration.setText(timeText(elapsed)+(target>0?" / "+timeText(target):target==0?" · Ek mesai":" · Hedef yok"));
                    if(target>0)bar.setProgress((int)Math.min(1000,elapsed*1000L/target),true);
                    label.setText(target>0&&elapsed>=target?"Normal süre tamamlandı, çıkış bekleniyor":"Devam eden mesai");
                    handler.postDelayed(this,1000);
                }}.run();
            }else if(approved)label.setText("Onaylandı · "+timeText(r.optLong("approved"))+" · "+r.optString("by"));
            else {
                label.setText("Tamamlanan mesai · Çalışma saati onayı bekleniyor");
                if(mayApprove && (admin||r.optInt("employeeId")!=myEmployee) && pending)
                    box.addView(makeButton("Süre düzenle ve onayla",true,()->approveShift(r,index)));
            }
        }
    }


    private int viewId;
    private String screen = "";
    private boolean busy;
    private CheckBox physicalReaderSetting;
    private CheckBox tabletLandscapeSetting;
    private CheckBox autoStartSetting;
    private static final int SELECT_HOME = 126;
    private static final int HOME_SETTINGS = 127;
    private boolean visible;
    private String token = "";
    private boolean admin;
    private boolean mustChange;
    private String qrOperation;
    private TextView qrCounter;
    private ImageView qrImage;
    private long qrExpiry;
    private final Runnable countdown = this::qrTick;
    private long nextUpdateCheck;
    private boolean updateChecking;
    private AlertDialog updatePrompt;
    private static final int OFFLINE_UNLOCK = 125;
    private boolean canManageAdmins;
    private boolean canCreateAdmins;
    private int unreadMessages;
    private TextView messageBadge;
    private LinearLayout screenHeader;
    private byte[] pendingExcel;
    private static final int SAVE_EXCEL = 167;
    private static final String EXCEL_TYPE = "application/vnd.ms-excel";
    private int employeeSort;
    private static final String[] EMPLOYEE_SORT = {"name", "leave", "duty"};
    private boolean canWork;
    private boolean includeInactive;
    private LinearLayout employeeList;
    private int employeeRequest;
    private boolean heartbeatPending;
    private final Runnable presenceHeartbeat = this::sendPresence;
    private final Runnable employeeRefresh = this::refreshEmployees;
    private static final DateTimeFormatter RETURN_DATE = DateTimeFormatter.ofPattern("dd-MM-uuuu");
    private Updates.Release requiredUpdate;
    private boolean installingUpdate;
    private boolean offlineReadOnly;
    private JSONObject offline = new JSONObject();
    private long nextReportSync;
    private final Runnable updateCheck = () -> checkUpdates(false);
    private final Runnable clearScanResult = () -> {
        if (screen.equals("tablet")) message("", false);
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings = new LocalSettings(this);
        api = new ApiClient(settings);
        updates = new Updates(this);
        requiredUpdate = settings.requiredUpdate();
        try {
            offline=settings.offlineRecords();
            if(!offline.optBoolean("approvalVersion")){offline.remove("report");offline.remove("reportDate");offline.remove("reportAt");}
        }catch(Exception ignored){}
        startScreen();
        applyTabletPolicy();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        if (requiredUpdate != null) showRequiredUpdate();
        else if ("qr".equals(screen)) qrTick();
        if (settings.tabletMode() && TabletPolicy.managed(this) &&
            getSystemService(android.app.ActivityManager.class).getLockTaskModeState() == android.app.ActivityManager.LOCK_TASK_MODE_NONE)
            applyTabletPolicy();
        refreshWork();
        sendPresence();
        refreshEmployees();
        if (!updateChecking) {
            long delay = nextUpdateCheck - SystemClock.elapsedRealtime();
            if (delay <= 0) checkUpdates(false);
            else handler.postDelayed(updateCheck, delay);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Intent.ACTION_MAIN.equals(intent.getAction())) {
            if (intent.hasCategory(Intent.CATEGORY_HOME) && settings.tabletMode()
                    && !"tablet".equals(screen) && requiredUpdate == null) tablet();
            checkUpdates(false);
        }
    }

    @Override protected void onPause() {
        visible = false;
        handler.removeCallbacks(workRefresh);
        handler.removeCallbacks(countdown);
        handler.removeCallbacks(updateCheck);
        handler.removeCallbacks(presenceHeartbeat);
        handler.removeCallbacks(employeeRefresh);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if(voice!=null){voice.stop();voice.shutdown();voice=null;}
        handler.removeCallbacksAndMessages(null);
        jobs.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if(requiredUpdate!=null){showRequiredUpdate();return;}
        if(previousMenu!=null)previousMenu.run();
    }

    private boolean applyTabletPolicy() {
        int orientation = settings.tabletMode() && settings.tabletLandscape() ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        if (getRequestedOrientation() != orientation) setRequestedOrientation(orientation);
        try {
            TabletPolicy.apply(this, settings.tabletMode(), settings.shouldStartAtHome(TabletPolicy.managed(this)));
            return true;
        } catch (RuntimeException error) {
            message("Tablet ayarları uygulanamadı: " + errorText(error), true);
            return false;
        }
    }

    private void finishTabletSetup(String notice) {
        if (!applyTabletPolicy()) return;
        boolean owner = TabletPolicy.managed(this);
        if (!settings.tabletMode() || !settings.autoStart(owner)) {
            message(notice, false);
            return;
        }
        if (!settings.hasTabletKey()) {
            message("Otomatik başlatma için tablet anahtarını kaydedin.", true);
            return;
        }
        if (owner || TabletPolicy.isDefaultHome(this)) {
            message(notice + " Otomatik başlatma açık.", false);
            return;
        }
        message(notice + " Ana ekran olarak Personel Takip’i seçin.", false);
        try {
            Intent select = TabletPolicy.homeSelection(this);
            startActivityForResult(select, android.provider.Settings.ACTION_HOME_SETTINGS.equals(select.getAction())
                ? HOME_SETTINGS : SELECT_HOME);
        } catch (RuntimeException error) {
            openHomeSettings();
        }
    }

    private void openHomeSettings() {
        try {
            startActivityForResult(new Intent(android.provider.Settings.ACTION_HOME_SETTINGS), HOME_SETTINGS);
        } catch (RuntimeException error) {
            message("Android ayarlarından Varsayılan uygulamalar → Ana ekran → Personel Takip’i seçin.", true);
        }
    }

    private void checkHomeSelection(int request) {
        if (!settings.shouldStartAtHome(false)) return;
        if (TabletPolicy.isDefaultHome(this)) {
            message("Otomatik başlatma açık. Cihaz açıldığında okuyucu başlayacak.", false);
            return;
        }
        message("Otomatik başlatma bekliyor. Ana ekran olarak Personel Takip’i seçin.", true);
        if (request == SELECT_HOME && !isFinishing()) {
            new AlertDialog.Builder(this).setTitle("Ana ekran seçimi tamamlanmadı")
                .setMessage("Tablet kaydı tamamlandı. Otomatik başlatmak için Android ana ekran uygulaması olarak Personel Takip’i seçin.")
                .setPositiveButton("Ana ekran ayarları", (d, which) -> openHomeSettings())
                .setNegativeButton("Daha sonra", null).show();
        }
    }

    private void startScreen() {
        if (settings.tabletMode()) tablet();
        else if (offlineReadOnly) offlineHome();
        else if (token.isEmpty()) login();
        else if (mustChange) password();
        else home();
    }
    private void screen(String key, String title, Runnable back, boolean showSettings) {
        previousMenu=back;
        handler.removeCallbacks(workRefresh);
        handler.removeCallbacks(employeeRefresh);
        screen = key;
        viewId++;
        handler.removeCallbacks(countdown);
        if (!"qr".equals(key)) {
            qrOperation = null;
            if (!settings.tabletMode()) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() |
                    WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(6), dp(14), dp(8));
        if (back != null) header.addView(small("‹", "Geri", back), new LinearLayout.LayoutParams(dp(44), dp(46)));
        TextView heading = text(title, 24, INK, true);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        messageBadge = null;
        if (showSettings && !settings.tabletMode() && !token.isEmpty() && !mustChange)
            addMailboxButton(header);
        if (showSettings && admin && !token.isEmpty() && !mustChange && !settings.tabletMode())
            header.addView(small("◷", "Çalışma Saati Hedefleri", this::workTargets), new LinearLayout.LayoutParams(dp(46), dp(46)));
        if (showSettings) header.addView(small("⚙", "Ayarlar", this::openAdminSettings), new LinearLayout.LayoutParams(dp(48), dp(46)));
        screenHeader = header;
        root.addView(header);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(8), dp(18), dp(24));
        page = body;
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        status = text("", 15, MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(dp(18), dp(9), dp(18), dp(11));
        status.setVisibility(View.GONE);
        root.addView(status);
        boolean reader = isReaderHome();
        if (reader) root.addView(readerFooter(), new LinearLayout.LayoutParams(-1, -2));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
            (reader ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN :
                WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED));
        setContentView(root);
        if (reader) root.post(this::hideReaderKeyboard);
        root.requestApplyInsets();
    }

    private Button small(String label, String description, Runnable click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(21);
        b.setTextColor(GREEN);
        b.setContentDescription(description);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(rounded(0xFFE0EEE9, 12));
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private void note(String label) { add(text(label, 15, MUTED, false), 0, 10); }
    private void heading(String label) { add(text(label, 19, INK, true), 12, 8); }
    private void message(String label, boolean error) {
        status.setTextSize(15);status.setTypeface(android.graphics.Typeface.DEFAULT);status.setGravity(Gravity.START);
        status.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
        status.setTextColor(error ? RED : GREEN);
        status.setText(label);
    }

    private TextView text(String label, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    private void add(View view, int top, int bottom) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(0, dp(top), 0, dp(bottom));
        page.addView(view, layout);
    }

    private Button makeButton(String label, boolean primary, Runnable callback) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(16);
        b.setMinHeight(dp(48));
        b.setTextColor(primary ? Color.WHITE : GREEN);
        b.setBackground(rounded(primary ? GREEN : 0xFFE0EEE9, 10));
        b.setOnClickListener(v -> callback.run());
        return b;
    }

    private void button(String label, boolean primary, Runnable callback) {
        add(makeButton(label, primary, callback), 2, 6);
    }

    private void scanButtons(int request, boolean primary) {
        boolean setup = request == SCAN_ENROLLMENT;
        String label = setup ? "Kurulum QR Kodunu Okut" : "Tablet Anahtarı QR Kodunu Okut";
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        Button camera = makeButton(label, primary, () -> {
            if (setup) openEnrollment();
            else if (settings.hasLinkedDevice())
                openFrontQr(SCAN_TABLET_KEY, "Tablet anahtarı QR kodunu ön kameraya gösterin");
            else message("Önce ana bilgisayardaki Kurulum QR Kodunu okutun.", true);
        });
        Button physical = makeButton("Fiziki okuyucu ile okut", false, () -> openReader(request));
        physical.setContentDescription((setup ? "Kurulum" : "Tablet anahtarı") + " · Fiziki okuyucu ile okut");
        for (Button button : new Button[]{camera, physical}) {
            button.setTextSize(15);
            button.setPadding(dp(6), dp(10), dp(6), dp(10));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, -1, 1f);
            if (button == physical) layout.leftMargin = dp(8);
            row.addView(button, layout);
        }
        add(row, 2, 6);
    }

    private void openReader(int request) {
        if (requiredUpdate != null) { showRequiredUpdate(); return; }
        if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
        boolean setup = request == SCAN_ENROLLMENT;
        if (!setup && !settings.hasLinkedDevice()) {
            message("Önce ana bilgisayardaki Kurulum QR Kodunu okutun.", true);
            return;
        }
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint("QR kodunu okutun");
        input.setShowSoftInputOnFocus(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setSaveEnabled(false);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(18), dp(8), dp(18), 0);
        box.addView(input, -1, -2);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(setup ? "Kurulum QR kodu" : "Tablet anahtarı")
            .setMessage("Fiziki okuyucuyla okutun. Enter ile otomatik onaylanır.")
            .setView(box).setNegativeButton("İptal", null).setPositiveButton("Onayla", null).create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Runnable confirm = () -> {
            if (!dialog.isShowing() || !input.isEnabled()) return;
            String code = input.getText().toString().trim();
            input.getText().clear();
            try {
                if (code.isEmpty()) throw new IllegalArgumentException("Önce QR kodunu okutun.");
                if (setup) Enrollment.parse(code);
                else if (!isTabletKeyQr(code)) throw new IllegalArgumentException("Tablet anahtarı QR kodunu okutun.");
            } catch (IllegalArgumentException e) {
                input.setError(e.getMessage());
                input.requestFocus();
                return;
            }
            input.setEnabled(false);
            dialog.dismiss();
            if (requiredUpdate != null) { showRequiredUpdate(); return; }
            if (setup) enrollFromQr(code);
            else saveTabletKeyFromQr(code);
        };
        dialog.setOnKeyListener((d, key, event) -> {
            if (key != KeyEvent.KEYCODE_ENTER && key != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) confirm.run();
            return true;
        });
        input.setOnEditorActionListener((v, action, event) -> {
            if (event != null && event.getKeyCode() != KeyEvent.KEYCODE_ENTER
                    && event.getKeyCode() != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
            if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) confirm.run();
            return true;
        });
        dialog.setOnDismissListener(d -> input.getText().clear());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> confirm.run());
        input.requestFocus();
    }

    private EditText field(String label, String initial, int type) {
        TextView caption = text(label, 14, INK, true);
        add(caption, 8, 3);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(initial);
        input.setTextColor(INK);
        input.setTextSize(16);
        input.setInputType(type);
        input.setPadding(dp(13), dp(9), dp(13), dp(9));
        input.setBackground(rounded(Color.WHITE, 9));
        input.setMinHeight(dp(47));
        caption.setLabelFor(input.getId() == View.NO_ID ? assignId(input) : input.getId());
        if (type == PASS) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
            android.widget.ImageButton toggle = new android.widget.ImageButton(this);
            toggle.setImageResource(R.drawable.ic_eye);
            toggle.setColorFilter(GREEN);
            toggle.setBackground(rounded(0xFFE0EEE9, 9));
            toggle.setContentDescription("Parolayı göster");
            toggle.setOnClickListener(view -> {
                boolean show = input.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod;
                int cursor = input.getSelectionStart();
                input.setTransformationMethod(show ? null : android.text.method.PasswordTransformationMethod.getInstance());
                if (cursor >= 0) input.setSelection(Math.min(cursor, input.length()));
                toggle.setImageResource(show ? R.drawable.ic_eye_off : R.drawable.ic_eye);
                toggle.setContentDescription(show ? "Parolayı gizle" : "Parolayı göster");
            });
            LinearLayout.LayoutParams toggleLayout = new LinearLayout.LayoutParams(dp(48), dp(47));
            toggleLayout.leftMargin = dp(6);
            row.addView(toggle, toggleLayout);
            add(row, 0, 7);
        } else {
            add(input, 0, 7);
        }
        return input;
    }

    private static int assignId(View view) { int id = View.generateViewId(); view.setId(id); return id; }
    private static String value(EditText f) { return f.getText().toString(); }
    private static final int TEXT = InputType.TYPE_CLASS_TEXT;
    private static final int PASS = TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
    private static final int NUM = InputType.TYPE_CLASS_NUMBER;

    @FunctionalInterface private interface Work<T> { T run() throws Exception; }
    @FunctionalInterface private interface Done<T> { void accept(T value) throws Exception; }

    private <T> void task(String label, Work<T> work, Done<T> done, boolean userSession) {
        if (requiredUpdate != null) { showRequiredUpdate(); return; }
        if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
        busy = true;
        message(label, false);
        final int requestView = viewId;
        jobs.execute(() -> {
            try {
                T result = work.run();
                handler.post(() -> {
                    busy = false;
                    if (isFinishing() || requestView != viewId) return;
                    try { message("", false); done.accept(result); }
                    catch (Exception error) { message(errorText(error), true); }
                });
            } catch (Exception error) {
                handler.post(() -> {
                    busy = false;
                    if (isFinishing() || requestView != viewId) return;
                    if (error instanceof ApiClient.Failure && (screen.equals("login") || screen.equals("adminSettings"))) {
                        int code = ((ApiClient.Failure) error).status;
                        if (code == 409 || code == 428) {
                            new AlertDialog.Builder(this).setTitle("Cihaz Bağlantısı").setMessage(errorText(error))
                                .setNegativeButton("Kapat", null)
                                .setPositiveButton("Yeniden Bağlamak İçin Tıklayın", (dialog, which) -> openEnrollment()).show();
                            return;
                        }
                    }
                    if (userSession && error instanceof ApiClient.Failure && ((ApiClient.Failure) error).status == 401) {
                        token = ""; mustChange = false; admin = false; login();
                    }
                    message(errorText(error), true);
                });
            }
        });
    }

    private String errorText(Exception error) {
        String detail = ServerRoute.failure(error, "Kayıtlı sunucu", settings.endpoint());
        if (detail != null) return detail;
        return error.getMessage() == null ? "İşlem tamamlanamadı." : error.getMessage();
    }

    private void login() {
        screen("login", "Personel Takip", null, true);
        if (!settings.hasLinkedDevice()) {
            note("İlk kurulum için işletme ana bilgisayarını kullanarak “Cihaz Bağla” seçeneğiyle QR kodunu kamerayla veya fiziki okuyucuyla okutun.");
            scanButtons(SCAN_ENROLLMENT, true);
        }
        heading("Hesabınıza giriş yapın");
        EditText user = field("Kullanıcı adı", "", TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText pass = field("Parola", "", PASS);
        button("Giriş Yap", true, () -> {
            String username = value(user).trim(), password = value(pass);
            task("Giriş yapılıyor…", () -> api.object("POST", "/v1/login",
                ApiClient.json("username", username, "password", password), ""), response -> {
                token = response.getString("token");
                admin = response.getString("role").equals("ADMIN");
                mayApprove=response.optBoolean("mayApprove",admin); mayDaily=response.optBoolean("mayDaily");
                myEmployee=response.optInt("employeeId",0);
                canManageAdmins = admin && response.optBoolean("canManageAdmins");
                canCreateAdmins = admin && response.optBoolean("canCreateAdmins", canManageAdmins);
                unreadMessages = 0;
                employeeSort = 0;
                canWork = response.optBoolean("canWork", !admin);
                includeInactive = false;
                sendPresence();
                mustChange = response.optBoolean("passwordChangeRequired");
                pass.setText("");
                offlineReadOnly = false;
                if (admin || mustChange) {
                    clearOffline();
                } else {
                    String account = response.optString("employeeId", username);
                    if (!account.equals(offline.optString("account"))) clearOffline();
                    offline.put("account", account);
                    nextReportSync = 0;
                }
                filterType=filterPlace="";if(response.optBoolean("needPhone"))phoneDialog();else if (mustChange) password(); else home();
            }, false);
        });
        if (offline.has("work") || offline.has("report"))
            button("Son Kayıtlarımı Çevrimdışı Aç", false, this::unlockOffline);
    }

    private void logout() {
        ShiftAlerts.stop(this);
        clearOffline();
        offlineReadOnly = false;
        if (!token.isEmpty()) {
            String old = token;
            jobs.execute(() -> { try { api.object("POST", "/v1/logout", null, old); } catch (Exception ignored) {} });
        }
        token = ""; admin = false; mustChange = false;
        startScreen();
    }

    private void password() {
        screen("password", "Parola Değiştir", this::startAfterPasswordBack, false);
        if (mustChange) note("Geçici parolanızı değiştirip yeniden giriş yapın.");
        EditText old = field("Mevcut parola", "", PASS);
        EditText fresh = field("Yeni parola", "", PASS);
        EditText confirm = field("Yeni parola tekrar", "", PASS);
        button("Parolayı Kaydet", true, () -> {
            String current = value(old), next = value(fresh), repeated = value(confirm), bearer = token;
            if (next.trim().isEmpty()) { message("Yeni parola boş olamaz.", true); return; }
            if (!next.equals(repeated)) { message("Yeni parolalar eşleşmiyor.", true); return; }
            task("Parola değiştiriliyor…", () -> api.object("POST", "/v1/password",
                ApiClient.json("currentPassword", current, "newPassword", next, "confirmPassword", repeated), bearer), ignored -> {
                token = ""; admin = false; mustChange = false; login();
                message("Parola değişti. Yeni parolanızla giriş yapın.", false);
            }, true);
        });
    }

    private void startAfterPasswordBack() { if (mustChange) logout(); else home(); }

    
    private final String[] types={"Tür seçin","Full Time","Part Time","Ekstra Personel"};
    private String filterPlace="",filterType="";
    private Spinner choices(String[] options,String chosen){
        Spinner s=new Spinner(this);
        s.setAdapter(new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,options));
        s.setSelection(Math.max(0,java.util.Arrays.asList(options).indexOf(chosen)));add(s,2,6);return s;
    }
    private class Job {
        EditText place;
        Spinner kind;
        LinearLayout times;
        EditText[] from=new EditText[7],to=new EditText[7];
        CheckBox[] days=new CheckBox[7];
        Job(String site,String type,String plan){
            place=field("Çalışma yeri",site,TEXT);
            kind=choices(types,type);
            times=new LinearLayout(MainActivity.this);times.setOrientation(LinearLayout.VERTICAL);add(times,0,3);
            kind.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
                public void onNothingSelected(android.widget.AdapterView<?> p){}
                public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){
                    times.setVisibility(pos==2?View.VISIBLE:View.GONE);
                    if(pos!=2||days[0]!=null)return;
                    String[] names={"Pzt","Sal","Çar","Per","Cum","Cmt","Paz"};
                    for(int i=0;i<7;i++){
                        LinearLayout row=new LinearLayout(MainActivity.this);times.addView(row);
                        days[i]=new CheckBox(MainActivity.this);days[i].setText(names[i]);row.addView(days[i]);
                        from[i]=clockPick(row,"09:00");to[i]=clockPick(row,"18:00");
                        for(String x:plan.split(","))if(x.startsWith((i+1)+" ")&&x.length()==13){days[i].setChecked(true);from[i].setText(x.substring(2,7));to[i].setText(x.substring(8));}
                    }
                }
            });
        }
        EditText clockPick(LinearLayout row,String time){
            EditText e=new EditText(MainActivity.this);e.setText(time);e.setFocusable(false);row.addView(e,new LinearLayout.LayoutParams(0,-2,1));
            e.setOnClickListener(v->{java.time.LocalTime t=java.time.LocalTime.parse(value(e));new android.app.TimePickerDialog(MainActivity.this,(q,h,m)->e.setText(String.format(java.util.Locale.ROOT,"%02d:%02d",h,m)),t.getHour(),t.getMinute(),true).show();});return e;
        }
        JSONObject fill(JSONObject o)throws Exception{
            java.util.List<String> plan=new java.util.ArrayList<>();
            if(kind.getSelectedItemPosition()==2)for(int i=0;i<7;i++)if(days[i]!=null&&days[i].isChecked())plan.add((i+1)+" "+value(from[i])+"-"+value(to[i]));
            return o.put("kind",kind.getSelectedItem()).put("workplace",value(place).trim()).put("schedule",String.join(",",plan));
        }
    }
    private String filterQuery(){return "&kind="+android.net.Uri.encode(filterType)+"&place="+android.net.Uri.encode(filterPlace);}
    private void filters(Runnable refresh){
        button("Filtre · "+(filterType.isEmpty()?"Tüm türler":filterType)+" · "+(filterPlace.isEmpty()?"Tüm yerler":filterPlace),false,()->{
            LinearLayout old=page;page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
            Spinner t=choices(new String[]{"Tüm türler",types[1],types[2],types[3]},filterType);
            EditText p=field("Çalışma yeri (boşsa tümü)",filterPlace,TEXT);
            LinearLayout form=page;page=old;
            new AlertDialog.Builder(this).setTitle("Personel filtresi").setView(form).setNegativeButton("İptal",null).setPositiveButton("Uygula",(d,k)->{
                filterType=t.getSelectedItemPosition()==0?"":t.getSelectedItem().toString();filterPlace=value(p).trim();refresh.run();
            }).show();
        });
    }
    private void phoneDialog(){
        EditText phone=new EditText(this);phone.setInputType(InputType.TYPE_CLASS_PHONE);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Telefon numaranızı tamamlayın").setView(phone).setCancelable(false).setNegativeButton("Oturumu kapat",(d,k)->logout()).setPositiveButton("Kaydet",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String number=value(phone),bearer=token;
            task("Telefon kaydediliyor…",()->{
                try{api.object("POST","/v1/my-phone",ApiClient.json("phone",number),bearer);return "";}catch(Exception e){return errorText(e);}
            },error->{if(!error.isEmpty()){phone.setError(error);return;}dialog.dismiss();if(mustChange)password();else home();},true);
        });
    }
    private void pendingFor(int id,String name){
        screen("pendingWorker",name,this::employees,false);
        String bearer=token;
        task("Çalışma kayıtları…",()->api.object("GET","/v1/pending/"+id,null,bearer),res->{
            JSONArray a=res.getJSONArray("items");
            if(a.length()==0)note("Onay bekleyen veya bitmemiş çalışma yok.");
            for(int i=0;i<a.length();i++){
                JSONObject r=a.getJSONObject(i);boolean open=r.isNull("end");
                card(open?"Bitmemiş çalışma":"Onay bekliyor",when(r,"start")+" – "+(open?"Devam ediyor":when(r,"end")));
                JSONArray pauses=r.getJSONArray("pauses");boolean live=false;
                for(int b=0;b<pauses.length();b++){JSONObject x=pauses.getJSONObject(b);live=x.isNull("end");note((b+1)+". mola · "+when(x,"start")+" – "+(live?"Devam ediyor":when(x,"end")));}
                if(open)adjustButton(live?"Mola bitir":"Mola başlat",live?"end":"start",r,()->pendingFor(id,name));
                adjustButton("Unutulan molayı gir","pair",r,()->pendingFor(id,name));
            }
        },true);
    }
    private void adjustButton(String label,String mode,JSONObject item,Runnable refresh){
        button(label,false,()->{
            LinearLayout old=page;page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
            boolean rev=mode.equals("revise");
            String fmt=" (YYYY-AA-GG SS:DD)";
            EditText first=rev?field("Net süre · SS:DD:SS",timeText(item.optLong("approved")),TEXT):mode.equals("end")?null:field("Başlangıç"+fmt,"",TEXT);
            EditText last=rev||mode.equals("start")?null:field("Bitiş"+fmt,"",TEXT);
            if(!rev&&!mode.equals("pair"))note("Boş bırakılırsa şu an kullanılır.");
            EditText why=field("Gerekçe","",TEXT);LinearLayout form=page;page=old;
            new AlertDialog.Builder(this).setTitle(label).setView(form).setNegativeButton("İptal",null).setPositiveButton("Kaydet",(d,k)->{
                try{
                    JSONObject data=ApiClient.json("id",item.getLong("id"),"reason",value(why),"mode",mode);
                    if(rev)data.put("previous",item.getInt("approved")).put("seconds",secondsInput(value(first)));
                    else {stamp(data,"startUtc",first);stamp(data,"endUtc",last);}
                    String bearer=token;
                    task("Kaydediliyor…",()->api.object("POST",rev?"/v1/revise":"/v1/staff-pause",data,bearer),ok->refresh.run(),true);
                }catch(Exception e){message("Tarih veya süre biçimini kontrol edin.",true);}
            }).show();
        });
    }
    private void stamp(JSONObject o,String key,EditText field)throws Exception{
        if(field!=null&&!value(field).trim().isEmpty())o.put(key,java.time.LocalDateTime.parse(value(field).trim().replace(" ","T")).atZone(TURKEY).toInstant().toString());
    }
    private void history(LocalDate day,int pageNo){
        screen("approved","Onaylı çalışma · "+DATE_LABEL.format(day),()->approvalDay(day),false);
        String bearer=token;
        task("Kayıtlar alınıyor…",()->api.object("GET","/v1/shifts?date="+day+"&page="+pageNo,null,bearer),res->{
            JSONArray rows=res.getJSONArray("rows");int count=0;
            for(int i=0;i<rows.length();i++){
                JSONObject r=rows.getJSONObject(i);if(r.isNull("approved"))continue;count++;
                card(r.optString("name"),when(r,"startUtc")+" – "+when(r,"endUtc"));
                adjustButton("Düzenle · "+timeText(r.optLong("approved")),"revise",r,()->history(day,pageNo));
            }
            if(count==0)note("Bu sayfada onaylı kayıt yok.");
            if(pageNo>1)button("Önceki",false,()->history(day,pageNo-1));
            if(pageNo*50<res.optInt("total"))button("Sonraki",false,()->history(day,pageNo+1));
        },true);
    }

    private void home() {
        screen("home", admin ? "Yönetim" : "Personel Takip", null, true);
        if(canWork) ShiftAlerts.start(this,myEmployee);
        if(mayApprove&&!admin){button("Personel listesi",false,this::employees);button("Kullanıcı oluştur",false,this::createEmployee);}if(mayApprove)button("Çalışma Saati Onayla",true,()->approvalDay(LocalDate.now(TURKEY)));
        if(mayDaily)button("Günlük izin kaydet",false,this::dailyLeave);
        if (admin) {
            button("Kullanıcı Listesi ve Raporlar", true, this::employees);
            button("Performans Raporları", false, () -> performance(LocalDate.now(TURKEY)));
            button("Kullanıcı Oluştur", false, this::createEmployee);
            button("Tablet Eşleştir", false, this::newTablet);
        }
        if (canWork) {
            welcome = text("Mesai durumu yükleniyor…", 22, INK, true);
            add(welcome, 2, 10);
            workSummary = text("", 16, INK, false);
            add(workSummary, 0, 12);
            actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.VERTICAL);
            add(actions, 0, 8);
            button("Çalışma ve İzin Kayıtlarım", false, () -> report(null, LocalDate.now(TURKEY)));
            refreshWork();
        }
        button("Parolamı Değiştir", false, this::password);
        button("Oturumu Kapat", false, () -> new AlertDialog.Builder(this)
            .setTitle("Oturumu kapatmak istediğinizden emin misiniz?")
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Oturumu Kapat", (dialog, which) -> logout()).show());
    }


    private void sendPresence() {
        handler.removeCallbacks(presenceHeartbeat);
        if (!visible || token.isEmpty() || requiredUpdate != null) return;
        handler.postDelayed(presenceHeartbeat, 15000);
        if (heartbeatPending) return;
        heartbeatPending = true;
        String bearer = token;
        jobs.execute(() -> {
            try {
                api.object("POST", "/v1/presence", null, bearer);
                int count = api.object("GET", "/v1/messages/unread", null, bearer).optInt("count");
                handler.post(() -> { if (bearer.equals(token)) updateMessageBadge(count); });
            }
            catch (Exception ignored) {}
            finally { handler.post(() -> heartbeatPending = false); }
        });
    }

    private void refreshWork() {
        handler.removeCallbacks(workRefresh);
        if (requiredUpdate != null || !visible || !canWork || token.isEmpty() || (!screen.equals("home") && !screen.equals("qr"))) return;
        int page = viewId;
        if (workRequestPage == page) return;
        workRequestPage = page;
        String bearer = token;
        jobs.execute(() -> {
            try {
                JSONObject work = api.object("GET", "/v1/work-status", null, bearer);
                try {
                    JSONObject alert=ShiftAlerts.check(this);
                    handler.post(()->{
                        if(!isFinishing() && !isDestroyed() && bearer.equals(token))
                            ShiftAlerts.deliver(this,alert,visible&&"home".equals(screen)&&requiredUpdate==null);
                    });
                }catch(Exception ignored){}
                handler.post(() -> {
                    if (workRequestPage == page) workRequestPage = -1;
                    if (!visible || page != viewId || isFinishing()) return;
                    if (screen.equals("qr") && !operations(work).contains(qrOperation)) {
                        home();
                        return;
                    }
                    if (requiredUpdate != null) return;
                    if (screen.equals("home")) {
                        if (!admin) {
                            rememberWork(work);
                            syncLatestReport(bearer);
                        }
                        showWork(work, true);
                    }
                    handler.postDelayed(workRefresh, 8000);
                });
            } catch (Exception error) {
                handler.post(() -> {
                    if (workRequestPage == page) workRequestPage = -1;
                    if (!visible || page != viewId || isFinishing()) return;
                    if (error instanceof ApiClient.Failure && ((ApiClient.Failure) error).status == 401) {
                        token = ""; admin = false; mustChange = false; login();
                        message("Oturum sona erdi. Yeniden giriş yapın.", true);
                        return;
                    }
                    if (requiredUpdate != null) return;
                    if (screen.equals("home")) {
                        actions.removeAllViews();
                        JSONObject saved = offline.optJSONObject("work");
                        if (saved != null) showWork(saved, false);
                        else {
                            welcome.setText("Mesai durumu alınamadı");
                            workSummary.setText(errorText(error));
                        }
                    }
                    handler.postDelayed(workRefresh, 8000);
                });
            }
        });
    }

    private static java.util.List<String> operations(JSONObject work) {
        JSONArray raw = work.optJSONArray("allowedOperations");
        java.util.List<String> list = new java.util.ArrayList<>();
        if (raw != null) for (int i = 0; i < raw.length(); i++) list.add(raw.optString(i));
        return list;
    }

    private void showWork(JSONObject work, boolean live) {
        welcome.setText("Hoş geldin " + work.optString("fullName"));
        String state = work.optString("state");
        if (work.isNull("startUtc")) {
            workSummary.setText("Bugün henüz mesaiye başlamadın.");
        } else {
            Instant started = Instant.parse(work.optString("startUtc"));
            boolean today = started.atZone(TURKEY).toLocalDate().equals(LocalDate.now(TURKEY));
            String start = today ? "Bugün saat " + CLOCK.format(started) + "’da mesaiye başladın." :
                WHEN.format(started) + " tarihinde mesaiye başladın.";
            String end = state.equals("OUT") ? "\nÇıkış yaptığın saat " + when(work, "endUtc") :
                state.equals("BREAK") ? "\nMolan " + when(work, "breakStartUtc") + " saatinde başladı." : "";
            int shiftNumber = work.optInt("shiftNumber");
            String ordinal = today && shiftNumber > 1 ? "\nBugün başlattığınız " + shiftNumber + ". mesainiz." : "";
            workSummary.setText(start + ordinal + end + "\n" + work.optLong("breakSeconds") / 60 + " dakika mola kullandın." +
                "\nToplam çalışma " + hours(work.optLong("netSeconds")) + " (mola hariç)");
        }
        actions.removeAllViews();
        if (!live) {
            workSummary.append("\nSon alınan özet · " + when(offline, "workAt"));
            return;
        }
        LinearLayout previous = this.page;
        this.page = actions;
        try {
            for (String operation : operations(work)) {
                String label;
                switch (operation) {
                    case "GIRIS": label = "Giriş Yap"; break;
                    case "CIKIS": label = "Çıkış Yap"; break;
                    case "MOLA_BASLAT": label = "Mola Başlat"; break;
                    case "MOLA_BITIR": label = "Molayı Bitir"; break;
                    default: continue;
                }
                button(label, !operation.equals("MOLA_BASLAT"), () -> qr(operation));
            }
        } finally { this.page = previous; }
    }

    private void clearOffline() {
        offline = new JSONObject();
        nextReportSync = 0;
        settings.clearOfflineRecords();
    }

    private void rememberWork(JSONObject work) {
        if (!offline.has("account")) return;
        Instant now = Instant.now();
        Instant previous = Instant.parse(offline.optString("workAt", Instant.EPOCH.toString()));
        if (previous.plusSeconds(30).isAfter(now) && work.optString("state").equals(
            offline.optJSONObject("work") == null ? "" : offline.optJSONObject("work").optString("state"))) return;
        try {
            offline.put("work", work).put("workAt", now.toString());
            settings.offlineRecords(offline);
        } catch (Exception ignored) {}
    }

    private void rememberReport(JSONObject report, LocalDate date) {
        try{offline.put("approvalVersion",true);}catch(Exception ignored){}
        if (!offline.has("account") || report.toString().length() > 2 * 1024 * 1024) return;
        try {
            offline.put("report", report).put("reportDate", date.toString()).put("reportAt", Instant.now().toString());
            settings.offlineRecords(offline);
        } catch (Exception ignored) {}
    }

    private void syncLatestReport(String bearer) {
        if (SystemClock.elapsedRealtime() < nextReportSync) return;
        nextReportSync = SystemClock.elapsedRealtime() + 300000;
        LocalDate date = LocalDate.now(TURKEY);
        jobs.execute(() -> {
            try {
                JSONObject report = api.object("GET", "/v1/report?date=" + date, null, bearer);
                handler.post(() -> {
                    if (bearer.equals(token) && !settings.tabletMode() && !admin && !isFinishing())
                        rememberReport(report, date);
                });
            } catch (Exception ignored) {
                handler.post(() -> { if (bearer.equals(token)) nextReportSync = SystemClock.elapsedRealtime() + 30000; });
            }
        });
    }

    private void unlockOffline() {
        if (requiredUpdate != null) { showRequiredUpdate(); return; }
        android.app.KeyguardManager lock = getSystemService(android.app.KeyguardManager.class);
        Intent unlock = lock.createConfirmDeviceCredentialIntent("Son Kayıtlarım", "Telefonun ekran kilidiyle kimliğinizi doğrulayın.");
        if (unlock == null) {
            message("Çevrimdışı kayıtları yeniden açmak için telefonda ekran kilidi gerekir.", true);
            return;
        }
        startActivityForResult(unlock, OFFLINE_UNLOCK);
    }

    private void offlineHome() {
        screen("offline", "Personel Takip", () -> { offlineReadOnly = false; login(); }, false);
        note("Çevrimdışı · Son kaydedilen bilgiler");
        JSONObject work = offline.optJSONObject("work");
        if (work != null) {
            welcome = text("", 22, INK, true); add(welcome, 2, 10);
            workSummary = text("", 16, INK, false); add(workSummary, 0, 12);
            actions = new LinearLayout(this);
            showWork(work, false);
        }
        if (offline.has("report")) button("Çalışma ve İzin Kayıtlarım", true,
            () -> report(null, LocalDate.parse(offline.optString("reportDate"))));
    }

    private boolean showOfflineReport(LocalDate selected) {
        JSONObject saved = offline.optJSONObject("report");
        LocalDate savedDate = cachedReportDate();
        if (saved == null || savedDate == null || !java.time.YearMonth.from(savedDate).equals(java.time.YearMonth.from(selected))) return false;
        note("Çevrimdışı · Rapor tarihi " + offline.optString("reportDate") +
            "\nSon eşitleme " + when(offline, "reportAt"));
        try { renderReport(null, selected, saved,
            Instant.parse(offline.optString("reportAt")), false, selected.equals(savedDate)); }
        catch (Exception error) { message("Son alınan rapor açılamadı.", true); }
        return true;
    }

    private boolean isReaderHome() {
        return "tablet".equals(screen) && settings != null && settings.tabletMode();
    }

    private LinearLayout readerFooter() {
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        footer.setPadding(dp(8), dp(4), dp(16), dp(12));
        TextView label = text("PersonelTakip v" + BuildConfig.VERSION_NAME + "  ·  İnterfon Teknoloji", 14, MUTED, false);
        label.setGravity(Gravity.RIGHT);
        label.setMaxLines(2);
        label.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        footer.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.interfon_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(50), dp(24));
        size.leftMargin = dp(8);
        footer.addView(logo, size);
        return footer;
    }

    private void hideReaderKeyboard() {
        if (!isReaderHome() || isFinishing() || isDestroyed()) return;
        View decor = getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= 30 && decor.getWindowInsetsController() != null)
            decor.getWindowInsetsController().hide(WindowInsets.Type.ime());
        else {
            android.view.inputmethod.InputMethodManager keyboard =
                getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(decor.getWindowToken(), 0);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && isReaderHome()) {
            hideReaderKeyboard();
            handler.postDelayed(this::hideReaderKeyboard, 200);
        }
    }

    private void tablet() {
        screen("tablet", "Tablet Okutucu", settings.tabletMode() ? null : this::startScreen, true);
        if (settings.tabletMode()) {ShiftAlerts.stop(this);initVoice();}
        if (settings.tabletMode()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        heading("Personel QR kodu");
        if (!settings.hasLinkedDevice()) scanButtons(SCAN_ENROLLMENT, false);
        if (settings.tabletMode() && settings.physicalReader()) {
            note("Giriş, çıkış veya mola QR kodunu fiziki okuyucuyla okutun.");
            tabletReaderInput();
            return;
        }
        note("Personel telefonundaki giriş, çıkış veya mola kodunu ön kameraya gösterin.");
        button("GİRİŞ-ÇIKIŞ OKUT", true, () -> {
            try {
                handler.removeCallbacks(clearScanResult);
                if (settings.tabletKey().isEmpty()) { message("Ayarlardan tablet anahtarını girin.", true); return; }
                openFrontQr(SCAN_QR, "Personel QR kodunu okutun");
            } catch (Exception error) { message(errorText(error), true); }
        });
    }

    private void tabletReaderInput() {
        EditText reader = field("Personel QR kodu", "", TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        reader.setSingleLine(true);
        reader.setShowSoftInputOnFocus(false);
        reader.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable input) {
                String code = input.toString().trim();
                if (!code.startsWith("PT1:") || !isTabletKey(code.substring(4))) return;
                input.clear();
                submitTabletCode(code);
            }
        });
        reader.setOnEditorActionListener((view, action, event) -> {
            if (event != null && event.getKeyCode() != KeyEvent.KEYCODE_ENTER) return false;
            if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) {
                if (reader.length() != 0) {
                    reader.getText().clear();
                    message("Personel QR kodu okunamadı. Tekrar okutun.", true);
                }
            }
            return true;
        });
        reader.setOnKeyListener((view, key, event) -> key == KeyEvent.KEYCODE_TAB);
        reader.setOnFocusChangeListener((v, focused) -> {
            if (focused) v.post(this::hideReaderKeyboard);
        });
        reader.requestFocus();
        reader.post(this::hideReaderKeyboard);
    }

    private void submitTabletCode(String code) {
        if (busy) { message("Önceki işlem tamamlanınca QR kodunu yeniden okutun.", true); return; }
        String key;
        try { key = settings.tabletKey(); }
        catch (Exception error) { message(errorText(error), true); return; }
        if (key.isEmpty()) { message("Ayarlardan tablet anahtarını girin.", true); return; }
        handler.removeCallbacks(clearScanResult);
        task("QR doğrulanıyor…", () -> api.object("POST", "/v1/scan",
            ApiClient.json("qr", code), key), response ->
            showScanResult(response.optString("employee"),operationLabel(response.optString("operation"))), false);
    }

    private void openEnrollment() {
        if (requiredUpdate != null) { showRequiredUpdate(); return; }
        if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
        try {
            int camera = -1;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (camera < 0) camera = i;
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { camera = i; break; }
            }
            if (camera < 0) { message("Kurulum QR kodunu okumak için kamera bulunamadı.", true); return; }
            ScanOptions options = new ScanOptions();
            options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
            options.setPrompt("HTA içindeki Cihaz Bağla QR kodunu okutun");
            options.setCameraId(camera);
            options.setBeepEnabled(false);
            options.setCaptureActivity(TabletCaptureActivity.class);
            startActivityForResult(options.createScanIntent(this), SCAN_ENROLLMENT);
        } catch (Exception error) { message(errorText(error), true); }
    }

    private void enrollFromQr(String raw) {
        final Enrollment enrollment;
        try { enrollment = Enrollment.parse(raw); }
        catch (IllegalArgumentException error) { message(error.getMessage(), true); return; }
        if (settings.tabletMode() && ("reconnect".equals(screen) || "adminSettings".equals(screen))) {
            boolean same = false;
            try { same = enrollment.matchesCertificate(settings.certificate()); }
            catch (Exception ignored) { /* A damaged certificate also requires a new pairing. */ }
            String warning = !settings.hasTabletKey() ? "Bağlantıdan sonra tablet anahtarını kaydedin."
                : same ? "Mevcut tablet anahtarı korunacak."
                : "Sunucu sertifikası değişmiş. Bağlantı başarılı olursa eski tablet anahtarı kaldırılacak. Yeni sunucuda yönetici girişi yapıp tablet anahtarını tekrar okutmanız gerekecek.";
            new AlertDialog.Builder(this).setTitle("Cihazı bağla")
                .setMessage("Yeni sunucu\n" + enrollment.endpoint + "\n\n" + warning
                    + "\n\nYalnızca kendi bilgisayarınızdaki HTA kodunu okuttuysanız devam edin.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Bağla", (d, which) -> connectEnrollment(enrollment)).show();
            return;
        }
        connectEnrollment(enrollment);
    }

    private void connectEnrollment(Enrollment enrollment) {
        boolean returnToTablet = screen.equals("tablet") || settings.tabletMode();
        task("API sertifikası doğrulanıyor…", () -> {
            String stage = "QR sunucusu · API kontrolü";
            try {
                android.net.Network route = ServerRoute.choose(settings.networks, new java.net.URL(enrollment.endpoint).getHost());
                java.security.cert.X509Certificate certificate = enrollment.fetchCertificate(route);
                stage = "QR sunucusu · Cihaz kaydı";
                String model = (Build.MANUFACTURER + " " + Build.MODEL).trim();
                String previous = "";
                if (enrollment.endpoint.equals(settings.endpoint())) {
                    try {
                        if (enrollment.matchesCertificate(settings.certificate())) previous = settings.linkedDevice();
                    } catch (Exception ignored) { /* Link as a new device. */ }
                }
                String secret = ApiClient.link(enrollment, certificate, model.substring(0, Math.min(150, model.length())), previous, route);
                stage = "Cihaz ayarlarını kaydetme";
                return settings.enroll(enrollment.endpoint, certificate, secret);
            }
            catch (Exception error) {
                String detail = ServerRoute.failure(error, stage, enrollment.endpoint);
                if (detail == null) detail = stage + " · " + enrollment.endpoint + "\n" +
                    (error.getMessage()==null ? "İşlem tamamlanamadı." : error.getMessage());
                if (error instanceof java.net.SocketTimeoutException && stage.endsWith("Cihaz kaydı"))
                    detail += " HTA’dan yeni bir QR kodu alıp tekrar deneyin.";
                throw new java.io.IOException(detail, error);
            }
        }, removedKey -> {
            token = ""; mustChange = false; admin = false;
            clearOffline();
            if (returnToTablet && !settings.hasTabletKey()) {
                openAdminSettings();
                if (removedKey && !applyTabletPolicy()) return;
                message("Cihaz bağlandı. Yönetici girişi yapıp Tablet Anahtarı QR Kodunu Okut seçeneğini kullanın.", false);
                return;
            }
            if (returnToTablet) tablet(); else login();
            if (removedKey && !applyTabletPolicy()) return;
            message(removedKey ? "API doğrulandı. Tablet eşleştirme anahtarını Ayarlar bölümüne girin." :
                "API doğrulandı ve bağlantı kaydedildi.", false);
        }, false);
    }

    private void openFrontQr(int request, String prompt) {
        if (requiredUpdate != null) { showRequiredUpdate(); return; }
        if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
        try {
            int cameraId = frontCameraId();
            if (cameraId < 0) { message("Tablette ön kamera bulunamadı.", true); return; }
            ScanOptions options = new ScanOptions();
            options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
            options.setPrompt(prompt);
            options.setCameraId(cameraId);
            options.setBeepEnabled(false);
            options.setCaptureActivity(TabletCaptureActivity.class);
            options.setOrientationLocked(false);
            Intent intent = options.createScanIntent(this);
            intent.putExtra(TabletCaptureActivity.LANDSCAPE, settings.tabletMode() && settings.tabletLandscape());
            startActivityForResult(intent, request);
        } catch (Exception error) { message(errorText(error), true); }
    }

    private void saveTabletKeyFromQr(String raw) {
        if (!settings.hasLinkedDevice()) {
            message("Önce ana bilgisayardaki Kurulum QR Kodunu okutun.", true);
            return;
        }
        if (!isTabletKeyQr(raw)) {
            message("Yöneticinin oluşturduğu tablet anahtarı QR kodunu okutun.", true);
            return;
        }
        try {
            settings.tabletKey(raw.substring(TABLET_KEY_PREFIX.length()));
            settings.enableTablet(physicalReaderSetting != null && physicalReaderSetting.isChecked(),
                tabletLandscapeSetting != null && tabletLandscapeSetting.isChecked(),
                autoStartSetting == null ? settings.autoStart(TabletPolicy.managed(this)) : autoStartSetting.isChecked());
            token = ""; admin = false; mustChange = false;
            clearOffline();
            tablet();
            finishTabletSetup("Tablet anahtarı kaydedildi.");
        } catch (Exception error) { message(errorText(error), true); }
    }

    private static boolean isTabletKeyQr(String raw) {
        return raw.startsWith(TABLET_KEY_PREFIX) && isTabletKey(raw.substring(TABLET_KEY_PREFIX.length()));
    }

    private static boolean isTabletKey(String key) {
        return key.matches("[A-Za-z0-9_-]{43}");
    }

    private static int frontCameraId() {
        Camera.CameraInfo info = new Camera.CameraInfo();
        for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
            Camera.getCameraInfo(i, info);
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) return i;
        }
        return -1;
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if(request==8104){
            if(canManageAdmins&&result==RESULT_OK&&data!=null&&data.getData()!=null&&"workTargets".equals(screen)){
                String bearer=token;
                task("Şablon yükleniyor…",()->{
                   try(java.io.InputStream in=getContentResolver().openInputStream(data.getData())){
                      java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                      while((n=in.read(buf))>0){out.write(buf,0,n);if(out.size()>350000)throw new java.io.IOException("Şablon en fazla 350 KB olmalı.");}
                      return api.object("POST","/v1/weekly",ApiClient.json("file",android.util.Base64.encodeToString(out.toByteArray(),2)),bearer);
                   }
                },r->message(r.optString("message"),false),true);
            }return;
        }
        if(request==PICK_STAFF){
            if(canManageAdmins && "employees".equals(screen) && result==RESULT_OK && data!=null && data.getData()!=null){
                android.net.Uri uri=data.getData();
                task("Excel okunuyor…",()->StaffSheet.parse(getContentResolver().openInputStream(uri)),this::previewStaff,true);
            }
            return;
        }
        if (request == SAVE_EXCEL) {
            byte[] file = pendingExcel;
            pendingExcel = null;
            if (result == RESULT_OK && data != null && data.getData() != null && file != null) {
                android.net.Uri destination = data.getData();
                jobs.execute(() -> {
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(destination, "w")) {
                        if (out == null) throw new java.io.IOException("Excel dosyası açılamadı.");
                        out.write(file);
                        handler.post(() -> message("Excel dosyası kaydedildi.", false));
                    } catch (Exception error) { handler.post(() -> message(errorText(error), true)); }
                });
            }
            return;
        }
        if (requiredUpdate != null && request != Updates.INSTALL_PERMISSION) {
            showRequiredUpdate();
            return;
        }
        if (request == SELECT_HOME || request == HOME_SETTINGS) {
            checkHomeSelection(request);
            return;
        }
        if (request == OFFLINE_UNLOCK && result == RESULT_OK && requiredUpdate == null) {
            offlineReadOnly = true;
            offlineHome();
        } else if (request == SCAN_ENROLLMENT && result == RESULT_OK && data != null) {
            ScanIntentResult scan = ScanIntentResult.parseActivityResult(result, data);
            if (scan != null && scan.getContents() != null) enrollFromQr(scan.getContents());
        } else if (request == SCAN_TABLET_KEY && result == RESULT_OK && data != null) {
            ScanIntentResult scan = ScanIntentResult.parseActivityResult(result, data);
            if (scan != null && scan.getContents() != null) saveTabletKeyFromQr(scan.getContents());
        } else if (request == SCAN_QR && result == RESULT_OK) {
            ScanIntentResult scan = ScanIntentResult.parseActivityResult(result, data);
            if (scan != null && scan.getContents() != null) {
                if (!screen.equals("tablet")) tablet();
                submitTabletCode(scan.getContents());
            }
        } else if (request == Updates.INSTALL_PERMISSION) {
            updates.resumeInstall();
        }
    }

    private void showScanResult(String name,String operation) {
        handler.removeCallbacks(clearScanResult);
        announce(name+". "+operation+" kaydedildi.");
        message(name+"\n"+operation+" kaydedildi"+(voiceMissing?"\nTürkçe ses motorunu kontrol edin.":""), false);
        status.setTextSize(32);status.setGravity(Gravity.CENTER);
        status.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        handler.postDelayed(clearScanResult, 30000);
    }

    private static String operationLabel(String type) {
        switch (type) {
            case "GIRIS": return "Giriş";
            case "CIKIS": return "Çıkış";
            case "MOLA_BASLAT": return "Mola başlangıcı";
            case "MOLA_BITIR": return "Mola bitişi";
            default: return "İşlem";
        }
    }

    private void qr(String operation) {
        screen("qr", operationLabel(operation), this::home, false);
        qrOperation = operation;
        qrExpiry = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        note("Bu kodu işletmedeki tablet veya PC okuyucusuna gösterin.");
        qrImage = new ImageView(this);
        qrImage.setContentDescription("Personel işlem QR kodu");
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setBackgroundColor(Color.WHITE);
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(dp(252), dp(252));
        box.gravity = Gravity.CENTER_HORIZONTAL;
        box.bottomMargin = dp(10);
        page.addView(qrImage, box);
        qrCounter = text("", 17, INK, true);
        qrCounter.setGravity(Gravity.CENTER);
        add(qrCounter, 0, 12);
        button("Yeni QR Oluştur", false, this::loadQr);
        loadQr();
        refreshWork();
    }

    private void loadQr() {
        if (!screen.equals("qr") || qrOperation == null) return;
        if (busy) {
            handler.removeCallbacks(countdown);
            handler.postDelayed(countdown, 1000);
            return;
        }
        handler.removeCallbacks(countdown);
        qrImage.setImageDrawable(null);
        qrCounter.setText("Yeni kod bekleniyor");
        qrExpiry = 0;
        String operation = qrOperation, bearer = token;
        long requested = SystemClock.elapsedRealtime();
        task("QR kodu oluşturuluyor…", () -> {
            JSONObject response = api.object("POST", "/v1/qr", ApiClient.json("operation", operation), bearer);
            String code = response.getString("qr");
            long ttl = Math.max(1, Math.min(5, response.optInt("validForSeconds", 5)));
            return new QrImage(qrBitmap(code), requested + ttl * 1000);
        }, image -> {
            qrExpiry = image.expires;
            qrImage.setImageBitmap(image.bitmap);
            qrTick();
        }, true);
    }

    private static Bitmap qrBitmap(String code) throws com.google.zxing.WriterException {
        BitMatrix matrix = new QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 500, 500);
        int[] pixels = new int[matrix.getWidth() * matrix.getHeight()];
        for (int y = 0; y < matrix.getHeight(); y++) {
            for (int x = 0; x < matrix.getWidth(); x++)
                pixels[y * matrix.getWidth() + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
        }
        Bitmap image = Bitmap.createBitmap(pixels, matrix.getWidth(), matrix.getHeight(), Bitmap.Config.ARGB_8888);
        return image;
    }

    private void qrTick() {
        handler.removeCallbacks(countdown);
        if (requiredUpdate != null || !visible || !screen.equals("qr")) return;
        long remaining = qrExpiry - SystemClock.elapsedRealtime();
        if (remaining <= 0) { loadQr(); return; }
        qrCounter.setText((remaining + 999) / 1000 + " saniye kaldı");
        handler.postDelayed(countdown, Math.min(1000, remaining));
    }

    private static final class QrImage {
        final Bitmap bitmap;
        final long expires;
        QrImage(Bitmap bitmap, long expires) { this.bitmap = bitmap; this.expires = expires; }
    }

    private void openAdminSettings() {
        if (requiredUpdate != null) { showRequiredUpdate(); return; }
        if (!settings.tabletMode()) { configuration(); return; }
        screen("adminSettings", "Yönetici Girişi", this::startScreen, false);
        note("Bağlı sunucu · " + settings.endpoint());
        EditText user = field("Yönetici kullanıcı adı", "", TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText pass = field("Yönetici parolası", "", PASS);
        button("Ayarları Aç", true, () -> {
            String username = value(user).trim(), password = value(pass);
            pass.setText("");
            task("Yönetici doğrulanıyor…", () -> {
                JSONObject response = api.object("POST", "/v1/login",
                    ApiClient.json("username", username, "password", password), "");
                try {
                    if (!"ADMIN".equals(response.optString("role")) || response.optBoolean("passwordChangeRequired"))
                        throw new IllegalArgumentException("Geçerli bir yönetici hesabıyla giriş yapın.");
                } finally {
                    try { api.object("POST", "/v1/logout", null, response.getString("token")); }
                    catch (Exception ignored) {}
                }
                return response;
            }, ignored -> configuration(), false);
        });
        button("Cihazı bağla", false, () -> {
            if (busy) { message("Önceki işlem tamamlanıyor.", false); return; }
            pass.setText("");
            reconnect(this::openAdminSettings);
        });
    }

    private void reconnect(Runnable back) {
        screen("reconnect", "Cihazı bağla", () -> { if (!busy) back.run(); }, false);
        note("Kayıtlı sunucu · " + settings.endpoint());
        note("HTA → Ayarlar → Cihaz Bağla ekranından bu cihaz için yeni bir kurulum QR kodu oluşturun. Kod tek kullanımlıktır.");
        scanButtons(SCAN_ENROLLMENT, true);
        button("Kayıtlı bağlantıyı test et", false, () -> task("Bağlantı kontrol ediliyor…", () -> {
            if (!"ready".equals(api.object("GET","/health",null,"").optString("status")))
                throw new IllegalStateException("API hazır değil.");
            return api.object("GET","/v1/devices/status",null,"").optBoolean("linked");
        }, linked -> message(linked ? "API erişilebilir. Cihaz kaydı geçerli." :
            "API erişilebilir. Cihaz kaydı geçersiz. Yeni bir kurulum QR kodu okutun.", !linked), false));
    }

    private void configuration() {
        screen("settings", "Ayarlar", this::startScreen, false);
        note("Kurulu uygulama sürümü " + BuildConfig.VERSION_NAME);
        if(admin&&!token.isEmpty()&&!settings.tabletMode()){
            heading("Günlük izin yetkileri");
            note("Yöneticilerde daima açık. Personeli seçip Bilgileri düzenle bölümünde yetki verin.");
            button("Personel yetkilerini düzenle",false,this::employees);
        }
        heading("API bağlantısı");
        note(settings.hasCertificate() ? "Sertifika kayıtlı. Bağlantıyı yenilemek için HTA kurulum QR kodunu okutun." :
            "İlk kurulum için HTA içinde Ayarlar → Cihaz Bağla menüsünü açıp QR kodunu okutun.");
        scanButtons(SCAN_ENROLLMENT, false);
        EditText endpoint = field("Yerel API adresi", settings.endpoint(), TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        CheckBox tabletMode = new CheckBox(this);
        tabletMode.setText("Bu cihaz tablet okutucu olarak çalışsın");
        boolean owner = TabletPolicy.managed(this);
        tabletMode.setChecked(settings.tabletMode());
        add(tabletMode, 6, 8);
        LinearLayout settingsPage = page;
        LinearLayout credentials = new LinearLayout(this);
        credentials.setOrientation(LinearLayout.VERTICAL);
        add(credentials, 0, 8);
        credentials.setVisibility(tabletMode.isChecked() ? View.VISIBLE : View.GONE);
        tabletMode.setOnCheckedChangeListener((view, enabled) ->
            credentials.setVisibility(enabled ? View.VISIBLE : View.GONE));
        page = credentials;
        CheckBox autoStart = new CheckBox(this);
        autoStart.setText("Cihaz açıldığında otomatik başlat");
        autoStart.setChecked(settings.autoStart(owner));
        autoStartSetting = autoStart;
        add(autoStart, 4, 2);
        note(owner ? "Tablet anahtarı kaydedildiğinde açılış ayarı uygulanır. Kiosk kilidi ayrı çalışır."
            : "Kaydettikten sonra Android ana ekranı olarak Personel Takip’i seçin. Ana ekran tuşu da okuyucuyu açar.");
        if (!owner && settings.shouldStartAtHome(false))
            note(TabletPolicy.isDefaultHome(this) ? "Otomatik başlatma açık."
                : "Ana ekran seçimi bekliyor. Tekrar denemek için Ayarları Kaydet’e dokunun.");
        scanButtons(SCAN_TABLET_KEY, false);
        EditText key = field("Yeni tablet anahtarı", "", PASS);
        CheckBox physicalReader = new CheckBox(this);
        physicalReader.setText("Fiziki okuyucusu var");
        physicalReader.setChecked(settings.physicalReader());
        physicalReaderSetting = physicalReader;
        add(physicalReader, 6, 8);
        CheckBox landscape = new CheckBox(this);
        landscape.setText("Tablet ekranını yatay kullan");
        landscape.setChecked(settings.tabletLandscape());
        tabletLandscapeSetting = landscape;
        add(landscape, 6, 8);
        note("Mevcut tablet anahtarını korumak için kutuyu boş bırakın.");
        page = settingsPage;
        button("Ayarları Kaydet", true, () -> {
            try {
                String previous = settings.endpoint();
                String device = tabletMode.isChecked() ? value(key).trim() : "";
                if (!device.isEmpty() && !isTabletKey(device))
                    throw new IllegalArgumentException("Tablet anahtarı geçersiz.");
                settings.save(value(endpoint), tabletMode.isChecked(), physicalReader.isChecked(), landscape.isChecked(), autoStart.isChecked());
                if (!previous.equals(settings.endpoint())) {
                    token = ""; admin = false; mustChange = false;
                    clearOffline();
                    if (device.isEmpty()) settings.tabletKey("");
                }
                if (!device.isEmpty()) settings.tabletKey(device);
                if (settings.tabletMode()) {
                    token = ""; admin = false; mustChange = false;
                    clearOffline();
                } else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                startScreen();
                finishTabletSetup("Ayarlar kaydedildi.");
            } catch (Exception error) { message(errorText(error), true); }
        });
        button("Güncellemeyi Kontrol Et", false, () -> checkUpdates(true));
    }

    private void checkUpdates(boolean manual) {
        handler.removeCallbacks(updateCheck);
        if (updateChecking) return;
        updateChecking = true;
        nextUpdateCheck = SystemClock.elapsedRealtime() + 60000;
        jobs.execute(() -> {
            try {
                Updates.Release release = updates.find();
                handler.post(() -> {
                    updateChecking = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (release != null && (requiredUpdate == null || release.code >= requiredUpdate.code)) {
                        requiredUpdate = release;
                        try { settings.requiredUpdate(release); }
                        catch (org.json.JSONException ignored) {}
                        handler.removeCallbacks(countdown);
                        handler.removeCallbacks(workRefresh);
                    }
                    if (requiredUpdate != null) showRequiredUpdate();
                    else if (manual && visible) message("Kurulu sürüm " + BuildConfig.VERSION_NAME + ". Daha yeni sürüm yok.", false);
                    if (visible) handler.postDelayed(updateCheck, 60000);
                });
            } catch (Exception error) {
                handler.post(() -> {
                    updateChecking = false;
                    if (manual && visible) message(errorText(error), true);
                    if (visible) handler.postDelayed(updateCheck, 60000);
                });
            }
        });
    }

    private void showRequiredUpdate() {
        if (!visible || isFinishing() || isDestroyed() || requiredUpdate == null ||
            (updatePrompt != null && updatePrompt.isShowing())) return;
        updatePrompt = new AlertDialog.Builder(this).setTitle("Güncelleme zorunlu")
            .setMessage("Devam etmek için Personel Takip " + requiredUpdate.version + " sürümünü yükleyin.")
            .setCancelable(false).setPositiveButton("İndir ve Güncelle", null).create();
        updatePrompt.setCanceledOnTouchOutside(false);
        updatePrompt.setOnKeyListener((dialog, key, event) -> {
            if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
            // Stay on the required update dialog.
            return true;
        });
        updatePrompt.show();
        Button update = updatePrompt.getButton(AlertDialog.BUTTON_POSITIVE);
        update.setOnClickListener(v -> installRequiredUpdate(update));
    }

    private void installRequiredUpdate(Button button) {
        if (installingUpdate || requiredUpdate == null) return;
        installingUpdate = true;
        button.setEnabled(false);
        updatePrompt.setMessage("Güncelleme indiriliyor…");
        Updates.Release release = requiredUpdate;
        boolean managed = settings.tabletMode() && TabletPolicy.managed(this);
        jobs.execute(() -> {
            try {
                java.io.File apk = updates.download(release);
                if (managed) updates.installManaged(apk);
                handler.post(() -> {
                    installingUpdate = false;
                    if (isFinishing() || isDestroyed()) return;
                    button.setEnabled(true);
                    if (managed) updatePrompt.setMessage("Yükleme Android’e gönderildi. Gerekirse yeniden deneyin.");
                    else {
                        updatePrompt.setMessage("Android’in yükleme adımını tamamlayın.");
                        updates.offerInstall(apk);
                    }
                });
            } catch (Exception error) {
                handler.post(() -> {
                    installingUpdate = false;
                    if (isFinishing() || isDestroyed()) return;
                    updatePrompt.setMessage(errorText(error));
                    button.setEnabled(true);
                });
            }
        });
    }
    private void employees() {
        screen("employees", "Personel Listesi", this::home, false);
        if(canManageAdmins)screenHeader.addView(small("⇧","Excel’den personel yükle",this::pickStaff),
            new LinearLayout.LayoutParams(dp(50),dp(46)));

        filters(this::refreshEmployees);if(admin)button("Günlük Mesai Cetveli",false,()->sheet(null,LocalDate.now(TURKEY),1));
        CheckBox filter = new CheckBox(this);
        filter.setText("Pasif kullanıcıları gör");
        filter.setChecked(includeInactive);
        heading("Sırala");
        android.widget.Spinner sort = choice(new String[]{"İsme göre", "İzni yaklaşanlar", "Göreve göre"});
        sort.setSelection(employeeSort);
        sort.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (employeeSort != position) { employeeSort = position; refreshEmployees(); }
            }
        });
        add(filter, 0, 6);
        employeeList = new LinearLayout(this);
        employeeList.setOrientation(LinearLayout.VERTICAL);
        add(employeeList, 0, 8);
        filter.setOnCheckedChangeListener((view, checked) -> {
            includeInactive = checked;
            refreshEmployees();
        });
        refreshEmployees();
    }

    private void refreshEmployees() {
        handler.removeCallbacks(employeeRefresh);
        if (!visible || requiredUpdate != null || !screen.equals("employees") || token.isEmpty()) return;
        int request = ++employeeRequest, pageId = viewId;
        String bearer = token, path = "/v1/admin/employees?includeInactive=" + includeInactive + "&sort=" + EMPLOYEE_SORT[employeeSort];
        jobs.execute(() -> {
            try {
                JSONArray rows = api.array(path, bearer);
                handler.post(() -> {
                    if (!visible || pageId != viewId || request != employeeRequest) return;
                    drawEmployees(rows);
                    message("", false);
                    handler.postDelayed(employeeRefresh, 15000);
                });
            } catch (Exception error) {
                handler.post(() -> {
                    if (!visible || pageId != viewId || request != employeeRequest) return;
                    message(errorText(error), true);
                    handler.postDelayed(employeeRefresh, 15000);
                });
            }
        });
    }

    private void drawEmployees(JSONArray rows) {
        employeeList.removeAllViews();
        LinearLayout previous = page;
        page = employeeList;
        try {
            if (rows.length() == 0) note("Gösterilecek personel kaydı yok.");
            for (int index = 0; index < rows.length(); index++) {
                JSONObject row = rows.optJSONObject(index);
                if(!filterType.isEmpty()&&!filterType.equals(row.optString("kind"))||!filterPlace.isEmpty()&&!filterPlace.equalsIgnoreCase(row.optString("workplace")))continue;
                int id = row.optInt("id");
                String name = row.optString("fullName"), role = row.optString("role", "");
                boolean active = row.optBoolean("active"), online = active && row.optBoolean("online");
                String permission = "ADMIN".equals(role) ? "Yönetici" : "PERSONEL".equals(role) ? "Personel" : "Hesap yok";
                String username = row.isNull("username") ? "" : row.optString("username");
                LinearLayout person = card(name + employeeActivity(row), targetText(row,"workplace")+" · "+targetText(row,"kind")+(admin?" · TC No "+row.optString("employeeNumber"):"")
                    + (admin?" · "+permission:"") + (username.isEmpty() ? "" : " · " + username) + (active ? "" : " · Pasif"));
                if (!row.isNull("duty")) person.addView(text("Görev · " + row.optString("duty"), 14, INK, false));
                if (!row.isNull("upcomingLeaveDate")) person.addView(text("Yaklaşan izin · " +
                    DATE_LABEL.format(LocalDate.parse(row.optString("upcomingLeaveDate"))), 14, MUTED, false));
                if (row.optInt("pendingLeaveCount") > 0)
                    person.addView(text("İzin onayı bekliyor", 14, 0xFF916000, true), 1);
                person.addView(text(online ? "● Çevrimiçi" : "● Çevrimdışı", 14, online ? 0xFF19764C : 0xFFAA3037, true));
                person.setFocusable(true);
                person.setOnClickListener(view -> employeeActions(row, id, name, role, username, active));
            }
        } finally { page = previous; }
    }

    private void employeeActions(JSONObject row, int id, String name, String role, String username, boolean active) {
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        if(id!=myEmployee){labels.add("Onaysız çalışmalar ve molalar");actions.add(()->pendingFor(id,name));}if(admin){labels.add("Çalışma ve İzin Raporu");
        actions.add(() -> {
            String pending = row.optString("firstPendingLeaveDate", "");
            report(id, row.isNull("firstPendingLeaveDate") || pending.isEmpty() ? LocalDate.now(TURKEY) : LocalDate.parse(pending));
        });
        labels.add("Bilgileri düzenle");
        actions.add(()->editProfile(row));}if(labels.isEmpty())return;
        new AlertDialog.Builder(this).setTitle(name).setItems(labels.toArray(new String[0]),
            (dialog, which) -> actions.get(which).run()).setNegativeButton("Kapat", null).show();
    }

    private String employeeActivity(JSONObject row) {
        if (!row.optBoolean("active")) return "";
        Instant now = Instant.now();
        if (!row.isNull("leaveStartedDate") && !row.isNull("leaveReturnDate")) {
            LocalDate first = LocalDate.parse(row.optString("leaveStartedDate"));
            LocalDate end = LocalDate.parse(row.optString("leaveReturnDate"));
            long days = Math.max(1L, java.time.temporal.ChronoUnit.DAYS.between(first, LocalDate.now(TURKEY)) + 1);
            return " (" + days + " gündür izinde · Dönüş " + RETURN_DATE.format(end) + ")";
        }
        String field = row.isNull("breakStartedUtc") ? "shiftStartedUtc" : "breakStartedUtc";
        if (row.isNull(field)) return "";
        long minutes = Math.max(0L, java.time.Duration.between(Instant.parse(row.optString(field)), now).toMinutes());
        long hours = minutes / 60, remainder = minutes % 60;
        String duration = hours == 0 ? minutes + " dakikadır" :
            remainder == 0 ? hours + " saattir" : hours + " saat " + remainder + " dakikadır";
        return " (" + duration + " " + (field.equals("breakStartedUtc") ? "molada" : "mesaide") + ")";
    }

    private void resetEmployeePassword(int id, String name) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(PASS);
        input.setHint("Yeni geçici parola");
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(name).setView(input)
            .setMessage("Kullanıcı sonraki girişinde bu parolayı değiştirecek.")
            .setNegativeButton("Vazgeç", null).setPositiveButton("Kaydet", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String password = value(input);
            if (password.trim().isEmpty() || password.length() > 150) { input.setError("1–150 karakterlik parola girin."); return; }
            dialog.dismiss();
            manageEmployee(id, "password", "password", password);
        });
    }

    private void manageEmployee(int id, String command, String field, Object value) {
        String bearer = token;
        task("Personel kaydediliyor…", () -> api.object("PUT", "/v1/admin/employees/" + id + "/" + command,
            ApiClient.json(field, value), bearer), ignored -> {
            refreshEmployees();
            new AlertDialog.Builder(this).setMessage("Değişiklik kaydedildi.").setPositiveButton("Tamam", null).show();
        }, true);
    }
    private void createEmployee() {
        screen("newEmployee", "Kullanıcı Oluştur", this::home, false);
        EditText number = field("TC No", "", NUM);
        number.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(11)});
        EditText phone=field("Telefon (zorunlu)","",InputType.TYPE_CLASS_PHONE);
        EditText name = field("Ad soyad", "", TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        Job contract=new Job("","","");EditText duty = field("Görev", "", TEXT);
        CheckBox permit=new CheckBox(this);
        permit.setText("Çalışma saati onaylama yetkisi ver");add(permit,2,6);
        CheckBox daily=new CheckBox(this);daily.setText("Günlük izin hakkı tanımlayabilsin");daily.setEnabled(false);add(daily,0,5);if(!admin){permit.setVisibility(View.GONE);daily.setVisibility(View.GONE);}
        EditText hours=field("Günlük çalışma saati (boşsa genel)","",NUM|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        duty.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        EditText date = field("İşe giriş tarihi (YYYY-MM-DD)", LocalDate.now(TURKEY).toString(), TEXT);
        EditText username = field("Kullanıcı adı", "", TEXT);
        EditText temporary = field("Geçici parola", "", PASS);
        CheckBox adminRole = new CheckBox(this);
        adminRole.setText("Yönetici hesabı");
        permit.setOnCheckedChangeListener((v,on)->permissionBoxes(permit,daily,adminRole.isChecked()));
        CheckBox personalAttendance = new CheckBox(this);
        personalAttendance.setText("Kendi mesaisini ve molalarını kaydedebilsin");
        personalAttendance.setEnabled(false);
        if (canCreateAdmins) {
            add(adminRole, 6, 2);
            add(personalAttendance, 0, 8);
            adminRole.setOnCheckedChangeListener((view, selected) -> {
                permissionBoxes(permit,daily,selected);
                personalAttendance.setEnabled(selected);
                if (!selected) personalAttendance.setChecked(false);
            });
        }
        button("Kullanıcıyı Kaydet", true, () -> {
            try {
                if(!StaffSheet.valid(value(number).trim())){number.setError("Geçerli 11 haneli TC No girin.");number.requestFocus();return;}
                JSONObject body = ApiClient.json("employeeNumber", value(number).trim(), "fullName", value(name).trim(),
                    "hireDate", LocalDate.parse(value(date).trim()).toString(), "username", value(username).trim(),
                    "temporaryPassword", value(temporary), "role", adminRole.isChecked() ? "ADMIN" : "PERSONEL",
                    "canWork", adminRole.isChecked() && personalAttendance.isChecked(), "duty", value(duty).trim(),"approvalRight",permit.isChecked(),"dailyRight",daily.isChecked(),"phone",value(phone).trim(),"hours",targetNumber(hours));
                String bearer = token;
                contract.fill(body);task("Personel kaydediliyor…", () -> api.object("POST", "/v1/admin/employees", body, bearer), response -> {
                    employees();
                    message(adminRole.isChecked() ? "Yönetici hesabı oluşturuldu." : "Personel hesabı oluşturuldu.", false);
                }, true);
            } catch (Exception error) { message(formError(error), true); }
        });
    }

    private android.widget.Spinner choice(String[] labels) {
        android.widget.Spinner spinner = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(this,
            android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setMinimumHeight(dp(46));
        add(spinner, 0, 8);
        return spinner;
    }

    private void addMailboxButton(LinearLayout header) {
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        android.widget.ImageButton icon = new android.widget.ImageButton(this);
        icon.setImageResource(android.R.drawable.ic_dialog_email);
        icon.setColorFilter(GREEN);
        icon.setBackground(rounded(0xFFE0EEE9, 10));
        icon.setContentDescription("Mesaj Kutusu");
        icon.setOnClickListener(view -> messageList(false, null));
        box.addView(icon, new android.widget.FrameLayout.LayoutParams(-1, -1));
        messageBadge = text("", 11, Color.WHITE, true);
        messageBadge.setGravity(Gravity.CENTER);
        messageBadge.setPadding(dp(4), 0, dp(4), 0);
        messageBadge.setBackground(rounded(0xFFBA2439, 14));
        messageBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(messageBadge, new android.widget.FrameLayout.LayoutParams(-2, dp(18), Gravity.END | Gravity.TOP));
        header.addView(box, new LinearLayout.LayoutParams(dp(48), dp(46)));
        updateMessageBadge(unreadMessages);
    }

    private void updateMessageBadge(int count) {
        unreadMessages = count;
        if (messageBadge == null) return;
        messageBadge.setText(Integer.toString(count));
        messageBadge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        View parent = (View) messageBadge.getParent();
        if (parent instanceof android.widget.FrameLayout) {
            ((android.widget.FrameLayout) parent).getChildAt(0)
                .setContentDescription(count > 0 ? "Mesaj Kutusu, " + count + " okunmamış mesaj" : "Mesaj Kutusu");
        }
    }

    private void messageList(boolean sent, Long before) {
        screen("messages", sent ? "Gönderilen Mesajlar" : "Mesaj Kutusu", this::home, false);
        if (admin) {
            button("Yeni Mesaj", true, this::composeMessage);
            button(sent ? "Gelen Mesajlar" : "Gönderilen Mesajlar", false, () -> messageList(!sent, null));
        }
        if (before != null) button("En Yeni Mesajlar", false, () -> messageList(sent, null));
        String path = sent ? "/v1/admin/messages" : "/v1/messages";
        String bearer = token;
        task("Mesajlar yükleniyor…", () -> api.array(path + (before == null ? "" : "?before=" + before), bearer), rows -> {
            if (rows.length() == 0) note("Gösterilecek mesaj yok.");
            for (int index = 0; index < rows.length(); index++) {
                JSONObject entry = rows.getJSONObject(index);
                String heading = (!sent && entry.isNull("readUtc") ? "● " : "") + entry.optString("subject");
                button(heading + "\n" + (sent ? "" : entry.optString("sender") + " · ") + when(entry, "sentUtc"),
                    !sent && entry.isNull("readUtc"), () -> openMessage(entry, sent, before));
            }
            if (rows.length() == 50) button("Daha Eski Mesajlar", false, () ->
                messageList(sent, rows.optJSONObject(49).optLong("id")));
        }, true);
    }

    private void openMessage(JSONObject entry, boolean sent, Long before) {
        long id = entry.optLong("id");
        String bearer = token, endpoint = sent ? "/v1/admin/messages/" + id : "/v1/messages/" + id;
        Runnable show = () -> {
            screen("message", entry.optString("subject"), () -> messageList(sent, before), false);
            note((sent ? "" : "Gönderen " + entry.optString("sender") + " · ") + when(entry, "sentUtc"));
            add(text(entry.optString("body"), 16, INK, false), 2, 12);
            if (sent) task("Okundu bilgisi yükleniyor…", () -> api.array(endpoint + "/receipts", bearer), recipients -> {
                heading("Alıcılar ve Okundu Bilgisi");
                for (int index = 0; index < recipients.length(); index++) {
                    JSONObject person = recipients.getJSONObject(index);
                    card(person.optString("fullName"), person.optString("username") + " · "
                        + (person.isNull("readUtc") ? "Okunmadı" : "Okundu · " + when(person, "readUtc")));
                }
            }, true);
            button(sent ? "Mesajı Herkesten Sil" : "Mesajı Sil", false, () ->
                new AlertDialog.Builder(this).setMessage(sent ? "Mesaj tüm alıcıların kutusundan kaldırılsın mı?" : "Mesaj kutunuzdan kaldırılsın mı?")
                    .setNegativeButton("Vazgeç", null)
                    .setPositiveButton("Sil", (dialog, which) -> task("Mesaj siliniyor…",
                        () -> api.object("DELETE", endpoint, null, bearer), ignored -> messageList(sent, before), true)).show());
        };
        if (sent) show.run();
        else task("Mesaj açılıyor…", () -> api.object("POST", endpoint + "/read", null, bearer), ignored -> {
            if (entry.isNull("readUtc")) updateMessageBadge(Math.max(0, unreadMessages - 1));
            show.run();
        }, true);
    }

    private void composeMessage() {
        screen("compose", "Yeni Mesaj", () -> messageList(true, null), false);
        String bearer = token;
        task("Alıcılar yükleniyor…", () -> api.array("/v1/admin/messages/recipients", bearer), people -> {
            heading("Alıcı");
            android.widget.Spinner audience = choice(new String[]{"Toplu mesaj", "Bireysel mesaj"});
            String[] labels = new String[people.length()];
            for (int index = 0; index < labels.length; index++) {
                JSONObject person = people.getJSONObject(index);
                labels[index] = person.optString("fullName") + " · " + person.optString("username");
            }
            android.widget.Spinner recipient = choice(labels);
            recipient.setVisibility(View.GONE);
            CheckBox managers = new CheckBox(this);
            managers.setText("Yöneticileri dahil et");
            add(managers, 0, 8);
            audience.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
                @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                    recipient.setVisibility(position == 1 ? View.VISIBLE : View.GONE);
                    managers.setVisibility(position == 0 ? View.VISIBLE : View.GONE);
                }
            });
            EditText subject = field("Konu", "", TEXT);
            subject.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
            EditText body = field("Mesaj", "", TEXT);
            body.setSingleLine(false);
            body.setInputType(TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            body.setMinLines(4);
            body.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3000)});
            button("Gönder", true, () -> {
                String title = value(subject), content = value(body);
                boolean includeManagers = managers.isChecked();
                boolean bulk = audience.getSelectedItemPosition() == 0;
                JSONObject person = people.optJSONObject(recipient.getSelectedItemPosition());
                if ((!bulk && person == null) || title.trim().isEmpty() || content.trim().isEmpty()) {
                    message("Alıcı, konu ve mesaj alanlarını kontrol edin.", true);
                    return;
                }
                task("Mesaj gönderiliyor…", () -> api.object("POST", "/v1/admin/messages", ApiClient.json(
                    "subject", title, "body", content, "audience", bulk ? "all" : "one",
                    "recipientId", bulk ? JSONObject.NULL : person.getInt("id"), "includeAdmins", includeManagers), bearer),
                    result -> {
                        messageList(true, null);
                        new AlertDialog.Builder(this).setMessage(result.optInt("recipientCount") + " alıcıya mesaj gönderildi.")
                            .setPositiveButton("Tamam", null).show();
                    }, true);
            });
        }, true);
    }

    private void newTablet() {
        screen("newTablet", "Tablet Eşleştir", this::home, false);
        EditText name = field("Tablet adı", "", TEXT);
        button("Eşleştirme Anahtarı Oluştur", true, () -> {
            String deviceName = value(name).trim(), bearer = token;
            task("Tablet kaydediliyor…", () -> api.object("POST", "/v1/admin/devices",
                ApiClient.json("name", deviceName), bearer), response -> {
                showTabletKey(response.getString("key"));
            }, true);
        });
    }

    private void showTabletKey(String key) throws com.google.zxing.WriterException {
        if (!isTabletKey(key)) throw new IllegalArgumentException("API geçerli bir tablet anahtarı döndürmedi.");
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(qrBitmap(TABLET_KEY_PREFIX + key));
        qr.setContentDescription("Tablet anahtarı QR kodu");
        qr.setAdjustViewBounds(true);
        qr.setMaxHeight(dp(280));
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Tablet anahtarı")
            .setMessage("Tablette Ayarlar bölümünden tablet anahtarını kamerayla veya fiziki okuyucuyla okutun.")
            .setView(qr)
            .setPositiveButton("Anahtarı Kopyala", (window, which) -> {
                ClipboardManager clip = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData item = ClipData.newPlainText("Personel tablet anahtarı", key);
                if (Build.VERSION.SDK_INT >= 33) {
                    android.os.PersistableBundle extras = new android.os.PersistableBundle();
                    extras.putBoolean(ClipDescriptionCompat.SENSITIVE, true);
                    item.getDescription().setExtras(extras);
                }
                clip.setPrimaryClip(item);
            }).setNegativeButton("Kapat", null).create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private static final class ClipDescriptionCompat {
        static final String SENSITIVE = "android.content.extra.IS_SENSITIVE";
    }

    private void report(Integer employee, LocalDate date) {
        Runnable back = employee == null ? (offlineReadOnly ? this::offlineHome : this::home) : this::employees;
        screen("report", "Çalışma ve İzin", back, false);
        if(!offlineReadOnly)button("Günlük Mesai Cetveli",true,()->sheet(employee==null?Integer.valueOf(myEmployee):employee,date,1));
        LinearLayout calendar = new LinearLayout(this);
        {
            calendar.setOrientation(LinearLayout.VERTICAL);
            add(calendar, 0, 12);
            LocalDate cachedDate = cachedReportDate();
            boolean sameMonth = employee == null && cachedDate != null && java.time.YearMonth.from(cachedDate).equals(java.time.YearMonth.from(date));
            drawCalendar(calendar, employee, date, sameMonth ? offline.optJSONObject("report") : null,
                sameMonth ? Instant.parse(offline.optString("reportAt")) : Instant.now());
            if (employee == null && offlineReadOnly) {
                if (!showOfflineReport(date)) note("Bu ay için çevrimdışı kayıt yok.");
                return;
            }
        }
        String path = "/v1/report?date=" + date + (employee == null ? "" : "&employeeId=" + employee);
        String bearer = token;
        task("Rapor yükleniyor…", () -> {
            try { return api.object("GET", path, null, bearer); }
            catch (java.io.IOException error) {
                if (employee == null) return null;
                throw error;
            }
        }, result -> {
            if (result == null) {
                if (!showOfflineReport(date)) message("Çevrimdışı açılabilecek bir rapor bulunmuyor.", true);
            } else {
                Instant now = Instant.now();
                if (employee == null && !admin) rememberReport(result, date);
                drawCalendar(calendar, employee, date, result, now);
                renderReport(employee, date, result, now, true, true);
            }
        }, true);
    }

    private LocalDate cachedReportDate() {
        String cached = offline.optString("reportDate");
        return cached.isEmpty() ? null : LocalDate.parse(cached);
    }

    private static boolean shiftOnDate(JSONObject shift, LocalDate date, Instant asOf) {
        Instant start = Instant.parse(shift.optString("startUtc"));
        Instant end = shift.isNull("endUtc") ? asOf : Instant.parse(shift.optString("endUtc"));
        Instant dayStart = date.atStartOfDay(TURKEY).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(TURKEY).toInstant();
        return start.isBefore(dayEnd) && (end.isAfter(dayStart) || (end.equals(start) && !start.isBefore(dayStart)));
    }

    private void drawCalendar(LinearLayout calendar, Integer employee, LocalDate selected, JSONObject report, Instant asOf) {
        JSONArray shifts = report == null ? null : report.optJSONArray("shifts");
        drawMonthCalendar(calendar, selected, date -> {
            for (int index = 0; shifts != null && index < shifts.length(); index++)
                if (shiftOnDate(shifts.optJSONObject(index), date, asOf)) return true;
            return false;
        }, date -> report(employee, date), month -> report(employee, month), date -> true);
    }

    private void drawMonthCalendar(LinearLayout calendar, LocalDate selected,
            java.util.function.Predicate<LocalDate> workedOn, java.util.function.Consumer<LocalDate> select,
            java.util.function.Consumer<LocalDate> changeMonth, java.util.function.Predicate<LocalDate> visibleDay) {
        calendar.removeAllViews();
        LocalDate first = selected.withDayOfMonth(1);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        if (changeMonth != null) header.addView(small("<", "Önceki ay", () -> changeMonth.accept(first.minusMonths(1))),
            new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = text(MONTH_LABEL.format(selected), 17, INK, true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (changeMonth != null) header.addView(small(">", "Sonraki ay", () -> changeMonth.accept(first.plusMonths(1))),
            new LinearLayout.LayoutParams(dp(44), dp(44)));
        calendar.addView(header);
        LinearLayout weekdays = new LinearLayout(this);
        for (String name : new String[]{"Pt", "Sa", "Ça", "Pe", "Cu", "Ct", "Pa"}) {
            TextView label = text(name, 12, MUTED, true);
            label.setGravity(Gravity.CENTER);
            weekdays.addView(label, new LinearLayout.LayoutParams(0, dp(30), 1));
        }
        calendar.addView(weekdays);
        int offset = first.getDayOfWeek().getValue() - 1;
        for (int row = 0; row * 7 < offset + first.lengthOfMonth(); row++) {
            LinearLayout week = new LinearLayout(this);
            for (int column = 0; column < 7; column++) {
                int day = row * 7 + column - offset + 1;
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(44), 1);
                cell.setMargins(dp(1), dp(1), dp(1), dp(1));
                if (day < 1 || day > first.lengthOfMonth()) { week.addView(new View(this), cell); continue; }
                LocalDate date = first.withDayOfMonth(day);
                if (!visibleDay.test(date)) { week.addView(new View(this), cell); continue; }
                boolean worked = workedOn.test(date);
                Button item = small(Integer.toString(day) + (worked ? " •" : ""),
                    DATE_LABEL.format(date) + (worked ? ", mesai var" : ", mesai kaydı yok"), () -> select.accept(date));
                item.setTextSize(14);
                item.setSelected(date.equals(selected));
                item.setBackground(rounded(date.equals(selected) ? GREEN : (worked ? 0xFFD9EEE6 : 0xFFF1F4F3), 7));
                item.setTextColor(date.equals(selected) ? Color.WHITE : INK);
                week.addView(item, cell);
            }
            calendar.addView(week);
        }
        calendar.addView(text("• Mesai kaydı bulunan gün", 12, MUTED, false));
    }

    private void renderReport(Integer employee, LocalDate date, JSONObject report, Instant asOf, boolean online, boolean showSummaries) throws Exception {
        heading(report.optString("fullName"));
        if (employee != null && showSummaries) renderPeriods(report);
        heading(DATE_LABEL.format(date) + " · Onaylı Mesailer");
        JSONArray shifts = report.getJSONArray("shifts");
        boolean hasShift = false;
        for (int i = 0; i < shifts.length(); i++) {
            JSONObject shift = shifts.getJSONObject(i);
            if (!shiftOnDate(shift, date, asOf)) continue;
            hasShift = true;
            JSONArray breaks = shift.getJSONArray("breaks");
            StringBuilder detail = new StringBuilder("Giriş: ").append(when(shift, "startUtc"))
                .append("\nÇıkış: ").append(shift.isNull("endUtc") ? "Henüz çıkış yapılmadı" : when(shift, "endUtc"));
            long pauses = 0;
            for (int j = 0; j < breaks.length(); j++) {
                JSONObject b = breaks.getJSONObject(j);
                long used = elapsedSeconds(b, "startUtc", "endUtc", asOf);
                pauses += used;
                detail.append("\n\n").append(j + 1).append(". mola · ").append(hours(used))
                    .append("\nBaşlangıç: ").append(when(b, "startUtc"))
                    .append("\nBitiş: ").append(b.isNull("endUtc") ? "Devam ediyor" : when(b, "endUtc"));
            }
            long gross = shift.optLong("approvedSeconds",elapsedSeconds(shift, "startUtc", "endUtc", asOf));
            if (breaks.length() == 0) detail.append("\nMola kaydı yok");
            detail.append("\n\nToplam mola: ").append(hours(pauses))
                .append("\nOnaylı mesai (mola hariç): ").append(hours(gross));
            long extra=shift.optLong("extraSeconds",0);
            detail.append("\nNormal mesai · ").append(timeText(gross-extra));
            if(extra>0)detail.append("\nEk mesai · ").append(timeText(extra));
            String shiftState = shift.isNull("endUtc") ? "Devam eden mesai" : "Tamamlanan mesai";
            int sequence = shift.optInt("shiftNumber");
            card(sequence > 0 ? sequence + ". mesai · " + shiftState : shiftState, detail.toString());
        }

        if (!hasShift) note("Seçilen günde onaylı mesai yok.");
        if (employee == null && showSummaries) renderPeriods(report);
        heading("İzinler");
        note("Yıllık izin bakiyesi " + report.optString("annualLeaveBalance", "0") + " gün");
        if (employee != null && admin) {
            button("İzin Kaydı Oluştur", false, () -> createLeave(employee, date));
            button("Yıllık İzin Hakkı Ekle", false, () -> grantLeave(employee, date));
        }
        if (employee == null && !admin && online) button("İzin Talebi Oluştur", true, () -> createLeave(null, date));
        JSONArray leave = report.getJSONArray("leave");
        if (leave.length() == 0) note("Seçilen dönemlerde izin kaydı yok.");
        for (int i = 0; i < leave.length(); i++) {
            JSONObject day = leave.getJSONObject(i);
            String state = day.optString("status");
            String label = state.equals("ONAYLI") ? "Onaylı" : state.equals("IPTAL") ? "İptal" : "Onay bekliyor";
            card((day.optString("type").equals("YILLIK") ? "Yıllık izin" : "Günlük izin") + " · " + label,
                day.optString("startDate") + " – " + day.optString("endDate") + " · " + day.optString("days") + " gün" +
                (day.optBoolean("deductsAnnual") ? "\nYıllık izin bakiyesinden düşülür." : ""));
            if (employee != null && admin) {
                long id = day.getLong("id");
                if (state.equals("BEKLIYOR")) button("İzni Onayla", false, () -> {
                    CheckBox deduct = new CheckBox(this);
                    deduct.setText("Yıllık izin bakiyesinden düş");
                    deduct.setChecked(day.optBoolean("deductsAnnual"));
                    new AlertDialog.Builder(this).setTitle("İzin Onayı").setView(deduct)
                        .setNegativeButton("Vazgeç", null)
                        .setPositiveButton("Onayla", (dialog, which) -> updateLeave(employee, date, id, false, deduct.isChecked())).show();
                });
                if (!state.equals("IPTAL")) button("İzni İptal Et", false, () ->
                    new AlertDialog.Builder(this).setTitle("İzin iptal edilsin mi?")
                        .setNegativeButton("Vazgeç", null)
                        .setPositiveButton("İptal Et", (d, w) -> updateLeave(employee, date, id, true, null)).show());
            }
        }
    }

    private void renderPeriods(JSONObject report) throws org.json.JSONException {
        JSONArray periods = report.getJSONArray("periods");
        for (int i = 0; i < periods.length(); i++) {
            JSONObject period = periods.getJSONObject(i);
            String label = period.optString("kind").equals("day") ? "Günlük" :
                (period.optString("kind").equals("week") ? "Haftalık" : "Aylık");
            card(label + " · Mesai " + hours(period.optLong("netSeconds")),
                period.optString("start") + " – " + period.optString("end") +
                "\nMola hariç · Mola " + hours(period.optLong("breakSeconds")) +
                (period.optInt("openShifts") > 0 ? " · " + period.optInt("openShifts") + " açık mesai" : ""));
        }
    }

    private LinearLayout card(String title, String details) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(13), dp(11), dp(13), dp(11));
        container.setBackground(rounded(Color.WHITE, 10));
        container.addView(text(title, 16, INK, true));
        if (!details.isEmpty()) {
            TextView second = text(details, 14, MUTED, false);
            second.setPadding(0, dp(4), 0, 0);
            container.addView(second);
        }
        add(container, 2, 8);
        return container;
    }

    private static String when(JSONObject item, String key) {
        if (item.isNull(key)) return "Açık";
        String datetime = item.optString(key);
        try { return WHEN.format(Instant.parse(datetime)); }
        catch (Exception ignored) { return datetime; }
    }

    private static long elapsedSeconds(JSONObject row, String from, String to, Instant asOf) {
        try {
            Instant start = Instant.parse(row.getString(from));
            Instant end = row.isNull(to) ? asOf : Instant.parse(row.getString(to));
            return Math.max(0, java.time.Duration.between(start, end).getSeconds());
        } catch (Exception ignored) { return 0; }
    }

    private static String hours(long seconds) {
        long minutes = seconds / 60;
        return minutes / 60 + " sa " + minutes % 60 + " dk";
    }

    private void createLeave(Integer employee, LocalDate date) {
        boolean manager = employee != null;
        screen("newLeave", manager ? "İzin Kaydı" : "İzin Talebi", () -> report(employee, date), false);
        EditText first = leaveDateField("Başlangıç", date);
        EditText last = leaveDateField("Bitiş", date);
        TextView length = text(leaveSummary(1, date), 15, INK, true);
        length.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(length, 2, 10);
        android.text.TextWatcher recalculate = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable editable) {
                try {
                    LocalDate end = parseLeaveDate(last);
                    length.setText(leaveSummary(leaveDays(parseLeaveDate(first), end), end));
                } catch (RuntimeException invalid) { length.setText("Geçerli bir tarih aralığı girin."); }
            }
        };
        first.addTextChangedListener(recalculate);
        last.addTextChangedListener(recalculate);
        EditText description = field("Açıklama", "", TEXT);
        CheckBox annual = new CheckBox(this);
        annual.setText("İzin türü yıllık izin");
        add(annual, 2, 4);
        CheckBox deduct = new CheckBox(this);
        deduct.setText("Yıllık izin bakiyesinden düş");
        if (manager) add(deduct, 2, 7);
        button("Onaya Gönder", true, () -> {
            try {
                LocalDate start = parseLeaveDate(first), end = parseLeaveDate(last);
                long days = leaveDays(start, end);
                JSONObject body = ApiClient.json("type", annual.isChecked() ? "YILLIK" : "GUNLUK",
                    "startDate", start.toString(), "endDate", end.toString(), "note", value(description).trim());
                if (manager) body.put("employeeId", employee).put("days", days).put("deductAnnual", deduct.isChecked());
                String path = manager ? "/v1/admin/leave" : "/v1/leave", bearer = token;
                task("İzin talebi gönderiliyor…", () -> api.object("POST", path, body, bearer), ignored -> {
                    report(employee, start);
                    new AlertDialog.Builder(this).setMessage("İzin talebi onaya gönderildi.")
                        .setPositiveButton("Tamam", null).show();
                }, true);
            } catch (java.time.format.DateTimeParseException invalid) {
                message("Tarihi Gün.Ay.Yıl biçiminde girin. Örnek 06.12.2026.", true);
            } catch (Exception error) { message(errorText(error), true); }
        });
    }

    private static String leaveSummary(long days, LocalDate end) {
        return "Toplam " + days + " takvim günü (izinden sonraki ilk mesai günü " + RETURN_DATE.format(end.plusDays(1)) + ")";
    }

    private EditText leaveDateField(String label, LocalDate fallback) {
        EditText input = field(label + " (Gün.Ay.Yıl)", DATE_LABEL.format(fallback), TEXT);
        page.removeView(input);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setBackground(rounded(Color.WHITE, 9));
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPaddingRelative(dp(13), dp(9), dp(54), dp(9));
        box.addView(input, new android.widget.FrameLayout.LayoutParams(-1, -2));
        android.widget.ImageButton calendar = new android.widget.ImageButton(this);
        calendar.setImageResource(android.R.drawable.ic_menu_my_calendar);
        calendar.setColorFilter(GREEN);
        calendar.setBackgroundColor(Color.TRANSPARENT);
        calendar.setContentDescription(label + " tarihi seç");
        calendar.setOnClickListener(view -> {
            LocalDate chosen = fallback;
            try { chosen = parseLeaveDate(input); } catch (java.time.format.DateTimeParseException ignored) {}
            new DatePickerDialog(this, (picker, year, month, day) ->
                input.setText(DATE_LABEL.format(LocalDate.of(year, month + 1, day))),
                chosen.getYear(), chosen.getMonthValue() - 1, chosen.getDayOfMonth()).show();
        });
        box.addView(calendar, new android.widget.FrameLayout.LayoutParams(dp(48), dp(47), Gravity.END | Gravity.CENTER_VERTICAL));
        add(box, 0, 7);
        return input;
    }
    private static LocalDate parseLeaveDate(EditText input) {
        return LocalDate.parse(value(input).trim(), DATE_LABEL);
    }

    private static long leaveDays(LocalDate first, LocalDate last) {
        long days = java.time.temporal.ChronoUnit.DAYS.between(first, last) + 1;
        if (first.getYear() < 1900 || last.getYear() > 9998 || days < 1 || days > 99999)
            throw new IllegalArgumentException("Başlangıç ve bitiş tarihlerini kontrol edin.");
        return days;
    }
    private void performance(LocalDate date) {
        LocalDate month = date.withDayOfMonth(1);
        screen("performance", "Performans Raporları", this::home, false);filters(()->performance(date));
        screenHeader.addView(small("↓", "Excel Raporu İndir", () -> chooseExcel(date)),
            new LinearLayout.LayoutParams(dp(46), dp(46)));
        button("Ay Seç · " + MONTH_LABEL.format(month), true, () ->
            new DatePickerDialog(this, (picker, year, selectedMonth, day) ->
                performance(LocalDate.of(year, selectedMonth + 1, 1)),
                month.getYear(), month.getMonthValue() - 1, 1).show());
        button("Önceki Ay", false, () -> performance(month.minusMonths(1)));
        button("Sonraki Ay", false, () -> performance(month.plusMonths(1)));
        String bearer = token;
        task("Performans raporu yükleniyor…", () -> api.object("GET", "/v1/admin/performance?date=" + month+filterQuery(), null, bearer),
            report -> renderPerformance(report), true);
    }

    private void workTargets() {
        screen("workTargets", "Çalışma Saati Hedefleri", this::home, false);
        if(canManageAdmins)button("Haftalık shift şablonu yükle",false,()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),8104));
        String bearer = token;
        task("Hedefler yükleniyor…", () -> api.object("GET", "/v1/admin/targets", null, bearer), current -> {
            note("Boş bırakılan hedeflerde günlük 9 saat, haftalık 45 saat uygulanır. Aylık hedef boşsa haftalık hedef × 52 ÷ 12 kullanılır.");
            EditText daily = field("Günlük saat", targetText(current, "daily"), NUM | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            EditText weekly = field("Haftalık saat", targetText(current, "weekly"), NUM | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            EditText monthly = field("Aylık saat", targetText(current, "monthly"), NUM | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            button("Hedefleri Kaydet", true, () -> {
                try {
                    JSONObject values = ApiClient.json("daily", targetNumber(daily), "weekly", targetNumber(weekly),
                        "monthly", targetNumber(monthly));
                    task("Hedefler kaydediliyor…", () -> api.object("PUT", "/v1/admin/targets", values, bearer),
                        ignored -> { home(); message("Çalışma hedefleri kaydedildi.", false); }, true);
                } catch (Exception error) { message("Saat alanlarına geçerli bir sayı girin.", true); }
            });
        }, true);
    }

    private static String targetText(JSONObject data, String key) {
        return data.isNull(key) ? "" : data.optString(key);
    }

    private static Object targetNumber(EditText input) {
        String value = input.getText().toString().trim().replace(',', '.');
        return value.isEmpty() ? JSONObject.NULL : new java.math.BigDecimal(value);
    }

    private void chooseExcel(LocalDate selected) {
        if (pendingExcel != null) return;
        String[] modes = {"day", "week", "month"};
        String[] labels = {"Günlük Çalışma Raporu", "Haftalık Çalışma Raporu", "Aylık Çalışma Raporu"};
        new AlertDialog.Builder(this).setTitle("Excel Çalışma Raporu").setItems(labels, (dialog, item) -> {
            DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, day) ->
                downloadExcel(modes[item], LocalDate.of(year, month + 1, day)),
                selected.getYear(), selected.getMonthValue() - 1, selected.getDayOfMonth());
            picker.setTitle(item == 0 ? "Rapor gününü seç" : item == 1 ? "Rapor haftasından bir gün seç" : "Rapor ayından bir gün seç");
            picker.show();
        }).setNegativeButton("Kapat", null).show();
    }

    private void downloadExcel(String period, LocalDate date) {
        String bearer = token;
        task("Excel hazırlanıyor…", () -> api.download("/v1/admin/performance/export?period=" + period + "&date=" + date+filterQuery(), bearer),
            bytes -> {
                pendingExcel = bytes;
                Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                save.setType(EXCEL_TYPE);
                save.addCategory(Intent.CATEGORY_OPENABLE);
                save.putExtra(Intent.EXTRA_TITLE, "Mesai-" + period + "-" + date + ".xls");
                try { startActivityForResult(save, SAVE_EXCEL); }
                catch (RuntimeException error) { pendingExcel = null; throw error; }
            }, true);
    }

    private void renderPerformance(JSONObject report) throws Exception {
        JSONArray people = report.getJSONArray("employees"), reportedDays = report.getJSONArray("days");
        java.util.Map<LocalDate, JSONObject> days = new java.util.LinkedHashMap<>();
        for (int index = 0; index < reportedDays.length(); index++) {
            JSONObject day = reportedDays.getJSONObject(index);
            if (day.optInt("employees") > 0) days.put(LocalDate.parse(day.getString("date")), day);
        }
        long teamWork = 0, teamBreak = 0, maxPeople = 1, maxDaily = 1;
        int open = 0, worked = 0;
        for (int index = 0; index < people.length(); index++) {
            JSONObject person = people.getJSONObject(index);
            long work = workSeconds(person), breaks = person.optLong("breakSeconds");
            teamWork += work;
            teamBreak += breaks;
            open += person.optInt("openShifts");
            if (person.optInt("workedDays") > 0) worked++;
            maxPeople = Math.max(maxPeople, work);
        }
        for (JSONObject day : days.values()) maxDaily = Math.max(maxDaily, workSeconds(day));
        card("Aylık Ekip Özeti", worked + " / " + people.length() + " çalışan mesai yaptı"
            + "\nMesai (mola hariç) " + hours(teamWork) + " · Mola " + hours(teamBreak) + "\nAçık mesai " + open);
        note("Yeşil: mola dışındaki süre · Turuncu: mola. Sürelere tamamlanan mesailer dahildir.");
        renderPie("Aylık Toplam Mesai Payı", people, "workSeconds", "En uzun mesai");
        if (!days.isEmpty()) {
            LocalDate today = LocalDate.now(TURKEY);
            LocalDate selected = days.containsKey(today) ? today : java.util.Collections.max(days.keySet());
            LinearLayout dailyPies = new LinearLayout(this);
            dailyPies.setOrientation(LinearLayout.VERTICAL);
            add(dailyPies, 0, 12);
            renderDailyPies(dailyPies, days, selected);
        } else note("Bu ay için günlük mesai kaydı yok.");
        heading("Çalışana Göre Çalışma ve Mola");
        for (int index = 0; index < people.length(); index++) {
            JSONObject person = people.getJSONObject(index);
            long work = workSeconds(person), breaks = person.optLong("breakSeconds");
            chartRow(person.optString("fullName") + (person.optBoolean("active") ? "" : " · Pasif"),
                person.optInt("workedDays") + " çalışılan gün · " + person.optInt("openShifts") + " açık mesai",
                work, breaks, maxPeople);
        }
        if (!days.isEmpty()) heading("Günlük Ekip Çalışması");
        for (java.util.Map.Entry<LocalDate, JSONObject> entry : days.entrySet()) {
            JSONObject day = entry.getValue();
            chartRow(DATE_LABEL.format(entry.getKey()), day.optInt("employees") + " çalışan",
                workSeconds(day), day.optLong("breakSeconds"), maxDaily);
        }
    }

    private void renderDailyPies(LinearLayout container, java.util.Map<LocalDate, JSONObject> days, LocalDate selected) {
        container.removeAllViews();
        LinearLayout previous = page;
        page = container;
        try {
            heading("Günlük Dağılım · " + DATE_LABEL.format(selected));
            LinearLayout calendar = new LinearLayout(this);
            calendar.setOrientation(LinearLayout.VERTICAL);
            add(calendar, 0, 10);
            drawMonthCalendar(calendar, selected, days::containsKey,
                date -> renderDailyPies(container, days, date), null, days::containsKey);
            JSONArray people = days.get(selected).optJSONArray("breakdown");
            renderPie("Günlük Mesai Payı", people, "workSeconds", "En uzun mesai");
            renderPie("Günlük Mola Payı", people, "breakSeconds", "En çok mola yapan");
        } finally { page = previous; }
    }

    private static long workSeconds(JSONObject row) {
        return row.optLong("workSeconds", row.optLong("netSeconds") + row.optLong("breakSeconds"));
    }

    private static long pieSeconds(JSONObject row, String metric) {
        return metric.equals("workSeconds") ? workSeconds(row) : row.optLong(metric);
    }

    private void renderPie(String title, JSONArray people, String metric, String leaderLabel) {
        heading(title);
        java.util.List<JSONObject> slices = new java.util.ArrayList<>();
        long total = 0;
        for (int index = 0; people != null && index < people.length(); index++) {
            JSONObject person = people.optJSONObject(index);
            long seconds = pieSeconds(person, metric);
            if (seconds > 0) { slices.add(person); total += seconds; }
        }
        if (total == 0) { note("Bu dönem için süre kaydı yok."); return; }
        slices.sort((left, right) -> Long.compare(pieSeconds(right, metric), pieSeconds(left, metric)));
        long sum = total;
        View chart = new View(this) {
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                float radius = Math.max(0, Math.min(getWidth(), getHeight()) / 2f - dp(8));
                float centerX = getWidth() / 2f, centerY = getHeight() / 2f;
                float angle = -90f;
                for (JSONObject person : slices) {
                    float sweep = (float) (360.0 * pieSeconds(person, metric) / sum);
                    paint.setColor(sliceColor(person.optInt("id")));
                    canvas.drawArc(centerX - radius, centerY - radius, centerX + radius, centerY + radius,
                        angle, sweep, true, paint);
                    angle += sweep;
                }
            }
        };
        chart.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.addView(chart, new LinearLayout.LayoutParams(-1, dp(196)));
        JSONObject leader = slices.get(0);
        int tied = 0;
        while (tied < slices.size() && pieSeconds(slices.get(tied), metric) == pieSeconds(leader, metric)) tied++;
        note(leaderLabel + " · " + leader.optString("fullName")
            + (tied > 1 ? " ve aynı süreye sahip " + (tied - 1) + " çalışan" : "")
            + " · " + hours(pieSeconds(leader, metric)));
        for (JSONObject person : slices) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            View color = new View(this);
            color.setBackground(rounded(sliceColor(person.optInt("id")), 3));
            LinearLayout.LayoutParams marker = new LinearLayout.LayoutParams(dp(12), dp(12));
            marker.setMargins(0, 0, dp(8), 0);
            row.addView(color, marker);
            long value = pieSeconds(person, metric);
            String share = String.format(new java.util.Locale("tr", "TR"), "%%%.1f", 100.0 * value / sum);
            row.addView(text(person.optString("fullName") + " · " + hours(value) + " · " + share, 14, INK, false),
                new LinearLayout.LayoutParams(0, -2, 1));
            add(row, 2, 3);
        }
    }

    private static int sliceColor(int employee) {
        return Color.HSVToColor(new float[]{(float) ((employee * 137.508) % 360), .72f, .72f});
    }

    private void chartRow(String label, String details, long work, long breaks, long maximum) {
        long net = Math.max(0, work);
        add(text(label, 15, INK, true), 8, 1);
        add(text(details + " · Mesai " + hours(work) + " · Mola " + hours(breaks), 13, MUTED, false), 0, 3);
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(0xFFE8EFED);
        if (net > 0) { View segment = new View(this); segment.setBackgroundColor(GREEN);
            bar.addView(segment, new LinearLayout.LayoutParams(0, dp(10), (float) net / maximum)); }
        if (breaks > 0) { View segment = new View(this); segment.setBackgroundColor(0xFFBD6724);
            bar.addView(segment, new LinearLayout.LayoutParams(0, dp(10), (float) breaks / maximum)); }
        bar.setWeightSum(1f);
        bar.setMinimumHeight(dp(10));
        add(bar, 0, 6);
    }

    private void grantLeave(int employee, LocalDate date) {
        screen("grantLeave", "Yıllık İzin Hakkı", () -> report(employee, date), false);
        EditText days = field("Eklenecek gün", "", NUM | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText description = field("Açıklama", "", TEXT);
        button("İzin Hakkını Kaydet", true, () -> {
            try {
                JSONObject body = ApiClient.json("employeeId", employee, "type", "HAK",
                    "days", decimal(days), "note", value(description).trim());
                String bearer = token;
                task("İzin hakkı kaydediliyor…", () -> api.object("POST", "/v1/admin/annual-leave", body, bearer),
                    ignored -> report(employee, date), true);
            } catch (Exception error) { message(formError(error), true); }
        });
    }

    private void updateLeave(int employee, LocalDate date, long id, boolean cancel, Boolean deductAnnual) {
        String path = "/v1/admin/leave/" + id + (cancel ? "/cancel" : "/approve?deductAnnual=" + deductAnnual), bearer = token;
        task("İzin kaydı güncelleniyor…", () -> api.object("POST", path, null, bearer),
            ignored -> report(employee, date), true);
    }

    private static double decimal(EditText input) {
        double parsed = Double.parseDouble(value(input).trim().replace(',', '.'));
        if (!Double.isFinite(parsed)) throw new NumberFormatException();
        return parsed;
    }

    private String formError(Exception error) {
        if (error instanceof java.time.format.DateTimeParseException) return "Tarihi YYYY-MM-DD biçiminde girin.";
        if (error instanceof NumberFormatException) return "Geçerli bir gün miktarı girin.";
        return errorText(error);
    }
}
