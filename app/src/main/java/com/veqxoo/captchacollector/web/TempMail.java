// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/web/TempMail.java
package com.veqxoo.captchacollector.web;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Disposable inbox via mail.tm's public API - no account, no key.
 *
 * create() registers a fresh address and returns it with its bearer token;
 * waitForCode() polls that inbox for the Facebook confirmation mail and pulls
 * the code out of it. 1secmail was replaced because its API stopped answering.
 */
public final class TempMail {

    private static final String TAG = "TempMail";
    private static final String BASE = "https://api.mail.tm";
    private static final Pattern CODE = Pattern.compile("(?<!\\d)(\\d{5,8})(?!\\d)");
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final Random RANDOM = new Random();

    private TempMail() {
    }

    public static final class Inbox {
        public final String email;
        public final String password;
        public final String token;
        public final List<String> seen = new ArrayList<>();

        Inbox(String email, String password, String token) {
            this.email = email;
            this.password = password;
            this.token = token;
        }
    }

    private static String request(String url, String method, String jsonBody, String bearer) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setRequestMethod(method);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            connection.setRequestProperty("Accept", "application/json");
            if (bearer != null) {
                connection.setRequestProperty("Authorization", "Bearer " + bearer);
            }
            if (jsonBody != null) {
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                try (OutputStream stream = connection.getOutputStream()) {
                    stream.write(jsonBody.getBytes("UTF-8"));
                }
            }
            InputStream input = connection.getResponseCode() >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            if (input == null) {
                return "";
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(input, "UTF-8"))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    out.append(line);
                }
                return out.toString();
            }
        } catch (Exception e) {
            Log.e(TAG, method + " " + url + " failed", e);
            return "";
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String randomString(int length) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < length; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }

    public static Inbox create() {
        String domainsRaw = request(BASE + "/domains", "GET", null, null);
        String domain = "";
        try {
            JSONArray list = new JSONObject(domainsRaw).optJSONArray("hydra:member");
            if (list == null) {
                list = new JSONArray(domainsRaw);
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.getJSONObject(i);
                if (item.optBoolean("isActive", true) && !item.optBoolean("isPrivate", false)) {
                    domain = item.optString("domain", "");
                    if (!domain.isEmpty()) {
                        break;
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "domains parse failed: " + domainsRaw, e);
            return null;
        }
        if (domain.isEmpty()) {
            Log.e(TAG, "no public domain");
            return null;
        }
        String email = randomString(10) + (10 + RANDOM.nextInt(90)) + "@" + domain;
        String password = randomString(16) + "!aA1";
        try {
            JSONObject account = new JSONObject();
            account.put("address", email);
            account.put("password", password);
            request(BASE + "/accounts", "POST", account.toString(), null);

            JSONObject credentials = new JSONObject();
            credentials.put("address", email);
            credentials.put("password", password);
            String tokenRaw = request(BASE + "/token", "POST", credentials.toString(), null);
            String token = new JSONObject(tokenRaw).optString("token", "");
            if (token.isEmpty()) {
                Log.e(TAG, "no token: " + tokenRaw);
                return null;
            }
            return new Inbox(email, password, token);
        } catch (Exception e) {
            Log.e(TAG, "create failed", e);
            return null;
        }
    }

    /** Poll the inbox up to timeoutMs for a Facebook code. */
    public static String waitForCode(Inbox inbox, long timeoutMs, long intervalMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try {
                String listRaw = request(BASE + "/messages?page=1", "GET", null, inbox.token);
                JSONArray messages = new JSONObject(listRaw).optJSONArray("hydra:member");
                if (messages == null) {
                    messages = new JSONArray(listRaw);
                }
                for (int i = 0; i < messages.length(); i++) {
                    JSONObject message = messages.getJSONObject(i);
                    String id = message.optString("id", "");
                    if (id.isEmpty() || inbox.seen.contains(id)) {
                        continue;
                    }
                    inbox.seen.add(id);
                    String full = request(BASE + "/messages/" + id, "GET", null, inbox.token);
                    JSONObject detail = new JSONObject(full);
                    String blob = (detail.optString("from", "") + " "
                            + detail.optString("subject", "") + " "
                            + detail.optString("intro", "") + " "
                            + detail.optString("text", "") + " "
                            + detail.optString("html", "")).toLowerCase();
                    if (!blob.contains("facebook") && !blob.contains("confirm")
                            && !blob.contains("code")) {
                        continue;
                    }
                    Matcher matcher = CODE.matcher(
                            detail.optString("text", "") + " " + detail.optString("html", ""));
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
