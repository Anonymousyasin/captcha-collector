// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/web/CaptchaSolver.java
package com.veqxoo.captchacollector.web;

import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * CapSolver client for fully automatic captcha solving.
 *
 * Supports the two walls Facebook throws at signup:
 * reCAPTCHA v2 and hCaptcha, both proxyless. When a key is configured the
 * collector solves without stopping; without a key it falls back to dj.
 */
public final class CaptchaSolver {

    private static final String TAG = "CaptchaSolver";
    private static final String BASE = "https://api.capsolver.com";
    private static final long POLL_MS = 3000;
    private static final long TIMEOUT_MS = 180_000;

    public interface Callback {
        void onToken(String token);
    }

    private CaptchaSolver() {
    }

    private static String post(String path, JSONObject payload) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(BASE + path).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            try (OutputStream stream = connection.getOutputStream()) {
                stream.write(payload.toString().getBytes("UTF-8"));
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
            Log.e(TAG, "post " + path + " failed", e);
            return "";
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Solve on a background thread; callback lands on the same thread. */
    public static void solve(String apiKey, String type, String pageUrl, String sitekey,
                             Callback callback) {
        String taskType;
        if ("hcaptcha".equals(type)) {
            taskType = "HCaptchaTaskProxyLess";
        } else if ("arkose".equals(type)) {
            callback.onToken("");  // arkose needs interactive tokens, not supported
            return;
        } else {
            taskType = "ReCaptchaV2TaskProxyLess";
        }
        try {
            JSONObject task = new JSONObject();
            task.put("type", taskType);
            task.put("websiteURL", pageUrl);
            task.put("websiteKey", sitekey);
            JSONObject create = new JSONObject();
            create.put("clientKey", apiKey);
            create.put("task", task);

            JSONObject created = new JSONObject(post("/createTask", create));
            if (created.optInt("errorId", 0) != 0) {
                Log.e(TAG, "createTask: " + created.optString("errorDescription"));
                callback.onToken("");
                return;
            }
            String taskId = created.optString("taskId", "");
            if (taskId.isEmpty()) {
                callback.onToken("");
                return;
            }
            long deadline = System.currentTimeMillis() + TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(POLL_MS);
                JSONObject poll = new JSONObject();
                poll.put("clientKey", apiKey);
                poll.put("taskId", taskId);
                JSONObject result = new JSONObject(post("/getTaskResult", poll));
                if (result.optInt("errorId", 0) != 0) {
                    Log.e(TAG, "getTaskResult: " + result.optString("errorDescription"));
                    callback.onToken("");
                    return;
                }
                if ("ready".equals(result.optString("status"))) {
                    JSONObject solution = result.optJSONObject("solution");
                    String token = "";
                    if (solution != null) {
                        token = solution.optString("gRecaptchaResponse",
                                solution.optString("hCaptchaResponse", ""));
                    }
                    callback.onToken(token);
                    return;
                }
            }
            callback.onToken("");
        } catch (Exception e) {
            Log.e(TAG, "solve failed", e);
            callback.onToken("");
        }
    }

    /** JS that plants the token where Facebook's form checks it. */
    public static String injectJs(String token) {
        return "(() => {"
                + "const token = " + JSONObject.quote(token) + ";"
                + "for (const id of ['g-recaptcha-response', 'h-captcha-response']) {"
                + "  let el = document.getElementById(id);"
                + "  if (!el) { el = document.createElement('textarea'); el.id = id; el.name = id;"
                + "    el.style.display = 'none'; document.body.appendChild(el); }"
                + "  el.value = token; el.innerHTML = token;"
                + "}"
                + "try { window.___grecaptcha_cfg.clients[0].aa.l.callback(token); } catch (e) {}"
                + "try { window.hcaptcha && window.hcaptcha.getResponse && document.querySelectorAll('iframe') && window.hcaptcha.execute ? null : null; } catch (e) {}"
                + "return true;"
                + "})();";
    }
}
