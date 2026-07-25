module dev.macri.bomberworld.app {
    requires dev.macri.bomberworld.core;
    requires dev.macri.bomberworld.render;
    requires dev.macri.bomberworld.audio;
    // render richiede org.lwjgl.opengl in modo non transitive: SpikeMain usa GL11
    // direttamente, quindi il modulo app deve richiederlo a sua volta.
    requires org.lwjgl.opengl;
}
