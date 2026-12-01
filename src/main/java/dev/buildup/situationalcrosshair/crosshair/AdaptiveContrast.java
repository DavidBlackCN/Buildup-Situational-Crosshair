package dev.buildup.situationalcrosshair.crosshair;

import java.nio.ByteBuffer;

/** Whole-glyph tone selection. Input is display-encoded RGBA8, not world lighting. */
public final class AdaptiveContrast {
    public static final int LIGHT = 0xfff4f4f4;
    public static final int DARK = 0xff181818;
    private static final double[] LINEAR = new double[256];
    static { for (int i = 0; i < LINEAR.length; i++) LINEAR[i] = linear(i); }
    private boolean initialized, dark;
    private double filtered;
    private long lastTime, candidateSince = -1, candidateDelay, surfaceSince;
    private Object surface;

    public int accept(double luminance, long now, Object surfaceKey) {
        if (!Double.isFinite(luminance) || luminance < 0 || luminance > 1)
            throw new IllegalArgumentException("Invalid background luminance");
        if (!initialized) {
            initialized = true;
            filtered = luminance;
            lastTime = surfaceSince = now;
            surface = surfaceKey;
            dark = luminance >= darkThreshold(surfaceKey);
        } else {
            long elapsed = Math.clamp(now - lastTime, 0, 500_000_000L);
            lastTime = now;
            if (!java.util.Objects.equals(surface, surfaceKey)) {
                surface = surfaceKey;
                surfaceSince = now;
            }
            boolean extreme = dark ? luminance <= 0.015 : luminance >= 0.85;
            boolean settledSurface = surface != null && now - surfaceSince >= 400_000_000L;
            double smoothing = extreme || now - surfaceSince < 400_000_000L
                    ? 80_000_000.0 : 160_000_000.0;
            filtered += (luminance - filtered) * (1 - Math.exp(-elapsed / smoothing));
            // Prefer light, especially without a nearby hit. MISS includes distant terrain,
            // so sustained bright snow can still select dark; it is not a sky classification.
            boolean switchTone = dark ? filtered < (surface == null ? 0.65 : 0.23)
                    : filtered > darkThreshold(surface);
            if (switchTone) {
                long delay = extreme ? 100_000_000L : settledSurface ? 700_000_000L
                        : surface == null && !dark ? 300_000_000L : 150_000_000L;
                if (candidateSince < 0) {
                    candidateSince = now;
                    candidateDelay = delay;
                } else {
                    // Settling must never postpone an adaptation already in progress.
                    // A new target or severe loss of visibility may shorten the wait.
                    candidateDelay = Math.min(candidateDelay, delay);
                }
                if (now - candidateSince >= candidateDelay) {
                    dark = !dark;
                    candidateSince = -1;
                }
            } else candidateSince = -1;
        }
        return dark ? DARK : LIGHT;
    }

    public void reset() { initialized = false; candidateSince = -1; surface = null; }

    private static double darkThreshold(Object surface) { return surface == null ? 0.70 : 0.30; }

    /** Center detail drives the choice; the wider neighborhood damps texture noise. */
    public static double luminance(ByteBuffer rgba, int size, int centerSize) {
        if (size <= 0 || centerSize <= 0 || centerSize > size || (long) size * size * 4 != rgba.remaining())
            throw new IllegalArgumentException("Expected square RGBA8 sample and contained center");
        int start = (size - centerSize) / 2, end = start + centerSize;
        double sum = 0, center = 0;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int i = rgba.position() + (y * size + x) * 4;
            double value = 0.2126 * LINEAR[rgba.get(i) & 255] + 0.7152 * LINEAR[rgba.get(i + 1) & 255]
                    + 0.0722 * LINEAR[rgba.get(i + 2) & 255];
            sum += value;
            if (x >= start && x < end && y >= start && y < end) center += value;
        }
        return 0.80 * center / (centerSize * centerSize) + 0.20 * sum / (size * size);
    }

    private static double linear(int value) {
        double channel = value / 255.0;
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
