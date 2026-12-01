package dev.buildup.situationalcrosshair.crosshair;

import java.nio.ByteBuffer;
import dev.buildup.situationalcrosshair.config.CrosshairConfig;
import java.nio.file.Files;

public final class AdaptiveContrastTest {
    public static void main(String[] args) throws Exception {
        skyPreference();
        newSurfaceRecovery();
        textureStability();
        spatialSampling();
        configuration();
        System.out.println("PASS: light-preferred sky, scene recovery, texture stability, centered RGBA sampling and config persistence");
    }

    private static void skyPreference() {
        for (double start : new double[]{.10, .80}) for (double sky : new double[]{.40, .48, .54, .62}) {
            var selector = new AdaptiveContrast();
            selector.accept(start, 0, "previous target");
            hold(selector, start, "previous target", 50, 700);
            expect(hold(selector, sky, null, 750, 1300), AdaptiveContrast.LIGHT,
                    "blue sky returns to light from either tone");
            for (long ms = 1350; ms <= 3000; ms += 50)
                expect(selector.accept((ms / 250) % 2 == 0 ? .40 : .48, ms * 1_000_000, null),
                        AdaptiveContrast.LIGHT, "sky variation keeps light tone");
            expect(hold(selector, .80, null, 3050, 3800), AdaptiveContrast.DARK,
                    "distant bright terrain can use dark despite missing a near target");
            expect(hold(selector, .005, null, 3850, 4300), AdaptiveContrast.LIGHT, "night sky stays light");
            selector.reset();
            expect(selector.accept(sky, 0, null), AdaptiveContrast.LIGHT, "first blue-sky sample");
        }
    }

    private static void newSurfaceRecovery() {
        for (long step : new long[]{20, 50, 100}) {
            var selector = new AdaptiveContrast();
            selector.accept(.60, 0, "snow");
            hold(selector, .60, "snow", 50, 700);
            int tone = AdaptiveContrast.DARK;
            for (long ms = 700 + step; ms <= 1100; ms += step)
                tone = selector.accept(.10, ms * 1_000_000, "stone");
            expect(tone, AdaptiveContrast.LIGHT, "new dark target recovers within 400ms at cadence " + step);
            for (long ms = 1100 + step; ms <= 1500; ms += step)
                tone = selector.accept(.60, ms * 1_000_000, "snow");
            expect(tone, AdaptiveContrast.DARK, "new bright target recovers within 400ms at cadence " + step);
        }

        var selector = new AdaptiveContrast();
        selector.accept(.60, 0, "old surface");
        hold(selector, .60, "old surface", 50, 700);
        expect(hold(selector, .20, "new surface", 750, 1250), AdaptiveContrast.LIGHT,
                "settling on new surface does not extend a pending color confirmation");
        expect(hold(selector, .20, "new surface", 1300, 4000), AdaptiveContrast.LIGHT,
                "new surface never locks the previous dark tone");
        selector.reset();
        selector.accept(.02, 0, "cave");
        expect(hold(selector, .35, "bright wall", 50, 700), AdaptiveContrast.DARK,
                "new moderately bright surface can select dark");

        selector.reset();
        expect(selector.accept(.10, 0, "stone"), AdaptiveContrast.LIGHT, "initial stone");
        int tone = 0;
        for (long ms = 50; ms <= 700; ms += 50)
            tone = selector.accept(.60, ms * 1_000_000, "snow" + ms);
        expect(tone, AdaptiveContrast.DARK, "crossing block boundaries does not restart confirmation forever");
    }

    private static void textureStability() {
        for (double start : new double[]{.10, .35}) {
            var selector = new AdaptiveContrast();
            Object face = "same textured block face";
            int tone = selector.accept(start, 0, face);
            hold(selector, start, face, 50, 700);
            // Bright/dark texels linger for 600ms while sweeping one surface.
            for (long ms = 750; ms < 7000; ms += 50)
                expect(selector.accept((ms / 600) % 2 == 0 ? .04 : .50, ms * 1_000_000, face),
                        tone, "same-face texture stability");
            expect(hold(selector, .10, face, 7000, 8500), AdaptiveContrast.LIGHT,
                    "sustained moderate darkness releases previous tone");
            expect(hold(selector, .50, face, 8550, 10000), AdaptiveContrast.DARK,
                    "sustained moderate brightness releases previous tone");
            expect(hold(selector, .003, face, 10050, 10500), AdaptiveContrast.LIGHT,
                    "extreme darkness responds promptly on the same surface");
        }
        var selector = new AdaptiveContrast();
        selector.accept(.10, 0, "stone");
        hold(selector, .10, "stone", 50, 700);
        expect(selector.accept(.50, 750_000_000, "stone"), AdaptiveContrast.LIGHT, "isolated bright texel");
        expect(hold(selector, .10, "stone", 800, 1500), AdaptiveContrast.LIGHT, "isolated texel does not leave a pending switch");
    }

    private static void spatialSampling() {
        for (int scale : new int[]{1, 2, 3, 5, 8}) {
            int size = Math.min(127, 31 * scale), center = 7 * scale;
            var darkCenter = patch(size, center, 0, 255);
            var brightCenter = patch(size, center, 255, 0);
            int position = darkCenter.position(), limit = darkCenter.limit();
            double dark = AdaptiveContrast.luminance(darkCenter, size, center);
            double light = AdaptiveContrast.luminance(brightCenter, size, center);
            expect(new AdaptiveContrast().accept(dark, 0, "dark object"), AdaptiveContrast.LIGHT,
                    "bright surroundings do not hide dark center at scale " + scale);
            expect(new AdaptiveContrast().accept(light, 0, "bright object"), AdaptiveContrast.DARK,
                    "dark surroundings do not hide bright center at scale " + scale);
            var recovery = new AdaptiveContrast();
            recovery.accept(.80, 0, "snow");
            hold(recovery, .80, "snow", 50, 700);
            expect(hold(recovery, dark, "dark object", 750, 1300), AdaptiveContrast.LIGHT,
                    "bright surroundings cannot preserve a previous dark tone at scale " + scale);
            if (darkCenter.position() != position || darkCenter.limit() != limit)
                throw new AssertionError("Sampling moved the mapped buffer bounds");
            close(dark, .20 * (1 - (double) center * center / (size * size)),
                    "periphery contributes its share of the twenty-percent neighborhood weight");
            close(dark + light, 1, "complementary patches");
        }
        close(AdaptiveContrast.luminance(patch(31, 7, 0, 0), 31, 7), 0, "black field");
        close(AdaptiveContrast.luminance(patch(31, 7, 255, 255), 31, 7), 1, "white field");
        close(AdaptiveContrast.luminance(patch(31, 7, 128, 128), 31, 7), .21586050011389926,
                "sRGB gray is linearized before averaging");
        var single = ByteBuffer.wrap(new byte[]{-1, -1, -1, -1});
        close(AdaptiveContrast.luminance(single, 1, 1), 1, "one-pixel target");
    }

    /** Nonzero position and trailing bytes catch accidental reads outside the supplied RGBA region. */
    private static ByteBuffer patch(int size, int center, int inside, int outside) {
        var pixels = ByteBuffer.allocate(7 + size * size * 4 + 9);
        pixels.position(7);
        int edge = (size - center) / 2;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            byte value = (byte) (x >= edge && x < edge + center && y >= edge && y < edge + center ? inside : outside);
            pixels.put(value).put(value).put(value).put((byte) 255);
        }
        pixels.limit(pixels.position());
        pixels.position(7);
        return pixels;
    }

    private static void configuration() throws Exception {
        var directory = Files.createTempDirectory("crosshair-config-test-");
        var file = directory.resolve("config.json");
        try {
            if (!CrosshairConfig.load(file).equals(CrosshairConfig.DEFAULT)) throw new AssertionError("Missing config defaults");
            for (var mode : CrosshairConfig.ColorMode.values()) for (var animation : CrosshairTransition.Mode.values()) {
                var config = new CrosshairConfig(false, animation, mode);
                config.save(file);
                if (!CrosshairConfig.load(file).equals(config)) throw new AssertionError("Persistence round trip");
            }
            Files.writeString(file, "{\"colorMode\":\"unknown\"}");
            try { CrosshairConfig.load(file); throw new AssertionError("Invalid config accepted"); }
            catch (java.io.IOException expected) { }
            if (!Files.readString(file).contains("unknown")) throw new AssertionError("Invalid config overwritten");
        } finally { Files.deleteIfExists(file); Files.deleteIfExists(directory); }
    }

    private static int hold(AdaptiveContrast selector, double luminance, Object surface, long firstMs, long lastMs) {
        int tone = 0;
        for (long ms = firstMs; ms <= lastMs; ms += 50)
            tone = selector.accept(luminance, ms * 1_000_000, surface);
        return tone;
    }

    private static void close(double actual, double expected, String label) {
        if (Math.abs(actual - expected) > .000001) throw new AssertionError(label + ": " + actual);
    }

    private static void expect(int actual, int expected, String label) {
        if (actual != expected) throw new AssertionError(label + ": " + Integer.toHexString(actual));
    }
}
