package tr.interfon.personeltakip;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.Build;
import java.time.Instant;
import org.json.JSONObject;

public final class ShiftAlerts extends JobService {
    static final String TEXT="Normal çalışma saatiniz doldu. Kaydınız açık. Çalışmayı bitirdiğinizde çıkış okutun.";
    private static final int POLL=1911, DUE=1912;
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("hours-alert",MODE_PRIVATE);}
    static void start(Activity a,int id){
        if(id<=0)return;
        SharedPreferences p=prefs(a);
        p.edit().putInt("employee",id).apply();
        if(Build.VERSION.SDK_INT>=33 && a.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0 && !p.getBoolean("asked",false)){
            p.edit().putBoolean("asked",true).apply();
            a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},172);
        }
        JobScheduler scheduler=a.getSystemService(JobScheduler.class);
        if(scheduler.getPendingJob(POLL)==null)
            scheduler.schedule(new JobInfo.Builder(POLL,new ComponentName(a,ShiftAlerts.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(900000).build());
    }
    static void stop(Context c){
        prefs(c).edit().remove("employee").remove("due").apply();
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        scheduler.cancel(POLL); scheduler.cancel(DUE);
        c.getSystemService(NotificationManager.class).cancel(POLL);
    }
    static JSONObject check(Context c) throws Exception {
        if(prefs(c).getInt("employee",0)<=0)return null;
        return new ApiClient(new LocalSettings(c)).object("GET","/v1/shift-alert",null,"");
    }
    static synchronized void deliver(Context c,JSONObject item,boolean home) {
        if(item==null||new LocalSettings(c).tabletMode())return;
        SharedPreferences p=prefs(c);
        int emp=p.getInt("employee",0);
        if(emp<=0||emp!=item.optInt("employeeId"))return;
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        if(!item.isNull("due")){
            long time=Instant.parse(item.optString("due")).toEpochMilli();
            if(p.getLong("due",0)!=time||scheduler.getPendingJob(DUE)==null){
                long delay=Math.max(10000,time-System.currentTimeMillis()+6000);
                scheduler.schedule(new JobInfo.Builder(DUE,new ComponentName(c,ShiftAlerts.class))
                    .setMinimumLatency(delay).setOverrideDeadline(delay+30000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
                p.edit().putLong("due",time).apply();
            }
        }else if(p.contains("due")){
            scheduler.cancel(DUE);
            p.edit().remove("due").apply();
        }
        long id=item.optLong("eventId");
        if(id<=0)return;
        String key=emp+"-"+id;
        if(!key.equals(p.getString("sent","")) && (Build.VERSION.SDK_INT<33 || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==0)){
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("hours","Mesai bildirimi",NotificationManager.IMPORTANCE_HIGH));
            PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            if(nm.areNotificationsEnabled()){
                nm.notify(POLL,new Notification.Builder(c,"hours").setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Normal çalışma saati doldu").setContentText(TEXT)
                    .setStyle(new Notification.BigTextStyle().bigText(TEXT)).setContentIntent(open).setAutoCancel(true).build());
                p.edit().putString("sent",key).apply();
            }
        }
        if(home&&!key.equals(p.getString("popup",""))){
            new AlertDialog.Builder(c).setTitle("Çıkış bekleniyor").setMessage(TEXT).setPositiveButton("Tamam",null).show();
            p.edit().putString("popup",key).apply();
        }
    }
    @Override public boolean onStartJob(JobParameters params){
        new Thread(()->{
            boolean retry=false;
            try { deliver(this,check(this),false); } catch(Exception e){retry=true;}
            jobFinished(params,retry);
        }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){return true;}
}
