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

    static boolean isDefaultHome(Activity activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            android.app.role.RoleManager roles = activity.getSystemService(android.app.role.RoleManager.class);
            if (roles != null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME))
                return roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME);
        }
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ComponentName current = intent.resolveActivity(activity.getPackageManager());
        return current != null && activity.getPackageName().equals(current.getPackageName());
    }

    static Intent homeSelection(Activity activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            android.app.role.RoleManager roles = activity.getSystemService(android.app.role.RoleManager.class);
            if (roles != null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME))
                return roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME);
        }
        return new Intent(android.provider.Settings.ACTION_HOME_SETTINGS);
    }

    static void apply(Activity activity, boolean enabled, boolean autoStart) {
        String name = activity.getPackageName();
        ComponentName admin = new ComponentName(activity, TabletPolicy.class);
        ComponentName home = new ComponentName(name, name + ".TabletHome");
        DevicePolicyManager policy = activity.getSystemService(DevicePolicyManager.class);
        PackageManager packages = activity.getPackageManager();
        boolean owner = managed(activity);
        boolean useHome = enabled && autoStart;
        if (owner && !useHome) policy.clearPackagePersistentPreferredActivities(admin, name);
        int state = packages.getComponentEnabledSetting(home);
        if (useHome && state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            packages.setComponentEnabledSetting(home, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        else if (!useHome && state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            packages.setComponentEnabledSetting(home, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        if (!owner) return;

        // Kiosk locking is independent of the Home preference.
        if (!enabled) {
            if (activity.getSystemService(ActivityManager.class).getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_LOCKED)
                activity.stopLockTask();
            policy.setLockTaskPackages(admin, new String[0]);
            policy.setKeyguardDisabled(admin, false);
            return;
        }
        if (useHome) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
            filter.addCategory(Intent.CATEGORY_HOME);
            filter.addCategory(Intent.CATEGORY_DEFAULT);
            policy.addPersistentPreferredActivity(admin, filter, home);
        }
        policy.setLockTaskPackages(admin, new String[]{name});
        if (Build.VERSION.SDK_INT >= 28) policy.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE);
        policy.setKeyguardDisabled(admin, true);
        if (activity.getSystemService(ActivityManager.class).getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE)
            activity.startLockTask();
    }
}
