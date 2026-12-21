// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/web/FacebookFlow.java
package com.veqxoo.captchacollector.web;

import android.webkit.CookieManager;
import android.webkit.WebView;
import android.util.Log;

import org.json.JSONObject;

/**
 * One Facebook signup attempt in a WebView, driven by injected JS.
 *
 * fillAndSubmit() types a fresh identity into /r.php and submits.
 * state() classifies where we landed: captcha, code, checkpoint, landed or pending.
 * fillOtp() types the emailed code back in.
 *
 * The captcha itself is never bypassed here - when the wall appears the flow
 * pauses and hands it to dj, who solves it inside the app.
 */
public final class FacebookFlow {

    private static final String TAG = "FacebookFlow";
    public static final String REG_URL = "https://www.facebook.com/r.php?locale=en_US";

    public final String email;
    public final String password;
    public final String firstName;
    public final String lastName;
    public final int birthDay;
    public final int birthMonth;
    public final int birthYear;

    public FacebookFlow(String email, String password, String firstName, String lastName,
                         int birthDay, int birthMonth, int birthYear) {
        this.email = email;
        this.password = password;
        this.firstName = firstName;
        this.lastName = lastName;
        this.birthDay = birthDay;
        this.birthMonth = birthMonth;
        this.birthYear = birthYear;
    }

    private static final String FILL_JS = "(() => {"
            + "const set = (el, v) => {"
            + "  if (!el) return false;"
            + "  const proto = Object.getPrototypeOf(el);"
            + "  const desc = Object.getOwnPropertyDescriptor(proto, 'value');"
            + "  if (desc && desc.set) desc.set.call(el, v); else el.value = v;"
            + "  el.dispatchEvent(new Event('input', {bubbles: true}));"
            + "  el.dispatchEvent(new Event('change', {bubbles: true}));"
            + "  return true;"
            + "};"
            + "const q = (s) => document.querySelector(s);"
            + "const data = JSON.parse(atob('PAYLOAD'));"
            + "const ok = ["
            + "  set(q('input[name=\"firstname\"]') || q('input[autocomplete=\"given-name\"]'), data.first),"
            + "  set(q('input[name=\"lastname\"]') || q('input[autocomplete=\"family-name\"]'), data.last),"
            + "  set(q('input[name=\"reg_email__\"]') || q('input[autocomplete=\"email\"]'), data.email),"
            + "  set(q('input[name=\"reg_email_confirmation__\"]'), data.email),"
            + "  set(q('input[name=\"reg_passwd__\"]') || q('input[type=\"password\"]'), data.password),"
            + "];"
            + "const m = q('select[name=\"birthday_month\"]'); if (m) m.value = data.month;"
            + "const d = q('select[name=\"birthday_day\"]'); if (d) d.value = data.day;"
            + "const y = q('select[name=\"birthday_year\"]'); if (y) y.value = data.year;"
            + "const sex = q('input[name=\"sex\"][value=\"2\"]') || q('input[name=\"sex\"][value=\"1\"]');"
            + "if (sex) sex.click();"
            + "return ok.filter(Boolean).length;"
            + "})();";

    public void load(WebView webView) {
        webView.loadUrl(REG_URL);
    }

    /** Fill every signup field; returns how many fields were written. */
    public void fill(WebView webView, final FillCallback callback) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("first", firstName);
            payload.put("last", lastName);
            payload.put("email", email);
            payload.put("password", password);
            payload.put("day", birthDay);
            payload.put("month", String.format("%02d", birthMonth));
            payload.put("year", birthYear);
        } catch (Exception e) {
            Log.e(TAG, "payload failed", e);
        }
        String encoded = android.util.Base64.encodeToString(
                payload.toString().getBytes(), android.util.Base64.NO_WRAP);
        String js = FILL_JS.replace("PAYLOAD", encoded);
        webView.evaluateJavascript(js, value -> {
            int filled = 0;
            try {
                filled = Integer.parseInt(value);
            } catch (Exception ignored) {
            }
            callback.onFilled(filled);
        });
    }

    public interface FillCallback {
        void onFilled(int filledFields);
    }

    /** Click the signup submit button. */
    public void submit(WebView webView) {
        String js = "(() => {"
                + "const b = document.querySelector('button[name=\"websubmit\"]') || document.querySelector('button[type=\"submit\"]');"
                + "if (b) { b.click(); return true; } return false;"
                + "})();";
        webView.evaluateJavascript(js, ignored -> {
        });
    }

    private static final String STATE_JS = "(() => {"
            + "const url = (location.href || '').toLowerCase();"
            + "const hasSession = document.cookie.includes('c_user=');"
            + "const codeInput = !!document.querySelector('input[name=\"code\"], input#code, input[autocomplete=\"one-time-code\"], input[inputmode=\"numeric\"]');"
            + "const captcha = !!document.querySelector('iframe[src*=\"recaptcha\"], iframe[src*=\"hcaptcha\"], iframe[src*=\"arkose\"], [data-sitekey], .g-recaptcha, .h-captcha');"
            + "if (hasSession && !url.includes('/reg') && !url.includes('/r.php')) return 'landed';"
            + "if (captcha) return 'captcha';"
            + "if (url.includes('confirm') || url.includes('two_step') || url.includes('verify') || codeInput) return 'code';"
            + "if (url.includes('checkpoint') || url.includes('challenge')) return 'checkpoint';"
            + "if (url.includes('/reg') || url.includes('/r.php')) return 'pending';"
            + "return 'pending';"
            + "})();";

    public interface StateCallback {
        void onState(String state);
    }

    public void state(WebView webView, StateCallback callback) {
        webView.evaluateJavascript(STATE_JS, value -> {
            String state = value == null ? "" : value.replace("\"", "");
            callback.onState(state.isEmpty() ? "pending" : state);
        });
    }

    private static final String OTP_JS = "(() => {"
            + "const code = 'CODE';"
            + "const el = document.querySelector('input[name=\"code\"], input#code, input[autocomplete=\"one-time-code\"], input[inputmode=\"numeric\"]');"
            + "if (!el) return false;"
            + "const proto = Object.getPrototypeOf(el);"
            + "const desc = Object.getOwnPropertyDescriptor(proto, 'value');"
            + "if (desc && desc.set) desc.set.call(el, code); else el.value = code;"
            + "el.dispatchEvent(new Event('input', {bubbles: true}));"
            + "const b = document.querySelector('button[name=\"confirm\"], button[type=\"submit\"], input[name=\"submit\"]');"
            + "if (b) b.click();"
            + "return true;"
            + "})();";

    public void fillOtp(WebView webView, String code) {
        webView.evaluateJavascript(OTP_JS.replace("CODE", code), ignored -> {
        });
    }

    public boolean hasSession() {
        String cookies = CookieManager.getInstance().getCookie("https://www.facebook.com");
        return cookies != null && cookies.contains("c_user=");
    }

    public String identity() {
        return email;
    }
}
