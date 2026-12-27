package com.kbsoftware.vexoravoicestudio.facodecpoc;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;

/** Creates the shared ONNX Runtime environment with telemetry explicitly disabled. */
final class FacodecOrtRuntime {
    private FacodecOrtRuntime() {}

    static OrtEnvironment createOfflineEnvironment() throws OrtException {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        environment.setTelemetry(false);
        return environment;
    }
}
