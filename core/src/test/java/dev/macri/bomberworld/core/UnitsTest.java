package dev.macri.bomberworld.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UnitsTest {

    @Test
    void unTileVale256Unita() {
        assertEquals(256, Units.UNITS_PER_TILE);
    }

    @Test
    void unPixelVale8Unita() {
        assertEquals(8, Units.UNITS_PER_PIXEL);
        assertEquals(Units.UNITS_PER_TILE, Units.UNITS_PER_PIXEL * 32);
    }

    @Test
    void leVelocitaDelGiocoOriginaleSiConvertonoSenzaResto() {
        // ninja 3 px/frame, mage 2, tank 1 — devono mappare esatti su unità/tick
        assertEquals(24, Units.fromPixels(3));
        assertEquals(16, Units.fromPixels(2));
        assertEquals(8, Units.fromPixels(1));
    }

    @Test
    void laConversioneVersoIPixelTroncaVersoIlBasso() {
        assertEquals(0, Units.toPixels(7));
        assertEquals(1, Units.toPixels(8));
        assertEquals(1, Units.toPixels(15));
        assertEquals(32, Units.toPixels(Units.UNITS_PER_TILE));
    }

    @Test
    void laConversioneVersoIPixelArrotondaVersoMenoInfinitoAncheConValoriNegativi() {
        // floorDiv, non la divisione intera troncata: -1/8 deve fare -1, non 0. Un futuro
        // refactor a shift (units >> 3) romperebbe silenziosamente proprio questo caso.
        assertEquals(-1, Units.toPixels(-1));
        assertEquals(-1, Units.toPixels(-8));
        assertEquals(-2, Units.toPixels(-9));
        assertEquals(-1, Units.toPixels(-7));
    }
}
