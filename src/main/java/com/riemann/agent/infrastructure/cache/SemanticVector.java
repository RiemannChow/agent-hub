package com.riemann.agent.infrastructure.cache;

import java.util.ArrayList;
import java.util.List;

/** Embedding supplied by the caller; cosine similarity drives semantic cache hits. */
public record SemanticVector(List<Double> values) {

    public SemanticVector {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("vector must not be empty");
        }
        List<Double> copy = new ArrayList<>(values.size());
        for (Double value : values) {
            if (value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("vector must contain only finite numbers");
            }
            copy.add(value);
        }
        values = List.copyOf(copy);
    }

    public static SemanticVector of(double... values) {
        List<Double> boxed = new ArrayList<>(values.length);
        for (double value : values) {
            boxed.add(value);
        }
        return new SemanticVector(boxed);
    }

    /** Cosine similarity in [-1, 1]; zero when dimensions differ or a vector is all-zero. */
    public double similarity(SemanticVector other) {
        if (other == null || values.size() != other.values().size()) {
            return 0;
        }
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int i = 0; i < values.size(); i++) {
            double left = values.get(i);
            double right = other.values().get(i);
            dot += left * right;
            leftNorm += left * left;
            rightNorm += right * right;
        }
        if (leftNorm == 0 || rightNorm == 0) {
            return 0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}
