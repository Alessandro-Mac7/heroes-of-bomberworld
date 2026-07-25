package dev.macri.bomberworld.render;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.system.MemoryUtil.NULL;

import org.lwjgl.opengl.GL;

/**
 * Finestra GLFW con contesto OpenGL 3.3 core.
 *
 * <p>3.3 non è conservatorismo: macOS si ferma a 4.1 e ha deprecato OpenGL, quindi è il massimo
 * che dà portabilità sui tre OS senza un backend Metal separato.
 *
 * <p>Su macOS il costruttore va invocato dal thread principale, con la JVM avviata con
 * {@code -XstartOnFirstThread}.
 */
public final class Window implements AutoCloseable {

    private final long handle;
    private boolean closed;

    public Window(int width, int height, String title) {
        if (!glfwInit()) {
            throw new IllegalStateException("glfwInit fallita");
        }

        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE); // richiesto da macOS
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);

        handle = glfwCreateWindow(width, height, title, NULL, NULL);
        if (handle == NULL) {
            glfwTerminate();
            throw new IllegalStateException("creazione finestra GLFW fallita");
        }

        // Da qui in poi l'handle esiste: se una qualunque di queste chiamate lancia (es.
        // GL.createCapabilities() che non risolve i function pointer richiesti), il costruttore
        // esce per eccezione e il chiamante (try-with-resources) non ottiene mai un riferimento
        // su cui invocare close(). Senza questo guard, finestra e glfwInit() restano trapelati.
        try {
            glfwMakeContextCurrent(handle);
            GL.createCapabilities();
            glfwSwapInterval(1);
            glfwShowWindow(handle);
        } catch (Throwable t) {
            glfwDestroyWindow(handle);
            glfwTerminate();
            throw t;
        }
    }

    public long handle() {
        return handle;
    }

    public boolean shouldClose() {
        return glfwWindowShouldClose(handle);
    }

    public void swapBuffers() {
        glfwSwapBuffers(handle);
    }

    public void pollEvents() {
        glfwPollEvents();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        glfwDestroyWindow(handle);
        glfwTerminate();
    }
}
