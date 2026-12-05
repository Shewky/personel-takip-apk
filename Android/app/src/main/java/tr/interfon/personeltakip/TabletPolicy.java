package tr.interfon.personeltakip;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;

public final class TabletPolicy extends DeviceAdminReceiver {
    static boolean managed(Activity activity) {
        return activity.getSystemService(DevicePolicyManager.class).isDeviceOwnerApp(activity.getPackageName());
    }

    static void apply(Activity activity, boolean enabled) {
        if (!managed(activity)) return;
        String name = activity.getPackageName();
        ComponentName admin = new ComponentName(activity, TabletPolicy.class);
        ComponentName home = new ComponentName(name, name + ".TabletHome");
        DevicePolicyManager policy = activity.getSystemService(DevicePolicyManager.class);
        PackageManager packages = activity.getPackageManager();
        if (!enabled) {
            if (activity.getSystemService(ActivityManager.class).getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_LOCKED)
                activity.stopLockTask();
            policy.clearPackagePersistentPreferredActivities(admin, name);
            policy.setLockTaskPackages(admin, new String[0]);
            packages.setComponentEnabledSetting(home, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            policy.setKeyguardDisabled(admin, false);
            return;
        }
        packages.setComponentEnabledSetting(home, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_HOME);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        policy.addPersistentPreferredActivity(admin, filter, home);
        policy.setLockTaskPackages(admin, new String[]{name});
        if (Build.VERSION.SDK_INT >= 28) policy.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE);
        policy.setKeyguardDisabled(admin, true);
        if (activity.getSystemService(ActivityManager.class).getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE)
            activity.startLockTask();
    }
}
