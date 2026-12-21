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
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Disposable inbox with the same provider chain fbforge uses:
 * mail.tm -> inboxes.com -> guerrillamail.
 *
 * create() walks the chain and returns the first live mailbox;
 * waitForCode() polls it for the Facebook confirmation mail.
 */
public final class TempMail {

    private static final String TAG = "TempMail";
    private static final String MAIL_TM = "https://api.mail.tm";
    private static final String INBOXES = "https://inboxes.com/api/v2";
    private static final String GUERRILLA = "https://api.guerrillamail.com/ajax.php";
    private static final Pattern CODE = Pattern.compile("(?<!\\d)(\\d{5,8})(?!\\d)");
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final Random RANDOM = new Random();

    public static final String PROVIDER_MAIL_TM = "mail.tm";
    public static final String PROVIDER_INBOXES = "inboxes.com";
    public static final String PROVIDER_GUERRILLA = "guerrillamail";

    private TempMail() {
    }

    public static final class Inbox {
        public final String provider;
        public final String email;
        public String token = "";   // mail.tm bearer
        public String sid = "";     // guerrillamail session
        public final List<String> seen = new ArrayList<>();

        Inbox(String provider, String email) {
            this.provider = provider;
            this.email = email;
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
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");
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

    /** mail.tm answers bare arrays on some endpoints and Hydra collections on others. */
    private static JSONArray asArray(String raw) throws Exception {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.startsWith("[")) {
            return new JSONArray(trimmed);
        }
        JSONObject object = new JSONObject(trimmed);
        JSONArray member = object.optJSONArray("hydra:member");
        return member != null ? member : object.optJSONArray("msgs");
    }

    private static String randomString(int length) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < length; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }

    private static String codeFrom(String blob) {
        String low = blob == null ? "" : blob.toLowerCase();
        if (!low.contains("facebook") && !low.contains("confirm") && !low.contains("code")) {
            return "";
        }
        Matcher matcher = CODE.matcher(blob);
        return matcher.find() ? matcher.group(1) : "";
    }

    public static Inbox create() {
        Inbox box = createMailTm();
        if (box == null) {
            box = createInboxes();
        }
        if (box == null) {
            box = createGuerrilla();
        }
        if (box != null) {
            Log.d(TAG, "inbox " + box.provider + " " + box.email);
        }
        return box;
    }

    private static Inbox createMailTm() {
        try {
            JSONArray list = asArray(request(MAIL_TM + "/domains", "GET", null, null));
            if (list == null || list.length() == 0) {
                return null;
            }
            String domain = "";
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.getJSONObject(i);
                if (item.optBoolean("isActive", true) && !item.optBoolean("isPrivate", false)) {
                    domain = item.optString("domain", "");
                    if (!domain.isEmpty()) {
                        break;
                    }
                }
            }
            if (domain.isEmpty()) {
                return null;
            }
            String email = randomString(10) + (10 + RANDOM.nextInt(90)) + "@" + domain;
            String password = randomString(16) + "!aA1";
            JSONObject account = new JSONObject();
            account.put("address", email);
            account.put("password", password);
            request(MAIL_TM + "/accounts", "POST", account.toString(), null);
            JSONObject credentials = new JSONObject();
            credentials.put("address", email);
            credentials.put("password", password);
            String token = new JSONObject(
                    request(MAIL_TM + "/token", "POST", credentials.toString(), null))
                    .optString("token", "");
            if (token.isEmpty()) {
                return null;
            }
            Inbox box = new Inbox(PROVIDER_MAIL_TM, email);
            box.token = token;
            return box;
        } catch (Exception e) {
            Log.e(TAG, "mail.tm create failed", e);
            return null;
        }
    }

    private static Inbox createInboxes() {
        String raw = request(INBOXES + "/inbox", "POST", "{}", null);
        try {
            JSONObject data = new JSONObject(raw);
            String email = data.optString("inbox", data.optString("email", ""));
            return email.isEmpty() ? null : new Inbox(PROVIDER_INBOXES, email);
        } catch (Exception e) {
            Log.e(TAG, "inboxes create failed: " + raw, e);
            return null;
        }
    }

    private static Inbox createGuerrilla() {
        String raw = request(GUERRILLA + "?f=get_email_address&ip=127.0.0.1&agent=captchacollector",
                "GET", null, null);
        try {
            JSONObject data = new JSONObject(raw);
            String email = data.optString("email_addr", "");
            String sid = data.optString("sid_token", "");
            if (email.isEmpty() || sid.isEmpty()) {
                return null;
            }
            Inbox box = new Inbox(PROVIDER_GUERRILLA, email);
            box.sid = sid;
            return box;
        } catch (Exception e) {
            Log.e(TAG, "guerrilla create failed: " + raw, e);
            return null;
        }
    }

    /** Poll the inbox up to timeoutMs for a Facebook code. */
    public static String waitForCode(Inbox inbox, long timeoutMs, long intervalMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String code = "";
            if (PROVIDER_MAIL_TM.equals(inbox.provider)) {
                code = pollMailTm(inbox);
            } else if (PROVIDER_INBOXES.equals(inbox.provider)) {
                code = pollInboxes(inbox);
            } else if (PROVIDER_GUERRILLA.equals(inbox.provider)) {
                code = pollGuerrilla(inbox);
            }
            if (!code.isEmpty()) {
                return code;
            }
            try {
                Thread.sleep(intervalMs);
            } catch (InterruptedException e) {
                return "";
            }
        }
        return "";
    }

    private static String pollMailTm(Inbox inbox) {
        try {
            JSONArray messages = asArray(
                    request(MAIL_TM + "/messages?page=1", "GET", null, inbox.token));
            if (messages == null) {
                return "";
            }
            for (int i = 0; i < messages.length(); i++) {
                JSONObject message = messages.getJSONObject(i);
                String id = message.optString("id", "");
                if (id.isEmpty() || inbox.seen.contains(id)) {
                    continue;
                }
                inbox.seen.add(id);
                JSONObject detail = new JSONObject(
                        request(MAIL_TM + "/messages/" + id, "GET", null, inbox.token));
                String code = codeFrom(detail.optString("from", "") + " "
                        + detail.optString("subject", "") + " "
                        + detail.optString("text", "") + " "
                        + detail.optString("html", ""));
                if (!code.isEmpty()) {
                    return code;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "mail.tm poll failed", e);
        }
        return "";
    }

    private static String pollInboxes(Inbox inbox) {
        try {
            String encoded = URLEncoder.encode(inbox.email, "UTF-8");
            JSONObject data = new JSONObject(request(INBOXES + "/inbox/" + encoded, "GET", null, null));
            JSONArray messages = asArray(data.toString());
            if (messages == null) {
                messages = data.optJSONArray("msgs");
            }
            if (messages == null) {
                return "";
            }
            for (int i = 0; i < messages.length(); i++) {
                JSONObject message = messages.getJSONObject(i);
                String id = message.optString("id", message.optString("uid", ""));
                if (id.isEmpty() || inbox.seen.contains(id)) {
                    continue;
                }
                inbox.seen.add(id);
                String blob = message.toString();
                String code = codeFrom(blob);
                if (!code.isEmpty()) {
                    return code;
                }
                String detail = request(INBOXES + "/message/" + URLEncoder.encode(id, "UTF-8"),
                        "GET", null, null);
                code = codeFrom(detail);
                if (!code.isEmpty()) {
                    return code;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "inboxes poll failed", e);
        }
        return "";
    }

    private static String pollGuerrilla(Inbox inbox) {
        try {
            JSONObject data = new JSONObject(request(
                    GUERRILLA + "?f=check_email&seq=0&sid_token=" + inbox.sid, "GET", null, null));
            JSONArray messages = data.optJSONArray("list");
            if (messages == null) {
                return "";
            }
            for (int i = 0; i < messages.length(); i++) {
                JSONObject message = messages.getJSONObject(i);
                String id = message.optString("mail_id", "");
                if (id.isEmpty() || inbox.seen.contains(id)) {
                    continue;
                }
                inbox.seen.add(id);
                String full = request(
                        GUERRILLA + "?f=fetch_email&email_id=" + id + "&sid_token=" + inbox.sid,
                        "GET", null, null);
                String code = codeFrom(full);
                if (!code.isEmpty()) {
                    return code;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "guerrilla poll failed", e);
        }
        return "";
    }
}
