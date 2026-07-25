package dev.macri.bomberworld.app;

import dev.macri.bomberworld.render.Window;
import org.lwjgl.opengl.GL11;

/** Spike: verifica che GLFW, OpenGL 3.3 e JPMS convivano sui tre OS. Rimosso in fase 3. */
public final class SpikeMain {

    public static void main(String[] args) {
        try (Window window = new Window(640, 640, "Spike LWJGL")) {
            System.out.println("GL_VERSION  = " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("GL_RENDERER = " + GL11.glGetString(GL11.GL_RENDERER));

            long deadline = System.nanoTime() + 3_000_000_000L;
            while (!window.shouldClose() && System.nanoTime() < deadline) {
                GL11.glClearColor(0.1f, 0.1f, 0.15f, 1.0f);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                window.swapBuffers();
                window.pollEvents();
            }
        }
    }
}
