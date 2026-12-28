package tr.interfon.personeltakip;

import android.content.pm.ActivityInfo;
import android.os.Bundle;
import com.journeyapps.barcodescanner.CaptureActivity;

public final class TabletCaptureActivity extends CaptureActivity {
    static final String LANDSCAPE = "tr.interfon.personeltakip.scanLandscape";

    @Override protected void onCreate(Bundle state) {
        if (getIntent().getBooleanExtra(LANDSCAPE, false))
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        super.onCreate(state);
    }
}
