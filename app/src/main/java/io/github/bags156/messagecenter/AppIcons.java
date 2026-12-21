package io.github.bags156.messagecenter;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.List;

/**
 * The home-screen icon you pick in Settings › Appearance. Each icon is its own launcher entry (an
 * activity-alias in the manifest, all opening the same screen); only the chosen one is enabled. Android
 * keeps that choice across updates, so the alias names must never change.
 */
final class AppIcons {
    static final class Icon {
        final String alias, label;
        final int mipmap;
        Icon(String alias, String label, int mipmap) { this.alias = alias; this.label = label; this.mipmap = mipmap; }
    }

    /** Classic is today's icon and the default (the only alias enabled in the manifest). */
    static final Icon CLASSIC = new Icon("LauncherClassic", "Classic", R.mipmap.ic_launcher);
    static final Icon[] ALL = {
        CLASSIC,
        new Icon("LauncherLinkedDark", "Linked, dark", R.mipmap.ic_launcher_linked_dark),
        new Icon("LauncherLinked", "Linked", R.mipmap.ic_launcher_linked),
        new Icon("LauncherCenter", "Center", R.mipmap.ic_launcher_center),
        new Icon("LauncherSidePanel", "Side panel", R.mipmap.ic_launcher_side_panel),
        new Icon("LauncherCorner", "Corner", R.mipmap.ic_launcher_corner),
    };

    private AppIcons() {}

    static ComponentName component(Context context, Icon icon) {
        return new ComponentName(context.getPackageName(), AppIcons.class.getPackage().getName() + "." + icon.alias);
    }

    /** The icon on the home screen now: one you turned on, else the manifest's default. */
    static Icon current(Context context) {
        PackageManager pm = context.getPackageManager();
        Icon chosen = null;
        for (Icon icon : ALL) {
            int state;
            try { state = pm.getComponentEnabledSetting(component(context, icon)); } catch (Exception e) { continue; }
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return icon;
            if (icon == CLASSIC && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) chosen = icon;
        }
        return chosen != null ? chosen : CLASSIC;
    }

    /**
     * Switches the home-screen icon in one step, without closing the app. Picking Classic puts every
     * entry back to the manifest's defaults. Some launchers drop the old icon from the home screen; it is
     * still in the app drawer.
     */
    static void set(Context context, Icon pick) {
        List<PackageManager.ComponentEnabledSetting> changes = new ArrayList<>();
        for (Icon icon : ALL) {
            int state = pick == CLASSIC || (icon != pick && icon != CLASSIC) ? PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                : icon == pick ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            changes.add(new PackageManager.ComponentEnabledSetting(component(context, icon), state, PackageManager.DONT_KILL_APP));
        }
        context.getPackageManager().setComponentEnabledSettings(changes);
    }
}
