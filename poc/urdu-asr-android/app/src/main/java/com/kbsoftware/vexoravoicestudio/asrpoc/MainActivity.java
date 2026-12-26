package com.kbsoftware.vexoravoicestudio.asrpoc;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

/**
 * Dependency/API compile smoke test only.
 * No model is bundled, downloaded, or executed by this proof of concept.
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

        String report = "VEXORA Urdu ASR Android POC\n\n"
                + "sherpa-onnx Java API: compile-time reference OK\n"
                + "OnlineRecognizer class: " + OnlineRecognizer.class.getName() + "\n"
                + "Transducer config: constructed\n"
                + "Model files: not bundled\n"
                + "Inference: NOT RUN\n\n"
                + "This screen verifies dependency resolution and Java API compilation only.";
        TextView view = new TextView(this);
        view.setText(report);
        view.setTextSize(16);
        view.setPadding(32, 48, 32, 32);
        setContentView(view);
    }
}
