package com.xbank.opf.patterns.harness.semanticcache;

import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class DeterministicEmbeddingGenerator implements EmbeddingGeneratorPort {

    public static final int DIMENSIONS = 64;

    @Override
    public double[] embed(String normalizedIntent) {
        double[] vector = new double[DIMENSIONS];
        if (normalizedIntent == null || normalizedIntent.isBlank()) {
            vector[0] = 1.0;
            return vector;
        }

        String[] tokens = normalizedIntent.toLowerCase(Locale.ROOT).split("\\s+");
        for (String token : tokens) {
            if (!token.isBlank()) {
                vector[Math.floorMod(token.hashCode(), DIMENSIONS)] += 1.0;
            }
        }
        return normalize(vector);
    }

    private double[] normalize(double[] vector) {
        double magnitude = 0.0;
        for (double value : vector) {
            magnitude += value * value;
        }
        if (magnitude == 0.0) {
            vector[0] = 1.0;
            return vector;
        }
        double divisor = Math.sqrt(magnitude);
        for (int index = 0; index < vector.length; index++) {
            vector[index] = vector[index] / divisor;
        }
        return vector;
    }
}
