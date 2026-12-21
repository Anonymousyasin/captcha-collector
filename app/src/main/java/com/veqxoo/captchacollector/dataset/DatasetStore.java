// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/dataset/DatasetStore.java
package com.veqxoo.captchacollector.dataset;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Append-only JSONL store for captcha+solution pairs.
 *
 * Every solved captcha is one line: the captcha context (type, sitekey, page,
 * identity) plus the solution that made Facebook accept it. A line is written
 * only after the solution was verified against the live page, so the dataset
 * never contains unverified guesses.
 */
public final class DatasetStore {

    private static final String TAG = "DatasetStore";
    private static final String DIR = "captcha-dataset";
    private static final String FILE = "captcha_dataset.jsonl";

    private static DatasetStore instance;

    private final File internalFile;
    private final File externalFile;
    private final AtomicInteger count = new AtomicInteger();
    private final Object lock = new Object();

    private DatasetStore(Context context) {
        File dir = new File(context.getFilesDir(), DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            Log.e(TAG, "cannot create dataset dir " + dir);
        }
        internalFile = new File(dir, FILE);
        externalFile = new File(
                Environment.getExternalStorageDirectory(),
                "captcha_dataset.jsonl");
        count.set(countLines(internalFile));
    }

    public static synchronized DatasetStore get(Context context) {
        if (instance == null) {
            instance = new DatasetStore(context.getApplicationContext());
        }
        return instance;
    }

    private static int countLines(File file) {
        if (!file.exists()) {
            return 0;
        }
        int lines = 0;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.FileReader(file))) {
            while (reader.readLine() != null) {
                lines++;
            }
        } catch (IOException e) {
            Log.e(TAG, "count failed", e);
        }
        return lines;
    }

    public int size() {
        return count.get();
    }

    public File internalFile() {
        return internalFile;
    }

    public String record(String identity, String captchaType, String sitekey,
                         String solution, String url, String status, String notes) {
        JSONObject entry = new JSONObject();
        try {
            entry.put("ts", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                    .format(new Date()));
            entry.put("identity", identity == null ? "" : identity);
            entry.put("captcha_type", captchaType == null ? "" : captchaType);
            entry.put("sitekey", sitekey == null ? "" : sitekey);
            entry.put("solution", solution == null ? "" : solution);
            entry.put("url", url == null ? "" : url);
            entry.put("status", status == null ? "" : status);
            entry.put("notes", notes == null ? "" : notes);
        } catch (Exception e) {
            Log.e(TAG, "entry build failed", e);
            return null;
        }
        synchronized (lock) {
            try (FileWriter writer = new FileWriter(internalFile, true)) {
                writer.write(entry.toString());
                writer.write('\n');
            } catch (IOException e) {
                Log.e(TAG, "write failed", e);
                return null;
            }
            count.incrementAndGet();
        }
        return entry.toString();
    }

    /** Copy the dataset to root storage so it can be pulled off the device. */
    public File exportToExternal() {
        synchronized (lock) {
            try {
                java.nio.file.Files.copy(
                        internalFile.toPath(),
                        externalFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return externalFile;
            } catch (IOException e) {
                Log.e(TAG, "export failed", e);
                return null;
            }
        }
    }

    public void clear() {
        synchronized (lock) {
            internalFile.delete();
            count.set(0);
        }
    }
}
