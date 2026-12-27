package ru.treenota.netscan;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import java.lang.ref.WeakReference;

// Main thread only. Keep the download URI across rotation, never the Activity.
final class InstallPrompt {
    private static WeakReference<Activity> screen = new WeakReference<>(null);
    private static Uri pending;
    private static boolean returning;
    private static AlertDialog prompt;

    static void ready(Uri uri) {
        pending = uri;
        returning = false;
        show();
    }

    static void resume(Activity a) {
        screen = new WeakReference<>(a);
        show();
    }

    static void pause(Activity a) {
        if (screen.get() != a) return;
        screen.clear();
        if (prompt != null) {
            prompt.dismiss();
            prompt = null;
        }
    }

    private static void fallback(Activity a) {
        pending = null;
        returning = false;
        Toast.makeText(a,"APK сохранён. Откройте его в «Загрузках» для ручной установки.",
                Toast.LENGTH_LONG).show();
    }

    private static void show() {
        Activity a = screen.get();
        if (pending == null || a == null || a.isFinishing() || a.isDestroyed() || prompt != null) return;
        try {
            if (a.getPackageManager().canRequestPackageInstalls()) {
                Intent install = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(pending,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(install);
                pending = null;
                returning = false;
            } else if (returning) {
                fallback(a);
            } else {
                boolean night=(a.getResources().getConfiguration().uiMode & 48)==32;
                prompt = new AlertDialog.Builder(a,night?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert)
                        .setTitle("Обновление скачано")
                        .setMessage("Для установки разрешите NetScan устанавливать приложения из этого источника. Затем вернитесь в NetScan.")
                        .setPositiveButton("Открыть настройки",(dialog,which)->{
                            prompt = null;
                            returning = true;
                            try {
                                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + a.getPackageName())));
                            } catch (RuntimeException error) { fallback(a); }
                        })
                        .setNegativeButton("Позже",(dialog,which)->{ prompt = null; fallback(a); })
                        .setOnCancelListener(dialog->{ prompt = null; fallback(a); })
                        .show();
            }
        } catch (RuntimeException error) { fallback(a); }
    }
}
