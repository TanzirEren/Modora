package com.modora.jxs;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.room.Room;

import com.modora.jxs.data.AppDb;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ModoraApp extends Application {
    public static ModoraApp instance;
    public static final ExecutorService IO = Executors.newFixedThreadPool(4);
    public static final Handler MAIN = new Handler(Looper.getMainLooper());
    private AppDb db;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    public static synchronized AppDb db() {
        if (instance.db == null) {
            instance.db = Room.databaseBuilder(instance, AppDb.class, "modora.db")
                    .fallbackToDestructiveMigration()
                    .build();
        }
        return instance.db;
    }
}
