package com.kbsoftware.vexoravoicestudio.asrpoc;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

/**
 * Dependency/API smoke test. It initializes the JNI-backed class to verify
 * native library loading on a real Android device. No model is bundled or run.
 */
public final class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig();
        transducer.setEncoder("models/encoder.onnx");
        transducer.setDecoder("models/decoder.onnx");
        transducer.setJoiner("models/joiner.onnx");

        OnlineModelConfig model = new OnlineModelConfig();
        model.setTransducer(transducer);
        model.setTokens("models/tokens.txt");
        model.setModelType("zipformer");

        OnlineRecognizerConfig recognizerConfig = new OnlineRecognizerConfig();
        recognizerConfig.setModelConfig(model);

        String nativeStatus;
        try {
            // Class.forName initializes OnlineRecognizer's static JNI loader.
            Class.forName(OnlineRecognizer.class.getName(), true,
                    OnlineRecognizer.class.getClassLoader());
            nativeStatus = "JNI native library load: SUCCESS";
        } catch (Throwable error) {
            nativeStatus = "JNI native library load: FAILED\n"
                    + error.getClass().getSimpleName() + ": " + error.getMessage();
        }

        String report = "VEXORA Urdu ASR Android POC\n\n"
                + "sherpa-onnx Java API: compile-time reference OK\n"
                + "Transducer config: constructed\n"
                + nativeStatus + "\n"
                + "Model files: not bundled\n"
                + "Inference: NOT RUN\n\n"
                + "Install and open this POC on the target phone to test JNI loading. "
                + "This screen does not prove Urdu recognition.";
        TextView view = new TextView(this);
        view.setText(report);
        view.setTextSize(16);
        view.setPadding(32, 48, 32, 32);
        setContentView(view);
    }
}
