package com.modora.jxs.util;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** Modora is sideloaded (not on Play Store), so it asks for All-files access. */
public final class PermissionHelper {
    private PermissionHelper() {}

    public static boolean hasAllFiles(Activity a) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return ContextCompat.checkSelfPermission(a, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static void openAllFilesSettings(Activity a) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception e) {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            ActivityCompat.requestPermissions(a, new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 7);
        }
    }

    /** Shows a one-time explanation, then opens the system screen. */
    public static void ensure(Activity a) {
        if (hasAllFiles(a)) return;
        new MaterialAlertDialogBuilder(a)
                .setTitle("All files access")
                .setMessage("Modora needs access to your files to read APKs, write generated "
                        + "projects and export chats. Please allow it on the next screen.")
                .setPositiveButton("Allow", (d, w) -> openAllFilesSettings(a))
                .setNegativeButton("Later", null)
                .show();
    }
}
