# Captcha Collector

Android app that builds a Facebook captcha dataset for training a captcha solver.

## How it works

1. Create a disposable inbox (1secmail) and a random Facebook signup identity.
2. Fill the signup form in a WebView and submit.
3. When the captcha wall appears, the app stops and shows it to you.
4. You solve it in the page, then press **I solved it**.
5. The app verifies the result against the page. Only a verified landing saves
   the captcha context + solution to the dataset.
6. Repeat until the target count is reached. Every 100 entries the dataset is
   exported to root storage (`/storage/emulated/0/captcha_dataset.jsonl`).

## Dataset

`captcha_dataset.jsonl`, one JSON object per line:

```json
{
  "ts": "2026-12-21T03:00:00",
  "identity": "inbox@example.com",
  "captcha_type": "recaptcha|hcaptcha|arkose|custom",
  "sitekey": "...",
  "solution": "what the human entered that verified",
  "url": "https://www.facebook.com/...",
  "status": "solved|failed|unverified|skipped",
  "notes": "verified_landing|checkpoint|captcha_still_present"
}
```

Only `status: solved` lines are verified pairs - use those for training.

## Build

GitHub Actions builds the APK on every push to `main`
(`.github/workflows/build.yml`) and publishes it as a release asset
`CaptchaCollector-1.0.0.apk` under the `latest` tag.

Local build:

```
gradle assembleDebug
```

Requires JDK 17, Android SDK 34.

## Layout

```
app/src/main/java/com/veqxoo/captchacollector/
├── activity/   MainActivity, CollectorActivity, CollectorService
├── web/        FacebookFlow, CaptchaDetector, TempMail
└── dataset/    DatasetStore
```
