package io.github.alexpitcher.railwaylink.client.studio;

/**
 * With a shader pack on, MTR hands its models to vanilla shaders, which only works inside the world render: on a screen
 * the train is not drawn. While the Studio draws, {@code StudioShaderMixin} keeps MTR on its own shader.
 * No Ponder or Minecraft classes here, because MTR asks this on every frame.
 */
public final class StudioShaders {
    private static boolean drawing;

    private StudioShaders() {}

    public static boolean drawing() {
        return drawing;
    }

    static void withOwnShader(Runnable draw) {
        drawing = true;
        try {
            draw.run();
        } finally {
            drawing = false;
        }
    }
}
