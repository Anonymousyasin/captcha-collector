// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/activity/CollectorActivity.java
package com.veqxoo.captchacollector.activity;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.veqxoo.captchacollector.R;
import com.veqxoo.captchacollector.dataset.DatasetStore;
import com.veqxoo.captchacollector.web.CaptchaDetector;
import com.veqxoo.captchacollector.web.CaptchaSolver;
import com.veqxoo.captchacollector.web.FacebookFlow;
import com.veqxoo.captchacollector.web.TempMail;

import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The collection loop: one account at a time in a WebView.
 *
 * create identity -> fill signup -> submit -> classify the landing state.
 * On the captcha wall the run stops and the wall is shown here; dj solves it
 * in the page and presses "I solved it". Only a verified landing saves the
 * captcha+solution pair to the dataset.
 */
public class CollectorActivity extends AppCompatActivity {

    private static final String TAG = "CollectorActivity";
    public static final String EXTRA_TARGET = "target";
    public static final String EXTRA_PASSWORD = "password";
    public static final String EXTRA_SOLVER_KEY = "solver_key";

    private static final String[] FIRST_NAMES = {
            "Aiden", "Maya", "Noah", "Zara", "Liam", "Chloe", "Ethan", "Aisha",
            "Lucas", "Nadia", "Omar", "Elena", "Kai", "Priya", "Diego", "Hana"
    };
    private static final String[] LAST_NAMES = {
            "Carter", "Silva", "Haddad", "Nguyen", "Okafor", "Petrov", "Reyes",
            "Kowalski", "Ibrahim", "Tanaka", "Moreau", "Santos", "Kim", "Ali"
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService mailExecutor = Executors.newSingleThreadExecutor();
    private final Random random = new Random();

    private WebView webView;
    private TextView statusLabel;
    private TextView progressLabel;
    private EditText solutionInput;
    private Button solvedButton;
    private Button skipButton;

    private int target = 100;
    private String password = "TempPass123!";
    private String solverKey = "";
    private int solveAttempts = 0;
    private int created = 0;
    private int attempts = 0;
    private boolean running = false;
    private boolean waitingForHuman = false;
    private boolean filledThisPage = false;

    private FacebookFlow flow;
    private TempMail.Inbox inbox;
    private String currentCaptchaType = "";
    private String currentSitekey = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_collector);

        target = getIntent().getIntExtra(EXTRA_TARGET, 100);
        password = getIntent().getStringExtra(EXTRA_PASSWORD);
        if (password == null || password.isEmpty()) {
            password = "TempPass123!";
        }
        solverKey = getIntent().getStringExtra(EXTRA_SOLVER_KEY);
        if (solverKey == null) {
            solverKey = "";
        }

        webView = findViewById(R.id.collectorWebView);
        statusLabel = findViewById(R.id.statusLabel);
        progressLabel = findViewById(R.id.progressLabel);
        solutionInput = findViewById(R.id.solutionInput);
        solvedButton = findViewById(R.id.solvedButton);
        skipButton = findViewById(R.id.skipButton);

        configureWebView();
        startService(new Intent(this, CollectorService.class));

        solvedButton.setOnClickListener(v -> onHumanSolved());
        skipButton.setOnClickListener(v -> {
            waitingForHuman = false;
            hideHumanPrompt();
            recordCaptchaResult("skipped", solutionInput.getText().toString().trim(), "manual_skip");
            nextAccount();
        });

        updateProgress();
        running = true;
        nextAccount();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUserAgentString(
                "Mozilla/5.0 (Linux; Android 13; Pixel 6 Build/TQ3A.230805.001) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/117.0.0.0 Mobile Safari/537.36");
        CookieManager.getInstance().setAcceptCookie(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                filledThisPage = false;
                main.postDelayed(() -> classify(url), 1200);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                Log.w(TAG, "web error " + error.getDescription());
            }
        });
    }

    private void nextAccount() {
        if (!running || created >= target) {
            finishRun();
            return;
        }
        attempts++;
        flow = null;
        waitingForHuman = false;
        filledThisPage = false;
        solveAttempts = 0;
        currentCaptchaType = "";
        currentSitekey = "";
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        statusLabel.setText(R.string.status_creating_inbox);
        updateProgress();
        mailExecutor.execute(() -> {
            TempMail.Inbox box = TempMail.create();
            main.post(() -> {
                if (box == null) {
                    statusLabel.setText(R.string.status_inbox_failed);
                    main.postDelayed(this::nextAccount, 3000);
                    return;
                }
                inbox = box;
                startAttempt();
            });
        });
    }

    private void startAttempt() {
        String first = FIRST_NAMES[random.nextInt(FIRST_NAMES.length)];
        String last = LAST_NAMES[random.nextInt(LAST_NAMES.length)];
        int day = 1 + random.nextInt(28);
        int month = 1 + random.nextInt(12);
        int year = 1965 + random.nextInt(35);

        flow = new FacebookFlow(inbox.email, password, first, last, day, month, year);
        statusLabel.setText(R.string.status_loading_signup);
        flow.load(webView);
    }

    private void classify(String url) {
        if (flow == null || !running || waitingForHuman) {
            return;
        }
        flow.state(webView, state -> {
            Log.d(TAG, "state=" + state + " url=" + url);
            switch (state) {
                case "captcha":
                    onCaptchaWall();
                    break;
                case "code":
                    onOtpWall();
                    break;
                case "landed":
                    onLanded();
                    break;
                case "checkpoint":
                    onCheckpoint();
                    break;
                default:
                    if (url != null && (url.contains("/reg") || url.contains("/r.php"))) {
                        if (!filledThisPage) {
                            filledThisPage = true;
                            flow.fill(webView, filled -> {
                                statusLabel.setText(getString(R.string.status_filled, filled));
                                main.postDelayed(() -> flow.submit(webView), 400);
                            });
                        }
                    }
                    main.postDelayed(() -> classify(webView.getUrl()), 2500);
                    break;
            }
        });
    }

    private void onCaptchaWall() {
        if (waitingForHuman) {
            return;
        }
        CaptchaDetector.detect(webView, (type, sitekey) -> {
            currentCaptchaType = type;
            currentSitekey = sitekey;
            Log.d(TAG, "captcha type=" + type + " sitekey=" + sitekey);
            if (!solverKey.isEmpty() && !sitekey.isEmpty()
                    && solveAttempts < 3 && !"arkose".equals(type)) {
                autoSolve();
                return;
            }
            waitingForHuman = true;
            statusLabel.setText(getString(R.string.status_captcha_wall, type));
            solutionInput.setText("");
            solutionInput.setVisibility(View.VISIBLE);
            solvedButton.setVisibility(View.VISIBLE);
            skipButton.setVisibility(View.VISIBLE);
        });
    }

    private void autoSolve() {
        solveAttempts++;
        statusLabel.setText(getString(R.string.status_auto_solving, solveAttempts));
        final String url = webView.getUrl();
        final String type = currentCaptchaType;
        final String sitekey = currentSitekey;
        new Thread(() -> CaptchaSolver.solve(solverKey, type, url, sitekey, token ->
                main.post(() -> {
                    if (token == null || token.isEmpty()) {
                        statusLabel.setText(R.string.status_auto_solve_failed);
                        // fall back to dj after the solver dries up
                        onCaptchaWall();
                        return;
                    }
                    webView.evaluateJavascript(CaptchaSolver.injectJs(token), ignored -> {
                        statusLabel.setText(R.string.status_verifying);
                        main.postDelayed(() -> classify(webView.getUrl()), 3000);
                    });
                }))).start();
    }

    private void hideHumanPrompt() {
        solutionInput.setVisibility(View.GONE);
        solvedButton.setVisibility(View.GONE);
        skipButton.setVisibility(View.GONE);
    }

    private void onHumanSolved() {
        waitingForHuman = false;
        hideHumanPrompt();
        String manual = solutionInput.getText().toString().trim();
        statusLabel.setText(R.string.status_verifying);
        main.postDelayed(() -> flow.state(webView, state -> {
            if ("landed".equals(state)) {
                onLanded();
            } else if ("code".equals(state)) {
                onOtpWall();
            } else if ("captcha".equals(state)) {
                recordCaptchaResult("failed", manual, "captcha_still_present");
                onCaptchaWall();
            } else {
                recordCaptchaResult("unverified", manual, "state_" + state);
                nextAccount();
            }
        }), 2500);
    }

    private void onOtpWall() {
        if (waitingForHuman) {
            return;
        }
        statusLabel.setText(R.string.status_waiting_code);
        final TempMail.Inbox box = inbox;
        mailExecutor.execute(() -> {
            String code = TempMail.waitForCode(box, 240_000, 3000);
            main.post(() -> {
                if (code.isEmpty()) {
                    statusLabel.setText(R.string.status_code_timeout);
                    main.postDelayed(this::nextAccount, 2000);
                    return;
                }
                statusLabel.setText(getString(R.string.status_entered_code, code));
                flow.fillOtp(webView, code);
                main.postDelayed(() -> classify(webView.getUrl()), 3000);
            });
        });
    }

    private void onLanded() {
        created++;
        String entry = DatasetStore.get(this).record(
                flow.identity(),
                currentCaptchaType,
                currentSitekey,
                solutionInput.getText().toString().trim(),
                webView.getUrl(),
                "solved",
                "verified_landing");
        if (entry != null && created % 100 == 0) {
            DatasetStore.get(this).exportToExternal();
            statusLabel.setText(getString(R.string.status_batch_exported, created));
        }
        Toast.makeText(this, R.string.status_account_created, Toast.LENGTH_SHORT).show();
        updateProgress();
        main.postDelayed(this::nextAccount, 1500);
    }

    private void onCheckpoint() {
        recordCaptchaResult("failed", solutionInput.getText().toString().trim(), "checkpoint");
        statusLabel.setText(R.string.status_checkpoint);
        main.postDelayed(this::nextAccount, 3000);
    }

    private void recordCaptchaResult(String status, String solution, String notes) {
        DatasetStore.get(this).record(
                flow == null ? "" : flow.identity(),
                currentCaptchaType,
                currentSitekey,
                solution,
                webView.getUrl(),
                status,
                notes);
    }

    private void updateProgress() {
        progressLabel.setText(String.format(
                Locale.US, getString(R.string.progress_format), created, attempts, target));
    }

    private void finishRun() {
        running = false;
        statusLabel.setText(getString(R.string.status_done, created, attempts));
        stopService(new Intent(this, CollectorService.class));
    }

    @Override
    protected void onDestroy() {
        running = false;
        mailExecutor.shutdownNow();
        stopService(new Intent(this, CollectorService.class));
        super.onDestroy();
    }
}
