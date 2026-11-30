package org.kyf42.subscreen;

/** One animated screen. */
public abstract class Scene {

    public abstract String id();

    /** Target refresh rate. */
    public int fps() {
        return 15;
    }

    public boolean dither() {
        return false;
    }

    public int threshold() {
        return 100;
    }

    public void reset(Env env) {
    }

    /** Optional text payload (marquee). */
    public void setText(String text) {
    }

    public abstract void draw(Frame f, Env env, float dt);
}
