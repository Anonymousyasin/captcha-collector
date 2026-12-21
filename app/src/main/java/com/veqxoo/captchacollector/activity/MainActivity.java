// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/activity/MainActivity.java
package com.veqxoo.captchacollector.activity;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.veqxoo.captchacollector.R;
import com.veqxoo.captchacollector.dataset.DatasetStore;

/** Launcher: set the target, start a collection run, export the dataset. */
public class MainActivity extends AppCompatActivity {

    private EditText targetInput;
    private EditText passwordInput;
    private EditText solverKeyInput;
    private TextView datasetLabel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        targetInput = findViewById(R.id.targetInput);
        passwordInput = findViewById(R.id.passwordInput);
        solverKeyInput = findViewById(R.id.solverKeyInput);
        datasetLabel = findViewById(R.id.datasetLabel);

        Button startButton = findViewById(R.id.startButton);
        Button exportButton = findViewById(R.id.exportButton);
        Button clearButton = findViewById(R.id.clearButton);

        startButton.setOnClickListener(v -> startCollection());
        exportButton.setOnClickListener(v -> exportDataset());
        clearButton.setOnClickListener(v -> {
            DatasetStore.get(this).clear();
            refreshCount();
            Toast.makeText(this, R.string.dataset_cleared, Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshCount();
    }

    private void refreshCount() {
        int size = DatasetStore.get(this).size();
        datasetLabel.setText(getString(R.string.dataset_count, size));
    }

    private void startCollection() {
        int target;
        try {
            target = Integer.parseInt(targetInput.getText().toString().trim());
        } catch (NumberFormatException e) {
            target = 100;
        }
        target = Math.max(1, Math.min(50000, target));
        String password = passwordInput.getText().toString();
        if (password.isEmpty()) {
            password = "TempPass123!";
        }
        Intent intent = new Intent(this, CollectorActivity.class);
        intent.putExtra(CollectorActivity.EXTRA_TARGET, target);
        intent.putExtra(CollectorActivity.EXTRA_PASSWORD, password);
        intent.putExtra(CollectorActivity.EXTRA_SOLVER_KEY,
                solverKeyInput.getText().toString().trim());
        startActivity(intent);
    }

    private void exportDataset() {
        java.io.File file = DatasetStore.get(this).exportToExternal();
        if (file == null) {
            Toast.makeText(this, R.string.dataset_export_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(
                this,
                getString(R.string.dataset_exported, file.getAbsolutePath()),
                Toast.LENGTH_LONG).show();
    }
}
