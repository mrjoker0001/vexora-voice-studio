package com.kbsoftware.vexoravoicestudio.facodecpoc;

import java.util.Map;

/** Pure metadata validator for the documented FACodec ONNX adapter contracts. */
final class FacodecGraphContract {
    static final int ENCODER = 0;
    static final int TIMBRE = 1;
    static final int QUANTIZER = 2;
    static final int DECODER = 3;

    static final class NodeDescriptor {
        final String name;
        final String type;
        final long[] shape;
        final boolean tensor;

        NodeDescriptor(String name, String type, long[] shape, boolean tensor) {
            this.name = name;
            this.type = type;
            this.shape = shape == null ? new long[0] : shape.clone();
            this.tensor = tensor;
        }
    }

    private static final class Spec {
        final String[] names;
        final String[] types;
        final long[][] shapes;
        final String outputType;
        final long[] outputShape;

        Spec(String[] names, String[] types, long[][] shapes,
             String outputType, long[] outputShape) {
            this.names = names;
            this.types = types;
            this.shapes = shapes;
            this.outputType = outputType;
            this.outputShape = outputShape;
        }
    }

    private FacodecGraphContract() {}

    static String validate(int role, Map<String, NodeDescriptor> inputs,
                           Map<String, NodeDescriptor> outputs) {
        Spec spec = specFor(role);
        if (spec == null) return "Unknown graph role.";
        if (inputs.size() != spec.names.length) {
            return "Expected " + spec.names.length + " input(s), found " + inputs.size();
        }
        for (int i = 0; i < spec.names.length; i++) {
            String name = spec.names[i];
            NodeDescriptor node = inputs.get(name);
            if (node == null) return "Missing expected input: " + name;
            String issue = checkNode(name, node, spec.types[i], spec.shapes[i]);
            if (issue != null) return issue;
        }
        if (outputs.size() != 1) {
            return "Expected one output tensor, found " + outputs.size();
        }
        NodeDescriptor output = outputs.values().iterator().next();
        return checkNode("output", output, spec.outputType, spec.outputShape);
    }

    private static String checkNode(String name, NodeDescriptor node,
                                    String expectedType, long[] expectedShape) {
        if (!node.tensor) return name + " is not a tensor.";
        if (!expectedType.equals(node.type)) {
            return name + " type mismatch: expected " + expectedType + ", got " + node.type;
        }
        if (node.shape.length != expectedShape.length) {
            return name + " rank mismatch: expected " + expectedShape.length
                    + ", got " + node.shape.length;
        }
        for (int i = 0; i < expectedShape.length; i++) {
            // A fixed contract dimension must be known and equal. Only -1 in
            // the contract permits a dynamic or statically specialized size.
            if (expectedShape[i] >= 0 && node.shape[i] != expectedShape[i]) {
                return name + " dimension " + i + " mismatch: expected "
                        + expectedShape[i] + ", got " + node.shape[i];
            }
        }
        return null;
    }

    private static Spec specFor(int role) {
        switch (role) {
            case ENCODER:
                return new Spec(new String[]{"wav"},
                        new String[]{"FLOAT"}, new long[][]{{1, 1, -1}},
                        "FLOAT", new long[]{1, 256, -1});
            case TIMBRE:
                return new Spec(new String[]{"enc_feats"},
                        new String[]{"FLOAT"}, new long[][]{{1, 256, -1}},
                        "FLOAT", new long[]{1, 256});
            case QUANTIZER:
                return new Spec(new String[]{"enc_feats", "mel_20"},
                        new String[]{"FLOAT", "FLOAT"},
                        new long[][]{{1, 256, -1}, {1, 20, -1}},
                        "INT64", new long[]{6, 1, -1});
            case DECODER:
                return new Spec(new String[]{"vq_ids", "spk_embs"},
                        new String[]{"INT64", "FLOAT"},
                        new long[][]{{6, 1, -1}, {1, 256}},
                        "FLOAT", new long[]{1, 1, -1});
            default:
                return null;
        }
    }
}
