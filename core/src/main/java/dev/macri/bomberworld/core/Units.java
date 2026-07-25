package dev.macri.bomberworld.core;

/**
 * Unità di misura del mondo simulato, in fixed-point.
 *
 * <p>Tutte le posizioni e velocità del core sono interi in queste unità, mai float: il replay
 * bit-esatto fra piattaforme diverse non regge con la virgola mobile, perché JIT e architetture
 * possono divergere sull'ultimo bit.
 */
public final class Units {

    /** Un tile di gioco. Il valore 256 è una potenza di due: le divisioni diventano shift. */
    public static final int UNITS_PER_TILE = 256;

    /** Un pixel alla scala originale del 2017 (tile da 32 px). */
    public static final int UNITS_PER_PIXEL = UNITS_PER_TILE / 32;

    private Units() {}

    /** Tronca verso il basso, incluso per valori negativi. */
    public static int toPixels(int units) {
        return Math.floorDiv(units, UNITS_PER_PIXEL);
    }

    public static int fromPixels(int pixels) {
        return pixels * UNITS_PER_PIXEL;
    }
}
