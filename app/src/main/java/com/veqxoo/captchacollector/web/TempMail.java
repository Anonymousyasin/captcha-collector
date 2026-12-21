// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/web/TempMail.java
package com.veqxoo.captchacollector.web;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Disposable inbox via 1secmail's public API - no account, no key.
 *
 * create() returns a fresh address; waitForCode() polls that inbox for the
 * Facebook confirmation mail and pulls the 6-digit code out of it.
 */
public final class TempMail {

    private static final String TAG = "TempMail";
    private static final String BASE = "https://www.1secmail.com/api/v1/";
    private static final Pattern CODE = Pattern.compile("\\b(\\d{6})\\b");

    private TempMail() {
    }

    public static final class Inbox {
        public final String login;
        public final String domain;
        public final String email;

        Inbox(String login, String domain) {
            this.login = login;
            this.domain = domain;
            this.email = login + "@" + domain;
        }
    }

    private static String get(String url) {
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), "UTF-8"))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    out.append(line);
                }
                return out.toString();
            } finally {
                connection.disconnect();
            }
        } catch (Exception e) {
            Log.e(TAG, "GET failed " + url, e);
            return "";
        }
    }

    public static Inbox create() {
        String raw = get(BASE + "?action=genRandomMailbox&count=1");
        try {
            JSONArray list = new JSONArray(raw);
            String email = list.getString(0);
            int at = email.indexOf('@');
            return new Inbox(email.substring(0, at), email.substring(at + 1));
        } catch (Exception e) {
            Log.e(TAG, "create failed: " + raw, e);
            return null;
        }
    }

    /** Poll the inbox up to timeoutMs for a 6-digit Facebook code. */
    public static String waitForCode(Inbox inbox, long timeoutMs, long intervalMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String listUrl = BASE + "?action=getMessages&login=" + inbox.login
                + "&domain=" + inbox.domain;
        while (System.currentTimeMillis() < deadline) {
            try {
                JSONArray messages = new JSONArray(get(listUrl));
                for (int i = 0; i < messages.length(); i++) {
                    JSONObject message = messages.getJSONObject(i);
                    String from = message.optString("from", "").toLowerCase();
                    String subject = message.optString("subject", "").toLowerCase();
                    if (!from.contains("facebook") && !subject.contains("facebook")
                            && !subject.contains("code") && !subject.contains("confirm")) {
                        continue;
                    }
                    long id = message.optLong("id");
                    String body = get(BASE + "?action=readMessage&login=" + inbox.login
                            + "&domain=" + inbox.domain + "&id=" + id);
                    Matcher matcher = CODE.matcher(body);
                    if (matcher.find()) {
                        return matcher.group(1);
                    }
                }
                Thread.sleep(intervalMs);
            } catch (Exception e) {
                Log.e(TAG, "poll failed", e);
                try {
                    Thread.sleep(intervalMs);
                } catch (InterruptedException ignored) {
                }
            }
        }
        return "";
    }
}
