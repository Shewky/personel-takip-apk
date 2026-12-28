package tr.interfon.personeltakip;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

public final class UpdateResult extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            context.startActivity(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } else if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Toast.makeText(context, "APK yüklenemedi. Güncellemeyi yeniden deneyin.", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(context, "Yönetilen tablet kurulumu doğrulanamadı.", Toast.LENGTH_LONG).show();
        }
    }
}
