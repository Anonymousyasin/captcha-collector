// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/web/CaptchaDetector.java
package com.veqxoo.captchacollector.web;

import android.webkit.WebView;

/**
 * Detects the captcha wall on the current page and extracts its sitekey.
 *
 * Runs entirely in-page: iframes and data-sitekey attributes are the only
 * reliable markers across reCAPTCHA / hCaptcha / Arkose variants.
 */
public final class CaptchaDetector {

    public interface Callback {
        void onResult(String type, String sitekey);
    }

    private static final String DETECT_JS = "(() => {"
            + "const out = {type: '', sitekey: ''};"
            + "const frames = document.querySelectorAll('iframe');"
            + "for (const f of frames) {"
            + "  const src = f.getAttribute('src') || '';"
            + "  if (src.includes('recaptcha')) out.type = 'recaptcha';"
            + "  else if (src.includes('hcaptcha')) out.type = 'hcaptcha';"
            + "  else if (src.includes('arkose') || src.includes('funcaptcha')) out.type = 'arkose';"
            + "  if (out.type) {"
            + "    const m = src.match(/[?&]k=([A-Za-z0-9_-]+)/) || src.match(/sitekey=([A-Za-z0-9_-]+)/);"
            + "    if (m) out.sitekey = m[1];"
            + "    break;"
            + "  }"
            + "}"
            + "if (!out.sitekey) {"
            + "  const el = document.querySelector('[data-sitekey]');"
            + "  if (el) { out.sitekey = el.getAttribute('data-sitekey') || ''; if (!out.type) out.type = 'custom'; }"
            + "}"
            + "return JSON.stringify(out);"
            + "})();";

    private CaptchaDetector() {
    }

    public static void detect(WebView webView, Callback callback) {
        webView.evaluateJavascript(DETECT_JS, value -> {
            String type = "";
            String sitekey = "";
            try {
                org.json.JSONObject json = new org.json.JSONObject(unquote(value));
                type = json.optString("type", "");
                sitekey = json.optString("sitekey", "");
            } catch (Exception ignored) {
            }
            callback.onResult(type, sitekey);
        });
    }

    /** evaluateJavascript returns a JSON string literal; strip quotes and unescape. */
    private static String unquote(String value) {
        if (value == null || value.length() < 2 || !value.startsWith("\"")) {
            return value == null ? "{}" : value;
        }
        try {
            return new org.json.JSONArray("[" + value + "]").getString(0);
        } catch (Exception e) {
            return value.substring(1, value.length() - 1)
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\");
        }
    }
}
