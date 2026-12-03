package com.saber.supervc;

import android.app.Application;
import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;

public class App extends Application {
    private static final String FILE = "last_crash.txt";

    @Override
    public void onCreate() {
        super.onCreate();
        final File f = new File(getFilesDir(), FILE);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                FileWriter w = new FileWriter(f);
                w.write("Thread: " + t.getName() + "\n" + sw);
                w.close();
            } catch (Throwable ignored) {
            }
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(10);
        });
    }

    /** يعيد نص آخر انهيار (إن وُجد) ثم يحذفه. */
    public static String takeCrash(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return null;
        try {
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new FileReader(f));
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            r.close();
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            f.delete();
        }
    }
}
